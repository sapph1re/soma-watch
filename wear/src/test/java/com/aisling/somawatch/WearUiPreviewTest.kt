package com.aisling.somawatch

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.wear.compose.material.MaterialTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Headless JVM visual screenshot renderer for Galaxy Watch 8 (450x450 round display).
 * Outputs circular-bezel-masked PNGs into `wear/build/ui_previews/` so agents (local & cloud)
 * can visually inspect every screen with multimodal vision before pushing OTA updates.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w225dp-h225dp-notlong-round-watch-xhdpi")
class WearUiPreviewTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val sampleBouts = listOf(
        RecoveryBout(System.currentTimeMillis() - 86_400_000L * 3, 152, 118, 34, 48, 52, 42, 33, "extrapolated_t30", "passive", "intra_workout"),
        RecoveryBout(System.currentTimeMillis() - 86_400_000L * 2, 160, 121, 39, 60, 41, 49, 39, "measured_60s", "passive", "intra_workout"),
        RecoveryBout(System.currentTimeMillis() - 86_400_000L * 1, 148, 115, 33, 45, 44, 44, 36, "extrapolated_t30", "active", "intra_workout"),
        RecoveryBout(System.currentTimeMillis() - 3_600_000L, 155, 114, 41, 60, 39, 51, 41, "measured_60s", "passive", "intra_workout")
    )

    private val sampleWeekly = WeeklyCardioStats(
        weekKey = "7D Rolling",
        zone2Seconds = 78 * 60L,
        zone3Seconds = 36 * 60L,
        vigorousSeconds = 24 * 60L,
        zone2GoalMin = 150,
        vigorousGoalMin = 75,
        maxHr = 185,
        lastHrr1 = 41,
        lastHrr2 = 58,
        lastTauSec = 39,
        lastProjectedHrr60 = 41,
        lastHrvMs = 46,
        avgTau7d = 44,
        avgEhrr7d = 37,
        boutsCount7d = 4,
        recentBouts = sampleBouts
    )

    private val sampleBio = BiometricsUiState(
        currentHr = 138,
        currentZone = 2,
        currentHrvMs = 38,
        hrvSource = "IBI RMSSD",
        isSensorActive = true,
        phase = WorkoutPhase.ACTIVE,
        elapsedSeconds = 18 * 60 + 42,
        peakHr = 162,
        avgHr = 139,
        sessionZone1Sec = 120,
        sessionZone2Sec = 680,
        sessionZone3Sec = 240,
        sessionVigorousSec = 42,
        recoveryStartHr = 156,
        recoveryElapsedSec = 64,
        hrr1Drop = 38,
        latestBout = sampleBouts.last(),
        sessionRecoveryBouts = sampleBouts.takeLast(2),
        autoDetectEnabled = true,
        wasAutoStarted = true,
        weekly = sampleWeekly
    )

    @Test
    fun renderActiveWorkoutScreen() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                ActiveWorkoutScreen(bio = sampleBio)
            }
        }
        saveRoundPreview("wear_active_workout.png")
    }

    @Test
    fun renderWorkoutControlsPage() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                WorkoutControlsPage(
                    bio = sampleBio.copy(activityType = CardioActivityType.DANCE),
                    onSwitchActivity = {},
                    onStartHrr = {},
                    onToggleLock = {},
                    onRequestFinish = {}
                )
            }
        }
        saveRoundPreview("wear_workout_controls.png")
    }

    @Test
    fun renderHrrRecoveryScreen() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                HrrRecoveryScreen(
                    bio = sampleBio.copy(phase = WorkoutPhase.HRR_RECOVERY, currentHr = 118),
                    onFinishEarly = {}
                )
            }
        }
        saveRoundPreview("wear_hrr_recovery.png")
    }

    @Test
    fun renderDashboardScreen() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                MainDashboardView(
                    bio = sampleBio.copy(phase = WorkoutPhase.IDLE, currentHr = 62, currentZone = 1, currentHrvMs = 58),
                    noise = NoiseUiState(currentDb = 54, peakDbToday = 78, thresholdDb = 85, isMonitoring = true),
                    statusMessage = "Ready",
                    lastSyncInfo = "Synced 2m ago",
                    otaState = OtaUiState(),
                    availableUpdate = null,
                    pendingAudioCount = 0,
                    voiceSendStatus = VoiceSendStatus.IDLE,
                    voiceErrorText = null,
                    onRetryPendingAudio = {},
                    onDiscardPendingAudio = {},
                    onToggleAutoDetect = {},
                    onStartWorkout = {},
                    onDismissAutoWorkout = {},
                    onToggleNoiseMonitor = {},
                    onMeasureNoiseOnce = {},
                    onStartVoice = {},
                    onOpenMap = {},
                    onOpenRecoveryHistory = {},
                    onInstallOta = {},
                    onCheckOtaManual = {},
                    onDismissBanner = {}
                )
            }
        }
        saveRoundPreview("wear_dashboard.png")
    }

    @Test
    fun renderRecoveryHistoryScreen() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                RecoveryHistoryScreen(
                    weekly = sampleWeekly,
                    onBack = {}
                )
            }
        }
        saveRoundPreview("wear_recovery_history.png")
    }

    @Test
    fun renderDanceModeScreen() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                DanceModeScreen(
                    bio = sampleBio.copy(
                        currentHr = 154,
                        currentZone = 4,
                        elapsedSeconds = 42 * 60 + 15,
                        activityType = CardioActivityType.DANCE,
                        sessionLiveDb = 96,
                        detectedMusicBpm = 174
                    ),
                    noise = NoiseUiState(currentDb = 96, peakDbToday = 102, thresholdDb = 85, isMonitoring = true),
                    isAmbient = false,
                    previewPhaseOverride = 0.15f // Primary systolic peak flare!
                )
            }
        }
        saveRoundPreview("wear_dance_mode.png")
    }

    @Test
    fun renderDanceModeAmbientScreen() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                DanceModeScreen(
                    bio = sampleBio.copy(
                        currentHr = 154,
                        currentZone = 4,
                        elapsedSeconds = 42 * 60 + 15,
                        activityType = CardioActivityType.DANCE,
                        sessionLiveDb = 96
                    ),
                    noise = NoiseUiState(currentDb = 96, peakDbToday = 102, thresholdDb = 85, isMonitoring = true),
                    isAmbient = true
                )
            }
        }
        saveRoundPreview("wear_dance_ambient.png")
    }

    @Test
    fun renderGestureLabScreen() {
        val sampleGestures = listOf(
            CustomGesture("double_twist", "Double Twist", GestureAction.TEST_HAPTIC, List(5) { FloatArray(192) }, 0.34f),
            CustomGesture("wrist_flick", "Wrist Flick", GestureAction.TOGGLE_DANCE, List(5) { FloatArray(192) }, 0.39f)
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                GestureLabScreen(
                    state = GestureEngineUiState(
                        gestures = sampleGestures,
                        bgMode = GestureBgMode.WAKE_WINDOW,
                        sensitivity = GestureSensitivity.BALANCED,
                        isListening = true,
                        isTestModeActive = true,
                        liveEnergy = 0.62f,
                        lastMatch = GestureMatchResult("double_twist", "Double Twist", GestureAction.TEST_HAPTIC, 0.36f, 0.58f, 91, true)
                    ),
                    onToggleTestMode = {},
                    onCycleBgMode = {},
                    onCycleSensitivity = {},
                    onStartRecord = {},
                    onFinishRecordEarly = {},
                    onCancelRecord = {},
                    onCycleAction = {},
                    onAddGesture = {},
                    onBack = {}
                )
            }
        }
        saveRoundPreview("wear_gesture_lab.png")
    }

    @Test
    fun renderGestureRecordingScreen() {
        val sampleGestures = listOf(
            CustomGesture("double_twist", "Double Twist", GestureAction.TEST_HAPTIC, emptyList(), 0.45f)
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme {
                GestureLabScreen(
                    state = GestureEngineUiState(
                        gestures = sampleGestures,
                        recordingGestureId = "double_twist",
                        recordingTakeCount = 3,
                        recordingTargetTakes = 5,
                        isCapturingStroke = true,
                        liveEnergy = 0.78f
                    ),
                    onToggleTestMode = {},
                    onCycleBgMode = {},
                    onCycleSensitivity = {},
                    onStartRecord = {},
                    onFinishRecordEarly = {},
                    onCancelRecord = {},
                    onCycleAction = {},
                    onAddGesture = {},
                    onBack = {}
                )
            }
        }
        saveRoundPreview("wear_gesture_recording.png")
    }

    private fun saveRoundPreview(fileName: String) {
        composeRule.mainClock.advanceTimeBy(600L)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val rootView = composeRule.activity.findViewById<android.view.View>(android.R.id.content)
        val w = rootView.width.coerceAtLeast(450)
        val h = rootView.height.coerceAtLeast(450)
        val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        rootView.draw(Canvas(raw))

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // Dark gray outer frame so round bezel clipping is unmistakably visible
        canvas.drawColor(Color.parseColor("#2A2F3A"))
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) / 2f - 2f
        val clipPath = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawBitmap(raw, 0f, 0f, null)
        canvas.restore()
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.parseColor("#64748B")
        }
        canvas.drawCircle(cx, cy, r, borderPaint)

        val dir = File("build/ui_previews").apply { mkdirs() }
        val file = File(dir, fileName)
        file.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
