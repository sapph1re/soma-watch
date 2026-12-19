package com.aisling.somawatch

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stylized lub-dub cardiac envelope over normalized phase [0..1):
 *   0.00 -> 0.00
 *   0.15 -> 1.00 (primary systolic flare)
 *   0.32 -> 0.15 (dicrotic trough)
 *   0.46 -> 0.55 (secondary dub echo)
 *   0.72 -> 0.00 (velvet diastole rest)
 *   1.00 -> 0.00
 */
internal fun evaluateLubDubPulse(phase: Float): Float {
    val p = ((phase % 1f) + 1f) % 1f
    fun smoothStep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }
    return when {
        p < 0.15f -> smoothStep(p / 0.15f)
        p < 0.32f -> 1f - 0.85f * smoothStep((p - 0.15f) / 0.17f)
        p < 0.46f -> 0.15f + 0.40f * smoothStep((p - 0.32f) / 0.14f)
        p < 0.72f -> 0.55f * (1f - smoothStep((p - 0.46f) / 0.26f))
        else -> 0f
    }
}

/**
 * Concept A — "Eclipse Corona" (Selected & spec-tuned with GPT-6 Astra).
 *
 * Full-bleed dark OLED ambient jewelry visual for club / DnB cardio sessions:
 * - Opposing dual aurora petals orbiting slowly every 14 seconds around the outer rim.
 * - Obsidian velvet core (125px scaled radius) keeping digits calm & crisp without additive glare.
 * - Geometric expanding luminous corona ring (196->204 px, stroke 5->11 px, alpha 0.30->0.72)
 *   pulsing with a stylized lub-dub heartbeat envelope synced to real HR.
 * - Steady, non-pulsing off-white typography (0.88 alpha) + amber dB hearing awareness.
 * - Zero cluttered bottom buttons (controls live on Swipe-Right page, Map on Swipe-Left page).
 * - Static burn-in-safe dim face when Wear OS enters Ambient Mode so Dance never minimizes!
 */
@Composable
internal fun DanceModeScreen(
    bio: BiometricsUiState,
    noise: NoiseUiState,
    isAmbient: Boolean = false,
    isTouchLocked: Boolean = false,
    previewPhaseOverride: Float? = null
) {
    // Zone-adaptive dual petal hues (default high-energy Z4–5: magenta #D95098 opposite cyan #23BFCB)
    val petalPrimaryTarget = when (bio.currentZone) {
        1 -> Color(0xFF6366F1) // Deep Indigo
        2 -> Color(0xFF23BFCB) // Bioluminescent Cyan
        3 -> Color(0xFFF59E0B) // Warm Amber
        4 -> Color(0xFFD95098) // Club Magenta
        5 -> Color(0xFFF43F5E) // Vivid Rose
        else -> Color(0xFFA855F7) // Ambient Violet
    }
    val petalOppositeTarget = when (bio.currentZone) {
        1 -> Color(0xFF23BFCB)
        2 -> Color(0xFF10B981)
        3 -> Color(0xFFD95098)
        4 -> Color(0xFF23BFCB)
        5 -> Color(0xFFF59E0B)
        else -> Color(0xFF23BFCB)
    }

    val petalPrimary by animateColorAsState(
        targetValue = petalPrimaryTarget,
        animationSpec = tween(durationMillis = 850),
        label = "eclipsePrimary"
    )
    val petalOpposite by animateColorAsState(
        targetValue = petalOppositeTarget,
        animationSpec = tween(durationMillis = 850),
        label = "eclipseOpposite"
    )

    val beatPeriodMs = (60_000 / bio.currentHr.coerceIn(60, 190)).coerceIn(315, 1000)
    val transition = rememberInfiniteTransition(label = "eclipseCorona")
    val rawBeatPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = beatPeriodMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "lubDubPhase"
    )
    val orbitAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "auroraOrbit"
    )

    val pulse = if (isAmbient) {
        0f
    } else {
        evaluateLubDubPulse(previewPhaseOverride ?: rawBeatPhase)
    }

    val liveDb = bio.sessionLiveDb.takeIf { it > 0 } ?: noise.currentDb
    val dbTint = when {
        isAmbient -> Color(0xFF94A3B8).copy(alpha = 0.55f)
        liveDb >= 98 -> Color(0xFFF43F5E).copy(alpha = 0.86f)
        liveDb >= noise.thresholdDb -> Color(0xFFF59E0B).copy(alpha = 0.82f)
        liveDb > 0 -> Color(0xFFE2E8F0).copy(alpha = 0.72f)
        else -> Color(0xFF94A3B8).copy(alpha = 0.55f)
    }

    val elapsedMin = bio.elapsedSeconds / 60
    val elapsedLabel = if (elapsedMin >= 60) {
        "${elapsedMin / 60}h ${elapsedMin % 60}m"
    } else {
        "${elapsedMin}m"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val scale = size.minDimension / 450f

            if (isAmbient) {
                // Static burn-in-safe dim ambient ring (zero animation, stays on app!)
                drawCircle(
                    color = petalPrimary.copy(alpha = 0.28f),
                    radius = 200f * scale,
                    center = Offset(cx, cy),
                    style = Stroke(width = 3.5f * scale)
                )
                return@Canvas
            }

            // 1. Two opposing peripheral aurora petals orbiting once every 14s (alpha 0.12 -> 0.32)
            val petalAlpha = 0.14f + 0.20f * pulse
            val petalDist = 146f * scale
            val petalRadius = (168f + 26f * pulse) * scale
            val a1 = orbitAngle
            val a2 = orbitAngle + PI.toFloat()

            val p1 = Offset(cx + cos(a1) * petalDist, cy + sin(a1) * petalDist)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        petalPrimary.copy(alpha = petalAlpha * 1.35f),
                        petalPrimary.copy(alpha = petalAlpha * 0.45f),
                        Color.Transparent
                    ),
                    center = p1,
                    radius = petalRadius
                ),
                radius = petalRadius,
                center = p1
            )

            val p2 = Offset(cx + cos(a2) * petalDist, cy + sin(a2) * petalDist)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        petalOpposite.copy(alpha = petalAlpha * 1.25f),
                        petalOpposite.copy(alpha = petalAlpha * 0.40f),
                        Color.Transparent
                    ),
                    center = p2,
                    radius = petalRadius
                ),
                radius = petalRadius,
                center = p2
            )

            // 2. Obsidian velvet center mask (125px scaled radius kept nearly pure black)
            val coreMaskR = 146f * scale
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to Color(0xF2030206),
                    0.78f to Color(0xCC030206),
                    1.0f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = coreMaskR
                ),
                radius = coreMaskR,
                center = Offset(cx, cy)
            )

            // 3. Geometric expanding lub-dub luminous corona ring (radius 196->204px, stroke 5->11px, alpha 0.30->0.72)
            val ringRadius = (196f + 8f * pulse) * scale
            val ringStroke = (5f + 6f * pulse) * scale
            val ringAlpha = 0.30f + 0.42f * pulse

            // Soft outer halo behind the ring for velvety AMOLED depth
            drawCircle(
                color = petalPrimary.copy(alpha = ringAlpha * 0.28f),
                radius = ringRadius,
                center = Offset(cx, cy),
                style = Stroke(width = ringStroke * 2.1f)
            )
            // Crisp primary corona ring with opposing hue sweep
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        petalPrimary.copy(alpha = ringAlpha),
                        petalOpposite.copy(alpha = ringAlpha * 0.82f),
                        petalPrimary.copy(alpha = ringAlpha)
                    ),
                    center = Offset(cx, cy)
                ),
                radius = ringRadius,
                center = Offset(cx, cy),
                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
            )
        }

        // Steady, non-pulsing luxury typography (never flashes or jumps!)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 28.dp, bottom = 20.dp, start = 22.dp, end = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top whisper tag (or Touch Lock indicator)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isTouchLocked) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Locked",
                        tint = Color(0xFFF59E0B).copy(alpha = 0.8f),
                        modifier = Modifier.size(11.dp)
                    )
                }
                val topTag = when {
                    isTouchLocked -> "LOCKED • HOLD"
                    bio.detectedMusicBpm != null -> "DANCE • ${bio.detectedMusicBpm} BPM"
                    else -> "DANCE"
                }
                Text(
                    text = topTag,
                    color = if (isAmbient) {
                        Color.White.copy(alpha = 0.42f)
                    } else {
                        petalPrimary.copy(alpha = 0.80f)
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.6.sp
                )
            }

            // Center steady HR + dB + time
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (bio.currentHr > 0) "${bio.currentHr}" else "--",
                    color = Color(0xFFF8FAFC).copy(alpha = if (isAmbient) 0.50f else 0.88f),
                    fontSize = 62.sp,
                    fontWeight = FontWeight.Light,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (liveDb > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Sound level",
                                tint = dbTint,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "$liveDb dB",
                                color = dbTint,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                        Text(
                            text = "•",
                            color = Color.White.copy(alpha = 0.25f),
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = elapsedLabel,
                        color = Color(0xFFE2E8F0).copy(alpha = if (isAmbient) 0.40f else 0.68f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }

            // Subtle 3-dot pager indicator (Controls • Center • Map)
            if (!isAmbient) {
                WorkoutPagerDots(activePage = 1)
            } else {
                Box(modifier = Modifier.size(6.dp))
            }
        }
    }
}

@Composable
internal fun WorkoutPagerDots(activePage: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0..2) {
            val active = i == activePage
            Box(
                modifier = Modifier
                    .size(if (active) 5.dp else 3.5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (active) 0.65f else 0.22f))
            )
        }
    }
}
