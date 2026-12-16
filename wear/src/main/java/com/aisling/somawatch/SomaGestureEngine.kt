package com.aisling.somawatch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.util.UUID

/**
 * 6-axis IMU (Gyroscope + Linear Acceleration @ ~50 Hz) Custom Gesture Engine for Galaxy Watch 8.
 *
 * Supports:
 * 1) On-wrist few-shot recording (record 5 takes of ANY custom wrist gesture you invent!).
 * 2) Real-time Sakoe-Chiba DTW recognition with live energy meter & distance debugging.
 * 3) Battery-smart background operation even when app is closed:
 *    - WAKE_WINDOW: listens for 6 seconds whenever screen wakes on wrist raise (<1% battery/day!).
 *    - CONTINUOUS: stays active with screen off (for bike riding / live background testing).
 */
object SomaGestureEngine : SensorEventListener {
    private const val TAG = "SomaGestureEngine"
    private const val TRIGGER_ENERGY = 2.85f
    private const val QUIET_ENERGY = 1.25f
    private const val MIN_STROKE_MS = 380L
    private const val MAX_STROKE_MS = 1100L
    private const val QUIET_END_MS = 220L
    private const val REFRACTORY_MS = 1300L
    private const val WAKE_LISTEN_WINDOW_MS = 6500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(GestureEngineUiState())
    val state: StateFlow<GestureEngineUiState> = _state

    private var appContext: Context? = null
    private var sensorManager: SensorManager? = null
    private var sensorThread: HandlerThread? = null
    private var wakeWindowJob: Job? = null
    private var screenReceiverRegistered = false

    // Latest paired gyro + accel values
    private val curGyro = FloatArray(3)
    private val curAccel = FloatArray(3)
    private val preBuffer = ArrayDeque<FloatArray>(10)
    private val strokeFrames = mutableListOf<FloatArray>()
    private var capturing = false
    private var strokeStartElapsedMs = 0L
    private var quietStartElapsedMs = 0L
    private var lastTriggerElapsedMs = 0L
    private var lastEnergyUiMs = 0L

    // Recording session buffer
    private val recordingBuffer = mutableListOf<FloatArray>()

    // Optional UI callback when gesture triggers VOICE_IDEA while foreground
    @Volatile
    var onOpenVoiceRequested: (() -> Unit)? = null

    private val screenWakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_ON) {
                val appCtx = context.applicationContext
                init(appCtx)
                if (_state.value.bgMode == GestureBgMode.WAKE_WINDOW &&
                    _state.value.gestures.any { it.isTrained }
                ) {
                    openWakeListenWindow(appCtx)
                }
            }
        }
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        val firstInit = appContext == null
        appContext = ctx
        if (firstInit) {
            val list = GestureStore.loadAll(ctx)
            val bgMode = GestureStore.loadBgMode(ctx)
            val sens = GestureStore.loadSensitivity(ctx)
            _state.update {
                it.copy(
                    gestures = list,
                    bgMode = bgMode,
                    sensitivity = sens
                )
            }
        }
    }

    fun startBackgroundHooks(context: Context) {
        val ctx = context.applicationContext
        init(ctx)
        if (!screenReceiverRegistered) {
            runCatching {
                val filter = IntentFilter(Intent.ACTION_SCREEN_ON)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ctx.registerReceiver(screenWakeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    ctx.registerReceiver(screenWakeReceiver, filter)
                }
                screenReceiverRegistered = true
            }
        }
        reconcileListenerState(ctx)
    }

    fun stopBackgroundHooks(context: Context) {
        val ctx = context.applicationContext
        if (screenReceiverRegistered) {
            runCatching { ctx.unregisterReceiver(screenWakeReceiver) }
            screenReceiverRegistered = false
        }
        wakeWindowJob?.cancel()
        wakeWindowJob = null
        if (!_state.value.isTestModeActive && _state.value.recordingGestureId == null) {
            stopSensorInternal()
        }
    }

    fun setBgMode(context: Context, mode: GestureBgMode) {
        val ctx = context.applicationContext
        init(ctx)
        GestureStore.saveBgMode(ctx, mode)
        _state.update { it.copy(bgMode = mode, statusText = "Bg mode: ${mode.label}") }
        reconcileListenerState(ctx)
        scope.launch { GestureStore.syncSummaryToPhone(ctx) }
    }

    fun setSensitivity(context: Context, sensitivity: GestureSensitivity) {
        val ctx = context.applicationContext
        init(ctx)
        GestureStore.saveSensitivity(ctx, sensitivity)
        _state.update { it.copy(sensitivity = sensitivity, statusText = "Sensitivity: ${sensitivity.label}") }
        scope.launch { GestureStore.syncSummaryToPhone(ctx) }
    }

    fun createGesture(context: Context, name: String, action: GestureAction = GestureAction.TEST_HAPTIC): CustomGesture {
        val ctx = context.applicationContext
        init(ctx)
        val cleanName = name.trim().ifBlank { "Gesture ${_state.value.gestures.size + 1}" }
        val g = CustomGesture(
            id = UUID.randomUUID().toString().take(8),
            name = cleanName,
            action = action,
            templates = emptyList()
        )
        val updated = _state.value.gestures + g
        GestureStore.saveAll(ctx, updated)
        _state.update { it.copy(gestures = updated, statusText = "Created \"$cleanName\"") }
        scope.launch { GestureStore.syncSummaryToPhone(ctx) }
        return g
    }

    fun deleteGesture(context: Context, gestureId: String) {
        val ctx = context.applicationContext
        init(ctx)
        val updated = _state.value.gestures.filterNot { it.id == gestureId }
        GestureStore.saveAll(ctx, updated)
        _state.update { it.copy(gestures = updated, statusText = "Gesture deleted") }
        reconcileListenerState(ctx)
        scope.launch { GestureStore.syncSummaryToPhone(ctx) }
    }

    fun cycleGestureAction(context: Context, gestureId: String) {
        val ctx = context.applicationContext
        init(ctx)
        val all = GestureAction.entries
        val updated = _state.value.gestures.map { g ->
            if (g.id == gestureId) {
                val next = all[(all.indexOf(g.action) + 1) % all.size]
                g.copy(action = next)
            } else g
        }
        GestureStore.saveAll(ctx, updated)
        _state.update { it.copy(gestures = updated) }
        scope.launch { GestureStore.syncSummaryToPhone(ctx) }
    }

    fun applyConfigFromPhone(context: Context, payloadJson: String) {
        val ctx = context.applicationContext
        init(ctx)
        runCatching {
            val updated = GestureStore.applyConfigFromPhone(ctx, payloadJson)
            _state.update {
                it.copy(
                    gestures = updated,
                    bgMode = GestureStore.loadBgMode(ctx),
                    sensitivity = GestureStore.loadSensitivity(ctx),
                    statusText = "Synced from phone (${updated.size} gestures)"
                )
            }
            reconcileListenerState(ctx)
            scope.launch { GestureStore.syncSummaryToPhone(ctx) }
        }
    }

    fun startRecording(context: Context, gestureId: String, targetTakes: Int = 5) {
        val ctx = context.applicationContext
        init(ctx)
        val target = _state.value.gestures.firstOrNull { it.id == gestureId } ?: return
        recordingBuffer.clear()
        resetStrokeState()
        _state.update {
            it.copy(
                recordingGestureId = gestureId,
                recordingTakeCount = 0,
                recordingTargetTakes = targetTakes,
                isTestModeActive = false,
                statusText = "Perform \"${target.name}\" (0/$targetTakes)"
            )
        }
        vibrate(ctx, 70)
        startSensorInternal(ctx)
    }

    fun cancelRecording(context: Context) {
        val ctx = context.applicationContext
        recordingBuffer.clear()
        resetStrokeState()
        _state.update {
            it.copy(
                recordingGestureId = null,
                recordingTakeCount = 0,
                isCapturingStroke = false,
                statusText = "Recording cancelled"
            )
        }
        reconcileListenerState(ctx)
    }

    fun finishRecordingEarly(context: Context) {
        val ctx = context.applicationContext
        val gid = _state.value.recordingGestureId ?: return
        if (recordingBuffer.size >= 3) {
            commitRecordedTemplates(ctx, gid)
        } else {
            cancelRecording(ctx)
        }
    }

    fun setTestModeActive(context: Context, active: Boolean) {
        val ctx = context.applicationContext
        init(ctx)
        resetStrokeState()
        _state.update {
            it.copy(
                isTestModeActive = active,
                recordingGestureId = if (active) null else it.recordingGestureId,
                statusText = if (active) "Live test active — perform a gesture" else "Ready"
            )
        }
        reconcileListenerState(ctx)
    }

    private fun openWakeListenWindow(ctx: Context) {
        wakeWindowJob?.cancel()
        startSensorInternal(ctx)
        wakeWindowJob = scope.launch {
            delay(WAKE_LISTEN_WINDOW_MS)
            reconcileListenerState(ctx)
        }
    }

    private fun reconcileListenerState(ctx: Context) {
        val s = _state.value
        val hasTrained = s.gestures.any { it.isTrained }
        val shouldListen = s.recordingGestureId != null ||
            s.isTestModeActive ||
            (s.bgMode == GestureBgMode.CONTINUOUS && hasTrained) ||
            (wakeWindowJob?.isActive == true && hasTrained)

        if (shouldListen) {
            startSensorInternal(ctx)
        } else {
            stopSensorInternal()
        }
    }

    @Synchronized
    private fun startSensorInternal(ctx: Context) {
        if (_state.value.isListening) return
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val linAcc = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (gyro == null && linAcc == null) {
            _state.update { it.copy(statusText = "IMU sensors unavailable") }
            return
        }

        sensorManager = sm
        val thread = HandlerThread("SomaGestureImuThread").apply { start() }
        sensorThread = thread
        val handler = Handler(thread.looper)

        resetStrokeState()
        gyro?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler) }
        linAcc?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler) }
        _state.update { it.copy(isListening = true) }
        Log.i(TAG, "IMU Gesture listener STARTED (gyro=${gyro != null}, accel=${linAcc != null})")
    }

    @Synchronized
    private fun stopSensorInternal() {
        if (!_state.value.isListening) return
        runCatching { sensorManager?.unregisterListener(this) }
        runCatching { sensorThread?.quitSafely() }
        sensorThread = null
        resetStrokeState()
        _state.update { it.copy(isListening = false, isCapturingStroke = false, liveEnergy = 0f) }
        Log.i(TAG, "IMU Gesture listener STOPPED")
    }

    private fun resetStrokeState() {
        preBuffer.clear()
        strokeFrames.clear()
        capturing = false
        strokeStartElapsedMs = 0L
        quietStartElapsedMs = 0L
    }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        if (v.size < 3) return
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                curGyro[0] = v[0]
                curGyro[1] = v[1]
                curGyro[2] = v[2]
                processPairedSample()
            }
            Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_ACCELEROMETER -> {
                curAccel[0] = v[0]
                curAccel[1] = v[1]
                curAccel[2] = v[2]
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun processPairedSample() {
        val nowMs = SystemClock.elapsedRealtime()
        val frame = floatArrayOf(
            curGyro[0], curGyro[1], curGyro[2],
            curAccel[0], curAccel[1], curAccel[2]
        )
        val energy = GestureDtwMath.frameEnergy(
            curGyro[0], curGyro[1], curGyro[2],
            curAccel[0], curAccel[1], curAccel[2]
        )

        if (nowMs - lastEnergyUiMs >= 65L) {
            lastEnergyUiMs = nowMs
            _state.update { it.copy(liveEnergy = (energy / 10f).coerceIn(0f, 1f)) }
        }

        if (!capturing) {
            if (preBuffer.size >= 8) preBuffer.removeFirst()
            preBuffer.addLast(frame)

            val inRefractory = (nowMs - lastTriggerElapsedMs) < REFRACTORY_MS
            if (!inRefractory && energy >= TRIGGER_ENERGY) {
                capturing = true
                strokeStartElapsedMs = nowMs
                quietStartElapsedMs = 0L
                strokeFrames.clear()
                strokeFrames.addAll(preBuffer)
                preBuffer.clear()
                _state.update { it.copy(isCapturingStroke = true) }
            }
            return
        }

        strokeFrames.add(frame)
        val elapsed = nowMs - strokeStartElapsedMs

        if (energy < QUIET_ENERGY) {
            if (quietStartElapsedMs == 0L) quietStartElapsedMs = nowMs
        } else {
            quietStartElapsedMs = 0L
        }

        val settledEarly = elapsed >= MIN_STROKE_MS &&
            quietStartElapsedMs > 0L &&
            (nowMs - quietStartElapsedMs) >= QUIET_END_MS

        if (elapsed >= MAX_STROKE_MS || settledEarly || strokeFrames.size >= 80) {
            val captured = strokeFrames.toList()
            capturing = false
            strokeFrames.clear()
            quietStartElapsedMs = 0L
            lastTriggerElapsedMs = nowMs
            _state.update { it.copy(isCapturingStroke = false) }
            if (captured.size >= 10) {
                handleCompletedStroke(captured)
            }
        }
    }

    private fun handleCompletedStroke(frames: List<FloatArray>) {
        val ctx = appContext ?: return
        val template = GestureDtwMath.resampleAndNormalize(frames)
        val cur = _state.value

        // Branch 1: Recording takes for a custom gesture
        val recId = cur.recordingGestureId
        if (recId != null) {
            recordingBuffer.add(template)
            val taken = recordingBuffer.size
            val target = cur.recordingTargetTakes
            vibrate(ctx, if (taken >= target) 140 else 55)
            val name = cur.gestures.firstOrNull { it.id == recId }?.name ?: "Gesture"
            if (taken >= target) {
                commitRecordedTemplates(ctx, recId)
            } else {
                _state.update {
                    it.copy(
                        recordingTakeCount = taken,
                        statusText = "Captured $taken/$target for \"$name\""
                    )
                }
            }
            return
        }

        // Branch 2: Recognition against user's trained vocabulary
        val match = GestureDtwMath.evaluateCandidate(template, cur.gestures, cur.sensitivity) ?: return
        if (match.matched || cur.isTestModeActive) {
            _state.update {
                it.copy(
                    lastMatch = match,
                    statusText = if (match.matched) {
                        "✓ ${match.gestureName} (${match.confidencePct}%)"
                    } else {
                        "Near miss: ${match.gestureName} (d=${"%.2f".format(match.distance)} > ${"%.2f".format(match.threshold)})"
                    }
                )
            }
        }

        if (match.matched) {
            Log.i(TAG, "GESTURE MATCHED: ${match.gestureName} (${match.confidencePct}%, d=${match.distance}/${match.threshold}) -> ${match.action.id}")
            executeGestureAction(ctx, match, isTestMode = cur.isTestModeActive)
            syncGestureEventToPhone(ctx, match)
        } else if (cur.isTestModeActive) {
            syncGestureEventToPhone(ctx, match)
        }
    }

    private fun commitRecordedTemplates(ctx: Context, gestureId: String) {
        val takes = recordingBuffer.toList()
        recordingBuffer.clear()
        val intra = GestureDtwMath.computeIntraClassDistance(takes)
        val updated = _state.value.gestures.map { g ->
            if (g.id == gestureId) {
                g.copy(templates = takes, intraDistance = intra)
            } else g
        }
        GestureStore.saveAll(ctx, updated)
        val gName = updated.firstOrNull { it.id == gestureId }?.name ?: "Gesture"
        val quality = when {
            intra <= 0.42f -> "Great consistency ✓"
            intra <= 0.62f -> "Good consistency"
            else -> "Noisy — try slower/cleaner"
        }
        _state.update {
            it.copy(
                gestures = updated,
                recordingGestureId = null,
                recordingTakeCount = 0,
                isTestModeActive = true, // Drop straight into Live Test mode after training!
                statusText = "\"$gName\" trained ($quality)"
            )
        }
        SomaEventLog.record(ctx, "Trained gesture \"$gName\" (${takes.size} takes, intra=${"%.2f".format(intra)})", syncToPhone = true)
        scope.launch { GestureStore.syncSummaryToPhone(ctx) }
    }

    private fun executeGestureAction(ctx: Context, match: GestureMatchResult, isTestMode: Boolean) {
        // Distinct double-pulse haptic confirmation
        vibrateDouble(ctx)
        if (isTestMode) {
            // In Live Test mode, only vibrate + log so testing Dance/HRR doesn't interrupt debugging
            return
        }
        SomaEventLog.record(ctx, "Gesture: ${match.gestureName} (${match.confidencePct}%) -> ${match.action.label}", syncToPhone = true)
        when (match.action) {
            GestureAction.TEST_HAPTIC -> Unit
            GestureAction.TOGGLE_DANCE -> {
                if (SomaBiometricsEngine.state.value.phase == WorkoutPhase.ACTIVE) {
                    SomaBiometricsEngine.toggleActivityType(ctx)
                } else {
                    SomaBiometricsEngine.startWorkout(ctx, autoStarted = false, initialActivityType = CardioActivityType.DANCE)
                }
            }
            GestureAction.START_HRR -> {
                if (SomaBiometricsEngine.state.value.phase == WorkoutPhase.ACTIVE) {
                    SomaBiometricsEngine.beginHrrRecovery(ctx)
                }
            }
            GestureAction.VOICE_IDEA -> {
                onOpenVoiceRequested?.invoke()
            }
            GestureAction.BOOKMARK -> {
                SomaEventLog.record(ctx, "BOOKMARK via gesture \"${match.gestureName}\"", syncToPhone = true)
            }
            GestureAction.SPOTIFY_SLOT_1, GestureAction.SPOTIFY_SLOT_2 -> {
                // Reserved hook for Stage B Spotify integration
                SomaEventLog.record(ctx, "Music slot triggered: ${match.action.label} (${match.gestureName})", syncToPhone = true)
            }
        }
    }

    private fun syncGestureEventToPhone(ctx: Context, match: GestureMatchResult) {
        scope.launch {
            runCatching {
                val json = JSONObject().apply {
                    put("timestamp", match.timestampMs)
                    put("gestureId", match.gestureId)
                    put("name", match.gestureName)
                    put("action", match.action.id)
                    put("matched", match.matched)
                    put("confidence", match.confidencePct)
                    put("distance", match.distance.toDouble())
                    put("threshold", match.threshold.toDouble())
                }.toString()
                val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
                nodes.forEach { node ->
                    Wearable.getMessageClient(ctx)
                        .sendMessage(node.id, "/soma/gesture_event", json.toByteArray(Charsets.UTF_8))
                        .await()
                }
            }
        }
    }

    private fun vibrate(ctx: Context, ms: Long) {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun vibrateDouble(ctx: Context) {
        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 60, 70, 90), -1))
        }
    }
}
