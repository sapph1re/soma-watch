package com.aisling.somawatch

import android.content.ComponentName
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class WorkoutPhase {
    IDLE,
    ACTIVE,
    HRR_RECOVERY,
    SUMMARY
}

data class BiometricsUiState(
    val currentHr: Int = 0,
    val currentZone: Int = 0, // 0 = unknown, 1..5
    val currentHrvMs: Int? = null,
    val hrvSource: String = "IBI",
    val isSensorActive: Boolean = false,
    val phase: WorkoutPhase = WorkoutPhase.IDLE,
    val elapsedSeconds: Int = 0,
    val peakHr: Int = 0,
    val avgHr: Int = 0,
    val sessionZone1Sec: Int = 0,
    val sessionZone2Sec: Int = 0,
    val sessionZone3Sec: Int = 0,
    val sessionVigorousSec: Int = 0,
    val hrHistory: List<Int> = emptyList(),
    // HRR recovery tracking
    val recoveryStartHr: Int = 0,
    val recoveryElapsedSec: Int = 0,
    val hrr1Drop: Int? = null,
    val hrr2Drop: Int? = null,
    // Continuous Recovery Kinetics (Imai T30 / intra-workout bouts)
    val latestBout: RecoveryBout? = null,
    val sessionRecoveryBouts: List<RecoveryBout> = emptyList(),
    // Auto-detected dynamic/strength workout prompt & state
    val autoWorkoutSuggestion: String? = null,
    val autoDetectEnabled: Boolean = true,
    val wasAutoStarted: Boolean = false,
    val isMovingActively: Boolean = false,
    // Run vs Dance cardio classification + live club acoustic telemetry
    val activityType: CardioActivityType = CardioActivityType.RUN,
    val sessionLiveDb: Int = 0,
    val sessionAvgDb: Int = 0,
    val sessionPeakDb: Int = 0,
    val detectedMusicBpm: Int? = null,
    // Weekly persistent budget
    val weekly: WeeklyCardioStats = WeeklyCardioStats(
        weekKey = "",
        zone2Seconds = 0,
        zone3Seconds = 0,
        vigorousSeconds = 0,
        zone2GoalMin = 150,
        vigorousGoalMin = 75,
        maxHr = 185,
        lastHrr1 = null,
        lastHrr2 = null,
        lastTauSec = null,
        lastProjectedHrr60 = null,
        lastHrvMs = null
    )
) {
    val sessionAerobicSec: Int get() = sessionZone2Sec + sessionZone3Sec
    val sessionCardioLoadMin: Int
        get() = SomaBiometricsStore.computeCardioLoadMinutes(
            sessionZone2Sec.toLong(),
            sessionZone3Sec.toLong(),
            sessionVigorousSec.toLong()
        )
}

object SomaBiometricsEngine : SensorEventListener {
    private const val TAG = "SomaBiometrics"
    private const val SAMSUNG_HR_RAW_TYPE = 69682

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(BiometricsUiState())
    val state: StateFlow<BiometricsUiState> = _state

    private var appContext: Context? = null
    private var sensorManager: SensorManager? = null
    private var tickerJob: Job? = null
    private var danceClassifierJob: Job? = null
    private var passiveJob: Job? = null
    private var manualActivityOverride: Boolean = false
    private var consecutiveMusicHits: Int = 0
    private var consecutiveBpmMisses: Int = 0
    private var sessionDbSum: Long = 0L
    private var sessionDbCount: Int = 0
    private var loggedRawSampleCount = 0

    // Rolling IBI window (ms) for RMSSD HRV computation
    private val ibiWindowMs = ArrayDeque<Double>(32)
    private val hrEstRrWindowMs = ArrayDeque<Double>(24)
    private var hasRealIbi = false
    private var lastHrBeatTimestampNs = 0L
    private val ppgIbiExtractor = PpgIbiExtractor()
    private var lastHrSum = 0L
    private var lastHrCount = 0L
    @Volatile
    private var lastHrEventElapsedMs = 0L
    private var lastSensorReregisterMs = 0L

    // Auto-workout detection, pre-buffer backdating, idle-tail trimming & passive HRR tracking
    private data class PreEffortSample(val elapsedMs: Long, val hr: Int, val zone: Int)
    private val preEffortBuffer = ArrayDeque<PreEffortSample>(220)
    private var effortStartElapsedMs = 0L
    private var lastEffortSeenElapsedMs = 0L
    private var isForegroundUiVisible = false
    private var sensorsInBatchedMode = false
    private var nightQuietSuspended = false

    private var rollingAccelMag = 0.0
    @Volatile
    private var lastSignificantMoveElapsedMs = 0L
    private var autoIdleSeconds = 0
    private var activeResetStreakSec = 0
    private var lastActiveEffortElapsedSec = 0
    private var lastActiveHrSum = 0L
    private var lastActiveHrCount = 0L
    private var lastActiveZone1Sec = 0
    private var lastAutoSuggestMs = 0L
    private var lastHarmonicResetElapsedMs = 0L
    private var stationaryHighHrStartElapsedMs = 0L
    private var lastRestingHrBpm = 0
    private var lastRestingHrElapsedMs = 0L
    @Volatile
    private var isRecalibratingHr = false
    private val recentHr7s = ArrayDeque<Int>(10)
    private val cooldownHrSamples = mutableListOf<Pair<Int, Int>>() // (sec, hr) for tau fit during manual HRR
    private var passivePeakHr = 0
    private var passiveHighHrSec = 0
    private var passiveRecoveryActive = false
    private var passiveRecoverySec = 0
    private var passiveHrr1: Int? = null
    private var lastTelemetrySyncMs = 0L
    private val continuousHrrTracker = ContinuousHrrTracker()

    fun dismissAutoWorkoutSuggestion() {
        _state.update { it.copy(autoWorkoutSuggestion = null) }
        lastAutoSuggestMs = System.currentTimeMillis()
    }

    fun setAutoDetectEnabled(context: Context, enabled: Boolean) {
        val ctx = context.applicationContext
        SomaBiometricsStore.setAutoDetectEnabled(ctx, enabled)
        _state.update { it.copy(autoDetectEnabled = enabled) }
        if (!enabled) {
            effortStartElapsedMs = 0L
            lastEffortSeenElapsedMs = 0L
            preEffortBuffer.clear()
            _state.update { it.copy(autoWorkoutSuggestion = null) }
        }
    }

    fun isUiForeground(): Boolean = isForegroundUiVisible

    fun enterNightQuietMode(context: Context) {
        if (_state.value.phase != WorkoutPhase.IDLE || isForegroundUiVisible) return
        nightQuietSuspended = true
        unregisterSensors()
        Log.i(TAG, "Entered night quiet mode: released continuous HR listener so Samsung Health sleep HRV is unblocked")
    }

    fun exitNightQuietMode(context: Context) {
        if (!nightQuietSuspended) return
        nightQuietSuspended = false
        if (_state.value.phase == WorkoutPhase.IDLE) {
            startPassiveMonitoring(context, batched = !isForegroundUiVisible)
        }
    }

    fun setForegroundUiVisible(context: Context, visible: Boolean) {
        val ctx = context.applicationContext
        isForegroundUiVisible = visible
        if (visible && nightQuietSuspended) {
            nightQuietSuspended = false
            OvernightSleepLogger.onUserOpenedApp(ctx)
        }
        if (visible) {
            scope.launch {
                OvernightSleepLogger.flushPendingQueue(ctx)
                syncWeeklyTotalsToPhone(ctx)
            }
        }
        if (_state.value.phase != WorkoutPhase.IDLE) return
        if (visible) {
            startPassiveMonitoring(ctx, batched = false)
        } else if (SomaMonitorService.isRunning || SomaBiometricsStore.isAutoDetectEnabled(ctx)) {
            // If user is already in Zone 2+ warming up toward Auto-Start, do NOT tear down
            // and re-register the HR sensor when the watch face minimizes!
            if (effortStartElapsedMs == 0L) {
                startPassiveMonitoring(ctx, batched = true)
            }
        }
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val weekly = SomaBiometricsStore.load(ctx)
        val autoDetect = SomaBiometricsStore.isAutoDetectEnabled(ctx)
        _state.update {
            it.copy(
                weekly = weekly,
                autoDetectEnabled = autoDetect,
                currentHrvMs = it.currentHrvMs ?: weekly.lastHrvMs
            )
        }
    }

    fun startPassiveMonitoring(context: Context, batched: Boolean = !isForegroundUiVisible) {
        val ctx = context.applicationContext
        init(ctx)
        if (!_state.value.isSensorActive || sensorsInBatchedMode != batched) {
            registerSensors(ctx, batched = batched)
        }
        startPassiveObserver(ctx)
    }

    fun stopPassiveMonitoringIfIdle() {
        val keepAlive = _state.value.phase != WorkoutPhase.IDLE ||
            SomaMonitorService.isRunning ||
            SomaNoiseMonitor.state.value.isMonitoring ||
            appContext?.let { SomaBiometricsStore.isAutoDetectEnabled(it) } == true
        if (!keepAlive) {
            passiveJob?.cancel()
            passiveJob = null
            unregisterSensors()
        }
    }

    private fun startPassiveObserver(ctx: Context) {
        if (passiveJob?.isActive == true) return
        passiveJob = scope.launch {
            while (isActive) {
                delay(2000L)
                val s = _state.value
                val now = System.currentTimeMillis()
                val nowElapsed = SystemClock.elapsedRealtime()

                // Watchdog: if HR sensor stalled in background while active, re-register (skip during sleep quiet mode)
                val stallTimeoutMs = if (sensorsInBatchedMode) 45_000L else 30_000L
                if (!nightQuietSuspended &&
                    s.phase == WorkoutPhase.IDLE &&
                    s.isSensorActive &&
                    lastHrEventElapsedMs > 0L &&
                    nowElapsed - lastHrEventElapsedMs > stallTimeoutMs &&
                    nowElapsed - lastSensorReregisterMs >= 35_000L
                ) {
                    lastSensorReregisterMs = nowElapsed
                    Log.w(TAG, "No passive HR event for >${stallTimeoutMs / 1000}s; re-registering sensors (batched=$sensorsInBatchedMode)")
                    registerSensors(ctx, batched = !isForegroundUiVisible)
                }

                // Periodic telemetry sync to OnePlus 15 SQLite DB (every 3 minutes when HR/HRV present)
                if (s.currentHr > 35 && now - lastTelemetrySyncMs >= 180_000L) {
                    lastTelemetrySyncMs = now
                    syncTelemetrySampleToPhone(ctx, s)
                }

                // Continuous Recovery Kinetics (Imai T30 / mono-exponential tau) — runs BOTH during workouts & daily life!
                if (s.currentHr > 40 && s.phase != WorkoutPhase.HRR_RECOVERY) {
                    val bout = continuousHrrTracker.onSample(
                        hr = s.currentHr,
                        accelMag = rollingAccelMag,
                        isWorkoutActive = (s.phase == WorkoutPhase.ACTIVE),
                        nowMs = now
                    )
                    if (bout != null) {
                        SomaBiometricsStore.saveRecoveryBout(ctx, bout)
                        val refreshed = SomaBiometricsStore.load(ctx)
                        val cur = _state.value
                        val updatedBouts = if (cur.phase == WorkoutPhase.ACTIVE) {
                            (cur.sessionRecoveryBouts + bout).takeLast(20)
                        } else {
                            cur.sessionRecoveryBouts
                        }
                        _state.value = cur.copy(
                            latestBout = bout,
                            sessionRecoveryBouts = updatedBouts,
                            weekly = refreshed
                        )
                        syncRecoveryBoutToPhone(ctx, bout)
                        Log.i(TAG, "RecoveryBout detected: peak=${bout.peakHr} drop=-${bout.dropBpm} in ${bout.observedSec}s -> tau=${bout.tauSec}s eHRR60=-${bout.projectedHrr60} (${bout.confidence}/${bout.restType})")
                    }
                }

                if (s.phase != WorkoutPhase.IDLE) {
                    effortStartElapsedMs = 0L
                    lastEffortSeenElapsedMs = 0L
                    passiveRecoveryActive = false
                    continue
                }

                val hr = s.currentHr
                val movingRecently = (lastSignificantMoveElapsedMs > 0L && nowElapsed - lastSignificantMoveElapsedMs <= 18_000L) ||
                    rollingAccelMag > 0.55
                if (s.isMovingActively != movingRecently) {
                    _state.update { it.copy(isMovingActively = movingRecently) }
                }

                // 1) Wall-clock Auto-Cardio fallback check (also evaluated directly on each HR sensor event!)
                if (hr in 40..230 && lastHrEventElapsedMs > 0L && nowElapsed - lastHrEventElapsedMs <= 25_000L) {
                    evaluateAutoCardioSample(ctx, hr, nowElapsed)
                }

                // 2) Passive background HRR-1 / HRR-2 after spontaneous exertion (HR >= 110 BPM for >= 24s)
                if (!passiveRecoveryActive) {
                    if (hr >= 110) {
                        passiveHighHrSec += 2
                        passivePeakHr = maxOf(passivePeakHr, hr)
                    } else if (passiveHighHrSec >= 24 && !movingRecently && hr in 40 until passivePeakHr) {
                        // Exertion ended -> passively measure HRR-1 (60s) and HRR-2 (120s)!
                        passiveRecoveryActive = true
                        passiveRecoverySec = 0
                        passiveHrr1 = null
                        passiveHighHrSec = 0
                        Log.i(TAG, "Passive HRR tracking started from peak $passivePeakHr BPM")
                    } else if (hr < 102) {
                        passiveHighHrSec = (passiveHighHrSec - 2).coerceAtLeast(0)
                        if (passiveHighHrSec == 0) passivePeakHr = 0
                    }
                } else {
                    passiveRecoverySec += 2
                    if (passiveRecoverySec in 60..61 && hr > 35) {
                        passiveHrr1 = (passivePeakHr - hr).coerceAtLeast(0)
                        SomaBiometricsStore.saveLastHrr(ctx, passiveHrr1, null)
                        refreshWeeklyFromStore(ctx)
                    }
                    if (passiveRecoverySec >= 120 && hr > 35) {
                        val hrr2 = (passivePeakHr - hr).coerceAtLeast(0)
                        SomaBiometricsStore.saveLastHrr(ctx, passiveHrr1, hrr2)
                        refreshWeeklyFromStore(ctx)
                        syncPassiveHrrToPhone(ctx, passivePeakHr, passiveHrr1, hrr2)
                        passiveRecoveryActive = false
                        passivePeakHr = 0
                    }
                }
            }
        }
    }

    /**
     * Wall-clock Auto-Cardio evaluator called directly on every HR sensor event (including wake-up
     * batched samples flushed while on the watch face) so Doze never stalls workout detection.
     */
    @Synchronized
    private fun evaluateAutoCardioSample(ctx: Context, hr: Int, sampleElapsedMs: Long) {
        val s = _state.value
        if (s.phase != WorkoutPhase.IDLE) return
        if (!SomaBiometricsStore.isAutoDetectEnabled(ctx)) return
        if (hr !in 40..230) return

        val maxHr = s.weekly.maxHr
        val zone = computeZone(hr, maxHr)

        // Maintain rolling 3.5-minute pre-effort buffer (deduped to >=1s spacing)
        if (preEffortBuffer.isEmpty() || sampleElapsedMs - preEffortBuffer.last().elapsedMs >= 1000L) {
            preEffortBuffer.addLast(PreEffortSample(sampleElapsedMs, hr, zone))
            while (preEffortBuffer.size > 210 || (preEffortBuffer.isNotEmpty() && sampleElapsedMs - preEffortBuffer.first().elapsedMs > 210_000L)) {
                preEffortBuffer.removeFirst()
            }
        }

        val zone2Threshold = (maxHr * 0.60f).roundToInt()
        val movingRecently = (lastSignificantMoveElapsedMs > 0L && sampleElapsedMs - lastSignificantMoveElapsedMs <= 30_000L) ||
            rollingAccelMag > 0.55

        if (hr >= zone2Threshold) {
            if (effortStartElapsedMs == 0L || (lastEffortSeenElapsedMs > 0L && sampleElapsedMs - lastEffortSeenElapsedMs > 25_000L)) {
                effortStartElapsedMs = sampleElapsedMs
            }
            lastEffortSeenElapsedMs = sampleElapsedMs

            val sustainedSec = ((sampleElapsedMs - effortStartElapsedMs) / 1000L).toInt()
            // Fast 45s Auto-Start when actively moving in Zone 2+ (beats Wear OS return-to-clock timeout!),
            // or 75s if unmistakably vigorous (>=145 bpm on stationary bike/rower) without arm swing.
            val shouldTrigger = (sustainedSec >= 45 && movingRecently) ||
                (sustainedSec >= 75 && hr >= 145)
            val nowWallMs = System.currentTimeMillis()
            if (shouldTrigger && nowWallMs - lastAutoSuggestMs > 8 * 60 * 1000L) {
                lastAutoSuggestMs = nowWallMs
                val warmupThreshold = (maxHr * 0.55f).roundToInt()
                // Include up to 30s of continuous warm-up (>=55% maxHr) leading directly into Zone 2
                var backdateStartMs = effortStartElapsedMs
                val bufSnapshot = preEffortBuffer.toList()
                for (i in bufSnapshot.indices.reversed()) {
                    val pt = bufSnapshot[i]
                    if (pt.elapsedMs >= effortStartElapsedMs) continue
                    if (effortStartElapsedMs - pt.elapsedMs > 30_000L) break
                    if (pt.hr >= warmupThreshold) {
                        backdateStartMs = pt.elapsedMs
                    } else {
                        break
                    }
                }
                val preSamples = bufSnapshot.filter { it.elapsedMs >= backdateStartMs }
                effortStartElapsedMs = 0L
                lastEffortSeenElapsedMs = 0L
                preEffortBuffer.clear()

                Log.i(TAG, "Auto-Cardio triggered at $hr BPM (Z$zone) after ${sustainedSec}s; backdating ${preSamples.size} samples")
                SomaEventLog.record(ctx, "AUTO-START @ $hr bpm (Z$zone) after ${sustainedSec}s, backdated ${preSamples.size} pts", syncToPhone = true)
                vibrateDouble(ctx)
                startWorkout(ctx, autoStarted = true, preBuffer = preSamples)
            }
        } else if (lastEffortSeenElapsedMs > 0L && sampleElapsedMs - lastEffortSeenElapsedMs > 25_000L) {
            effortStartElapsedMs = 0L
            lastEffortSeenElapsedMs = 0L
        }
    }

    fun setActivityType(type: CardioActivityType, manual: Boolean = true) {
        if (manual) manualActivityOverride = true
        _state.update { it.copy(activityType = type) }
    }

    fun toggleActivityType(context: Context? = null) {
        val next = if (_state.value.activityType == CardioActivityType.DANCE) {
            CardioActivityType.RUN
        } else {
            CardioActivityType.DANCE
        }
        manualActivityOverride = true
        _state.update { it.copy(activityType = next) }
        context?.let {
            vibrate(it, 45)
            SomaEventLog.record(it, "Switched workout view -> ${next.displayLabel}")
        }
    }

    fun startWorkout(
        context: Context,
        autoStarted: Boolean = false,
        initialActivityType: CardioActivityType = CardioActivityType.RUN
    ) {
        // Even on manual start, credit any recent continuous Zone 2+ effort from the last 3 minutes
        val recentPreSamples = synchronized(this) {
            val nowMs = SystemClock.elapsedRealtime()
            val maxHr = _state.value.weekly.maxHr
            val zone2Threshold = (maxHr * 0.60f).roundToInt()
            val warmupThreshold = (maxHr * 0.55f).roundToInt()
            val recent = preEffortBuffer.filter { nowMs - it.elapsedMs <= 180_000L }
            val hasRecentZ2 = recent.count { it.hr >= zone2Threshold } >= 8
            if (!autoStarted && hasRecentZ2) {
                val firstZ2Idx = recent.indexOfFirst { it.hr >= zone2Threshold }
                var startIdx = firstZ2Idx
                while (startIdx > 0 && recent[startIdx - 1].hr >= warmupThreshold &&
                    recent[firstZ2Idx].elapsedMs - recent[startIdx - 1].elapsedMs <= 25_000L
                ) {
                    startIdx--
                }
                val slice = recent.drop(startIdx)
                preEffortBuffer.clear()
                effortStartElapsedMs = 0L
                lastEffortSeenElapsedMs = 0L
                slice
            } else {
                emptyList()
            }
        }
        if (!autoStarted) {
            SomaEventLog.record(context, "MANUAL START (${initialActivityType.displayLabel}, pre-credited ${recentPreSamples.size} pts)", syncToPhone = true)
        }
        startWorkout(
            context = context,
            autoStarted = autoStarted,
            preBuffer = recentPreSamples,
            initialActivityType = initialActivityType
        )
    }

    private fun startWorkout(
        context: Context,
        autoStarted: Boolean,
        preBuffer: List<PreEffortSample>,
        initialActivityType: CardioActivityType = CardioActivityType.RUN
    ) {
        val ctx = context.applicationContext
        init(ctx)
        registerSensors(ctx, batched = false)

        lastHrSum = 0L
        lastHrCount = 0L
        autoIdleSeconds = 0
        lastActiveEffortElapsedSec = 0
        lastActiveHrSum = 0L
        lastActiveHrCount = 0L
        lastActiveZone1Sec = 0
        ibiWindowMs.clear()
        ppgIbiExtractor.reset()
        continuousHrrTracker.reset()
        manualActivityOverride = !autoStarted && initialActivityType == CardioActivityType.DANCE
        consecutiveMusicHits = 0
        consecutiveBpmMisses = 0
        sessionDbSum = 0L
        sessionDbCount = 0

        // Retroactively credit pre-buffer (Samsung-Health-style backdating for Auto-Cardio)
        var preElapsedSec = 0
        var preZ1Sec = 0
        var preZ2Sec = 0
        var preZ3Sec = 0
        var preVigSec = 0
        var prePeakHr = 0
        val preHistory = mutableListOf<Int>()

        if (preBuffer.size >= 2) {
            val startMs = preBuffer.first().elapsedMs
            val endMs = preBuffer.last().elapsedMs
            preElapsedSec = ((endMs - startMs) / 1000L).toInt().coerceIn(0, 210)
            for (i in 1 until preBuffer.size) {
                val prev = preBuffer[i - 1]
                val cur = preBuffer[i]
                val dtSec = ((cur.elapsedMs - prev.elapsedMs) / 1000L).toInt().coerceIn(1, 15)
                val hr = cur.hr
                prePeakHr = maxOf(prePeakHr, hr)
                lastHrSum += hr.toLong() * dtSec
                lastHrCount += dtSec.toLong()
                when (cur.zone) {
                    1 -> preZ1Sec += dtSec
                    2 -> preZ2Sec += dtSec
                    3 -> preZ3Sec += dtSec
                    4, 5 -> preVigSec += dtSec
                }
                if (preHistory.isEmpty() || i % 2 == 0) {
                    preHistory.add(hr)
                }
            }
            if (preZ2Sec > 0) SomaBiometricsStore.addZoneSeconds(ctx, 2, preZ2Sec.toLong())
            if (preZ3Sec > 0) SomaBiometricsStore.addZoneSeconds(ctx, 3, preZ3Sec.toLong())
            if (preVigSec > 0) SomaBiometricsStore.addZoneSeconds(ctx, 4, preVigSec.toLong())
            lastActiveEffortElapsedSec = preElapsedSec
            lastActiveHrSum = lastHrSum
            lastActiveHrCount = lastHrCount
            lastActiveZone1Sec = preZ1Sec
        }

        val refreshedWeekly = SomaBiometricsStore.load(ctx)

        _state.update { cur ->
            val initialHr = cur.currentHr
            val seedPeak = maxOf(initialHr, prePeakHr)
            val seedAvg = if (lastHrCount > 0L) (lastHrSum / lastHrCount).toInt() else initialHr
            val seedHistory = when {
                preHistory.isNotEmpty() -> preHistory.takeLast(90)
                initialHr > 30 -> listOf(initialHr)
                else -> emptyList()
            }
            cur.copy(
                phase = WorkoutPhase.ACTIVE,
                wasAutoStarted = autoStarted,
                autoWorkoutSuggestion = null,
                elapsedSeconds = preElapsedSec,
                peakHr = seedPeak,
                avgHr = seedAvg,
                sessionZone1Sec = preZ1Sec,
                sessionZone2Sec = preZ2Sec,
                sessionZone3Sec = preZ3Sec,
                sessionVigorousSec = preVigSec,
                hrHistory = seedHistory,
                recoveryStartHr = 0,
                recoveryElapsedSec = 0,
                hrr1Drop = null,
                hrr2Drop = null,
                sessionRecoveryBouts = emptyList(),
                activityType = initialActivityType,
                sessionLiveDb = SomaNoiseMonitor.state.value.currentDb,
                sessionAvgDb = 0,
                sessionPeakDb = 0,
                detectedMusicBpm = null,
                weekly = refreshedWeekly
            )
        }

        WorkoutForegroundService.start(ctx, autoStarted = autoStarted)
        SomaMonitorService.stop(ctx)
        requestComplicationUpdate(ctx)
        startTicker(ctx)
        startDanceClassifierLoop(ctx)
    }

    private fun startDanceClassifierLoop(ctx: Context) {
        danceClassifierJob?.cancel()
        danceClassifierJob = scope.launch {
            delay(5_000L) // Let workout settle first
            while (isActive && _state.value.phase == WorkoutPhase.ACTIVE) {
                val res = DanceActivityClassifier.sampleLiveEnvironment(ctx)
                if (res != null && res.dbSpl > 0) {
                    sessionDbSum += res.dbSpl.toLong()
                    sessionDbCount++
                    val avgDb = (sessionDbSum / sessionDbCount).toInt()
                    val peakDb = maxOf(_state.value.sessionPeakDb, res.dbSpl)
                    if (res.isMusicDanceFloor) {
                        consecutiveMusicHits++
                    } else {
                        consecutiveMusicHits = 0
                    }
                    val shouldAutoDance = !manualActivityOverride &&
                        _state.value.activityType == CardioActivityType.RUN &&
                        consecutiveMusicHits >= 2
                    if (res.detectedBpm != null) {
                        consecutiveBpmMisses = 0
                    } else {
                        consecutiveBpmMisses++
                    }
                    val nextBpm = when {
                        res.detectedBpm != null -> res.detectedBpm
                        consecutiveBpmMisses >= 2 -> null // Clear stale BPM so old tempo never sticks!
                        else -> _state.value.detectedMusicBpm
                    }
                    _state.update { cur ->
                        cur.copy(
                            sessionLiveDb = res.dbSpl,
                            sessionAvgDb = avgDb,
                            sessionPeakDb = peakDb,
                            detectedMusicBpm = nextBpm,
                            activityType = if (shouldAutoDance) CardioActivityType.DANCE else cur.activityType
                        )
                    }
                    if (shouldAutoDance) {
                        SomaEventLog.record(
                            ctx,
                            "Auto-classified DANCE (${res.dbSpl} dB, bass=${(res.bassRatio * 100).toInt()}%, bpm=${res.detectedBpm ?: "?"})",
                            syncToPhone = true
                        )
                        vibrate(ctx, 50)
                    }
                }
                delay(22_000L)
            }
        }
    }

    private fun smoothedHr7s(fallbackHr: Int): Int {
        val snap = synchronized(recentHr7s) { recentHr7s.toList() }
        return if (snap.size >= 3) snap.average().roundToInt() else fallbackHr
    }

    fun beginHrrRecovery(context: Context) {
        val ctx = context.applicationContext
        vibrate(ctx, 100)
        cooldownHrSamples.clear()
        _state.update { current ->
            val rawStart = if (current.currentHr > 40) current.currentHr else current.peakHr
            val startHr = smoothedHr7s(rawStart)
            cooldownHrSamples.add(0 to startHr)
            SomaEventLog.record(ctx, "HRR COOLDOWN START (7s avg=$startHr bpm)")
            current.copy(
                phase = WorkoutPhase.HRR_RECOVERY,
                recoveryStartHr = startHr,
                recoveryElapsedSec = 0,
                hrr1Drop = null,
                hrr2Drop = null
            )
        }
    }

    fun finishWorkoutNow(context: Context, trimIdleTail: Boolean = false) {
        val ctx = context.applicationContext
        tickerJob?.cancel()
        tickerJob = null
        danceClassifierJob?.cancel()
        danceClassifierJob = null
        lastAutoSuggestMs = System.currentTimeMillis()
        autoIdleSeconds = 0

        // Hand off back to lightweight SomaMonitorService while WorkoutForegroundService is still foreground
        SomaMonitorService.start(ctx)
        WorkoutForegroundService.stop(ctx)

        val snapshotBeforeSave = _state.value
        if (snapshotBeforeSave.hrr1Drop != null || snapshotBeforeSave.hrr2Drop != null) {
            SomaBiometricsStore.saveLastHrr(ctx, snapshotBeforeSave.hrr1Drop, snapshotBeforeSave.hrr2Drop)
        }
        val refreshedWeekly = SomaBiometricsStore.load(ctx)

        // Trim resting Zone-1 tail when Auto-Stop ended the workout after 5 idle minutes so
        // workout duration and average HR aren't diluted by post-workout sitting/walking.
        val shouldTrim = trimIdleTail &&
            lastActiveEffortElapsedSec >= 30 &&
            snapshotBeforeSave.elapsedSeconds > lastActiveEffortElapsedSec
        val finalElapsed = if (shouldTrim) lastActiveEffortElapsedSec else snapshotBeforeSave.elapsedSeconds
        val finalZone1 = if (shouldTrim) lastActiveZone1Sec else snapshotBeforeSave.sessionZone1Sec
        val finalAvgHr = if (shouldTrim && lastActiveHrCount > 0L) {
            (lastActiveHrSum / lastActiveHrCount).toInt()
        } else {
            snapshotBeforeSave.avgHr
        }
        if (shouldTrim) {
            val trimmedSec = snapshotBeforeSave.elapsedSeconds - finalElapsed
            Log.i(TAG, "Trimmed ${trimmedSec}s idle tail on Auto-Stop (duration=${finalElapsed}s, avgHr=$finalAvgHr)")
        }

        _state.update {
            it.copy(
                phase = WorkoutPhase.SUMMARY,
                elapsedSeconds = finalElapsed,
                sessionZone1Sec = finalZone1,
                avgHr = finalAvgHr,
                weekly = refreshedWeekly
            )
        }
        requestComplicationUpdate(ctx)
        syncSummaryToPhone(ctx, _state.value)
        if (!isForegroundUiVisible) {
            registerSensors(ctx, batched = true)
        }
    }

    fun dismissSummary() {
        _state.update { it.copy(phase = WorkoutPhase.IDLE, wasAutoStarted = false) }
    }

    fun refreshWeeklyFromStore(context: Context) {
        val ctx = context.applicationContext
        val weekly = SomaBiometricsStore.load(ctx)
        val autoDetect = SomaBiometricsStore.isAutoDetectEnabled(ctx)
        _state.update { it.copy(weekly = weekly, autoDetectEnabled = autoDetect) }
        requestComplicationUpdate(ctx)
    }

    fun computeZone(hr: Int, maxHr: Int): Int {
        if (hr < 40 || maxHr <= 0) return 0
        val pct = hr.toFloat() / maxHr.toFloat()
        return when {
            pct < 0.60f -> 1
            pct < 0.70f -> 2
            pct < 0.80f -> 3
            pct < 0.90f -> 4
            else -> 5
        }
    }

    private fun registerSensors(ctx: Context, batched: Boolean = false) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager = sm
        sensorsInBatchedMode = batched
        sm.unregisterListener(this)
        val mainHandler = Handler(Looper.getMainLooper())
        var registeredAny = false

        val allSensors = sm.getSensorList(Sensor.TYPE_ALL)
        val defaultHr = sm.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        val wakeUpHr = sm.getSensorList(Sensor.TYPE_HEART_RATE).firstOrNull { it.isWakeUpSensor }
        // IMPORTANT (Galaxy Watch 8 / Wear OS 6): `Samsung HR Batch Sensor (wakeup=true)` with
        // 10s FIFO latency stalls silently for >45s in background, breaking Auto-Start on the watch face!
        // Always prefer `defaultHr` (Samsung HR None Wakeup Sensor) which streams reliably at 1 Hz.
        val hrSensor = defaultHr ?: wakeUpHr

        if (hrSensor != null) {
            val ok = if (batched) {
                sm.registerListener(this, hrSensor, SensorManager.SENSOR_DELAY_NORMAL, mainHandler)
            } else {
                sm.registerListener(this, hrSensor, SensorManager.SENSOR_DELAY_FASTEST, mainHandler)
            }
            Log.i(TAG, "Registered TYPE_HEART_RATE (${hrSensor.name}, wakeup=${hrSensor.isWakeUpSensor}, batched=$batched): $ok")
            registeredAny = registeredAny || ok
        }

        // Only stream high-rate IBI / raw PPG when app UI is visible or workout is active (saves battery in background)
        if (!batched) {
            val heartBeatSensor = allSensors.firstOrNull { it.type == Sensor.TYPE_HEART_BEAT }
            if (heartBeatSensor != null) {
                val ok = sm.registerListener(this, heartBeatSensor, SensorManager.SENSOR_DELAY_FASTEST, mainHandler)
                Log.i(TAG, "Registered TYPE_HEART_BEAT (${heartBeatSensor.name}): $ok")
                registeredAny = registeredAny || ok
            }

            val rawSensor = allSensors.firstOrNull {
                it.type == SAMSUNG_HR_RAW_TYPE || it.stringType.contains("hr_raw", ignoreCase = true)
            }
            if (rawSensor != null) {
                val ok = sm.registerListener(this, rawSensor, SensorManager.SENSOR_DELAY_FASTEST, mainHandler)
                Log.i(TAG, "Registered Samsung HR Raw (${rawSensor.type} / ${rawSensor.name}): $ok")
                registeredAny = registeredAny || ok
            }
        }

        // Linear acceleration for dynamic/strength workout auto-detection (batched in background)
        val accel = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        if (accel != null) {
            if (batched) {
                sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL, 5_000_000, mainHandler)
            } else {
                sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL, mainHandler)
            }
        }

        _state.update { it.copy(isSensorActive = registeredAny) }
    }

    private fun unregisterSensors() {
        sensorManager?.unregisterListener(this)
        _state.update { it.copy(isSensorActive = false) }
    }

    private fun startTicker(ctx: Context) {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var lastTickElapsedMs = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(1000L)
                val nowElapsedMs = SystemClock.elapsedRealtime()
                val deltaSec = ((nowElapsedMs - lastTickElapsedMs) / 1000L).toInt()
                if (deltaSec <= 0) continue
                lastTickElapsedMs += deltaSec * 1000L

                val snap = _state.value
                when (snap.phase) {
                    WorkoutPhase.ACTIVE -> {
                        val hr = snap.currentHr
                        val hrFresh = hr in 35..230 &&
                            (lastHrEventElapsedMs == 0L || nowElapsedMs - lastHrEventElapsedMs <= 30_000L)

                        if (lastHrEventElapsedMs > 0L &&
                            nowElapsedMs - lastHrEventElapsedMs > 15_000L &&
                            nowElapsedMs - lastSensorReregisterMs >= 15_000L
                        ) {
                            lastSensorReregisterMs = nowElapsedMs
                            Log.w(TAG, "No HR sensor event for >15s during workout; re-registering sensors")
                            registerSensors(ctx, batched = false)
                        }

                        val zone = if (hrFresh) computeZone(hr, snap.weekly.maxHr) else 0
                        if (zone in 2..5) {
                            SomaBiometricsStore.addZoneSeconds(ctx, zone, deltaSec.toLong())
                        }
                        if (hrFresh) {
                            lastHrSum += hr.toLong() * deltaSec
                            lastHrCount += deltaSec.toLong()
                        }

                        val prevElapsed = snap.elapsedSeconds
                        val newElapsed = prevElapsed + deltaSec
                        val reloadStore = (newElapsed / 5) != (prevElapsed / 5)
                        val freshWeekly = if (reloadStore) SomaBiometricsStore.load(ctx) else null

                        _state.update { cur ->
                            val newHistory = if ((newElapsed / 2) != (prevElapsed / 2) && cur.currentHr > 35) {
                                (cur.hrHistory + cur.currentHr).takeLast(90)
                            } else {
                                cur.hrHistory
                            }
                            val updatedWeekly = freshWeekly ?: cur.weekly.copy(
                                zone2Seconds = cur.weekly.zone2Seconds + if (zone == 2) deltaSec.toLong() else 0L,
                                zone3Seconds = cur.weekly.zone3Seconds + if (zone == 3) deltaSec.toLong() else 0L,
                                vigorousSeconds = cur.weekly.vigorousSeconds + if (zone == 4 || zone == 5) deltaSec.toLong() else 0L
                            )
                            cur.copy(
                                elapsedSeconds = newElapsed,
                                currentZone = if (hrFresh) zone else cur.currentZone,
                                peakHr = if (hrFresh) maxOf(cur.peakHr, hr) else cur.peakHr,
                                avgHr = if (lastHrCount > 0) (lastHrSum / lastHrCount).toInt() else cur.avgHr,
                                sessionZone1Sec = cur.sessionZone1Sec + if (zone == 1) deltaSec else 0,
                                sessionZone2Sec = cur.sessionZone2Sec + if (zone == 2) deltaSec else 0,
                                sessionZone3Sec = cur.sessionZone3Sec + if (zone == 3) deltaSec else 0,
                                sessionVigorousSec = cur.sessionVigorousSec + if (zone == 4 || zone == 5) deltaSec else 0,
                                hrHistory = newHistory,
                                weekly = updatedWeekly
                            )
                        }

                        if ((newElapsed / 15) != (prevElapsed / 15)) {
                            WorkoutForegroundService.updateNotification(ctx, hr, zone, newElapsed, snap.wasAutoStarted)
                        }
                        if ((newElapsed / 30) != (prevElapsed / 30)) {
                            requestComplicationUpdate(ctx)
                        }
                        // Track last moment of real cardio effort (Zone 2+ or sustained running motion).
                        // Require >=15 consecutive seconds of effort to reset idle countdown so a single
                        // momentary HR spike or wrist gesture never cancels Auto-Stop!
                        val zone2Threshold = (snap.weekly.maxHr * 0.60f).roundToInt()
                        val inActiveEffort = (hrFresh && hr >= zone2Threshold) || rollingAccelMag > 2.2
                        if (inActiveEffort) {
                            activeResetStreakSec += deltaSec
                            lastActiveEffortElapsedSec = newElapsed
                            lastActiveHrSum = lastHrSum
                            lastActiveHrCount = lastHrCount
                            lastActiveZone1Sec = _state.value.sessionZone1Sec
                            if (activeResetStreakSec >= 15) {
                                autoIdleSeconds = 0
                            }
                        } else if (hr in 35 until zone2Threshold) {
                            activeResetStreakSec = 0
                            autoIdleSeconds += deltaSec
                            val idleCutoffSec = if (snap.wasAutoStarted) 300 else 600
                            if (autoIdleSeconds >= idleCutoffSec) {
                                val mode = if (snap.wasAutoStarted) "Auto" else "Manual"
                                Log.i(TAG, "$mode workout below Zone 2 for ${idleCutoffSec / 60}m; auto-finishing & trimming idle tail")
                                SomaEventLog.record(ctx, "AUTO-STOP ($mode) after ${autoIdleSeconds}s <$zone2Threshold bpm", syncToPhone = true)
                                finishWorkoutNow(ctx, trimIdleTail = true)
                                return@launch
                            }
                        }
                    }

                    WorkoutPhase.HRR_RECOVERY -> {
                        val prevSec = snap.recoveryElapsedSec
                        val nextSec = prevSec + deltaSec
                        val hr = snap.currentHr
                        val avgHr7s = smoothedHr7s(hr)
                        var hrr1 = snap.hrr1Drop
                        var hrr2 = snap.hrr2Drop

                        if (hr > 35 && (cooldownHrSamples.isEmpty() || nextSec - cooldownHrSamples.last().first >= 2)) {
                            cooldownHrSamples.add(nextSec to avgHr7s)
                        }

                        if (hrr1 == null && nextSec >= 60 && avgHr7s > 35 && snap.recoveryStartHr > 35) {
                            hrr1 = (snap.recoveryStartHr - avgHr7s).coerceAtLeast(0)
                            vibrate(ctx, 120)
                            SomaBiometricsStore.saveLastHrr(ctx, hrr1, null)
                            SomaEventLog.record(ctx, "HRR-1 (7s avg): -$hrr1 bpm (${snap.recoveryStartHr}->$avgHr7s)")
                        }
                        if (nextSec >= 120 && avgHr7s > 35 && snap.recoveryStartHr > 35) {
                            hrr2 = (snap.recoveryStartHr - avgHr7s).coerceAtLeast(0)
                            vibrate(ctx, 180)
                            SomaBiometricsStore.saveLastHrr(ctx, hrr1, hrr2)
                            // Fit intensity-independent tau on the 2-minute cooldown curve & persist as RecoveryBout
                            computeCooldownBout(snap.recoveryStartHr, avgHr7s, hrr1 ?: 0)?.let { bout ->
                                SomaBiometricsStore.saveRecoveryBout(ctx, bout)
                                syncRecoveryBoutToPhone(ctx, bout)
                            }
                            SomaEventLog.record(ctx, "HRR-2 (7s avg): -$hrr2 bpm (${snap.recoveryStartHr}->$avgHr7s)", syncToPhone = true)
                            _state.update { cur ->
                                cur.copy(
                                    recoveryElapsedSec = nextSec,
                                    hrr1Drop = hrr1,
                                    hrr2Drop = hrr2
                                )
                            }
                            finishWorkoutNow(ctx)
                            return@launch
                        }

                        _state.update { cur ->
                            val newHistory = if ((nextSec / 2) != (prevSec / 2) && cur.currentHr > 35) {
                                (cur.hrHistory + cur.currentHr).takeLast(90)
                            } else {
                                cur.hrHistory
                            }
                            cur.copy(
                                recoveryElapsedSec = nextSec,
                                hrr1Drop = hrr1,
                                hrr2Drop = hrr2,
                                hrHistory = newHistory
                            )
                        }
                    }

                    else -> break
                }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val values = event.values
        if (values.isEmpty()) return

        when (event.sensor.type) {
            Sensor.TYPE_HEART_RATE -> {
                // Reject no-contact / explicitly unreliable optical readings from BioActive DSP
                if (event.accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT ||
                    event.accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE
                ) {
                    return
                }
                val hr = values[0].roundToInt()
                if (hr in 35..230) {
                    // Always use SystemClock.elapsedRealtime() so onSensorChanged & passiveObserver
                    // share one single clock domain (fixes Exynos event.timestamp offset resetting Auto-Start!)
                    val nowElapsedMs = SystemClock.elapsedRealtime()
                    lastHrEventElapsedMs = nowElapsedMs

                    // Detect BioActive optical PPG 2x harmonic lock while completely stationary
                    // (e.g., sitting still at 62 bpm while sensor locks onto dicrotic notch at 124 bpm)
                    val stationaryNow = rollingAccelMag < 0.35 &&
                        (lastSignificantMoveElapsedMs == 0L || nowElapsedMs - lastSignificantMoveElapsedMs > 25_000L)

                    if (hr < 88) {
                        lastRestingHrBpm = hr
                        lastRestingHrElapsedMs = nowElapsedMs
                        stationaryHighHrStartElapsedMs = 0L
                    } else if (_state.value.phase == WorkoutPhase.IDLE && stationaryNow && hr in 108..155) {
                        val sudden2xJump = lastRestingHrBpm in 45..82 &&
                            nowElapsedMs - lastRestingHrElapsedMs <= 90_000L &&
                            hr >= (lastRestingHrBpm * 1.65f).roundToInt()
                        if (stationaryHighHrStartElapsedMs == 0L) {
                            stationaryHighHrStartElapsedMs = nowElapsedMs
                        }
                        val stuckStationaryHigh = (nowElapsedMs - stationaryHighHrStartElapsedMs) >= 20_000L
                        val canRecalibrate = !isRecalibratingHr &&
                            (lastHarmonicResetElapsedMs == 0L || nowElapsedMs - lastHarmonicResetElapsedMs >= 90_000L)
                        if ((sudden2xJump || stuckStationaryHigh) && canRecalibrate) {
                            lastHarmonicResetElapsedMs = nowElapsedMs
                            stationaryHighHrStartElapsedMs = 0L
                            appContext?.let { ctx -> triggerHrHardwareRecalibration(ctx, hr, lastRestingHrBpm) }
                            return
                        }
                    } else {
                        stationaryHighHrStartElapsedMs = 0L
                    }

                    synchronized(recentHr7s) {
                        if (recentHr7s.size >= 7) recentHr7s.removeFirst()
                        recentHr7s.addLast(hr)
                    }
                    _state.update { s ->
                        s.copy(
                            currentHr = hr,
                            currentZone = computeZone(hr, s.weekly.maxHr),
                            isSensorActive = true
                        )
                    }
                    appContext?.let { ctx ->
                        if (_state.value.phase == WorkoutPhase.IDLE) {
                            evaluateAutoCardioSample(ctx, hr, nowElapsedMs)
                        }
                    }
                    // Fallback RR-interval HRV estimator from continuous 1 Hz HR stream when raw IBI isn't emitting yet
                    if (!hasRealIbi && !sensorsInBatchedMode && values[0] > 35f) {
                        pushEstimatedRrFromHr(60_000.0 / values[0].toDouble())
                    }
                }
            }

            Sensor.TYPE_HEART_BEAT -> {
                if (values[0] > 0.5f) {
                    val nowNs = event.timestamp
                    if (lastHrBeatTimestampNs > 0L) {
                        val ibiMs = (nowNs - lastHrBeatTimestampNs) / 1_000_000.0
                        if (ibiMs in 300.0..1600.0) {
                            hasRealIbi = true
                            pushIbiSample(ibiMs)
                        }
                    }
                    lastHrBeatTimestampNs = nowNs
                }
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (values.size >= 3) {
                    val mag = sqrt(
                        (values[0] * values[0] + values[1] * values[1] + values[2] * values[2]).toDouble()
                    )
                    rollingAccelMag = rollingAccelMag * 0.85 + mag * 0.15
                    if (mag > 0.65 || rollingAccelMag > 0.45) {
                        lastSignificantMoveElapsedMs = SystemClock.elapsedRealtime()
                    }
                }
            }

            SAMSUNG_HR_RAW_TYPE -> {
                if (loggedRawSampleCount < 6) {
                    loggedRawSampleCount++
                    val sampleStr = values.joinToString(", ")
                    Log.i(TAG, "HR_RAW sample #$loggedRawSampleCount: $sampleStr")
                    if (loggedRawSampleCount == 1) {
                        appContext?.let { ctx ->
                            scope.launch {
                                runCatching {
                                    val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
                                    nodes.forEach { node ->
                                        Wearable.getMessageClient(ctx)
                                            .sendMessage(node.id, "/soma/debug_hr_raw", sampleStr.toByteArray(Charsets.UTF_8))
                                            .await()
                                    }
                                }
                            }
                        }
                    }
                }
                // 1) Check direct IBI in ms (300..1600) or seconds (0.3..1.6)
                val ibiMsDirect = values.drop(1).firstOrNull { it in 300f..1600f }?.toDouble()
                    ?: values.drop(1).firstOrNull { it in 0.30f..1.60f }?.toDouble()?.times(1000.0)
                if (ibiMsDirect != null) {
                    hasRealIbi = true
                    pushIbiSample(ibiMsDirect)
                } else {
                    // 2) Decode Samsung Galaxy Watch 8 raw 24-bit PPG ADC bits -> parabolic sub-ms IBI
                    val rawPpg = ppgIbiExtractor.decodeSamsungHrRawPacket(values)
                    if (rawPpg != null) {
                        val ibiMs = ppgIbiExtractor.onPpgSample(
                            rawSample = rawPpg,
                            timestampNs = event.timestamp,
                            referenceHrBpm = _state.value.currentHr
                        )
                        if (ibiMs != null) {
                            hasRealIbi = true
                            pushIbiSample(ibiMs)
                        }
                    }
                }

                val rawHr = values[0].roundToInt()
                if (rawHr in 35..230 && _state.value.currentHr == 0) {
                    lastHrEventElapsedMs = SystemClock.elapsedRealtime()
                    _state.update { s ->
                        if (s.currentHr == 0) {
                            s.copy(
                                currentHr = rawHr,
                                currentZone = computeZone(rawHr, s.weekly.maxHr),
                                isSensorActive = true
                            )
                        } else {
                            s
                        }
                    }
                }
            }
        }
    }

    private fun pushEstimatedRrFromHr(rrMs: Double) {
        if (hrEstRrWindowMs.size >= 20) hrEstRrWindowMs.removeFirst()
        hrEstRrWindowMs.addLast(rrMs)
        if (hrEstRrWindowMs.size >= 5) {
            val list = hrEstRrWindowMs.toList()
            var sumSq = 0.0
            for (i in 1 until list.size) {
                val d = list[i] - list[i - 1]
                sumSq += d * d
            }
            val estRmssd = sqrt(sumSq / (list.size - 1)).roundToInt().coerceIn(8, 180)
            _state.update {
                it.copy(
                    currentHrvMs = estRmssd,
                    hrvSource = "HR~"
                )
            }
            appContext?.let { SomaBiometricsStore.saveLastHrv(it, estRmssd) }
        }
    }

    private fun pushIbiSample(ibiMs: Double) {
        if (ibiWindowMs.isNotEmpty()) {
            val prev = ibiWindowMs.last()
            // Reject motion artifacts (>35% jump between adjacent beats)
            if (kotlin.math.abs(ibiMs - prev) > prev * 0.35) return
        }
        if (ibiWindowMs.size >= 30) ibiWindowMs.removeFirst()
        ibiWindowMs.addLast(ibiMs)

        if (ibiWindowMs.size >= 6) {
            val list = ibiWindowMs.toList()
            var sumSqDiff = 0.0
            for (i in 1 until list.size) {
                val diff = list[i] - list[i - 1]
                sumSqDiff += diff * diff
            }
            val rmssd = sqrt(sumSqDiff / (list.size - 1)).roundToInt().coerceIn(5, 220)
            if (list.size == 6 || list.size == 12 || list.size == 20) {
                Log.i(TAG, "PPG IBI RMSSD=${rmssd}ms (n=${list.size}, lastIbi=${ibiMs.roundToInt()}ms)")
            }
            _state.update {
                it.copy(
                    currentHrvMs = rmssd,
                    hrvSource = "IBI RMSSD"
                )
            }
            appContext?.let { SomaBiometricsStore.saveLastHrv(it, rmssd) }
        }
    }

    private fun computeCooldownBout(startHr: Int, endHr: Int, hrr1: Int): RecoveryBout? {
        val drop = (startHr - endHr).coerceAtLeast(0)
        if (drop < 6 || cooldownHrSamples.size < 6) return null
        val fitPts = cooldownHrSamples.filter { it.first <= 60 }
        val baseRest = minOf(55.0, endHr - 6.0).coerceIn(42.0, 72.0)
        var sumT = 0.0
        var sumY = 0.0
        var sumTT = 0.0
        var sumTY = 0.0
        var n = 0
        for ((t, hrVal) in fitPts) {
            val delta = (hrVal.toDouble() - baseRest).coerceAtLeast(2.0)
            val y = kotlin.math.ln(delta)
            sumT += t
            sumY += y
            sumTT += t * t
            sumTY += t * y
            n++
        }
        val denom = n * sumTT - sumT * sumT
        val tauSec = if (n >= 4 && denom > 1e-6) {
            val slope = (n * sumTY - sumT * sumY) / denom
            if (slope < -0.002) (-1.0 / slope).roundToInt().coerceIn(15, 220) else 65
        } else {
            65
        }
        return RecoveryBout(
            timestampMs = System.currentTimeMillis(),
            peakHr = startHr,
            endHr = endHr,
            dropBpm = drop,
            observedSec = 120,
            tauSec = tauSec,
            slopeBpmPerMin = hrr1,
            projectedHrr60 = hrr1.coerceAtLeast(1),
            confidence = "measured_60s",
            restType = "passive",
            context = "cooldown"
        )
    }

    /**
     * Breaks Samsung BioActive PPG 2x harmonic lock (dicrotic-notch double counting) by
     * briefly releasing the HR + raw PPG listeners for 2.5s so the hardware DSP drops its
     * locked Kalman state and re-acquires the true fundamental heartbeat cleanly.
     */
    private fun triggerHrHardwareRecalibration(ctx: Context, suspectHr: Int, priorRestingHr: Int) {
        if (isRecalibratingHr) return
        isRecalibratingHr = true
        val batched = sensorsInBatchedMode
        Log.w(TAG, "Suspected 2x PPG harmonic lock while stationary (hr=$suspectHr vs prior=$priorRestingHr); resetting BioActive HR sensor")
        SomaEventLog.record(ctx, "PPG 2x lock reset (hr=$suspectHr, rest=$priorRestingHr)", syncToPhone = true)
        continuousHrrTracker.reset()
        ppgIbiExtractor.reset()
        scope.launch {
            try {
                unregisterSensors()
                delay(2500L)
                if (!nightQuietSuspended) {
                    registerSensors(ctx, batched = batched)
                }
            } finally {
                isRecalibratingHr = false
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun requestComplicationUpdate(ctx: Context) {
        runCatching {
            ComplicationDataSourceUpdateRequester.create(
                ctx,
                ComponentName(ctx, CardioZoneComplicationService::class.java)
            ).requestUpdateAll()
            ComplicationDataSourceUpdateRequester.create(
                ctx,
                ComponentName(ctx, CardioRingComplicationService::class.java)
            ).requestUpdateAll()
        }
    }

    fun syncWeeklyTotalsToPhone(ctx: Context) {
        val appCtx = ctx.applicationContext
        val w = SomaBiometricsStore.load(appCtx)
        _state.update { it.copy(weekly = w) }
        scope.launch {
            runCatching {
                val json = JSONObject().apply {
                    put("timestamp", System.currentTimeMillis())
                    put("weeklyZ2Min", w.zone2Minutes)
                    put("weeklyZ3Min", w.zone3Minutes)
                    put("weeklyZ2Goal", w.zone2GoalMin)
                    put("weeklyVigMin", w.vigorousMinutes)
                    put("weeklyVigGoal", w.vigorousGoalMin)
                    put("weeklyCardioLoadMin", w.cardioLoadMinutes)
                    put("weeklyCardioLoadGoal", w.cardioLoadGoalMin)
                }
                val nodes = Wearable.getNodeClient(appCtx).connectedNodes.await()
                nodes.forEach { node ->
                    Wearable.getMessageClient(appCtx)
                        .sendMessage(
                            node.id,
                            "/soma/weekly_sync",
                            json.toString().toByteArray(Charsets.UTF_8)
                        ).await()
                }
            }
        }
    }

    private fun syncSummaryToPhone(ctx: Context, s: BiometricsUiState) {
        scope.launch {
            runCatching {
                val json = JSONObject().apply {
                    put("timestamp", System.currentTimeMillis())
                    put("durationSec", s.elapsedSeconds)
                    put("avgHr", s.avgHr)
                    put("peakHr", s.peakHr)
                    put("hrvMs", s.currentHrvMs ?: -1)
                    put("hrr1", s.hrr1Drop ?: -1)
                    put("hrr2", s.hrr2Drop ?: -1)
                    put("sessionZ1Sec", s.sessionZone1Sec)
                    put("sessionZ2Sec", s.sessionZone2Sec)
                    put("sessionZ3Sec", s.sessionZone3Sec)
                    put("sessionVigSec", s.sessionVigorousSec)
                    put("sessionCardioLoadMin", s.sessionCardioLoadMin)
                    put("weeklyZ2Min", s.weekly.zone2Minutes)
                    put("weeklyZ3Min", s.weekly.zone3Minutes)
                    put("weeklyZ2Goal", s.weekly.zone2GoalMin)
                    put("weeklyVigMin", s.weekly.vigorousMinutes)
                    put("weeklyVigGoal", s.weekly.vigorousGoalMin)
                    put("weeklyCardioLoadMin", s.weekly.cardioLoadMinutes)
                    put("weeklyCardioLoadGoal", s.weekly.cardioLoadGoalMin)
                    put("activityType", s.activityType.wireValue)
                    put("avgDb", s.sessionAvgDb)
                    put("peakDb", s.sessionPeakDb)
                }
                val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
                nodes.forEach { node ->
                    Wearable.getMessageClient(ctx)
                        .sendMessage(
                            node.id,
                            "/soma/workout_summary",
                            json.toString().toByteArray(Charsets.UTF_8)
                        ).await()
                }
                Log.i(TAG, "Synced workout summary to phone: $json")
            }.onFailure { Log.w(TAG, "Failed syncing workout summary", it) }
        }
    }

    private fun syncTelemetrySampleToPhone(ctx: Context, s: BiometricsUiState) {
        scope.launch {
            runCatching {
                val json = JSONObject().apply {
                    put("timestamp", System.currentTimeMillis())
                    put("hr", s.currentHr)
                    put("hrvMs", s.currentHrvMs ?: -1)
                    put("zone", s.currentZone)
                    put("db", SomaNoiseMonitor.state.value.currentDb)
                }
                val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
                nodes.forEach { node ->
                    Wearable.getMessageClient(ctx)
                        .sendMessage(
                            node.id,
                            "/soma/telemetry_sample",
                            json.toString().toByteArray(Charsets.UTF_8)
                        ).await()
                }
            }
        }
    }

    private fun syncRecoveryBoutToPhone(ctx: Context, bout: RecoveryBout) {
        scope.launch {
            runCatching {
                val json = JSONObject().apply {
                    put("timestamp", bout.timestampMs)
                    put("peakHr", bout.peakHr)
                    put("endHr", bout.endHr)
                    put("dropBpm", bout.dropBpm)
                    put("observedSec", bout.observedSec)
                    put("tauSec", bout.tauSec)
                    put("slopeBpmPerMin", bout.slopeBpmPerMin)
                    put("projectedHrr60", bout.projectedHrr60)
                    put("confidence", bout.confidence)
                    put("restType", bout.restType)
                    put("context", bout.context)
                }
                val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
                nodes.forEach { node ->
                    Wearable.getMessageClient(ctx)
                        .sendMessage(
                            node.id,
                            "/soma/recovery_bout",
                            json.toString().toByteArray(Charsets.UTF_8)
                        ).await()
                }
            }
        }
    }

    private fun syncPassiveHrrToPhone(ctx: Context, peakHr: Int, hrr1: Int?, hrr2: Int?) {
        scope.launch {
            runCatching {
                val json = JSONObject().apply {
                    put("timestamp", System.currentTimeMillis())
                    put("peakHr", peakHr)
                    put("hrr1", hrr1 ?: -1)
                    put("hrr2", hrr2 ?: -1)
                }
                val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
                nodes.forEach { node ->
                    Wearable.getMessageClient(ctx)
                        .sendMessage(
                            node.id,
                            "/soma/passive_hrr",
                            json.toString().toByteArray(Charsets.UTF_8)
                        ).await()
                }
            }
        }
    }

    private fun vibrate(ctx: Context, ms: Long) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun vibrateDouble(ctx: Context) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 80, 60, 120), -1))
        }
    }
}
