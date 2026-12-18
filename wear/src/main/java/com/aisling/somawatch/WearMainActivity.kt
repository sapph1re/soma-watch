package com.aisling.somawatch

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import android.text.format.DateFormat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

private object SomaColors {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF121722)
    val SurfaceElevated = Color(0xFF1C2433)
    val Border = Color(0xFF263145)
    val Cyan = Color(0xFF38BDF8)
    val Indigo = Color(0xFF6366F1)
    val IndigoSoft = Color(0xFF818CF8)
    val Emerald = Color(0xFF10B981)
    val EmeraldContainer = Color(0xFF0B3831)
    val Amber = Color(0xFFF59E0B)
    val Orange = Color(0xFFF97316)
    val Coral = Color(0xFFF43F5E)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

private fun zoneColor(zone: Int): Color = when (zone) {
    1 -> SomaColors.TextSecondary
    2 -> SomaColors.Emerald
    3 -> SomaColors.Amber
    4 -> SomaColors.Orange
    5 -> SomaColors.Coral
    else -> SomaColors.Cyan
}

private fun zoneLabel(zone: Int): String = when (zone) {
    1 -> "Z1 • Warm-up"
    2 -> "Z2 • Aerobic"
    3 -> "Z3 • Tempo"
    4 -> "Z4 • Threshold"
    5 -> "Z5 • VO2 Max"
    else -> "Measuring..."
}

class WearMainActivity : ComponentActivity() {
    private var lastAutoOtaCheckMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SomaBiometricsEngine.init(this)
        SomaNoiseMonitor.init(this)
        SomaWearState.refreshPendingAudio(this)
        handleUpdateIntent(intent)
        setContent {
            MaterialTheme {
                SomaRootScreen()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUpdateIntent(intent)
    }

    private fun handleUpdateIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("just_updated", false) == true) {
            SomaWearState.finishOtaMessage("Updated to v${BuildConfig.VERSION_NAME} ✓")
            SomaWearState.setAvailableUpdate(null)
            intent.removeExtra("just_updated")
        }
    }

    override fun onResume() {
        super.onResume()
        SomaWearState.refreshPendingAudio(this)
        if (hasHrPermission(this)) {
            SomaBiometricsEngine.setForegroundUiVisible(this, true)
        }
        SomaNoiseMonitor.startForegroundPreview(this)
        if (SomaBiometricsEngine.state.value.phase == WorkoutPhase.IDLE &&
            (hasHrPermission(this) || SomaMonitorService.hasMicPermission(this))
        ) {
            SomaMonitorService.start(this)
        }
        val now = System.currentTimeMillis()
        if (now - lastAutoOtaCheckMs >= 20_000L) {
            lastAutoOtaCheckMs = now
            checkOtaVersionAsync(applicationContext)
        }
    }

    override fun onStop() {
        super.onStop()
        SomaNoiseMonitor.stopForegroundPreview()
        SomaBiometricsEngine.setForegroundUiVisible(this, false)
        SomaBiometricsEngine.stopPassiveMonitoringIfIdle()
    }
}

private fun requiredHrPermissions(): Array<String> {
    val perms = mutableListOf(Manifest.permission.BODY_SENSORS)
    if (Build.VERSION.SDK_INT >= 36) {
        perms.add("android.permission.health.READ_HEART_RATE")
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        perms.add(Manifest.permission.ACTIVITY_RECOGNITION)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        perms.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    return perms.toTypedArray()
}

private fun hasHrPermission(context: Context): Boolean {
    val bodyOk = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.BODY_SENSORS
    ) == PackageManager.PERMISSION_GRANTED
    val healthHrOk = if (Build.VERSION.SDK_INT >= 36) {
        ContextCompat.checkSelfPermission(
            context,
            "android.permission.health.READ_HEART_RATE"
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
    return bodyOk || healthHrOk
}

@Composable
fun SomaRootScreen() {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    val statusMessage by SomaWearState.statusMessage.collectAsState()
    val lastSyncInfo by SomaWearState.lastSyncInfo.collectAsState()
    val otaState by SomaWearState.otaState.collectAsState()
    val availableUpdate by SomaWearState.availableUpdate.collectAsState()
    val pendingPrompt by SomaWearState.pendingVoicePrompt.collectAsState()
    val pendingAudioCount by SomaWearState.pendingAudioCount.collectAsState()
    val voiceSendStatus by SomaWearState.voiceSendStatus.collectAsState()
    val voiceErrorText by SomaWearState.voiceErrorText.collectAsState()
    val bio by SomaBiometricsEngine.state.collectAsState()
    val noise by SomaNoiseMonitor.state.collectAsState()
    val gestureState by SomaGestureEngine.state.collectAsState()

    val voiceRecorder = remember { WearVoiceRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    var pendingWorkoutStart by remember { mutableStateOf(false) }
    var showOfflineMap by remember { mutableStateOf(false) }
    var showRecoveryHistory by remember { mutableStateOf(false) }
    var showGestureLab by remember { mutableStateOf(false) }

    val locPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        // Open map regardless (shows cached area even if GPS permission denied; tracks GPS if granted)
        showOfflineMap = true
    }

    fun openOfflineMap() {
        triggerVibration(context, 45)
        if (WearGpsTracker.hasLocationPermission(context)) {
            showOfflineMap = true
        } else {
            locPermLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    // Keep screen ON and non-minimizing during active Workout, HRR Recovery, Zone 2+ Auto-Start warm-up,
    // or Gesture Lab recording/testing so Wear OS never kicks you to the watch face right before Auto-Start fires!
    val keepAwake = bio.phase == WorkoutPhase.ACTIVE ||
        bio.phase == WorkoutPhase.HRR_RECOVERY ||
        (bio.phase == WorkoutPhase.IDLE && bio.autoDetectEnabled && bio.currentZone >= 2) ||
        (showGestureLab && (gestureState.recordingGestureId != null || gestureState.isTestModeActive))
    DisposableEffect(keepAwake) {
        if (keepAwake) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                activity?.setShowWhenLocked(true)
                activity?.setTurnScreenOn(true)
            }
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                activity?.setShowWhenLocked(false)
                activity?.setTurnScreenOn(false)
            }
        }
        onDispose {
            if (!keepAwake) {
                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    val hrPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.values.any { it } || hasHrPermission(context)
        if (granted) {
            SomaBiometricsEngine.startPassiveMonitoring(context)
            if (SomaBiometricsEngine.state.value.phase == WorkoutPhase.IDLE) {
                SomaMonitorService.start(context)
            }
            if (pendingWorkoutStart) {
                pendingWorkoutStart = false
                SomaBiometricsEngine.startWorkout(context)
            }
        } else {
            pendingWorkoutStart = false
            SomaWearState.updateStatus("Heart rate permission needed")
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            SomaNoiseMonitor.ensureBackgroundSampling(context)
            SomaNoiseMonitor.startForegroundPreview(context)
            if (SomaBiometricsEngine.state.value.phase == WorkoutPhase.IDLE) {
                SomaMonitorService.start(context)
            }
            if (voiceRecorder.startRecording()) {
                triggerVibration(context, 70)
                isRecording = true
                SomaWearState.updateStatus("Listening...")
            } else {
                SomaWearState.updateStatus("Microphone error")
            }
        } else {
            SomaWearState.updateStatus("Microphone permission needed")
        }
    }

    // On open: start passive HR/HRV monitoring (if permitted) + init Gesture Engine + silently check OTA!
    LaunchedEffect(Unit) {
        SomaGestureEngine.init(context)
        if (hasHrPermission(context)) {
            SomaBiometricsEngine.startPassiveMonitoring(context)
        } else {
            hrPermLauncher.launch(requiredHrPermissions())
        }
        checkOtaVersionSilently(context)
    }

    DisposableEffect(Unit) {
        onDispose { voiceRecorder.stopAndDiscard() }
    }

    LaunchedEffect(isRecording) {
        SomaNoiseMonitor.isVoiceRecordingActive = isRecording
        if (isRecording) {
            recordSeconds = 0
            while (isRecording) {
                delay(1000L)
                recordSeconds++
                if (recordSeconds >= 90) {
                    isRecording = false
                    SomaNoiseMonitor.isVoiceRecordingActive = false
                    val file = voiceRecorder.stopAndGetFile()
                    if (file != null) {
                        scope.launch { sendVoiceAudioToPhone(context, file) }
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SomaColors.Background)
    ) {
        when {
            otaState.isActive -> {
                OtaProgressOverlay(otaState = otaState)
            }

            isRecording -> {
                VoiceRecordingView(
                    seconds = recordSeconds,
                    onConfirm = {
                        isRecording = false
                        triggerVibration(context, 90)
                        val file = voiceRecorder.stopAndGetFile()
                        if (file != null) {
                            scope.launch { sendVoiceAudioToPhone(context, file) }
                        } else {
                            SomaWearState.updateStatus("Too short")
                        }
                    },
                    onCancel = {
                        isRecording = false
                        triggerVibration(context, 40)
                        voiceRecorder.stopAndDiscard()
                        SomaWearState.updateStatus("Cancelled")
                    }
                )
            }

            pendingPrompt != null -> {
                VoiceConfirmView(
                    promptText = pendingPrompt ?: "",
                    onSend = {
                        val text = pendingPrompt ?: return@VoiceConfirmView
                        triggerVibration(context, 90)
                        SomaWearState.setPendingVoicePrompt(null)
                        scope.launch { sendVoicePromptToPhone(context, text) }
                    },
                    onCancel = {
                        triggerVibration(context, 40)
                        SomaWearState.setPendingVoicePrompt(null)
                        SomaWearState.updateStatus("Cancelled")
                    }
                )
            }

            showOfflineMap -> {
                OfflineMapScreen(
                    bio = bio,
                    onBack = { showOfflineMap = false }
                )
            }

            showRecoveryHistory -> {
                RecoveryHistoryScreen(
                    weekly = bio.weekly,
                    onBack = { showRecoveryHistory = false }
                )
            }

            showGestureLab -> {
                GestureLabScreen(
                    state = gestureState,
                    onToggleTestMode = {
                        triggerVibration(context, 40)
                        SomaGestureEngine.setTestModeActive(context, !gestureState.isTestModeActive)
                    },
                    onCycleBgMode = {
                        triggerVibration(context, 40)
                        val modes = GestureBgMode.entries
                        val next = modes[(modes.indexOf(gestureState.bgMode) + 1) % modes.size]
                        SomaGestureEngine.setBgMode(context, next)
                    },
                    onCycleSensitivity = {
                        triggerVibration(context, 40)
                        val sens = GestureSensitivity.entries
                        val next = sens[(sens.indexOf(gestureState.sensitivity) + 1) % sens.size]
                        SomaGestureEngine.setSensitivity(context, next)
                    },
                    onStartRecord = { id ->
                        SomaGestureEngine.startRecording(context, id)
                    },
                    onFinishRecordEarly = {
                        SomaGestureEngine.finishRecordingEarly(context)
                    },
                    onCancelRecord = {
                        SomaGestureEngine.cancelRecording(context)
                    },
                    onCycleAction = { id ->
                        triggerVibration(context, 35)
                        SomaGestureEngine.cycleGestureAction(context, id)
                    },
                    onAddGesture = {
                        triggerVibration(context, 45)
                        val created = SomaGestureEngine.createGesture(
                            context,
                            name = "Gesture ${gestureState.gestures.size + 1}"
                        )
                        SomaGestureEngine.startRecording(context, created.id)
                    },
                    onBack = {
                        SomaGestureEngine.setTestModeActive(context, false)
                        showGestureLab = false
                    }
                )
            }

            bio.phase == WorkoutPhase.ACTIVE && bio.activityType == CardioActivityType.DANCE -> {
                DanceModeScreen(
                    bio = bio,
                    noise = noise,
                    onSwitchToRunView = {
                        SomaBiometricsEngine.setActivityType(CardioActivityType.RUN, manual = true)
                    },
                    onStartHrr = { SomaBiometricsEngine.beginHrrRecovery(context) },
                    onStopNow = {
                        triggerVibration(context, 110)
                        SomaBiometricsEngine.finishWorkoutNow(context)
                    }
                )
            }

            bio.phase == WorkoutPhase.ACTIVE -> {
                ActiveWorkoutScreen(
                    bio = bio,
                    onOpenMap = { openOfflineMap() },
                    onSwitchToDance = {
                        triggerVibration(context, 45)
                        SomaBiometricsEngine.setActivityType(CardioActivityType.DANCE, manual = true)
                    },
                    onStartHrr = { SomaBiometricsEngine.beginHrrRecovery(context) },
                    onStopNow = {
                        triggerVibration(context, 110)
                        SomaBiometricsEngine.finishWorkoutNow(context)
                    }
                )
            }

            bio.phase == WorkoutPhase.HRR_RECOVERY -> {
                HrrRecoveryScreen(
                    bio = bio,
                    onFinishEarly = {
                        triggerVibration(context, 80)
                        SomaBiometricsEngine.finishWorkoutNow(context)
                    }
                )
            }

            bio.phase == WorkoutPhase.SUMMARY -> {
                WorkoutSummaryScreen(
                    bio = bio,
                    onClose = { SomaBiometricsEngine.dismissSummary() }
                )
            }

            else -> {
                MainDashboardView(
                    bio = bio,
                    noise = noise,
                    statusMessage = statusMessage,
                    lastSyncInfo = lastSyncInfo,
                    otaState = otaState,
                    availableUpdate = availableUpdate,
                    pendingAudioCount = pendingAudioCount,
                    voiceSendStatus = voiceSendStatus,
                    voiceErrorText = voiceErrorText,
                    onRetryPendingAudio = {
                        if (voiceSendStatus != VoiceSendStatus.FAILED) return@MainDashboardView
                        val pending = WearVoiceRecorder.listPendingFiles(context).firstOrNull()
                        if (pending != null) {
                            triggerVibration(context, 70)
                            scope.launch { sendVoiceAudioToPhone(context, pending) }
                        } else {
                            SomaWearState.refreshPendingAudio(context)
                        }
                    },
                    onDiscardPendingAudio = {
                        val pending = WearVoiceRecorder.listPendingFiles(context).firstOrNull()
                        if (pending != null) {
                            triggerVibration(context, 40)
                            WearVoiceRecorder.deletePendingFile(pending)
                            SomaWearState.refreshPendingAudio(context)
                            SomaWearState.updateStatus("Pending audio discarded")
                        }
                    },
                    onToggleAutoDetect = {
                        triggerVibration(context, 45)
                        SomaBiometricsEngine.setAutoDetectEnabled(context, !bio.autoDetectEnabled)
                    },
                    onStartWorkout = {
                        triggerVibration(context, 80)
                        SomaBiometricsEngine.dismissAutoWorkoutSuggestion()
                        if (hasHrPermission(context)) {
                            SomaBiometricsEngine.startWorkout(context)
                        } else {
                            pendingWorkoutStart = true
                            hrPermLauncher.launch(requiredHrPermissions())
                        }
                    },
                    onDismissAutoWorkout = {
                        SomaBiometricsEngine.dismissAutoWorkoutSuggestion()
                    },
                    onToggleNoiseMonitor = {
                        val hasMic = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMic) {
                            triggerVibration(context, 50)
                            SomaNoiseMonitor.toggleMonitoring(context, !noise.isMonitoring)
                        } else {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onMeasureNoiseOnce = {
                        val hasMic = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMic) {
                            triggerVibration(context, 40)
                            SomaNoiseMonitor.measureOnce(context)
                        } else {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onStartVoice = {
                        val hasMic = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMic) {
                            SomaNoiseMonitor.isVoiceRecordingActive = true
                            if (voiceRecorder.startRecording()) {
                                triggerVibration(context, 70)
                                isRecording = true
                                SomaWearState.updateStatus("Listening...")
                            } else {
                                SomaWearState.updateStatus("Microphone error")
                            }
                        } else {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onOpenMap = { openOfflineMap() },
                    onStartDance = {
                        triggerVibration(context, 80)
                        SomaBiometricsEngine.dismissAutoWorkoutSuggestion()
                        if (hasHrPermission(context)) {
                            SomaBiometricsEngine.startWorkout(
                                context = context,
                                autoStarted = false,
                                initialActivityType = CardioActivityType.DANCE
                            )
                        } else {
                            pendingWorkoutStart = true
                            hrPermLauncher.launch(requiredHrPermissions())
                        }
                    },
                    gestureTrainedCount = gestureState.gestures.count { it.isTrained },
                    gestureBgLabel = gestureState.bgMode.label,
                    onOpenGestureLab = {
                        triggerVibration(context, 40)
                        SomaGestureEngine.init(context)
                        showGestureLab = true
                    },
                    onOpenRecoveryHistory = {
                        triggerVibration(context, 40)
                        showRecoveryHistory = true
                    },
                    onInstallOta = {
                        triggerVibration(context, 70)
                        scope.launch { requestOtaDownloadFromPhone(context) }
                    },
                    onCheckOtaManual = {
                        triggerVibration(context, 40)
                        SomaWearState.updateStatus("Checking for updates...")
                        scope.launch { checkOtaVersionSilently(context) }
                    },
                    onDismissBanner = { SomaWearState.finishOtaMessage(null) }
                )
            }
        }
    }
}

@Composable
internal fun MainDashboardView(
    bio: BiometricsUiState,
    noise: NoiseUiState,
    statusMessage: String,
    lastSyncInfo: String,
    otaState: OtaUiState,
    availableUpdate: AvailableOta?,
    pendingAudioCount: Int,
    voiceSendStatus: VoiceSendStatus,
    voiceErrorText: String?,
    onRetryPendingAudio: () -> Unit,
    onDiscardPendingAudio: () -> Unit,
    onToggleAutoDetect: () -> Unit,
    onStartWorkout: () -> Unit,
    onDismissAutoWorkout: () -> Unit,
    onToggleNoiseMonitor: () -> Unit,
    onMeasureNoiseOnce: () -> Unit,
    onStartVoice: () -> Unit,
    onOpenMap: () -> Unit,
    onStartDance: () -> Unit = {},
    gestureTrainedCount: Int = 0,
    gestureBgLabel: String = "Wake 6s",
    onOpenGestureLab: () -> Unit = {},
    onOpenRecoveryHistory: () -> Unit,
    onInstallOta: () -> Unit,
    onCheckOtaManual: () -> Unit,
    onDismissBanner: () -> Unit
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 1)
    val liveZoneColor by animateColorAsState(
        targetValue = zoneColor(bio.currentZone),
        animationSpec = tween(300),
        label = "dashZoneColor"
    )

    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            autoCentering = AutoCenteringParams(itemIndex = 1),
            contentPadding = PaddingValues(top = 34.dp, bottom = 44.dp, start = 12.dp, end = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 1. Brand Pill (tap to silently check for cloud OTA updates)
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SomaColors.Surface)
                        .border(1.dp, SomaColors.Border, RoundedCornerShape(50))
                        .clickable { onCheckOtaManual() }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (bio.isSensorActive) SomaColors.Emerald else SomaColors.Cyan)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "SOMA",
                        color = SomaColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.4.sp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        color = SomaColors.TextMuted,
                        fontSize = 10.sp
                    )
                }
            }

            // 1b. Conditional Cloud OTA Update Chip — RIGHT AT THE TOP whenever a newer version exists!
            if (availableUpdate != null) {
                item {
                    Chip(
                        onClick = onInstallOta,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        colors = ChipDefaults.gradientBackgroundChipColors(
                            startBackgroundColor = Color(0xFF0284C7),
                            endBackgroundColor = Color(0xFF0369A1)
                        ),
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = "Update OTA",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        label = {
                            Text(
                                text = "Update Available",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        secondaryLabel = {
                            Text(
                                text = availableUpdate.label,
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 11.sp
                            )
                        }
                    )
                }
            }

            // 1c. Dismissible OTA status / completion banner — ALSO AT THE TOP for visual consistency
            otaState.bannerText?.let { banner ->
                item {
                    val isError = banner.contains("error", ignoreCase = true) ||
                        banner.contains("not connected", ignoreCase = true) ||
                        banner.contains("failed", ignoreCase = true)
                    val accent = if (isError) SomaColors.Coral else SomaColors.Emerald
                    val bg = if (isError) Color(0xFF2D1219) else SomaColors.EmeraldContainer

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(bg)
                            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .clickable { onDismissBanner() }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (isError) Icons.Rounded.Warning else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = banner,
                                color = SomaColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Tap to dismiss",
                                color = accent.copy(alpha = 0.85f),
                                fontSize = 10.sp
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss",
                            tint = SomaColors.TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            // 1d. Voice Transcription Status / Failure Retry Chip
            if (voiceSendStatus == VoiceSendStatus.SENDING || voiceSendStatus == VoiceSendStatus.TRANSCRIBING) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF141B36))
                            .border(1.dp, SomaColors.IndigoSoft.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            indicatorColor = SomaColors.Cyan,
                            trackColor = SomaColors.SurfaceElevated,
                            strokeWidth = 2.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (voiceSendStatus == VoiceSendStatus.SENDING) "Sending voice..." else "Transcribing...",
                                color = SomaColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Gemini 2.5 Flash • Please wait",
                                color = SomaColors.IndigoSoft,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            } else if (voiceSendStatus == VoiceSendStatus.FAILED && pendingAudioCount > 0) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF2B1E08))
                            .border(1.dp, SomaColors.Amber.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .clickable { onRetryPendingAudio() }
                            .padding(start = 12.dp, end = 8.dp, top = 9.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Retry Audio",
                            tint = SomaColors.Amber,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Retry Voice ($pendingAudioCount)",
                                color = SomaColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = voiceErrorText ?: "Tap to retry",
                                color = SomaColors.Amber.copy(alpha = 0.85f),
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.3f))
                                .clickable { onDiscardPendingAudio() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Discard",
                                tint = SomaColors.TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            // 2. Live Biometrics Hero Card (HR + Zone + HRV + Continuous HRR / tau)
            item {
                val heroBorder = if (bio.currentHr > 0 && bio.currentZone >= 2) {
                    liveZoneColor.copy(alpha = 0.45f)
                } else {
                    SomaColors.Border
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(SomaColors.Surface)
                        .border(1.dp, heroBorder, RoundedCornerShape(18.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = "Heart Rate",
                            tint = liveZoneColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (bio.currentHr > 0) "${bio.currentHr}" else "--",
                            color = SomaColors.TextPrimary,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "BPM",
                            color = SomaColors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (bio.currentHr > 0) liveZoneColor.copy(alpha = 0.14f)
                                else SomaColors.SurfaceElevated
                            )
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (bio.currentHr > 0) zoneLabel(bio.currentZone) else "Wear snug • Measuring",
                            color = if (bio.currentHr > 0) liveZoneColor else SomaColors.TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(1.dp))

                    val hrvColor = SomaTierColors.forHrv(bio.currentHrvMs, isSleep = false)
                    val aggTau = bio.weekly.avgTau7d ?: bio.weekly.lastTauSec
                    val aggEhrr = bio.weekly.lastHrr1 ?: bio.weekly.avgEhrr7d ?: bio.weekly.lastProjectedHrr60
                    val tauColor = SomaTierColors.forTau(aggTau)
                    val ehrrColor = SomaTierColors.forHrr60(aggEhrr)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MetricMiniBadge(
                            label = if (bio.hrvSource == "HR~") "HRV~" else "HRV",
                            value = bio.currentHrvMs?.let { "${it}ms" } ?: if (bio.currentHr > 0) "…" else "--",
                            accent = hrvColor
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(22.dp)
                                .background(SomaColors.Border)
                        )
                        // Tappable aggregated 7-day Recovery Kinetics -> opens RecoveryHistoryScreen!
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onOpenRecoveryHistory() }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MetricMiniBadge(
                                label = "7d τ",
                                value = aggTau?.let { "${it}s" } ?: "--",
                                accent = tauColor
                            )
                            MetricMiniBadge(
                                label = if (bio.weekly.lastHrr1 != null) "HRR-1" else "eHRR",
                                value = aggEhrr?.let { "-$it" } ?: "Auto",
                                accent = ehrrColor
                            )
                        }
                    }
                }
            }

            // Auto-detected Dynamic/Strength Workout Prompt (if detected by HR + Linear Accel)
            bio.autoWorkoutSuggestion?.let { suggestion ->
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.horizontalGradient(listOf(SomaColors.Orange, SomaColors.Coral))
                            )
                            .clickable { onStartWorkout() }
                            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = suggestion,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.22f))
                                .clickable { onDismissAutoWorkout() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            // 3. Primary Action: Non-Minimizing Always-On Workout / Run
            item {
                Chip(
                    onClick = onStartWorkout,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    colors = ChipDefaults.gradientBackgroundChipColors(
                        startBackgroundColor = SomaColors.Emerald,
                        endBackgroundColor = Color(0xFF059669)
                    ),
                    icon = {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                                contentDescription = "Run",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    },
                    label = {
                        Text(
                            text = "Run / Cardio",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (bio.autoDetectEnabled) "Auto in Z2+ • Always-on" else "Always-on display",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                )
            }

            // 3b. Quick Dance Mode + Gesture Lab Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF2B102E))
                            .border(1.dp, Color(0xFFEC4899).copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .clickable { onStartDance() }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = "Dance Mode",
                            tint = Color(0xFFEC4899),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Dance",
                            color = SomaColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF0E2336))
                            .border(1.dp, SomaColors.Cyan.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .clickable { onOpenGestureLab() }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sensors,
                            contentDescription = "Gesture Lab",
                            tint = SomaColors.Cyan,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (gestureTrainedCount > 0) "Gestures ($gestureTrainedCount)" else "Gestures",
                            color = SomaColors.TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 4. Weekly Blueprint Cardio Load (Z2×1 + Z3×1.5 + Z4-5×2, Aerobic Z2-3 & HIIT Z4-5 gauges)
            item {
                val w = bio.weekly
                val loadFrac = (w.cardioLoadMinutes.toFloat() / w.cardioLoadGoalMin.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SomaColors.Surface)
                        .border(1.dp, SomaColors.Border, RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "7-DAY CARDIO",
                            color = SomaColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (bio.autoDetectEnabled) SomaColors.EmeraldContainer
                                    else SomaColors.SurfaceElevated
                                )
                                .border(
                                    1.dp,
                                    if (bio.autoDetectEnabled) SomaColors.Emerald.copy(alpha = 0.45f)
                                    else SomaColors.Border,
                                    RoundedCornerShape(50)
                                )
                                .clickable { onToggleAutoDetect() }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (bio.autoDetectEnabled) "AUTO ON" else "AUTO OFF",
                                color = if (bio.autoDetectEnabled) SomaColors.Emerald else SomaColors.TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // Rolling 7-Day Blueprint Cardio Load Progress Bar (Z2×1.0 + Z3×1.5 + Z4-5×2.0)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "7D Blueprint Load",
                                color = SomaColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${w.cardioLoadMinutes} / ${w.cardioLoadGoalMin}",
                                color = SomaColors.Cyan,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(50))
                                .background(SomaColors.SurfaceElevated)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(if (w.cardioLoadMinutes > 0) loadFrac.coerceAtLeast(0.04f) else 0f)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        Brush.horizontalGradient(listOf(SomaColors.Emerald, SomaColors.Cyan))
                                    )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ZoneCircularGauge(
                            label = "Aero Z2–3",
                            minutes = w.aerobicMinutes,
                            goal = w.zone2GoalMin,
                            color = SomaColors.Emerald
                        )
                        ZoneCircularGauge(
                            label = "HIIT Z4–5",
                            minutes = w.vigorousMinutes,
                            goal = w.vigorousGoalMin,
                            color = SomaColors.Coral
                        )
                    }

                    Text(
                        text = "Z2 ${w.zone2Minutes}m • Z3 ${w.zone3Minutes}m • Z4-5 ${w.vigorousMinutes}m",
                        color = SomaColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }

            // 5. Battery-Smart Duty-Cycled Decibel Meter Card
            item {
                val dbColor = when {
                    noise.currentDb >= noise.thresholdDb -> SomaColors.Coral
                    noise.currentDb >= 70 -> SomaColors.Amber
                    noise.currentDb > 0 -> SomaColors.Emerald
                    else -> SomaColors.TextMuted
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SomaColors.Surface)
                        .border(
                            1.dp,
                            if (noise.isLoudAlert) SomaColors.Coral else SomaColors.Border,
                            RoundedCornerShape(16.dp)
                        )
                        .clickable { onMeasureNoiseOnce() }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Sound Level",
                                tint = dbColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            if (noise.currentDb > 0) {
                                Text(
                                    text = "${noise.currentDb}",
                                    color = SomaColors.TextPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    style = TextStyle(fontFeatureSettings = "tnum")
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "dB",
                                    color = SomaColors.TextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                Text(
                                    text = if (noise.isSamplingNow) "Sampling..." else "Tap • dB",
                                    color = SomaColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (noise.isMonitoring) SomaColors.EmeraldContainer else SomaColors.SurfaceElevated)
                                .border(
                                    1.dp,
                                    if (noise.isMonitoring) SomaColors.Emerald.copy(alpha = 0.4f) else SomaColors.Border,
                                    RoundedCornerShape(50)
                                )
                                .clickable { onToggleNoiseMonitor() }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = if (noise.isMonitoring) "ALERT ON" else "ALERT >${noise.thresholdDb}",
                                color = if (noise.isMonitoring) SomaColors.Emerald else SomaColors.TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    val dbFraction = ((noise.currentDb - 30f) / 80f).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(SomaColors.SurfaceElevated)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(dbFraction)
                                .height(4.dp)
                                .clip(RoundedCornerShape(50))
                                .background(dbColor)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (noise.peakDbToday > 0) "Peak ${noise.peakDbToday} dB" else "Tap to sample",
                            color = SomaColors.TextMuted,
                            fontSize = 10.sp
                        )
                        Text(
                            text = "Limit ${noise.thresholdDb} dB",
                            color = SomaColors.TextMuted,
                            fontSize = 10.sp
                        )
                    }
                }
            }

            // 6. Voice Prompt -> Gemini -> GitHub Issue
            item {
                Chip(
                    onClick = onStartVoice,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    colors = ChipDefaults.gradientBackgroundChipColors(
                        startBackgroundColor = SomaColors.Indigo,
                        endBackgroundColor = Color(0xFF4F46E5)
                    ),
                    icon = {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Voice Dictation",
                                tint = Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    },
                    label = {
                        Text(
                            text = "Voice Idea",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = "Gemini AI → Issue",
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 11.sp
                        )
                    }
                )
            }

            // 6b. Standalone Phone-Free Offline GPS Map
            item {
                val ctx = LocalContext.current
                val mapMeta = remember { OfflineMapStore.loadMeta(ctx) }
                Chip(
                    onClick = onOpenMap,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    colors = ChipDefaults.gradientBackgroundChipColors(
                        startBackgroundColor = Color(0xFF0E3A54),
                        endBackgroundColor = Color(0xFF0B2538)
                    ),
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Map,
                            contentDescription = "Offline Map",
                            tint = SomaColors.Cyan,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    label = {
                        Text(
                            text = "Offline GPS Map",
                            color = SomaColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (mapMeta != null) "${mapMeta.tileCount} tiles • Phone-free" else "GPS • Sync tiles on phone",
                            color = SomaColors.Cyan.copy(alpha = 0.85f),
                            fontSize = 11.sp
                        )
                    }
                )
            }

            // 7. Compact Status Footer (Ping Phone button removed per user request)
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                ) {
                    Text(
                        text = statusMessage,
                        color = SomaColors.TextSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                    Text(
                        text = lastSyncInfo,
                        color = SomaColors.TextMuted,
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricMiniBadge(label: String, value: String, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            color = SomaColors.TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = value,
            color = accent,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
private fun ZoneCircularGauge(label: String, minutes: Int, goal: Int, color: Color) {
    val targetFraction = (minutes.toFloat() / goal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = if (minutes > 0) targetFraction.coerceAtLeast(0.04f) else 0f,
        animationSpec = tween(400, easing = FastOutSlowInEasing),
        label = "zoneCircularBar"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier.size(64.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                progress = animatedFraction,
                modifier = Modifier.fillMaxSize(),
                startAngle = 270f,
                endAngle = 270f,
                indicatorColor = color,
                trackColor = SomaColors.SurfaceElevated,
                strokeWidth = 5.5.dp
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$minutes",
                    color = SomaColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Text(
                    text = "min",
                    color = SomaColors.TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Text(
            text = label,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun rememberCurrentClockText(tickKey: Any?): String {
    val context = LocalContext.current
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    return remember(tickKey, is24Hour) {
        val pattern = if (is24Hour) "HH:mm" else "h:mm"
        SimpleDateFormat(pattern, Locale.getDefault()).format(Date())
    }
}

@Composable
internal fun ActiveWorkoutScreen(
    bio: BiometricsUiState,
    onOpenMap: () -> Unit,
    onSwitchToDance: () -> Unit = {},
    onStartHrr: () -> Unit,
    onStopNow: () -> Unit
) {
    val activeZoneColor by animateColorAsState(
        targetValue = zoneColor(bio.currentZone),
        animationSpec = tween(350),
        label = "workoutZoneColor"
    )
    val hrFraction by animateFloatAsState(
        targetValue = if (bio.currentHr > 0) (bio.currentHr.toFloat() / bio.weekly.maxHr.toFloat()).coerceIn(0.12f, 1f) else 0.08f,
        animationSpec = tween(300),
        label = "hrRingProgress"
    )
    val clockText = rememberCurrentClockText(bio.elapsedSeconds)
    val totalActiveSec = (bio.sessionZone2Sec + bio.sessionZone3Sec + bio.sessionVigorousSec).coerceAtLeast(1)
    val ringDenomSec = maxOf(bio.elapsedSeconds, totalActiveSec, 60).toFloat()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SomaColors.Background),
        contentAlignment = Alignment.Center
    ) {
        // Outer Zone-Colored Bezel Ring
        CircularProgressIndicator(
            progress = hrFraction,
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp),
            startAngle = 270f,
            endAngle = 270f,
            indicatorColor = activeZoneColor,
            trackColor = Color(0xFF151C28),
            strokeWidth = 4.dp
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 10.dp, bottom = 24.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top: Crisp Watch Clock + Large Run Timer
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (bio.wasAutoStarted) "$clockText • AUTO" else clockText,
                    color = SomaColors.TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Normal,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Text(
                    text = formatDuration(bio.elapsedSeconds),
                    color = SomaColors.TextPrimary,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }

            // Middle: Giant Open-Weight BPM + Zone + Color-coded HRV + 3 Circular Zone Rings
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = if (bio.currentHr > 0) "${bio.currentHr}" else "--",
                        color = SomaColors.TextPrimary,
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = if (bio.currentZone in 1..5) "Z${bio.currentZone}" else "BPM",
                            color = activeZoneColor,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = bio.currentHrvMs?.let { "${it}ms" } ?: "HRV --",
                            color = SomaTierColors.forHrv(bio.currentHrvMs, isSleep = false),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }

                // 3 Circular Zone Progress Rings (Z2, Z3, Z4+)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WorkoutZoneRing(
                        label = "Z2",
                        seconds = bio.sessionZone2Sec,
                        fraction = (bio.sessionZone2Sec / ringDenomSec).coerceIn(0f, 1f),
                        color = SomaColors.Emerald
                    )
                    WorkoutZoneRing(
                        label = "Z3",
                        seconds = bio.sessionZone3Sec,
                        fraction = (bio.sessionZone3Sec / ringDenomSec).coerceIn(0f, 1f),
                        color = SomaColors.Amber
                    )
                    WorkoutZoneRing(
                        label = "Z4+",
                        seconds = bio.sessionVigorousSec,
                        fraction = (bio.sessionVigorousSec / ringDenomSec).coerceIn(0f, 1f),
                        color = SomaColors.Coral
                    )
                }

                // Color-coded Recovery Kinetics or Session + 7d Load status line
                if (bio.latestBout != null && bio.sessionRecoveryBouts.isNotEmpty()) {
                    val b = bio.latestBout
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "τ ${b.tauSec}s",
                            color = SomaTierColors.forTau(b.tauSec),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                        Text("•", color = SomaColors.TextMuted, fontSize = 12.sp)
                        Text(
                            text = "eHRR -${b.projectedHrr60}",
                            color = SomaTierColors.forHrr60(b.projectedHrr60),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                } else {
                    Text(
                        text = "+${bio.sessionCardioLoadMin} load • 7d ${bio.weekly.cardioLoadMinutes}",
                        color = SomaColors.Cyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }

            // Bottom: Compact controls tucked safely inside the round watch lower chord!
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SomaColors.EmeraldContainer)
                        .clickable { onStartHrr() }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "HRR",
                        color = SomaColors.Emerald,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Box(
                    modifier = Modifier
                        .size(23.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0E3A54))
                        .clickable { onOpenMap() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Map,
                        contentDescription = "Offline Map",
                        tint = SomaColors.Cyan,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(23.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF2E1233))
                        .clickable { onSwitchToDance() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = "Dance Mode",
                        tint = Color(0xFFEC4899),
                        modifier = Modifier.size(13.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF3A121D))
                        .clickable { onStopNow() }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "End",
                        color = SomaColors.Coral,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkoutZoneRing(
    label: String,
    seconds: Int,
    fraction: Float,
    color: Color
) {
    val hasAny = seconds > 0
    val displayText = when {
        seconds <= 0 -> "0"
        seconds < 60 -> "<1"
        else -> "${(seconds / 60.0).roundToInt()}"
    }
    val animatedProgress by animateFloatAsState(
        targetValue = if (hasAny) fraction.coerceAtLeast(0.08f) else 0f,
        animationSpec = tween(350, easing = FastOutSlowInEasing),
        label = "workoutZoneRing_$label"
    )
    Box(
        modifier = Modifier.size(47.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            progress = animatedProgress,
            modifier = Modifier.fillMaxSize(),
            startAngle = 270f,
            endAngle = 270f,
            indicatorColor = color,
            trackColor = Color(0xFF1F2937),
            strokeWidth = 4.dp
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = displayText,
                color = SomaColors.TextPrimary,
                fontSize = if (displayText.length >= 2) 17.sp else 19.sp,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Text(
                text = label,
                color = color,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun HeartRateSparkline(
    samples: List<Int>,
    maxHr: Int,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val minVal = 60f
        val maxVal = maxHr.toFloat().coerceAtLeast(170f)
        val range = (maxVal - minVal).coerceAtLeast(1f)

        // Draw shaded Zone 2 band (60%–70% Max HR)
        val z2Low = maxHr * 0.60f
        val z2High = maxHr * 0.70f
        val yTop = h - ((z2High - minVal) / range).coerceIn(0f, 1f) * h
        val yBot = h - ((z2Low - minVal) / range).coerceIn(0f, 1f) * h
        drawRect(
            color = SomaColors.Emerald.copy(alpha = 0.16f),
            topLeft = Offset(0f, yTop),
            size = Size(w, (yBot - yTop).coerceAtLeast(2f))
        )

        if (samples.size < 2) return@Canvas
        val path = Path()
        val stepX = w / (samples.size - 1).coerceAtLeast(1)
        samples.forEachIndexed { idx, bpm ->
            val x = idx * stepX
            val y = h - ((bpm.toFloat() - minVal) / range).coerceIn(0f, 1f) * h
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
internal fun HrrRecoveryScreen(
    bio: BiometricsUiState,
    onFinishEarly: () -> Unit
) {
    val progress by animateFloatAsState(
        targetValue = (bio.recoveryElapsedSec / 120f).coerceIn(0f, 1f),
        animationSpec = tween(250),
        label = "hrrProgress"
    )
    val liveDrop = if (bio.recoveryStartHr > 0 && bio.currentHr > 0) {
        (bio.recoveryStartHr - bio.currentHr).coerceAtLeast(0)
    } else {
        0
    }
    val clockText = rememberCurrentClockText(bio.recoveryElapsedSec)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(listOf(Color(0xFF07231E), SomaColors.Background))
            ),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            progress = progress,
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
            startAngle = 270f,
            endAngle = 270f,
            indicatorColor = SomaColors.Emerald,
            trackColor = Color(0xFF162C27),
            strokeWidth = 5.dp
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            Text(
                text = clockText,
                color = SomaColors.TextSecondary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Normal,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Text(
                text = "COOLDOWN • HRR",
                color = SomaColors.Emerald,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.8.sp
            )
            Text(
                text = "-$liveDrop BPM",
                color = SomaColors.TextPrimary,
                fontSize = 36.sp,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Text(
                text = "${bio.recoveryStartHr} → ${bio.currentHr} • ${formatDuration(bio.recoveryElapsedSec)}",
                color = SomaColors.TextSecondary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Normal,
                textAlign = TextAlign.Center,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            bio.hrr1Drop?.let { d1 ->
                Text(
                    text = "HRR-1: -$d1 BPM ✓",
                    color = SomaColors.Cyan,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Button(
                onClick = onFinishEarly,
                modifier = Modifier.size(44.dp),
                colors = ButtonDefaults.buttonColors(backgroundColor = SomaColors.SurfaceElevated)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Finish",
                    tint = SomaColors.Emerald,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun WorkoutSummaryScreen(
    bio: BiometricsUiState,
    onClose: () -> Unit
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(SomaColors.Background),
            state = listState,
            contentPadding = PaddingValues(top = 34.dp, bottom = 36.dp, start = 14.dp, end = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = "WORKOUT SUMMARY",
                    color = SomaColors.Emerald,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp
                )
            }
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SomaColors.Surface)
                        .border(1.dp, SomaColors.Border, RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Duration: ${formatDuration(bio.elapsedSeconds)}",
                        color = SomaColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = "Blueprint Load: +${bio.sessionCardioLoadMin} eq.min",
                        color = SomaColors.Cyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = "Avg / Peak HR: ${bio.avgHr} / ${bio.peakHr} BPM",
                        color = SomaColors.TextSecondary,
                        fontSize = 13.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = "Aero Z2-3: +${formatZoneDuration(bio.sessionAerobicSec)} • HIIT: +${formatZoneDuration(bio.sessionVigorousSec)}",
                        color = SomaColors.Emerald,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = "Z2 ${formatZoneDuration(bio.sessionZone2Sec)} • Z3 ${formatZoneDuration(bio.sessionZone3Sec)} • Z1 ${formatZoneDuration(bio.sessionZone1Sec)}",
                        color = SomaColors.Amber,
                        fontSize = 12.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    bio.currentHrvMs?.let { hrv ->
                        Text(
                            text = "HRV: ${hrv}ms",
                            color = SomaColors.Cyan,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (bio.hrr1Drop != null || bio.hrr2Drop != null) {
                        Text(
                            text = "HRR-1: ${bio.hrr1Drop?.let { "-$it" } ?: "--"} • HRR-2: ${bio.hrr2Drop?.let { "-$it" } ?: "--"}",
                            color = SomaColors.Cyan,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            item {
                Button(
                    onClick = onClose,
                    modifier = Modifier.size(48.dp),
                    colors = ButtonDefaults.buttonColors(backgroundColor = SomaColors.Emerald)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Done",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OtaProgressOverlay(otaState: OtaUiState) {
    val animatedProgress by animateFloatAsState(
        targetValue = otaState.progress ?: 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "otaProgress"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF0A1929), SomaColors.Background)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        if (otaState.progress != null) {
            CircularProgressIndicator(
                progress = animatedProgress,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp),
                startAngle = 270f,
                endAngle = 270f,
                indicatorColor = SomaColors.Cyan,
                trackColor = Color(0xFF1E293B),
                strokeWidth = 5.dp
            )
        } else {
            CircularProgressIndicator(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp),
                indicatorColor = SomaColors.Cyan,
                trackColor = Color(0xFF1E293B),
                strokeWidth = 5.dp
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = SomaColors.Cyan,
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (otaState.progress != null) {
                Text(
                    text = "${(animatedProgress * 100).toInt()}%",
                    color = SomaColors.TextPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            } else {
                Text(
                    text = "OTA",
                    color = SomaColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.5.sp
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = otaState.bannerText ?: "Downloading update...",
                color = SomaColors.TextSecondary,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
            otaState.versionLabel?.let { ver ->
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = ver,
                    color = SomaColors.Cyan.copy(alpha = 0.85f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun VoiceRecordingView(
    seconds: Int,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val pulse = rememberInfiniteTransition(label = "recPulse")
    val ringAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ringAlpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF220A12), SomaColors.Background)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            progress = (seconds / 90f).coerceIn(0.03f, 1f),
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
            startAngle = 270f,
            endAngle = 270f,
            indicatorColor = SomaColors.Coral.copy(alpha = ringAlpha),
            trackColor = Color(0xFF2D141C),
            strokeWidth = 5.dp
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 20.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = null,
                tint = SomaColors.Coral.copy(alpha = ringAlpha),
                modifier = Modifier.size(26.dp)
            )
            Text(
                text = formatDuration(seconds),
                color = SomaColors.TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Text(
                text = "Speak your idea",
                color = SomaColors.TextSecondary,
                fontSize = 11.sp
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Button(
                    onClick = onCancel,
                    modifier = Modifier.size(50.dp),
                    colors = ButtonDefaults.buttonColors(backgroundColor = SomaColors.SurfaceElevated)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel",
                        tint = SomaColors.Coral,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.size(50.dp),
                    colors = ButtonDefaults.buttonColors(backgroundColor = SomaColors.Emerald)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Send to Gemini",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceConfirmView(
    promptText: String,
    onSend: () -> Unit,
    onCancel: () -> Unit
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    ScalingLazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SomaColors.Background),
        state = listState,
        contentPadding = PaddingValues(top = 34.dp, bottom = 28.dp, start = 16.dp, end = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = SomaColors.IndigoSoft,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "GEMINI AI",
                    color = SomaColors.IndigoSoft,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
            }
        }
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SomaColors.Surface)
                    .border(1.dp, SomaColors.Border, RoundedCornerShape(16.dp))
                    .padding(12.dp)
            ) {
                Text(
                    text = promptText,
                    color = SomaColors.TextPrimary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Button(
                    onClick = onCancel,
                    modifier = Modifier.size(48.dp),
                    colors = ButtonDefaults.buttonColors(backgroundColor = SomaColors.SurfaceElevated)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel",
                        tint = SomaColors.Coral,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Button(
                    onClick = onSend,
                    modifier = Modifier.size(48.dp),
                    colors = ButtonDefaults.buttonColors(backgroundColor = SomaColors.Emerald)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Create Issue",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

private fun formatDuration(totalSec: Int): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}

private fun formatCompactMinSec(totalSec: Int): String {
    val m = totalSec / 60
    val s = totalSec % 60
    return String.format(Locale.US, "%d:%02d", m, s)
}

private fun formatZoneDuration(totalSec: Int): String {
    if (totalSec <= 0) return "0m"
    val m = totalSec / 60
    val s = totalSec % 60
    return when {
        m == 0 -> "${s}s"
        s == 0 -> "${m}m"
        else -> "${m}m ${s}s"
    }
}

private fun triggerVibration(context: Context, ms: Long) {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        vm.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }
    vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
}

private fun checkOtaVersionAsync(context: Context) {
    kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
        checkOtaVersionSilently(context)
    }
}

private suspend fun checkOtaVersionSilently(context: Context) {
    runCatching {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        val versionCodeStr = BuildConfig.VERSION_CODE.toString()
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/check_ota_version", versionCodeStr.toByteArray(Charsets.UTF_8))
                .await()
        }
    }
}

private val voiceSendInFlight = AtomicBoolean(false)

/**
 * Resilient Dual-Path Voice Audio Sender (ZERO ChannelClient Error 15: TIMEOUT!):
 * - NEVER deletes [audioFile] on failure so the user can retry in 1 tap.
 * - Uses [voiceSendInFlight] atomic guard so concurrent/duplicate sends never happen.
 * - For <= 72 KB (~24s at 24kbps AAC): fast direct MessageClient path.
 * - For > 72 KB OR if MessageClient fails/times out: GMS DataClient Asset store-and-forward,
 *   which reliably wakes and delivers to OnePlus 15 even across Doze / brief BT drops.
 */
private suspend fun sendVoiceAudioToPhone(context: Context, audioFile: File) = withContext(Dispatchers.IO) {
    if (!voiceSendInFlight.compareAndSet(false, true)) return@withContext
    SomaWearState.markVoiceSending()
    SomaWearState.lastSentAudioPath = audioFile.absolutePath
    SomaWearState.refreshPendingAudio(context)
    try {
        if (!audioFile.exists() || audioFile.length() < 500) {
            SomaWearState.markVoiceFailed("Audio file missing")
            SomaWearState.updateStatus("Audio file missing")
            SomaWearState.refreshPendingAudio(context)
            return@withContext
        }
        val bytes = audioFile.readBytes()
        val sizeKb = (bytes.size / 1024).coerceAtLeast(1)
        SomaWearState.updateStatus("Sending $sizeKb KB to Gemini...")

        var sentViaFastMessage = false
        if (bytes.size <= 72_000) {
            runCatching {
                val nodes = Wearable.getNodeClient(context).connectedNodes.await()
                val target = nodes.firstOrNull()
                if (target != null) {
                    Wearable.getMessageClient(context)
                        .sendMessage(target.id, "/soma/voice_audio_bytes", bytes)
                        .await()
                    sentViaFastMessage = true
                }
            }
        }

        if (!sentViaFastMessage) {
            // Store-and-forward Asset via DataClient — resilient to Doze & BT hiccups!
            val asset = Asset.createFromBytes(bytes)
            val request = PutDataMapRequest.create("/soma/voice_asset").apply {
                dataMap.putAsset("audio", asset)
                dataMap.putLong("ts", System.currentTimeMillis())
                dataMap.putString("fileName", audioFile.name)
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(request).await()
        }

        SomaWearState.markVoiceTranscribing()
        SomaWearState.updateStatus("Transcribing with Gemini...")
    } catch (e: Exception) {
        // File stays safely in filesDir/pending_voice/ for 1-tap retry!
        SomaWearState.markVoiceFailed("Send failed • Tap to retry")
        SomaWearState.updateStatus("Send failed • Tap Retry Voice")
        SomaWearState.refreshPendingAudio(context)
    } finally {
        voiceSendInFlight.set(false)
    }
}

private suspend fun sendVoicePromptToPhone(context: Context, prompt: String) {
    try {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        if (nodes.isEmpty()) {
            SomaWearState.updateStatus("Phone not found")
            return
        }
        SomaWearState.updateStatus("Creating issue...")
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/voice_prompt", prompt.toByteArray(Charsets.UTF_8))
                .await()
        }
    } catch (e: Exception) {
        SomaWearState.updateStatus("Error: ${e.localizedMessage}")
    }
}

private suspend fun requestOtaDownloadFromPhone(context: Context) {
    try {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        if (nodes.isEmpty()) {
            SomaWearState.finishOtaMessage("Phone not connected")
            return
        }
        SomaWearState.startOtaIndeterminate("Requesting update...")
        val versionCodeStr = BuildConfig.VERSION_CODE.toString()
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/request_ota", versionCodeStr.toByteArray(Charsets.UTF_8))
                .await()
        }
    } catch (e: Exception) {
        SomaWearState.finishOtaMessage("Error: ${e.localizedMessage}")
    }
}
