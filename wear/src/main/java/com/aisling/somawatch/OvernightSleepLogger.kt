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
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Adaptive, motion-driven overnight HR + optical PPG HRV (RMSSD) logger on Galaxy Watch 8.
 *
 * No rigid wake-up clock cutoff (works if you sleep until 13:30 after a DnB party AND
 * wakes Auto-Cardio in ~10 seconds if you go for a run at 06:15 AM!):
 *
 * 1) Hardware Step-Counter Sentinel (`TYPE_STEP_COUNTER` on Sensor Hub, ~0 mW extra battery):
 *    - Tracks rolling 60-second step bursts and last sustained walking timestamp.
 *    - While in SLEEP_QUIET: >= 25 steps within 60s IMMEDIATELY exits SLEEP_QUIET,
 *      restores 1 Hz Auto-Cardio HR monitoring, and flushes overnight samples to phone!
 * 2) Sleep Entry (broad rest hours 21:00–13:00 so afternoon desk work never creates fake sleep):
 *    - Enters SLEEP_QUIET only when idle + screen off + resting HR (<78) + <10 steps for 20 min.
 *    - Once asleep, stays in SLEEP_QUIET seamlessly past 13:00 until real waking steps occur!
 * 3) Deep-Doze Wakeup Capture (`AlarmManager.setAndAllowWhileIdle` + 55s PARTIAL_WAKE_LOCK):
 *    - Every 15 min captures a 35s BioActive HR + optical PPG RMSSD HRV window (~4% duty cycle),
 *      leaving the BioActive sensor free 96% of the night for Samsung Health too.
 */
object OvernightSleepLogger {
    private const val TAG = "SomaSleepLogger"
    private const val QUEUE_FILE = "pending_sleep_samples.json"
    private const val HISTORY_FILE = "sleep_samples_history.json"
    private const val SAMSUNG_HR_RAW_TYPE = 69682
    private const val ALARM_REQ_CODE = 7042
    private const val NIGHT_INTERVAL_MS = 15 * 60 * 1000L   // 15 min when asleep or in rest window
    private const val DAY_CHECK_INTERVAL_MS = 30 * 60 * 1000L // 30 min during afternoon work hours
    private const val CAPTURE_WINDOW_MS = 35_000L           // 35 seconds per capture
    private const val WAKELOCK_TIMEOUT_MS = 55_000L
    private const val STILL_BEFORE_SLEEP_MS = 20 * 60 * 1000L // 20 min without walking before entering sleep
    private const val WAKE_STEPS_60S_THRESHOLD = 25          // >= 25 steps in 60s -> instant wake-up!

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val captureInProgress = AtomicBoolean(false)

    @Volatile
    var isNightQuietMode: Boolean = false
        private set

    // Step-counter sentinel state (protected by stepLock)
    private val stepLock = Any()
    private var appContext: Context? = null
    private var stepSentinelRegistered = false
    private var lastRawStepCounter = -1f
    private val recentStepDeltas = ArrayDeque<Pair<Long, Int>>(64) // (elapsedMs, deltaSteps)
    @Volatile
    private var lastWalkingElapsedMs: Long = 0L
    @Volatile
    private var consecutiveZeroHrCaptures: Int = 0

    private val stepSentinelListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_STEP_COUNTER || event.values.isEmpty()) return
            val totalSteps = event.values[0]
            val nowMs = SystemClock.elapsedRealtime()
            val steps60s = recordStepCounterReading(totalSteps, nowMs)
            val ctx = appContext ?: return
            if (isNightQuietMode && steps60s >= WAKE_STEPS_60S_THRESHOLD) {
                exitSleepQuietMode(ctx, reason = "Detected waking steps ($steps60s steps/60s)")
            }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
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
            val sum60s = sumStepsInWindowLocked(nowElapsedMs)
            if (sum60s >= 10) {
                lastWalkingElapsedMs = nowElapsedMs
            }
            return sum60s
        }
    }

    internal fun resetStepStateForTest() {
        synchronized(stepLock) {
            lastRawStepCounter = -1f
            recentStepDeltas.clear()
            lastWalkingElapsedMs = 0L
            isNightQuietMode = false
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

    fun isSleepEntryHours(hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean {
        // Broad 21:00..13:00 entry window: supports early bedtime, late-night party bedtime (4–6 AM),
        // and sleeping past noon, while preventing afternoon desk work (13:00–21:00) from faking sleep.
        return hourOfDay >= 21 || hourOfDay < 13
    }

    fun hasBeenStillForSleep(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val lastWalk = lastWalkingElapsedMs
        return lastWalk == 0L || (nowElapsedMs - lastWalk) >= STILL_BEFORE_SLEEP_MS
    }

    fun startIfNeeded(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        registerStepSentinel(ctx)
        val firstDelay = if (isSleepEntryHours() || isNightQuietMode) NIGHT_INTERVAL_MS else msUntilNextCheck()
        scheduleNextAlarm(ctx, firstDelay)
        Log.i(TAG, "Adaptive sleep logger armed (stepSentinel=$stepSentinelRegistered, nextAlarm=${firstDelay / 1000L}s)")
    }

    fun stop(context: Context? = null) {
        isNightQuietMode = false
        val ctx = context?.applicationContext ?: appContext
        if (ctx != null) {
            unregisterStepSentinel(ctx)
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.cancel(buildAlarmPendingIntent(ctx))
        }
    }

    fun onUserOpenedApp(context: Context) {
        val ctx = context.applicationContext
        if (isNightQuietMode) {
            exitSleepQuietMode(ctx, reason = "User opened Soma Watch")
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
        Log.i(TAG, "Step-counter wake sentinel registered: $ok (${stepCounter.name})")
    }

    @Synchronized
    private fun unregisterStepSentinel(ctx: Context) {
        if (!stepSentinelRegistered) return
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        runCatching { sm?.unregisterListener(stepSentinelListener) }
        stepSentinelRegistered = false
    }

    private fun exitSleepQuietMode(ctx: Context, reason: String) {
        if (!isNightQuietMode) return
        isNightQuietMode = false
        SomaBiometricsEngine.exitNightQuietMode(ctx)
        SomaEventLog.record(ctx, "Sleep mode OFF ($reason) -> Auto-Cardio ready", syncToPhone = true)
        bgScope.launch { flushPendingQueue(ctx) }
    }

    private fun msUntilNextCheck(): Long {
        if (isSleepEntryHours() || isNightQuietMode) return NIGHT_INTERVAL_MS
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 21)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 5)
        }
        val diff = target.timeInMillis - System.currentTimeMillis()
        return if (diff in 60_000L..DAY_CHECK_INTERVAL_MS) diff else DAY_CHECK_INTERVAL_MS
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

    /**
     * Executed by SleepAlarmReceiver under goAsync(). Holds a short PARTIAL_WAKE_LOCK
     * so Exynos Wear OS cannot suspend mid-capture.
     */
    suspend fun handleAlarmTick(ctx: Context) {
        appContext = ctx.applicationContext
        registerStepSentinel(ctx)
        val nextDelay = if (isSleepEntryHours() || isNightQuietMode) NIGHT_INTERVAL_MS else msUntilNextCheck()
        scheduleNextAlarm(ctx, nextDelay)

        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "somawatch:OvernightSleepLogger").apply {
            setReferenceCounted(false)
        }

        try {
            wakeLock.acquire(WAKELOCK_TIMEOUT_MS)
            val bio = SomaBiometricsEngine.state.value
            val nowElapsed = SystemClock.elapsedRealtime()
            val recentSteps60s = synchronized(stepLock) { sumStepsInWindowLocked(nowElapsed) }

            val canStayAsleep = isNightQuietMode &&
                bio.phase == WorkoutPhase.IDLE &&
                !SomaBiometricsEngine.isUiForeground() &&
                !bio.isMovingActively &&
                recentSteps60s < WAKE_STEPS_60S_THRESHOLD

            // Self-heal: if SomaMonitorService (HEALTH FGS) was killed after an OS/app restart,
            // revive it in HEALTH-only mode so Android 16 permits BODY_SENSORS overnight capture!
            if (!SomaMonitorService.isRunning && SomaMonitorService.hasHealthFgsPermission(ctx)) {
                SomaMonitorService.start(ctx)
            }

            val canEnterSleep = !isNightQuietMode &&
                isSleepEntryHours() &&
                bio.phase == WorkoutPhase.IDLE &&
                !SomaBiometricsEngine.isUiForeground() &&
                !bio.isMovingActively &&
                hasBeenStillForSleep(nowElapsed) &&
                (bio.currentHr == 0 || bio.currentHr < 84)

            if (canStayAsleep || canEnterSleep) {
                if (!isNightQuietMode) {
                    isNightQuietMode = true
                    SomaBiometricsEngine.enterNightQuietMode(ctx)
                    SomaEventLog.record(ctx, "Adaptive sleep mode ON (still >=20m, HR=${bio.currentHr}) -> 15m PPG logger")
                }
                var capturedHr: Int? = null
                if (captureInProgress.compareAndSet(false, true)) {
                    try {
                        capturedHr = captureWindow(ctx)
                    } finally {
                        captureInProgress.set(false)
                    }
                }
                flushPendingQueue(ctx)

                // If overnight sample shows clearly awake HR (>=88) + steps, exit sleep mode immediately
                val stepsAfter = synchronized(stepLock) { sumStepsInWindowLocked(SystemClock.elapsedRealtime()) }
                if ((capturedHr != null && capturedHr >= 88 && stepsAfter >= 8) || stepsAfter >= WAKE_STEPS_60S_THRESHOLD) {
                    exitSleepQuietMode(ctx, reason = "Awake HR=${capturedHr ?: 0} / steps=$stepsAfter")
                }
            } else {
                if (isNightQuietMode) {
                    exitSleepQuietMode(ctx, reason = "Activity or foreground UI")
                } else {
                    flushPendingQueue(ctx)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "handleAlarmTick error: ${e.localizedMessage}", e)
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

        // Artifact-filtered RMSSD from captured IBIs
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

    private fun appendToJsonArrayFile(file: File, sample: JSONObject, maxItems: Int) {
        runCatching {
            val arr = if (file.exists()) runCatching { JSONArray(file.readText()) }.getOrDefault(JSONArray()) else JSONArray()
            arr.put(sample)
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

        val sent = sendBatchToPhone(ctx, text)
        if (sent) {
            synchronized(this) { runCatching { file.delete() } }
            Log.i(TAG, "Flushed overnight sleep samples batch to phone")
        }
    }

    suspend fun syncFullHistoryToPhone(ctx: Context) {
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
            java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(latestTs))
        } else {
            "none"
        }
        val sent = sendBatchToPhone(ctx, text)
        if (sent) {
            synchronized(this) { runCatching { queueFile.delete() } }
            SomaEventLog.record(ctx, "Synced $count watch sleep sample(s) (latest $latestStr)")
        }
    }

    private suspend fun sendBatchToPhone(ctx: Context, jsonArrayText: String): Boolean {
        return runCatching {
            val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
            if (nodes.isEmpty()) return@runCatching false
            nodes.forEach { node ->
                Wearable.getMessageClient(ctx)
                    .sendMessage(node.id, "/soma/sleep_samples_batch", jsonArrayText.toByteArray(Charsets.UTF_8))
                    .await()
            }
            true
        }.getOrDefault(false)
    }
}
