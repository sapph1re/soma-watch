package com.aisling.somawatch

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Headless JVM visual screenshot renderer for all 4 redesigned Phone Companion tabs (412dp width).
 * Outputs PNGs into `mobile/build/ui_previews/` for mandatory multimodal visual inspection.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h920dp-xhdpi")
class MobileUiPreviewTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun sampleState(): SampleBundle {
        // Fixed midnight anchor (00:00) for realistic clock labels
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val sleepStart = cal.timeInMillis

        // Night 1: Realistic mid-night sustained HR elevation (00:15–02:55 elevated ~61 bpm, then drops to 48-50 bpm!)
        val hrSeries1 = listOf(
            SleepHrPoint(0, 56), SleepHrPoint(15, 62), SleepHrPoint(30, 64), SleepHrPoint(45, 63),
            SleepHrPoint(60, 61), SleepHrPoint(75, 62), SleepHrPoint(90, 60), SleepHrPoint(105, 63),
            SleepHrPoint(120, 61), SleepHrPoint(135, 59), SleepHrPoint(150, 60), SleepHrPoint(165, 58),
            SleepHrPoint(180, 52), SleepHrPoint(210, 50), SleepHrPoint(240, 48), SleepHrPoint(270, 47),
            SleepHrPoint(300, 49), SleepHrPoint(330, 48), SleepHrPoint(360, 50), SleepHrPoint(390, 51),
            SleepHrPoint(420, 54), SleepHrPoint(440, 57)
        )
        val hrvSeries1 = listOf(
            SleepHrvPoint(15, 42), SleepHrvPoint(45, 38), SleepHrvPoint(90, 44),
            SleepHrvPoint(135, 48), SleepHrvPoint(180, 64), SleepHrvPoint(240, 74),
            SleepHrvPoint(300, 82), SleepHrvPoint(350, 86), SleepHrvPoint(400, 78)
        )
        val analysis1 = SleepDynamicsAnalyzer.analyze(440, hrSeries1, hrvSeries1)
        val night1 = SleepNightDetail(
            startMs = sleepStart,
            endMs = sleepStart + 440 * 60_000L,
            durationMin = 440,
            avgHr = 55,
            minHr = 47,
            avgHrvMs = analysis1.hrvCleanAvgMs ?: 62,
            deepMin = 88,
            remMin = 104,
            lightMin = 226,
            awakeMin = 22,
            hrSeries = hrSeries1,
            hrvSeries = hrvSeries1,
            analysis = analysis1,
            source = "HC + Watch"
        )
        val night2 = night1.copy(
            startMs = sleepStart - 86_400_000L,
            endMs = sleepStart - 86_400_000L + 465 * 60_000L,
            durationMin = 465,
            avgHr = 50,
            minHr = 45,
            avgHrvMs = 76,
            source = "Soma Watch"
        )

        val now = System.currentTimeMillis()
        val bio = SyncedBiometricsSummary(
            timestamp = now - 3600_000L,
            durationSec = 2460,
            avgHr = 144,
            peakHr = 171,
            hrvMs = 64,
            hrr1 = 41,
            hrr2 = 58,
            sessionZ2Sec = 1520,
            sessionZ3Sec = 400,
            sessionVigSec = 540,
            weeklyZ2Min = 68,
            weeklyZ3Min = 24,
            weeklyZ2Goal = 150,
            weeklyVigMin = 22,
            weeklyVigGoal = 75,
            weeklyCardioLoadMin = 136,
            weeklyCardioLoadGoal = 150
        )
        val bouts = listOf(
            RecoveryBoutRecord(now - 3600_000L, 168, 127, 41, 60, 42, 48, 41, "measured_60s", "passive", "cooldown"),
            RecoveryBoutRecord(now - 86_400_000L, 152, 118, 34, 48, 46, 43, 37, "extrapolated_t30", "active", "intra_workout"),
            RecoveryBoutRecord(now - 172_800_000L, 160, 128, 32, 42, 58, 38, 29, "extrapolated_t30", "passive", "daily"),
            RecoveryBoutRecord(now - 259_200_000L, 150, 129, 21, 35, 74, 31, 22, "extrapolated_t30", "passive", "daily")
        )
        val agg = RecoveryAggregate(
            avgTau7d = 49,
            avgEhrr7d = 35,
            avgTau30d = 54,
            avgEhrr30d = 32,
            latestHrr1 = 41,
            count7d = 4,
            count30d = 14,
            recentBouts = bouts
        )
        val workouts = listOf(
            WorkoutRecord(now - 3600_000L, 3120, 151, 174, 64, 41, 58, 1280, 960, 720, activityType = "dance", avgDb = 95, peakDb = 103),
            WorkoutRecord(now - 2 * 86_400_000L, 1980, 138, 162, 59, 36, 51, 1380, 320, 280),
            WorkoutRecord(now - 4 * 86_400_000L, 2820, 149, 178, 70, 44, 62, 1620, 480, 720)
        )
        val dailyHrv = listOf(
            DailyHrvPoint("2026-12-05", 58, 42, 74, 18),
            DailyHrvPoint("2026-12-06", 64, 48, 82, 22),
            DailyHrvPoint("2026-12-07", 71, 52, 88, 24),
            DailyHrvPoint("2026-12-08", 69, 49, 85, 20),
            DailyHrvPoint("2026-12-09", 76, 56, 92, 25),
            DailyHrvPoint("2026-12-10", 72, 50, 89, 21),
            DailyHrvPoint("2026-12-11", 62, 38, 86, 19)
        )
        val logs = listOf(
            WatchLogEntry(now - 120_000L, "Night quiet mode OFF -> resuming daytime Auto-Cardio"),
            WatchLogEntry(now - 3600_000L, "Auto-Cardio START (HR 134, backdated 120s)"),
            WatchLogEntry(now - 6000_000L, "Auto-Cardio STOP (trimmed 300s idle tail)")
        )
        return SampleBundle(bio, listOf(night1, night2), agg, workouts, dailyHrv, logs)
    }

    private data class SampleBundle(
        val bio: SyncedBiometricsSummary,
        val nights: List<SleepNightDetail>,
        val agg: RecoveryAggregate,
        val workouts: List<WorkoutRecord>,
        val dailyHrv: List<DailyHrvPoint>,
        val logs: List<WatchLogEntry>
    )

    private fun renderTab(tab: CompanionTab, fileName: String) {
        val s = sampleState()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                SomaCompanionScaffold(
                    selectedTab = tab,
                    onSelectTab = {},
                    connectedWatch = "Galaxy Watch8 (RY2M)",
                    lastWatchMessage = "[09:51:12] Overnight Watch Sleep/HRV synced (28 windows)",
                    agentStatus = "Ready to create GitHub Issues",
                    otaStatus = "Latest: Soma Watch OTA #23 (v0.1.23-cloud)",
                    otaProgress = null,
                    latestRelease = null,
                    lastBio = s.bio,
                    dbStats = HealthDbStats(workoutCount = 14, sleepCount = 12, hrvDaysCount = 18, avgHrv7d = 68, avgHrv30d = 65),
                    sleepNights = s.nights,
                    recoveryAgg = s.agg,
                    recentWorkouts = s.workouts,
                    dailyHrvTrend = s.dailyHrv,
                    watchLogs = s.logs,
                    gestureConfig = MobileGestureConfig(
                        bgMode = "wake_window",
                        sensitivity = "balanced",
                        gestures = listOf(
                            MobileGestureItem("double_twist", "Double Twist", "test_haptic", 5, 0.34f),
                            MobileGestureItem("wrist_flick", "Wrist Flick", "toggle_dance", 5, 0.39f),
                            MobileGestureItem("bike_save", "Bike Knuckle Tap", "spotify_1", 0, 0.45f)
                        )
                    ),
                    gestureEvents = listOf(
                        MobileGestureEvent(System.currentTimeMillis() - 12_000L, "Double Twist", "test_haptic", true, 92, 0.36f, 0.58f),
                        MobileGestureEvent(System.currentTimeMillis() - 48_000L, "Wrist Flick", "toggle_dance", false, 54, 0.69f, 0.56f)
                    ),
                    hcStatus = "Synced 12 HC sleep nights (+ Soma Watch overnight BioActive curves)",
                    localApiUrl = null,
                    isBusy = false,
                    mapPackInfo = OfflineMapPackInfo(centerLat = 13.75, centerLon = 100.5, style = "voyager", tileCount = 142, sizeBytes = 2480_000, syncedAtMs = System.currentTimeMillis())
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(600L)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val rootView = composeRule.activity.findViewById<android.view.View>(android.R.id.content)
        val w = rootView.width.coerceAtLeast(824)
        val h = rootView.height.coerceAtLeast(1840)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        rootView.draw(Canvas(bmp))

        val dir = File("build/ui_previews").apply { mkdirs() }
        File(dir, fileName).outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun renderTodayTab() = renderTab(CompanionTab.TODAY, "mobile_tab_today.png")

    @Test
    fun renderSleepTab() = renderTab(CompanionTab.SLEEP, "mobile_tab_sleep.png")

    @Test
    fun renderCardioTab() = renderTab(CompanionTab.CARDIO, "mobile_tab_cardio.png")

    @Test
    fun renderStudioTab() = renderTab(CompanionTab.STUDIO, "mobile_tab_studio.png")

    @Test
    fun renderSleepTrimInline() {
        val s = sampleState()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(
                    modifier = Modifier
                        .background(Color(0xFF060A12))
                        .padding(18.dp)
                ) {
                    OvernightSleepDynamicsCard(
                        nights = s.nights,
                        onTrimNight = { _, _, _, _ -> },
                        initialTrimMode = true
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(600L)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val rootView = composeRule.activity.findViewById<android.view.View>(android.R.id.content)
        val w = rootView.width.coerceAtLeast(824)
        val h = rootView.height.coerceAtLeast(1840)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        rootView.draw(Canvas(bmp))

        val dir = File("build/ui_previews").apply { mkdirs() }
        File(dir, "mobile_sleep_trim_inline.png").outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
