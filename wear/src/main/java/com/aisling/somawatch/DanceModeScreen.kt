package com.aisling.somawatch

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.GraphicEq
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
import kotlin.math.roundToInt

/**
 * Ambient OLED Dance Mode visual for club / DnB / party cardio sessions.
 *
 * Replaces dense numeric training stats with a soft, living multi-layer radial aura
 * that breathes smoothly in sync with your real heart rate and shifts color across cardio zones.
 * Displays understated HR + live music volume (dB) + elapsed time without harsh glare.
 */
@Composable
internal fun DanceModeScreen(
    bio: BiometricsUiState,
    noise: NoiseUiState,
    onSwitchToRunView: () -> Unit,
    onStartHrr: () -> Unit,
    onStopNow: () -> Unit
) {
    val primaryTarget = when (bio.currentZone) {
        1 -> Color(0xFF6366F1) // Deep Indigo
        2 -> Color(0xFF06B6D4) // Electric Cyan / Teal
        3 -> Color(0xFFF59E0B) // Warm Amber Glow
        4 -> Color(0xFFEC4899) // Neon Magenta
        5 -> Color(0xFFF43F5E) // Vivid Coral Rose
        else -> Color(0xFF8B5CF6) // Ambient Violet
    }
    val secondaryTarget = when (bio.currentZone) {
        1 -> Color(0xFF8B5CF6)
        2 -> Color(0xFF10B981)
        3 -> Color(0xFFEC4899)
        4 -> Color(0xFF8B5CF6)
        5 -> Color(0xFFF59E0B)
        else -> Color(0xFF38BDF8)
    }

    val auraPrimary by animateColorAsState(
        targetValue = primaryTarget,
        animationSpec = tween(durationMillis = 900),
        label = "danceAuraPrimary"
    )
    val auraSecondary by animateColorAsState(
        targetValue = secondaryTarget,
        animationSpec = tween(durationMillis = 900),
        label = "danceAuraSecondary"
    )

    // Smoothly breathe in sync with real heart rate (or gentle 120 bpm rhythm if warming up)
    val beatMs = (60_000 / bio.currentHr.coerceIn(65, 185)).coerceIn(320, 920)
    val transition = rememberInfiniteTransition(label = "danceHeartbeatAura")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = beatMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dancePulsePhase"
    )
    val slowDrift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "danceSlowDrift"
    )

    val liveDb = bio.sessionLiveDb.takeIf { it > 0 } ?: noise.currentDb
    val dbTint = when {
        liveDb >= 98 -> Color(0xFFF43F5E) // Very loud club warning
        liveDb >= noise.thresholdDb -> Color(0xFFF59E0B) // Amber hearing awareness
        liveDb > 0 -> Color(0xFFCBD5E1).copy(alpha = 0.72f)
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
        // Layered soft radial OLED aura + subtle luminous heartbeat ring
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val maxR = size.minDimension * 0.5f

            // Outer ambient nebula glow (drifts gently)
            val driftOffset = Offset(
                x = cx + (slowDrift - 0.5f) * maxR * 0.16f,
                y = cy - (slowDrift - 0.5f) * maxR * 0.12f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraSecondary.copy(alpha = 0.24f + pulse * 0.10f),
                        auraPrimary.copy(alpha = 0.12f + pulse * 0.06f),
                        Color.Transparent
                    ),
                    center = driftOffset,
                    radius = maxR * (0.94f + pulse * 0.08f)
                ),
                radius = maxR,
                center = Offset(cx, cy)
            )

            // Core rhythmic aura synced to heartbeat
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraPrimary.copy(alpha = 0.34f + pulse * 0.16f),
                        auraSecondary.copy(alpha = 0.10f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = maxR * (0.58f + pulse * 0.16f)
                ),
                radius = maxR * 0.85f,
                center = Offset(cx, cy)
            )

            // Delicate outer breathing ring (softly outlines the watch bezel)
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        auraPrimary.copy(alpha = 0.55f + pulse * 0.25f),
                        auraSecondary.copy(alpha = 0.35f + pulse * 0.20f),
                        auraPrimary.copy(alpha = 0.55f + pulse * 0.25f)
                    )
                ),
                radius = maxR - 6.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = (3.5f + pulse * 2f).dp.toPx(), cap = StrokeCap.Round)
            )

            // Inner faint harmonic halo
            drawCircle(
                color = auraPrimary.copy(alpha = 0.16f + pulse * 0.12f),
                radius = maxR * (0.64f + pulse * 0.05f),
                center = Offset(cx, cy),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }

        // Understated, calm, non-distracting typography & subtle bottom pills
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 20.dp, bottom = 29.dp, start = 20.dp, end = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top whisper tag (DANCE + detected beat BPM when locked)
            val topTag = if (bio.detectedMusicBpm != null) {
                "DANCE • ${bio.detectedMusicBpm} BPM"
            } else {
                "DANCE"
            }
            Text(
                text = topTag,
                color = auraPrimary.copy(alpha = 0.82f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.8.sp
            )

            // Center minimal HR + sound volume + time
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (bio.currentHr > 0) "${bio.currentHr}" else "--",
                    color = Color(0xFFF8FAFC).copy(alpha = 0.84f),
                    fontSize = 58.sp,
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
                            color = Color.White.copy(alpha = 0.28f),
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = elapsedLabel,
                        color = Color(0xFFE2E8F0).copy(alpha = 0.62f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }

            // Low-glare bottom controls safely tucked inside the round bezel
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable { onSwitchToRunView() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                            contentDescription = "Switch to Run stats",
                            tint = Color.White.copy(alpha = 0.68f),
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Stats",
                            color = Color.White.copy(alpha = 0.68f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF0B3831).copy(alpha = 0.72f))
                        .clickable { onStartHrr() }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "HRR",
                        color = Color(0xFF10B981).copy(alpha = 0.85f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF3A121D).copy(alpha = 0.72f))
                        .clickable { onStopNow() }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "End",
                        color = Color(0xFFF43F5E).copy(alpha = 0.85f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
