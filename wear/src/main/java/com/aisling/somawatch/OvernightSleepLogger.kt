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
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.delay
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
 * Wakeup-safe overnight HR + optical PPG HRV (RMSSD) logger on Galaxy Watch 8.
 *
 * Uses AlarmManager.setAndAllowWhileIdle(ELAPSED_REALTIME_WAKEUP) + a short 55s PARTIAL_WAKE_LOCK
 * so the Exynos CPU actually wakes up every 15 minutes during deep Doze sleep (unlike coroutine delay(),
 * which pauses while the CPU is suspended overnight!).
 *
 * During quiet night hours (22:00–10:00):
 *  1) Releases continuous 24/7 HR polling so Samsung Health's own sleep HRV is 100% unblocked.
 *  2) Wakes every 15 min for 35s to record median HR + BioActive PPG RMSSD HRV (~4% duty cycle).
 *  3) Saves to pending queue + 7-day history archive and flushes to phone (/soma/sleep_samples_batch).
 *
 * At 10:00 AM (or when active/foreground): immediately exits night quiet mode so Auto-Cardio resumes.
 */
object OvernightSleepLogger {
    private const val TAG = "SomaSleepLogger"
    private const val QUEUE_FILE = "pending_sleep_samples.json"
    private const val HISTORY_FILE = "sleep_samples_history.json"
    private const val SAMSUNG_HR_RAW_TYPE = 69682
    private const val ALARM_REQ_CODE = 7042
    private const val NIGHT_INTERVAL_MS = 15 * 60 * 1000L   // 15 min during night
    private const val DAY_CHECK_INTERVAL_MS = 30 * 60 * 1000L // 30 min during day to catch 22:00 reliably
    private const val CAPTURE_WINDOW_MS = 35_000L           // 35 seconds per capture
    private const val WAKELOCK_TIMEOUT_MS = 55_000L

    private val captureInProgress = AtomicBoolean(false)

    @Volatile
    var isNightQuietMode: Boolean = false
        private set

    fun isNightHours(): Boolean {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        // 22:00..09:00 so morning runs at 09:00–10:00 never collide with night quiet mode!
        return hour >= 22 || hour < 9
    }

    fun startIfNeeded(context: Context) {
        val ctx = context.applicationContext
        val firstDelay = if (isNightHours()) 60_000L else msUntilNextNightCheck()
        scheduleNextAlarm(ctx, firstDelay)
        Log.i(TAG, "Scheduled AlarmManager sleep wakeup in ${firstDelay / 1000L}s (night=${isNightHours()})")
    }

    fun stop(context: Context? = null) {
        isNightQuietMode = false
        if (context != null) {
            val am = context.applicationContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.cancel(buildAlarmPendingIntent(context.applicationContext))
        }
    }

    private fun msUntilNextNightCheck(): Long {
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        if (hour >= 22 || hour < 10) return NIGHT_INTERVAL_MS
        // Check again every 30 min during the day (and right at 22:00)
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 22)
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
        // Always schedule the next alarm FIRST so the chain never breaks
        val inNight = isNightHours()
        scheduleNextAlarm(ctx, if (inNight) NIGHT_INTERVAL_MS else msUntilNextNightCheck())

        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "somawatch:OvernightSleepLogger").apply {
            setReferenceCounted(false)
        }

        try {
            wakeLock.acquire(WAKELOCK_TIMEOUT_MS)
            val bio = SomaBiometricsEngine.state.value
            val quietIdle = bio.phase == WorkoutPhase.IDLE &&
                !SomaBiometricsEngine.isUiForeground() &&
                !bio.isMovingActively &&
                (isNightQuietMode || bio.currentHr == 0 || bio.currentHr < 88)

            if (inNight && quietIdle) {
                if (!isNightQuietMode) {
                    isNightQuietMode = true
                    SomaBiometricsEngine.enterNightQuietMode(ctx)
                    SomaEventLog.record(ctx, "Night quiet mode ON -> 15m wakeup BioActive sleep logger")
                }
                if (captureInProgress.compareAndSet(false, true)) {
                    try {
                        captureWindow(ctx)
                    } finally {
                        captureInProgress.set(false)
                    }
                }
                flushPendingQueue(ctx)
            } else {
                if (isNightQuietMode && (!inNight || bio.isMovingActively || SomaBiometricsEngine.isUiForeground() || bio.phase != WorkoutPhase.IDLE)) {
                    isNightQuietMode = false
                    SomaBiometricsEngine.exitNightQuietMode(ctx)
                    SomaEventLog.record(ctx, "Night quiet mode OFF -> resumed daytime Auto-Cardio")
                }
                // Still flush any queued overnight samples in the morning!
                flushPendingQueue(ctx)
            }
        } catch (e: Exception) {
            Log.e(TAG, "handleAlarmTick error: ${e.localizedMessage}", e)
        } finally {
            if (wakeLock.isHeld) runCatching { wakeLock.release() }
        }
    }

    private suspend fun captureWindow(ctx: Context) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val allSensors = sm.getSensorList(Sensor.TYPE_ALL)
        val hrSensor = sm.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        val rawSensor = allSensors.firstOrNull {
            it.type == SAMSUNG_HR_RAW_TYPE || it.stringType.contains("hr_raw", ignoreCase = true)
        }
        val beatSensor = allSensors.firstOrNull { it.type == Sensor.TYPE_HEART_BEAT }

        if (hrSensor == null && rawSensor == null) {
            Log.w(TAG, "No HR/PPG sensors available for overnight capture")
            return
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
            Log.i(TAG, "Overnight capture yielded 0 HR samples (watch likely off-wrist)")
            return
        }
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

    /**
     * Triggered on-demand from phone (/soma/request_sleep_sync) to pull all archived
     * overnight watch samples (last ~7 days) even if pending queue was already cleared.
     */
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
        val count = runCatching { JSONArray(text).length() }.getOrDefault(0)
        val sent = sendBatchToPhone(ctx, text)
        if (sent) {
            synchronized(this) { runCatching { queueFile.delete() } }
            SomaEventLog.record(ctx, "Synced $count watch overnight sample(s) to phone")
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
