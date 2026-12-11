package com.aisling.somawatch

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Battery-smart overnight HR + true optical PPG HRV (RMSSD) logger on Galaxy Watch 8.
 *
 * Why this exists:
 * 1) Samsung Health does NOT export overnight HRV to Android Health Connect.
 * 2) Holding continuous 24/7 HR listeners overnight blocks Samsung Health's own sleep HRV.
 *
 * Solution: During quiet nighttime hours (22:30–10:00 when idle & stationary), Soma Watch
 * releases continuous HR polling (so Samsung Health sleep HRV works freely!) and wakes
 * for a short 40-second BioActive PPG capture every 15 minutes (~4% duty cycle, <2% battery/night),
 * computing clean median HR + artifact-filtered optical IBI RMSSD and syncing to the phone DB.
 */
object OvernightSleepLogger {
    private const val TAG = "SomaSleepLogger"
    private const val QUEUE_FILE = "pending_sleep_samples.json"
    private const val SAMSUNG_HR_RAW_TYPE = 69682
    private const val SAMPLE_INTERVAL_MS = 15 * 60 * 1000L // 15 minutes
    private const val CAPTURE_WINDOW_MS = 40_000L           // 40 seconds per capture

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var schedulerJob: Job? = null

    @Volatile
    var isNightQuietMode: Boolean = false
        private set

    fun isNightHours(): Boolean {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return hour >= 22 || hour < 10
    }

    fun startIfNeeded(context: Context) {
        if (schedulerJob?.isActive == true) return
        val ctx = context.applicationContext
        schedulerJob = scope.launch {
            while (isActive) {
                delay(60_000L) // Check every minute
                val bio = SomaBiometricsEngine.state.value
                val inNight = isNightHours()
                val quietIdle = bio.phase == WorkoutPhase.IDLE &&
                    !SomaBiometricsEngine.isUiForeground() &&
                    !bio.isMovingActively &&
                    (bio.currentHr == 0 || bio.currentHr < 78)

                if (inNight && quietIdle) {
                    if (!isNightQuietMode) {
                        isNightQuietMode = true
                        // Release continuous HR sensor so Samsung Health sleep HRV is 100% unblocked!
                        SomaBiometricsEngine.enterNightQuietMode(ctx)
                        SomaEventLog.record(ctx, "Night quiet mode ON -> duty-cycled 15m sleep HRV logger")
                    }
                    // Capture one 40s BioActive PPG window, then sleep 15 minutes
                    runCatching { captureAndSyncWindow(ctx) }
                    flushPendingQueue(ctx)
                    delay(SAMPLE_INTERVAL_MS - 60_000L)
                } else if (isNightQuietMode && (!inNight || bio.isMovingActively || SomaBiometricsEngine.isUiForeground())) {
                    isNightQuietMode = false
                    SomaBiometricsEngine.exitNightQuietMode(ctx)
                    SomaEventLog.record(ctx, "Night quiet mode OFF -> resuming daytime Auto-Cardio")
                }
            }
        }
    }

    fun stop() {
        schedulerJob?.cancel()
        schedulerJob = null
        isNightQuietMode = false
    }

    private suspend fun captureAndSyncWindow(ctx: Context) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val allSensors = sm.getSensorList(Sensor.TYPE_ALL)
        val hrSensor = sm.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        val rawSensor = allSensors.firstOrNull {
            it.type == SAMSUNG_HR_RAW_TYPE || it.stringType.contains("hr_raw", ignoreCase = true)
        }
        val beatSensor = allSensors.firstOrNull { it.type == Sensor.TYPE_HEART_BEAT }

        if (hrSensor == null && rawSensor == null) return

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
                        if (hr in 35..140) {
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

        val handler = Handler(Looper.getMainLooper())
        runCatching {
            hrSensor?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL, handler) }
            rawSensor?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_FASTEST, handler) }
            beatSensor?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_FASTEST, handler) }
        }

        try {
            delay(CAPTURE_WINDOW_MS)
        } finally {
            runCatching { sm.unregisterListener(listener) }
        }

        val cleanHr = synchronized(hrSamples) { hrSamples.sorted() }
        if (cleanHr.isEmpty()) return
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
        runCatching {
            val file = File(ctx.filesDir, QUEUE_FILE)
            val arr = if (file.exists()) runCatching { JSONArray(file.readText()) }.getOrDefault(JSONArray()) else JSONArray()
            arr.put(sample)
            // Keep at most 200 pending samples (~2 days)
            val trimmed = JSONArray()
            val startIdx = (arr.length() - 200).coerceAtLeast(0)
            for (i in startIdx until arr.length()) trimmed.put(arr.get(i))
            file.writeText(trimmed.toString())
        }
    }

    suspend fun flushPendingQueue(ctx: Context) {
        val file = File(ctx.filesDir, QUEUE_FILE)
        if (!file.exists()) return
        val text = synchronized(this) { runCatching { file.readText() }.getOrNull() } ?: return
        if (text.length < 5) return

        val sent = runCatching {
            val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
            if (nodes.isEmpty()) return@runCatching false
            nodes.forEach { node ->
                Wearable.getMessageClient(ctx)
                    .sendMessage(node.id, "/soma/sleep_samples_batch", text.toByteArray(Charsets.UTF_8))
                    .await()
            }
            true
        }.getOrDefault(false)

        if (sent) {
            synchronized(this) { runCatching { file.delete() } }
            Log.i(TAG, "Flushed overnight sleep samples batch to phone")
        }
    }
}
