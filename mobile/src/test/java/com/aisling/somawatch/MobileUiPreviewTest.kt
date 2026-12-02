package com.aisling.somawatch

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Headless JVM visual screenshot renderer for Phone Companion cards (412dp width).
 * Outputs PNGs into `mobile/build/ui_previews/` for automated multimodal visual inspection.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h1100dp-xhdpi")
class MobileUiPreviewTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun renderRecoveryAndSleepDynamics() {
        val now = System.currentTimeMillis()
        val sleepStart = now - 8 * 3600_000L
        val hrSeries = listOf(
            SleepHrPoint(0, 62), SleepHrPoint(30, 56), SleepHrPoint(60, 52),
            SleepHrPoint(90, 50), SleepHrPoint(120, 48), SleepHrPoint(150, 47),
            SleepHrPoint(180, 49), SleepHrPoint(210, 51), SleepHrPoint(240, 49),
            SleepHrPoint(270, 52), SleepHrPoint(300, 50), SleepHrPoint(330, 53),
            SleepHrPoint(360, 51), SleepHrPoint(390, 54), SleepHrPoint(420, 58)
        )
        val hrvSeries = listOf(
            SleepHrvPoint(15, 52), SleepHrvPoint(45, 58), SleepHrvPoint(90, 64),
            SleepHrvPoint(135, 71), SleepHrvPoint(180, 68), SleepHrvPoint(240, 76),
            SleepHrvPoint(300, 84), SleepHrvPoint(350, 88), SleepHrvPoint(400, 79)
        )
        val analysis = SleepDynamicsAnalyzer.analyze(440, hrSeries, hrvSeries)
        val sampleNight = SleepNightDetail(
            startMs = sleepStart,
            endMs = sleepStart + 440 * 60_000L,
            durationMin = 440,
            avgHr = 52,
            minHr = 47,
            avgHrvMs = 71,
            deepMin = 85,
            remMin = 105,
            lightMin = 230,
            awakeMin = 20,
            hrSeries = hrSeries,
            hrvSeries = hrvSeries,
            analysis = analysis
        )
        val sampleBouts = listOf(
            RecoveryBoutRecord(now - 3600_000L, 155, 114, 41, 60, 39, 51, 41, "measured_60s", "passive", "intra_workout"),
            RecoveryBoutRecord(now - 86_400_000L, 148, 115, 33, 45, 44, 44, 36, "extrapolated_t30", "active", "intra_workout"),
            RecoveryBoutRecord(now - 172_800_000L, 160, 128, 32, 42, 58, 38, 29, "extrapolated_t30", "passive", "daily"),
            RecoveryBoutRecord(now - 259_200_000L, 152, 131, 21, 35, 76, 31, 22, "extrapolated_t30", "passive", "daily")
        )
        val sampleAgg = RecoveryAggregate(
            avgTau7d = 54,
            avgEhrr7d = 32,
            avgTau30d = 58,
            avgEhrr30d = 30,
            latestHrr1 = 41,
            count7d = 4,
            count30d = 12,
            recentBouts = sampleBouts
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF070B14))
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    RecoveryKineticsCard(aggregate = sampleAgg, initialExpanded = true)
                    OvernightSleepDynamicsCard(nights = listOf(sampleNight))
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(600L)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val rootView = composeRule.activity.findViewById<android.view.View>(android.R.id.content)
        val w = rootView.width.coerceAtLeast(824)
        val h = rootView.height.coerceAtLeast(2200)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        rootView.draw(Canvas(bmp))

        val dir = File("build/ui_previews").apply { mkdirs() }
        File(dir, "mobile_recovery_and_sleep.png").outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
