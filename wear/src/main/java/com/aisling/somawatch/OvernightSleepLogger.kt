package com.aisling.somawatch

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Hardware-driven overnight HR + optical PPG HRV (RMSSD) logger on Galaxy Watch 8.
 *
 * Uses Wear OS Health Services (`PassiveListenerService` -> `UserActivityState.USER_ACTIVITY_ASLEEP`),
 * backed directly by Galaxy Watch 8's Exynos Sensor Hub `SLEEP_DETECTION` HAL (the exact same
 * system engine that Samsung Health uses!).
 *
 * Zero naive "21:00 + sitting still" guessing:
 * 1) Hardware `USER_ACTIVITY_ASLEEP` (with backdated `stateChangeTime` for true sleep onset):
 *    - Enters `SLEEP_QUIET`, releases continuous HR so Samsung Health sleep HRV is unblocked,
 *      triggers an immediate BioActive PPG capture, and schedules 15-min Deep-Doze wakeup captures.
 * 2) Hardware `USER_ACTIVITY_PASSIVE` / `USER_ACTIVITY_EXERCISE` (or >= 35 steps/60s fast-wake):
 *    - Finalizes the exact hardware sleep session `(sleepOnsetMs, wakeMs)` -> syncs to phone,
 *      exits `SLEEP_QUIET`, restores Auto-Cardio HR, and flushes all overnight HR + HRV samples!
 */
object OvernightSleepLogger {
    private const val TAG = "SomaSleepLogger"
    private const val PREFS = "soma_hw_sleep_v2"
    private const val KEY_SUBSCRIBED = "hw_subscribed"
    private const val KEY_ASLEEP = "hw_asleep"
    private const val KEY_ONSET_MS = "hw_onset_ms"

    private const val QUEUE_FILE = "pending_sleep_samples.json"
    private const val HISTORY_FILE = "sleep_samples_history.json"
    private const val SESSIONS_QUEUE_FILE = "pending_sleep_sessions.json"
    private const val SESSIONS_HISTORY_FILE = "sleep_sessions_history.json"

    private const val SAMSUNG_HR_RAW_TYPE = 69682
    private const val ALARM_REQ_CODE = 7042
    private const val SLEEP_CAPTURE_INTERVAL_MS = 15 * 60 * 1000L // 15 min during hardware sleep
    private const val CAPTURE_WINDOW_MS = 35_000L                 // 35 seconds per capture
    private const val WAKELOCK_TIMEOUT_MS = 55_000L
    private const val WAKE_STEPS_60S_THRESHOLD = 35               // >= 35 steps in 60s -> fast wake for runs
    private const val MIN_SLEEP_SESSION_MS = 60 * 60 * 1000L      // 60 min minimum sleep session
    private const val MAX_SLEEP_SESSION_MS = 16 * 60 * 60 * 1000L // 16 h safety ceiling

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val captureInProgress = AtomicBoolean(false)

    @Volatile
    var isNightQuietMode: Boolean = false
        private set

    @Volatile
    private var hardwareSleepSubscribed: Boolean = false

    @Volatile
    private var isHardwareAsleep: Boolean = false

    @Volatile
    private var currentSleepOnsetMs: Long = 0L

    @Volatile
    private var consecutiveZeroHrCaptures: Int = 0

    // Step-counter fast-wake sentinel state (protected by stepLock)
    private val stepLock = Any()
    private var appContext: Context? = null
    private var stepSentinelRegistered = false
    private var lastRawStepCounter = -1f
    private val recentStepDeltas = ArrayDeque<Pair<Long, Int>>(64) // (elapsedMs, deltaSteps)

    private val stepSentinelListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_STEP_COUNTER || event.values.isEmpty()) return
            val totalSteps = event.values[0]
            val nowElapsed = SystemClock.elapsedRealtime()
            val steps60s = recordStepCounterReading(totalSteps, nowElapsed)
            val ctx = appContext ?: return
            if ((isNightQuietMode || isHardwareAsleep) && steps60s >= WAKE_STEPS_60S_THRESHOLD) {
                onHardwareSleepStateChanged(
                    context = ctx,
                    isAsleep = false,
                    stateChangeMs = System.currentTimeMillis(),
                    sourceReason = "Waking steps ($steps60s/60s)"
                )
            }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun isHardwareSleepSubscribed(): Boolean = hardwareSleepSubscribed

    fun setHardwareSleepSubscribed(context: Context, subscribed: Boolean) {
        hardwareSleepSubscribed = subscribed
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SUBSCRIBED, subscribed).apply()
    }

    private fun restorePersistedState(ctx: Context) {
        val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        hardwareSleepSubscribed = prefs.getBoolean(KEY_SUBSCRIBED, hardwareSleepSubscribed)
        val savedAsleep = prefs.getBoolean(KEY_ASLEEP, false)
        val savedOnset = prefs.getLong(KEY_ONSET_MS, 0L)
        val now = System.currentTimeMillis()
        if (savedAsleep && savedOnset > 0L && (now - savedOnset) <= MAX_SLEEP_SESSION_MS) {
            isHardwareAsleep = true
            currentSleepOnsetMs = savedOnset
        } else if (savedAsleep) {
            // Stale persisted state (>16h) -> clear cleanly
            persistAsleepState(ctx, asleep = false, onsetMs = 0L)
        }
    }

    private fun persistAsleepState(ctx: Context, asleep: Boolean, onsetMs: Long) {
        isHardwareAsleep = asleep
        currentSleepOnsetMs = onsetMs
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ASLEEP, asleep)
            .putLong(KEY_ONSET_MS, onsetMs)
            .apply()
    }

    /**
     * Pure step-burst evaluator (also callable from unit tests).
     * Returns total steps accumulated in the last 60 seconds.
     */
    internal fun recordStepCounterReading(totalSteps: Float, nowElapsedMs: Long): Int {
        synchronized(stepLock) {
            if (lastRawStepCounter < 0f || totalSteps < lastRawStepCounter) {
                lastRawStepCounter = totalSteps
                return 0
            }
            val delta = (totalSteps - lastRawStepCounter).roundToInt()
            if (delta <= 0) return sumStepsInWindowLocked(nowElapsedMs)
            lastRawStepCounter = totalSteps
            recentStepDeltas.addLast(nowElapsedMs to delta)
            return sumStepsInWindowLocked(nowElapsedMs)
        }
    }

    internal fun evaluateHardwareSleepTransitionForTest(
        currentlyAsleep: Boolean,
        currentOnsetMs: Long,
        newIsAsleep: Boolean,
        stateChangeMs: Long
    ): Pair<Boolean, Int?> {
        // Returns (nextAsleep, finalizedSessionDurationMinOrNull)
        if (newIsAsleep) {
            return true to null
        }
        if (!currentlyAsleep || currentOnsetMs <= 0L) return false to null
        val durMs = stateChangeMs - currentOnsetMs
        val validDurMin = if (durMs in MIN_SLEEP_SESSION_MS..MAX_SLEEP_SESSION_MS) {
            (durMs / 60_000L).toInt()
        } else null
        return false to validDurMin
    }

    internal fun resetStepStateForTest() {
        synchronized(stepLock) {
            lastRawStepCounter = -1f
            recentStepDeltas.clear()
            isNightQuietMode = false
            isHardwareAsleep = false
            currentSleepOnsetMs = 0L
        }
    }

    private fun sumStepsInWindowLocked(nowElapsedMs: Long): Int {
        while (recentStepDeltas.isNotEmpty() && nowElapsedMs - recentStepDeltas.first().first > 60_000L) {
            recentStepDeltas.removeFirst()
        }
        var sum = 0
        for ((_, d) in recentStepDeltas) sum += d
        return sum
    }

    fun startIfNeeded(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        restorePersistedState(ctx)
        registerStepSentinel(ctx)
        SomaHealthServicesPassiveService.registerAsync(ctx)
        if (isHardwareAsleep) {
            scheduleNextAlarm(ctx, SLEEP_CAPTURE_INTERVAL_MS)
        }
        Log.i(
            TAG,
            "Hardware sleep logger ready (hwSubscribed=$hardwareSleepSubscribed, asleep=$isHardwareAsleep, stepSentinel=$stepSentinelRegistered)"
        )
    }

    fun stop(context: Context? = null) {
        isNightQuietMode = false
        val ctx = context?.applicationContext ?: appContext
        if (ctx != null) {
            unregisterStepSentinel(ctx)
            cancelSleepAlarm(ctx)
        }
    }

    /**
     * If user briefly opens the watch app at 3 AM, pause quiet mode only while UI is open
     * WITHOUT clearing hardware `isHardwareAsleep` (hardware wake or 35 steps/60s ends sleep).
     */
    fun onUserOpenedApp(context: Context) {
        if (isNightQuietMode) {
            isNightQuietMode = false
            SomaBiometricsEngine.exitNightQuietMode(context.applicationContext)
        }
    }

    /**
     * Authoritative entry point called by `SomaHealthServicesPassiveService` when Galaxy Watch 8's
     * Sensor Hub reports `USER_ACTIVITY_ASLEEP` or wake (`USER_ACTIVITY_PASSIVE` / `EXERCISE`).
     */
    fun onHardwareSleepStateChanged(
        context: Context,
        isAsleep: Boolean,
        stateChangeMs: Long,
        sourceReason: String = "Watch Sensor Hub"
    ) {
        val ctx = context.applicationContext
        appContext = ctx
        restorePersistedState(ctx)
        val hhmm = SimpleDateFormat("HH:mm", Locale.US)

        if (isAsleep) {
            val onsetMs = if (isHardwareAsleep && currentSleepOnsetMs > 0L) {
                minOf(currentSleepOnsetMs, stateChangeMs)
            } else {
                stateChangeMs
            }
            val wasAlreadyAsleep = isHardwareAsleep
            persistAsleepState(ctx, asleep = true, onsetMs = onsetMs)
            registerStepSentinel(ctx)

            if (!SomaBiometricsEngine.isUiForeground() && SomaBiometricsEngine.state.value.phase == WorkoutPhase.IDLE) {
                isNightQuietMode = true
                SomaBiometricsEngine.enterNightQuietMode(ctx)
            }
            scheduleNextAlarm(ctx, SLEEP_CAPTURE_INTERVAL_MS)

            if (!wasAlreadyAsleep) {
                SomaEventLog.record(
                    ctx,
                    "Hardware Sleep ON (onset ${hhmm.format(Date(onsetMs))}, $sourceReason) -> 15m PPG",
                    syncToPhone = true
                )
                // Capture an immediate PPG sample right away when hardware confirms sleep!
                bgScope.launch { runGuardedCaptureAndFlush(ctx) }
            }
        } else {
            val prevOnset = currentSleepOnsetMs
            val wasAsleep = isHardwareAsleep || isNightQuietMode
            persistAsleepState(ctx, asleep = false, onsetMs = 0L)
            cancelSleepAlarm(ctx)

            if (isNightQuietMode) {
                isNightQuietMode = false
                SomaBiometricsEngine.exitNightQuietMode(ctx)
            }

            if (wasAsleep) {
                val endMs = stateChangeMs.coerceAtLeast(prevOnset)
                val durMs = if (prevOnset > 0L) endMs - prevOnset else 0L
                if (prevOnset > 0L && durMs in MIN_SLEEP_SESSION_MS..MAX_SLEEP_SESSION_MS) {
                    val durMin = (durMs / 60_000L).toInt()
                    val sessionObj = JSONObject().apply {
                        put("startMs", prevOnset)
                        put("endMs", endMs)
                        put("source", "Watch Sensor Hub")
                    }
                    enqueueSleepSession(ctx, sessionObj)
                    SomaEventLog.record(
                        ctx,
                        "Hardware Sleep OFF (${hhmm.format(Date(prevOnset))}–${hhmm.format(Date(endMs))}, ${durMin / 60}h${durMin % 60}m, $sourceReason)",
                        syncToPhone = true
                    )
                } else {
                    SomaEventLog.record(
                        ctx,
                        "Hardware Sleep OFF ($sourceReason)",
                        syncToPhone = true
                    )
                }
                bgScope.launch {
                    flushPendingQueue(ctx)
                    flushPendingSessions(ctx)
                }
            }
        }
    }

    @Synchronized
    private fun registerStepSentinel(ctx: Context) {
        if (stepSentinelRegistered) return
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val stepCounter = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return
        val ok = runCatching {
            sm.registerListener(
                stepSentinelListener,
                stepCounter,
                SensorManager.SENSOR_DELAY_NORMAL,
                Handler(Looper.getMainLooper())
            )
        }.getOrDefault(false)
        stepSentinelRegistered = ok
        Log.i(TAG, "Step-counter fast-wake sentinel registered: $ok (${stepCounter.name})")
    }

    @Synchronized
    private fun unregisterStepSentinel(ctx: Context) {
        if (!stepSentinelRegistered) return
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        runCatching { sm?.unregisterListener(stepSentinelListener) }
        stepSentinelRegistered = false
    }

    private fun buildAlarmPendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, SleepAlarmReceiver::class.java)
        return PendingIntent.getBroadcast(
            ctx,
            ALARM_REQ_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleNextAlarm(ctx: Context, delayMs: Long) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerAt = SystemClock.elapsedRealtime() + delayMs.coerceAtLeast(30_000L)
        runCatching {
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAt,
                buildAlarmPendingIntent(ctx)
            )
        }.onFailure { err ->
            Log.e(TAG, "Failed scheduling sleep wakeup alarm: ${err.localizedMessage}")
        }
    }

    private fun cancelSleepAlarm(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.cancel(buildAlarmPendingIntent(ctx)) }
    }

    /**
     * Executed by SleepAlarmReceiver under goAsync() ONLY while hardware `isHardwareAsleep == true`.
     * Holds a short PARTIAL_WAKE_LOCK so Exynos Wear OS cannot suspend mid-capture.
     */
    suspend fun handleAlarmTick(ctx: Context) {
        val appCtx = ctx.applicationContext
        appContext = appCtx
        restorePersistedState(appCtx)
        registerStepSentinel(appCtx)
        SomaHealthServicesPassiveService.registerAsync(appCtx)

        if (!isHardwareAsleep) {
            // Never record fake pre-sleep samples when Galaxy Watch 8 Sensor Hub says user is awake!
            cancelSleepAlarm(appCtx)
            flushPendingQueue(appCtx)
            flushPendingSessions(appCtx)
            return
        }

        // Schedule next 15-min capture while hardware sleep continues
        scheduleNextAlarm(appCtx, SLEEP_CAPTURE_INTERVAL_MS)

        // Ensure HEALTH FGS is alive so Android 16 permits background BODY_SENSORS capture
        if (!SomaMonitorService.isRunning && SomaMonitorService.hasHealthFgsPermission(appCtx)) {
            SomaMonitorService.start(appCtx)
        }

        val bio = SomaBiometricsEngine.state.value
        if (bio.phase != WorkoutPhase.IDLE || SomaBiometricsEngine.isUiForeground()) {
            return
        }

        if (!isNightQuietMode) {
            isNightQuietMode = true
            SomaBiometricsEngine.enterNightQuietMode(appCtx)
        }
        runGuardedCaptureAndFlush(appCtx)
    }

    private suspend fun runGuardedCaptureAndFlush(ctx: Context) {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "somawatch:OvernightSleepLogger").apply {
            setReferenceCounted(false)
        }
        try {
            wakeLock.acquire(WAKELOCK_TIMEOUT_MS)
            if (captureInProgress.compareAndSet(false, true)) {
                try {
                    captureWindow(ctx)
                } finally {
                    captureInProgress.set(false)
                }
            }
            flushPendingQueue(ctx)
            flushPendingSessions(ctx)
        } catch (e: Exception) {
            Log.e(TAG, "runGuardedCaptureAndFlush error: ${e.localizedMessage}", e)
        } finally {
            if (wakeLock.isHeld) runCatching { wakeLock.release() }
        }
    }

    private suspend fun captureWindow(ctx: Context): Int? {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val allSensors = sm.getSensorList(Sensor.TYPE_ALL)
        val hrSensor = sm.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        val rawSensor = allSensors.firstOrNull {
            it.type == SAMSUNG_HR_RAW_TYPE || it.stringType.contains("hr_raw", ignoreCase = true)
        }
        val beatSensor = allSensors.firstOrNull { it.type == Sensor.TYPE_HEART_BEAT }

        if (hrSensor == null && rawSensor == null) {
            Log.w(TAG, "No HR/PPG sensors available for overnight capture")
            return null
        }

        val hrSamples = mutableListOf<Int>()
        val ibis = mutableListOf<Double>()
        val extractor = PpgIbiExtractor()
        var lastBeatNs = 0L
        var lastHr = 0

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val vals = event.values
                if (vals.isEmpty()) return
                when (event.sensor.type) {
                    Sensor.TYPE_HEART_RATE -> {
                        if (event.accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT ||
                            event.accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE
                        ) return
                        val hr = vals[0].roundToInt()
                        if (hr in 32..145) {
                            lastHr = hr
                            synchronized(hrSamples) { hrSamples.add(hr) }
                        }
                    }
                    Sensor.TYPE_HEART_BEAT -> {
                        if (vals[0] > 0.5f) {
                            if (lastBeatNs > 0L) {
                                val ibi = (event.timestamp - lastBeatNs) / 1_000_000.0
                                if (ibi in 420.0..1550.0) synchronized(ibis) { ibis.add(ibi) }
                            }
                            lastBeatNs = event.timestamp
                        }
                    }
                    SAMSUNG_HR_RAW_TYPE -> {
                        val raw = extractor.decodeSamsungHrRawPacket(vals)
                        if (raw != null) {
                            val ibi = extractor.onPpgSample(raw, event.timestamp, lastHr)
                            if (ibi != null) synchronized(ibis) { ibis.add(ibi) }
                        }
                    }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        val sensorThread = HandlerThread("SomaSleepSensorThread").apply { start() }
        val sensorHandler = Handler(sensorThread.looper)

        runCatching {
            hrSensor?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL, sensorHandler) }
            rawSensor?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_FASTEST, sensorHandler) }
            beatSensor?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_FASTEST, sensorHandler) }
        }

        try {
            delay(CAPTURE_WINDOW_MS)
        } finally {
            runCatching { sm.unregisterListener(listener) }
            runCatching { sensorThread.quitSafely() }
        }

        val cleanHr = synchronized(hrSamples) { hrSamples.sorted() }
        if (cleanHr.isEmpty()) {
            consecutiveZeroHrCaptures++
            Log.w(TAG, "Overnight capture yielded 0 HR samples (#$consecutiveZeroHrCaptures, fgs=${SomaMonitorService.isRunning})")
            if (consecutiveZeroHrCaptures == 2 || consecutiveZeroHrCaptures % 8 == 0) {
                SomaEventLog.record(
                    ctx,
                    "Sleep PPG got 0 HR x$consecutiveZeroHrCaptures (fgs=${SomaMonitorService.isRunning})"
                )
            }
            return null
        }
        consecutiveZeroHrCaptures = 0
        val medianHr = cleanHr[cleanHr.size / 2]

        val rawIbis = synchronized(ibis) { ibis.toList() }
        val filteredIbis = mutableListOf<Double>()
        for (ibi in rawIbis) {
            if (filteredIbis.isEmpty() || abs(ibi - filteredIbis.last()) <= filteredIbis.last() * 0.30) {
                filteredIbis.add(ibi)
            }
        }
        val rmssdMs: Int? = if (filteredIbis.size >= 8) {
            var sumSq = 0.0
            for (i in 1 until filteredIbis.size) {
                val d = filteredIbis[i] - filteredIbis[i - 1]
                sumSq += d * d
            }
            sqrt(sumSq / (filteredIbis.size - 1)).roundToInt().coerceIn(8, 200)
        } else {
            null
        }

        val ts = System.currentTimeMillis()
        val payload = JSONObject().apply {
            put("timestamp", ts)
            put("hr", medianHr)
            put("hrvMs", rmssdMs ?: -1)
            put("ibiCount", filteredIbis.size)
        }
        enqueueSample(ctx, payload)
        Log.i(TAG, "Captured overnight sample: HR=$medianHr bpm, HRV=${rmssdMs ?: -1}ms (ibis=${filteredIbis.size})")
        return medianHr
    }

    @Synchronized
    private fun enqueueSample(ctx: Context, sample: JSONObject) {
        appendToJsonArrayFile(File(ctx.filesDir, QUEUE_FILE), sample, maxItems = 250)
        appendToJsonArrayFile(File(ctx.filesDir, HISTORY_FILE), sample, maxItems = 400)
    }

    @Synchronized
    private fun enqueueSleepSession(ctx: Context, session: JSONObject) {
        appendToJsonArrayFile(File(ctx.filesDir, SESSIONS_QUEUE_FILE), session, maxItems = 20)
        appendToJsonArrayFile(File(ctx.filesDir, SESSIONS_HISTORY_FILE), session, maxItems = 40)
    }

    private fun appendToJsonArrayFile(file: File, item: JSONObject, maxItems: Int) {
        runCatching {
            val arr = if (file.exists()) runCatching { JSONArray(file.readText()) }.getOrDefault(JSONArray()) else JSONArray()
            arr.put(item)
            val trimmed = JSONArray()
            val startIdx = (arr.length() - maxItems).coerceAtLeast(0)
            for (i in startIdx until arr.length()) trimmed.put(arr.get(i))
            file.writeText(trimmed.toString())
        }
    }

    suspend fun flushPendingQueue(ctx: Context) {
        val file = File(ctx.filesDir, QUEUE_FILE)
        if (!file.exists()) return
        val text = synchronized(this) { runCatching { file.readText() }.getOrNull() } ?: return
        if (text.length < 5) return

        val sent = sendMessageToPhone(ctx, "/soma/sleep_samples_batch", text)
        if (sent) {
            synchronized(this) { runCatching { file.delete() } }
            Log.i(TAG, "Flushed overnight sleep samples batch to phone")
        }
    }

    suspend fun flushPendingSessions(ctx: Context) {
        val file = File(ctx.filesDir, SESSIONS_QUEUE_FILE)
        if (!file.exists()) return
        val text = synchronized(this) { runCatching { file.readText() }.getOrNull() } ?: return
        if (text.length < 5) return

        val sent = sendMessageToPhone(ctx, "/soma/sleep_session_bounds_batch", text)
        if (sent) {
            synchronized(this) { runCatching { file.delete() } }
            Log.i(TAG, "Flushed hardware sleep session bounds to phone")
        }
    }

    suspend fun syncFullHistoryToPhone(ctx: Context) {
        // 1. Sync hardware sleep session bounds first so phone clips curves to true onset..wake
        val sessHist = File(ctx.filesDir, SESSIONS_HISTORY_FILE)
        val sessText = synchronized(this) {
            if (sessHist.exists()) runCatching { sessHist.readText() }.getOrNull() else null
        }
        if (!sessText.isNullOrBlank() && sessText.length >= 5) {
            if (sendMessageToPhone(ctx, "/soma/sleep_session_bounds_batch", sessText)) {
                synchronized(this) { runCatching { File(ctx.filesDir, SESSIONS_QUEUE_FILE).delete() } }
            }
        }

        // 2. Sync all archived PPG HR/HRV samples
        val histFile = File(ctx.filesDir, HISTORY_FILE)
        val queueFile = File(ctx.filesDir, QUEUE_FILE)
        val text = synchronized(this) {
            when {
                histFile.exists() -> runCatching { histFile.readText() }.getOrNull()
                queueFile.exists() -> runCatching { queueFile.readText() }.getOrNull()
                else -> null
            }
        }
        if (text.isNullOrBlank() || text.length < 5) {
            SomaEventLog.record(ctx, "Sleep sync requested by phone: 0 watch overnight samples archived yet")
            return
        }
        val arr = runCatching { JSONArray(text) }.getOrDefault(JSONArray())
        val count = arr.length()
        val latestTs = if (count > 0) arr.optJSONObject(count - 1)?.optLong("timestamp", 0L) ?: 0L else 0L
        val latestStr = if (latestTs > 0L) {
            SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(latestTs))
        } else {
            "none"
        }
        val sent = sendMessageToPhone(ctx, "/soma/sleep_samples_batch", text)
        if (sent) {
            synchronized(this) { runCatching { queueFile.delete() } }
            SomaEventLog.record(ctx, "Synced $count watch sleep sample(s) (latest $latestStr)")
        }
    }

    /**
     * Permanently removes pruned/trimmed sleep timestamps from both watch history and queue
     * so trimmed pre-sleep windows never resurrect on future Sync Sleep calls.
     */
    @Synchronized
    fun pruneSamplesInRanges(ctx: Context, ranges: List<Pair<Long, Long>>): Int {
        if (ranges.isEmpty()) return 0
        var removedTotal = 0
        listOf(HISTORY_FILE, QUEUE_FILE).forEach { fileName ->
            val file = File(ctx.filesDir, fileName)
            if (!file.exists()) return@forEach
            runCatching {
                val arr = JSONArray(file.readText())
                val kept = JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val ts = obj.optLong("timestamp", 0L)
                    val drop = ranges.any { (from, to) -> ts in from..to }
                    if (drop) {
                        if (fileName == HISTORY_FILE) removedTotal++
                    } else {
                        kept.put(obj)
                    }
                }
                file.writeText(kept.toString())
            }
        }
        // Also prune overlapping hardware sleep session bounds if whole night was deleted
        listOf(SESSIONS_HISTORY_FILE, SESSIONS_QUEUE_FILE).forEach { fileName ->
            val file = File(ctx.filesDir, fileName)
            if (!file.exists()) return@forEach
            runCatching {
                val arr = JSONArray(file.readText())
                val kept = JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val s = obj.optLong("startMs", 0L)
                    val e = obj.optLong("endMs", 0L)
                    val drop = ranges.any { (from, to) -> s >= from && e <= to }
                    if (!drop) kept.put(obj)
                }
                file.writeText(kept.toString())
            }
        }
        if (removedTotal > 0) {
            SomaEventLog.record(ctx, "Pruned $removedTotal trimmed sleep sample(s) on watch", syncToPhone = true)
        }
        return removedTotal
    }

    private suspend fun sendMessageToPhone(ctx: Context, path: String, payload: String): Boolean {
        return runCatching {
            val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
            if (nodes.isEmpty()) return@runCatching false
            nodes.forEach { node ->
                Wearable.getMessageClient(ctx)
                    .sendMessage(node.id, path, payload.toByteArray(Charsets.UTF_8))
                    .await()
            }
            true
        }.getOrDefault(false)
    }
}
