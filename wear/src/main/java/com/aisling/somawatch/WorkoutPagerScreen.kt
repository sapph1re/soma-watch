package com.aisling.somawatch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import kotlinx.coroutines.launch

/**
 * Champion 3-page swipeable Wear OS Workout architecture (zero tiny buttons!):
 *  - Page 0 (Swipe Right -> Left): Big ~62dp 2x2 thumb-friendly Controls (Switch Run/Dance, HRR, Lock, Finish)
 *  - Page 1 (Center, default):     100% pure unobstructed Run Metrics OR Eclipse Corona Dance Aura
 *  - Page 2 (Swipe Left -> Right): Full-screen Offline GPS Map (follow-only by default for smooth swipe back)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ActiveWorkoutPagerScreen(
    bio: BiometricsUiState,
    noise: NoiseUiState,
    isAmbient: Boolean = false,
    ambientBurnInTick: Int = 0,
    onSwitchActivity: () -> Unit,
    onStartHrr: () -> Unit,
    onStopNow: () -> Unit,
    onUnlockHaptic: () -> Unit = {}
) {
    var isTouchLocked by remember { mutableStateOf(false) }
    var showConfirmFinish by remember { mutableStateOf(false) }
    val pagerState = rememberPagerState(initialPage = 1, pageCount = { 3 })
    val scope = rememberCoroutineScope()

    // In Ambient Mode, render pure dim center screen with minute-wise OLED burn-in pixel shift
    if (isAmbient) {
        val shiftX = when (ambientBurnInTick % 4) {
            0 -> (-2).dp
            1 -> 2.dp
            2 -> 2.dp
            else -> (-2).dp
        }
        val shiftY = when (ambientBurnInTick % 4) {
            0 -> (-2).dp
            1 -> (-2).dp
            2 -> 2.dp
            else -> 2.dp
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .offset(x = shiftX, y = shiftY)
        ) {
            if (bio.activityType == CardioActivityType.DANCE) {
                DanceModeScreen(bio = bio, noise = noise, isAmbient = true, isTouchLocked = isTouchLocked)
            } else {
                ActiveWorkoutScreen(bio = bio, isAmbient = true, isTouchLocked = isTouchLocked)
            }
        }
        return
    }

    if (showConfirmFinish) {
        ConfirmFinishScreen(
            activityLabel = bio.activityType.displayLabel,
            elapsedSec = bio.elapsedSeconds,
            onConfirmEnd = {
                showConfirmFinish = false
                onStopNow()
            },
            onCancel = { showConfirmFinish = false }
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !isTouchLocked,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            when (page) {
                0 -> WorkoutControlsPage(
                    bio = bio,
                    isTouchLocked = isTouchLocked,
                    onSwitchActivity = {
                        onSwitchActivity()
                        scope.launch { pagerState.animateScrollToPage(1) }
                    },
                    onStartHrr = onStartHrr,
                    onToggleLock = {
                        isTouchLocked = true
                        scope.launch { pagerState.animateScrollToPage(1) }
                    },
                    onRequestFinish = { showConfirmFinish = true }
                )

                1 -> if (bio.activityType == CardioActivityType.DANCE) {
                    DanceModeScreen(bio = bio, noise = noise, isAmbient = false, isTouchLocked = isTouchLocked)
                } else {
                    ActiveWorkoutScreen(bio = bio, isAmbient = false, isTouchLocked = isTouchLocked)
                }

                2 -> OfflineMapScreen(
                    bio = bio,
                    embeddedInPager = true,
                    onBack = { scope.launch { pagerState.animateScrollToPage(1) } }
                )
            }
        }

        // Transparent long-press capture overlay when Touch Lock is active (prevents accidental club taps!)
        if (isTouchLocked) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onLongPress = {
                                isTouchLocked = false
                                onUnlockHaptic()
                            }
                        )
                    }
            )
        }
    }
}

@Composable
internal fun WorkoutControlsPage(
    bio: BiometricsUiState,
    isTouchLocked: Boolean = false,
    onSwitchActivity: () -> Unit,
    onStartHrr: () -> Unit,
    onToggleLock: () -> Unit,
    onRequestFinish: () -> Unit
) {
    val isDance = bio.activityType == CardioActivityType.DANCE
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(top = 22.dp, bottom = 14.dp, start = 22.dp, end = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "CONTROLS",
            color = Color(0xFF94A3B8),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.6.sp
        )

        // Generous 2x2 62dp circular buttons safely inside the round bezel safe area!
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ControlCircleTile(
                    icon = if (isDance) Icons.AutoMirrored.Rounded.DirectionsRun else Icons.Rounded.MusicNote,
                    label = if (isDance) "→ Run" else "→ Dance",
                    tint = if (isDance) Color(0xFF38BDF8) else Color(0xFFEC4899),
                    bg = if (isDance) Color(0xFF0E2A3D) else Color(0xFF321134),
                    onClick = onSwitchActivity
                )
                ControlCircleTile(
                    icon = Icons.Rounded.SelfImprovement,
                    label = "HRR",
                    tint = Color(0xFF10B981),
                    bg = Color(0xFF0B3229),
                    onClick = onStartHrr
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ControlCircleTile(
                    icon = if (isTouchLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                    label = "Lock",
                    tint = Color(0xFFF59E0B),
                    bg = Color(0xFF2F2009),
                    onClick = onToggleLock
                )
                ControlCircleTile(
                    icon = Icons.Rounded.Stop,
                    label = "Finish",
                    tint = Color(0xFFF43F5E),
                    bg = Color(0xFF3A121D),
                    onClick = onRequestFinish
                )
            }
        }

        WorkoutPagerDots(activePage = 0)
    }
}

@Composable
private fun ControlCircleTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    bg: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, tint.copy(alpha = 0.45f), CircleShape)
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = Color(0xFFF8FAFC),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun ConfirmFinishScreen(
    activityLabel: String,
    elapsedSec: Int,
    onConfirmEnd: () -> Unit,
    onCancel: () -> Unit
) {
    val mins = (elapsedSec / 60).coerceAtLeast(1)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 24.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "END $activityLabel?".uppercase(),
            color = Color(0xFFF43F5E),
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.4.sp
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "${mins}m active",
                color = Color(0xFF94A3B8),
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFFF43F5E))
                    .clickable { onConfirmEnd() }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Finish & Save",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF1C2433))
                    .clickable { onCancel() }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Keep Going",
                    color = Color(0xFFF8FAFC),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
    }
}
