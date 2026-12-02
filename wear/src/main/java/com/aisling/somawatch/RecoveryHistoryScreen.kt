package com.aisling.somawatch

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun RecoveryHistoryScreen(
    weekly: WeeklyCardioStats,
    onBack: () -> Unit
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 1)
    val bouts = weekly.recentBouts.reversed()
    val tauColor = SomaTierColors.forTau(weekly.avgTau7d)
    val ehrrColor = SomaTierColors.forHrr60(weekly.avgEhrr7d)
    val hrr1Color = SomaTierColors.forHrr60(weekly.lastHrr1)
    val timeFmt = SimpleDateFormat("dd MMM HH:mm", Locale.US)

    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            state = listState,
            autoCentering = AutoCenteringParams(itemIndex = 1),
            contentPadding = PaddingValues(top = 34.dp, bottom = 42.dp, start = 14.dp, end = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF1C2433))
                            .clickable { onBack() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color(0xFFF8FAFC),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = "RECOVERY 7D",
                        color = Color(0xFFF8FAFC),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.8.sp
                    )
                }
            }

            // Aggregated 7-day KPI Row (color-coded)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF121722))
                        .border(1.dp, Color(0xFF263145), RoundedCornerShape(16.dp))
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Avg τ", color = Color(0xFF94A3B8), fontSize = 11.sp)
                        Text(
                            text = weekly.avgTau7d?.let { "${it}s" } ?: "--",
                            color = tauColor,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Avg eHRR", color = Color(0xFF94A3B8), fontSize = 11.sp)
                        Text(
                            text = weekly.avgEhrr7d?.let { "-$it" } ?: "--",
                            color = ehrrColor,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("HRR-1", color = Color(0xFF94A3B8), fontSize = 11.sp)
                        Text(
                            text = weekly.lastHrr1?.let { "-$it" } ?: "--",
                            color = hrr1Color,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }
            }

            // Mini Trend Chart of eHRR-60 & tau over recent bouts
            if (weekly.recentBouts.size >= 2) {
                item {
                    val chronological = weekly.recentBouts.takeLast(16)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF121722))
                            .border(1.dp, Color(0xFF263145), RoundedCornerShape(14.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("eHRR trend", color = Color(0xFF38BDF8), fontSize = 11.sp)
                            Text("${chronological.size} bouts", color = Color(0xFF64748B), fontSize = 10.sp)
                        }
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                        ) {
                            val w = size.width
                            val h = size.height
                            val vals = chronological.map { it.projectedHrr60.toFloat() }
                            val minV = (vals.minOrNull() ?: 10f).coerceAtMost(15f)
                            val maxV = (vals.maxOrNull() ?: 45f).coerceAtLeast(minV + 10f)
                            val range = (maxV - minV).coerceAtLeast(1f)
                            val stepX = w / (vals.size - 1).coerceAtLeast(1)

                            val path = Path()
                            vals.forEachIndexed { i, v ->
                                val x = i * stepX
                                val y = h - ((v - minV) / range) * (h - 8f) - 4f
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                color = Color(0xFF38BDF8),
                                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                            vals.forEachIndexed { i, v ->
                                val x = i * stepX
                                val y = h - ((v - minV) / range) * (h - 8f) - 4f
                                drawCircle(
                                    color = SomaTierColors.forHrr60(v.toInt()),
                                    radius = 3.dp.toPx(),
                                    center = Offset(x, y)
                                )
                            }
                        }
                    }
                }
            }

            if (bouts.isEmpty()) {
                item {
                    Text(
                        text = "No recovery bouts yet. Pause or slow down during/after a run to record τ & eHRR.",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            } else {
                items(bouts.take(12)) { b ->
                    val bTauColor = SomaTierColors.forTau(b.tauSec)
                    val bEhrrColor = SomaTierColors.forHrr60(b.projectedHrr60)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF121722))
                            .border(1.dp, Color(0xFF263145), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = timeFmt.format(Date(b.timestampMs)),
                                color = Color(0xFF94A3B8),
                                fontSize = 10.sp
                            )
                            Text(
                                text = "${b.peakHr}→${b.endHr} (${b.observedSec}s)",
                                color = Color(0xFFF8FAFC),
                                fontSize = 12.sp,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "τ ${b.tauSec}s",
                                color = bTauColor,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                            Text(
                                text = "eHRR -${b.projectedHrr60}",
                                color = bEhrrColor,
                                fontSize = 11.sp,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(6.dp)) }
        }
    }
}
