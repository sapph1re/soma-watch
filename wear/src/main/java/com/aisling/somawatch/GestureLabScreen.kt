package com.aisling.somawatch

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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText

private val LabBg = Color(0xFF000000)
private val LabCard = Color(0xFF121722)
private val LabElevated = Color(0xFF1C2433)
private val LabBorder = Color(0xFF263145)
private val LabCyan = Color(0xFF38BDF8)
private val LabEmerald = Color(0xFF10B981)
private val LabAmber = Color(0xFFF59E0B)
private val LabMagenta = Color(0xFFEC4899)
private val LabCoral = Color(0xFFF43F5E)
private val LabTextPrimary = Color(0xFFF8FAFC)
private val LabTextSecondary = Color(0xFF94A3B8)

@Composable
internal fun GestureLabScreen(
    state: GestureEngineUiState,
    onToggleTestMode: () -> Unit,
    onCycleBgMode: () -> Unit,
    onCycleSensitivity: () -> Unit,
    onStartRecord: (String) -> Unit,
    onFinishRecordEarly: () -> Unit,
    onCancelRecord: () -> Unit,
    onCycleAction: (String) -> Unit,
    onAddGesture: () -> Unit,
    onBack: () -> Unit
) {
    // Full-screen recording overlay when capturing 5 takes on wrist
    val recId = state.recordingGestureId
    if (recId != null) {
        val targetName = state.gestures.firstOrNull { it.id == recId }?.name ?: "Gesture"
        GestureRecordingOverlay(
            gestureName = targetName,
            taken = state.recordingTakeCount,
            target = state.recordingTargetTakes,
            isCapturing = state.isCapturingStroke,
            liveEnergy = state.liveEnergy,
            onFinishEarly = onFinishRecordEarly,
            onCancel = onCancelRecord
        )
        return
    }

    val listState = rememberScalingLazyListState()
    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(LabBg),
            state = listState,
            contentPadding = PaddingValues(top = 28.dp, bottom = 36.dp, start = 10.dp, end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            autoCentering = AutoCenteringParams(itemIndex = 0)
        ) {
            item {
                Text(
                    text = "GESTURE LAB",
                    color = LabCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.4.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 1. Live IMU Test & Debug Card
            item {
                val match = state.lastMatch
                val borderCol = when {
                    state.isCapturingStroke -> LabMagenta
                    state.isTestModeActive -> LabCyan
                    else -> LabBorder
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(LabCard)
                        .border(1.dp, borderCol, RoundedCornerShape(16.dp))
                        .clickable { onToggleTestMode() }
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Sensors,
                                contentDescription = null,
                                tint = if (state.isTestModeActive) LabCyan else LabTextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Live Test",
                                color = LabTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (state.isTestModeActive) LabCyan.copy(alpha = 0.22f) else LabElevated)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (state.isTestModeActive) "ON" else "OFF",
                                color = if (state.isTestModeActive) LabCyan else LabTextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Live IMU energy meter bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(LabElevated)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(state.liveEnergy.coerceIn(0.03f, 1f))
                                .height(5.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (state.isCapturingStroke) LabMagenta else LabCyan)
                        )
                    }

                    if (match != null) {
                        val resColor = if (match.matched) LabEmerald else LabAmber
                        val prefix = if (match.matched) "✓" else "~"
                        Text(
                            text = "$prefix ${match.gestureName} (${match.confidencePct}% • d=${"%.2f".format(match.distance)})",
                            color = resColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = state.statusText,
                            color = LabTextSecondary,
                            fontSize = 10.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 2. Background Mode & Sensitivity Compact Strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val bgActive = state.bgMode != GestureBgMode.OFF
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(13.dp))
                            .background(LabCard)
                            .border(1.dp, if (bgActive) LabEmerald.copy(alpha = 0.45f) else LabBorder, RoundedCornerShape(13.dp))
                            .clickable { onCycleBgMode() }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("BG Mode", color = LabTextSecondary, fontSize = 9.sp)
                        Text(
                            text = state.bgMode.label,
                            color = if (bgActive) LabEmerald else LabTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(13.dp))
                            .background(LabCard)
                            .border(1.dp, LabBorder, RoundedCornerShape(13.dp))
                            .clickable { onCycleSensitivity() }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Match", color = LabTextSecondary, fontSize = 9.sp)
                        Text(
                            text = state.sensitivity.label,
                            color = LabCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }

            // 3. Custom Gesture Vocabulary List
            items(state.gestures.size) { idx ->
                val g = state.gestures[idx]
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(15.dp))
                        .background(LabCard)
                        .border(1.dp, if (g.isTrained) LabBorder else LabAmber.copy(alpha = 0.35f), RoundedCornerShape(15.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = g.name,
                                color = LabTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (g.isTrained) "${g.sampleCount} takes • Ready ✓" else "Not trained yet",
                                color = if (g.isTrained) LabEmerald else LabAmber,
                                fontSize = 10.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(LabMagenta.copy(alpha = 0.22f))
                                .border(1.dp, LabMagenta.copy(alpha = 0.55f), RoundedCornerShape(50))
                                .clickable { onStartRecord(g.id) }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FiberManualRecord,
                                    contentDescription = "Record gesture",
                                    tint = LabMagenta,
                                    modifier = Modifier.size(9.dp)
                                )
                                Text(
                                    text = if (g.isTrained) "Re-rec" else "Rec",
                                    color = LabTextPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Tap to cycle action bound to this gesture
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(LabElevated)
                            .clickable { onCycleAction(g.id) }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "Action: ${g.action.label}",
                            color = LabCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 4. Add Gesture + Back Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(LabElevated)
                            .border(1.dp, LabCyan.copy(alpha = 0.4f), RoundedCornerShape(50))
                            .clickable { onAddGesture() }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = LabCyan, modifier = Modifier.size(14.dp))
                            Text("New", color = LabCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(LabCard)
                            .border(1.dp, LabBorder, RoundedCornerShape(50))
                            .clickable { onBack() }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Back", color = LabTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GestureRecordingOverlay(
    gestureName: String,
    taken: Int,
    target: Int,
    isCapturing: Boolean,
    liveEnergy: Float,
    onFinishEarly: () -> Unit,
    onCancel: () -> Unit
) {
    val progress = (taken.toFloat() / target.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LabBg),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            progress = progress,
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
            startAngle = 270f,
            endAngle = 270f,
            indicatorColor = if (isCapturing) LabMagenta else LabCyan,
            trackColor = Color(0xFF1A2233),
            strokeWidth = 6.dp
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 20.dp, bottom = 30.dp, start = 20.dp, end = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (isCapturing) "CAPTURING..." else "RECORD GESTURE",
                color = if (isCapturing) LabMagenta else LabCyan,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.2.sp
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = gestureName,
                    color = LabTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$taken / $target",
                    color = LabTextPrimary,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Do the wrist gesture cleanly",
                    color = LabTextSecondary,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .width(100.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(LabElevated)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(liveEnergy.coerceIn(0.05f, 1f))
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (isCapturing) LabMagenta else LabEmerald)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (taken >= 3) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(LabEmerald.copy(alpha = 0.22f))
                            .clickable { onFinishEarly() }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text("Save", color = LabEmerald, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF3A121D))
                        .clickable { onCancel() }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Close, contentDescription = null, tint = LabCoral, modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Cancel", color = LabCoral, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
