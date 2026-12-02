package com.aisling.somawatch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CardSurface = Color(0xFF0F1624)
private val CardInner = Color(0xFF131B2B)
private val CardStroke = Color(0xFF1F2B40)
private val InkPrimary = Color(0xFFF8FAFC)
private val InkSecondary = Color(0xFF94A3B8)

@Composable
fun RecoveryKineticsCard(
    aggregate: RecoveryAggregate,
    initialExpanded: Boolean = false
) {
    var expanded by remember { mutableStateOf(initialExpanded) }
    val tauColor = SomaTierColors.forTau(aggregate.avgTau7d)
    val ehrrColor = SomaTierColors.forHrr60(aggregate.avgEhrr7d)
    val hrr1Color = SomaTierColors.forHrr60(aggregate.latestHrr1)
    val timeFmt = remember { SimpleDateFormat("MMM dd HH:mm", Locale.US) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, CardStroke),
        colors = CardDefaults.cardColors(containerColor = CardSurface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.AutoGraph,
                        contentDescription = null,
                        tint = tauColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Recovery Kinetics (τ & eHRR)",
                        color = InkPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Toggle history",
                    tint = InkSecondary
                )
            }

            // Color-coded 7d Aggregated KPI Row
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TierKpiTile(
                    title = "7d Avg τ",
                    value = aggregate.avgTau7d?.let { "${it}s" } ?: "--",
                    subtitle = SomaTierColors.tauLabel(aggregate.avgTau7d),
                    color = tauColor,
                    modifier = Modifier.weight(1f)
                )
                TierKpiTile(
                    title = "7d eHRR-60",
                    value = aggregate.avgEhrr7d?.let { "-$it" } ?: "--",
                    subtitle = SomaTierColors.hrrLabel(aggregate.avgEhrr7d),
                    color = ehrrColor,
                    modifier = Modifier.weight(1f)
                )
                TierKpiTile(
                    title = "HRR-1",
                    value = aggregate.latestHrr1?.let { "-$it" } ?: "--",
                    subtitle = "${aggregate.count7d} bouts/7d",
                    color = hrr1Color,
                    modifier = Modifier.weight(1f)
                )
            }

            // Compact trend graph always visible when >=2 bouts, expands to full bout history on tap
            if (aggregate.recentBouts.size >= 2) {
                val chrono = aggregate.recentBouts.take(20).reversed()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "eHRR-60 & τ Trend (${chrono.size} bouts)",
                            color = InkSecondary,
                            fontSize = 11.sp
                        )
                        Text(
                            text = if (expanded) "Hide history" else "Tap for history",
                            color = SomaTierColors.Top,
                            fontSize = 11.sp
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CardInner)
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        val w = size.width
                        val h = size.height
                        val vals = chrono.map { it.projectedHrr60.toFloat() }
                        val minV = (vals.minOrNull() ?: 10f).coerceAtMost(15f)
                        val maxV = (vals.maxOrNull() ?: 45f).coerceAtLeast(minV + 10f)
                        val range = (maxV - minV).coerceAtLeast(1f)
                        val stepX = w / (vals.size - 1).coerceAtLeast(1)

                        val linePath = Path()
                        vals.forEachIndexed { i, v ->
                            val x = i * stepX
                            val y = h - ((v - minV) / range) * h
                            if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
                        }
                        drawPath(
                            path = linePath,
                            color = SomaTierColors.Top.copy(alpha = 0.85f),
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        vals.forEachIndexed { i, v ->
                            val x = i * stepX
                            val y = h - ((v - minV) / range) * h
                            drawCircle(
                                color = SomaTierColors.forHrr60(v.toInt()),
                                radius = 3.5.dp.toPx(),
                                center = Offset(x, y)
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "Continuous recovery bouts from your watch (τ & eHRR-60) aggregate here automatically.",
                    color = InkSecondary,
                    fontSize = 12.sp
                )
            }

            if (expanded && aggregate.recentBouts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    aggregate.recentBouts.take(10).forEach { b ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CardInner,
                            border = BorderStroke(1.dp, CardStroke),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "${timeFmt.format(Date(b.timestamp))} • ${b.context}",
                                        color = InkSecondary,
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = "${b.peakHr} → ${b.endHr} BPM (-${b.dropBpm} in ${b.observedSec}s)",
                                        color = InkPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "τ ${b.tauSec}s",
                                        color = SomaTierColors.forTau(b.tauSec),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "eHRR -${b.projectedHrr60}",
                                        color = SomaTierColors.forHrr60(b.projectedHrr60),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OvernightSleepDynamicsCard(
    nights: List<SleepNightDetail>
) {
    var selectedIdx by remember(nights.size) { mutableIntStateOf(0) }
    val dayFmt = remember { SimpleDateFormat("MMM dd", Locale.US) }
    val clockFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, CardStroke),
        colors = CardDefaults.cardColors(containerColor = CardSurface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.NightsStay,
                    contentDescription = null,
                    tint = Color(0xFFA855F7),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Overnight Sleep Dynamics (HR & HRV)",
                    color = InkPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (nights.isEmpty()) {
                Text(
                    text = "Tap \"Sync Sleep / HRV\" below to pull full overnight HR & HRV curves from Health Connect and analyze recovery dynamics.",
                    color = InkSecondary,
                    fontSize = 12.sp
                )
                return@Column
            }

            // Night Selector Pills (last 7 nights)
            val displayNights = nights.take(7)
            val safeIdx = selectedIdx.coerceIn(0, displayNights.lastIndex)
            val night = displayNights[safeIdx]
            val analysis = night.analysis

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                displayNights.forEachIndexed { idx, n ->
                    val isSel = idx == safeIdx
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isSel) SomaTierColors.Top.copy(alpha = 0.18f) else CardInner,
                        border = BorderStroke(1.dp, if (isSel) SomaTierColors.Top else CardStroke),
                        modifier = Modifier.clickable { selectedIdx = idx }
                    ) {
                        Text(
                            text = dayFmt.format(Date(n.endMs)),
                            color = if (isSel) SomaTierColors.Top else InkSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // Summary KPI Row for selected night
            val hrs = night.durationMin / 60
            val mins = night.durationMin % 60
            val cleanHrv = analysis.hrvCleanAvgMs ?: night.avgHrvMs
            val hrvTierColor = SomaTierColors.forHrv(cleanHrv, isSleep = true)
            val patternColor = SomaTierColors.forTierName(analysis.hrPatternTier)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TierKpiTile(
                    title = "Sleep",
                    value = "${hrs}h ${mins}m",
                    subtitle = "${clockFmt.format(Date(night.startMs))}–${clockFmt.format(Date(night.endMs))}",
                    color = InkPrimary,
                    modifier = Modifier.weight(1f)
                )
                TierKpiTile(
                    title = "HR Min / Avg",
                    value = "${night.minHr ?: "--"} / ${night.avgHr ?: "--"}",
                    subtitle = analysis.nadirPctOfNight?.let { "Nadir @ $it%" } ?: "bpm",
                    color = patternColor,
                    modifier = Modifier.weight(1f)
                )
                TierKpiTile(
                    title = "Sleep HRV",
                    value = cleanHrv?.let { "${it}ms" } ?: "--",
                    subtitle = analysis.hrvSlopeDeltaMs?.let { d -> if (d >= 0) "+${d}ms 2nd half" else "${d}ms 2nd half" } ?: "RMSSD",
                    color = hrvTierColor,
                    modifier = Modifier.weight(1f)
                )
            }

            // 1. Overnight HR Dynamics Curve
            if (night.hrSeries.size >= 2) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Overnight Heart Rate", color = InkPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(analysis.hrPatternLabel, color = patternColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                    OvernightHrGraph(
                        points = night.hrSeries,
                        durationMin = night.durationMin,
                        accentColor = patternColor
                    )
                }
            }

            // 2. Overnight HRV Dynamics Curve
            val cleanHrvPts = night.hrvSeries.filter { it.hrvMs in 5..220 }
            if (cleanHrvPts.size >= 2) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Overnight HRV (RMSSD)", color = InkPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (analysis.hrvFirstHalfMs != null && analysis.hrvSecondHalfMs != null) {
                                "1st ${analysis.hrvFirstHalfMs}ms → 2nd ${analysis.hrvSecondHalfMs}ms"
                            } else {
                                "${cleanHrvPts.size} windows"
                            },
                            color = hrvTierColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    OvernightHrvGraph(
                        points = cleanHrvPts,
                        durationMin = night.durationMin
                    )
                }
            }

            // 3. Automated Sleep Dynamics Insights
            if (analysis.insights.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CardInner,
                    border = BorderStroke(1.dp, CardStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = "Dynamics Insights",
                            color = SomaTierColors.Top,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        analysis.insights.forEach { line ->
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 5.dp)
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(SomaTierColors.Top)
                                )
                                Text(text = line, color = InkSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OvernightHrGraph(
    points: List<SleepHrPoint>,
    durationMin: Int,
    accentColor: Color
) {
    val safeDur = durationMin.coerceAtLeast(1).toFloat()
    val minPt = points.minByOrNull { it.hr }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(78.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardInner)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        val w = size.width
        val h = size.height
        val minVal = ((points.minOfOrNull { it.minHr } ?: 45) - 4).toFloat()
        val maxVal = ((points.maxOfOrNull { it.maxHr } ?: 80) + 4).toFloat()
        val range = (maxVal - minVal).coerceAtLeast(10f)

        val linePath = Path()
        val fillPath = Path()
        points.forEachIndexed { idx, p ->
            val x = (p.offsetMin / safeDur).coerceIn(0f, 1f) * w
            val y = h - ((p.hr - minVal) / range) * h
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (idx == points.lastIndex) {
                fillPath.lineTo(x, h)
                fillPath.close()
            }
        }
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.25f), Color.Transparent))
        )
        drawPath(
            path = linePath,
            color = accentColor,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Highlight Nadir point
        minPt?.let { np ->
            val nx = (np.offsetMin / safeDur).coerceIn(0f, 1f) * w
            val ny = h - ((np.hr - minVal) / range) * h
            drawCircle(color = Color.White, radius = 4.5.dp.toPx(), center = Offset(nx, ny))
            drawCircle(color = accentColor, radius = 3.dp.toPx(), center = Offset(nx, ny))
        }
    }
}

@Composable
private fun OvernightHrvGraph(
    points: List<SleepHrvPoint>,
    durationMin: Int
) {
    val safeDur = durationMin.coerceAtLeast(1).toFloat()
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(78.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardInner)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        val w = size.width
        val h = size.height
        val minVal = ((points.minOfOrNull { it.hrvMs } ?: 20) - 8).coerceAtLeast(0).toFloat()
        val maxVal = (((points.maxOfOrNull { it.hrvMs } ?: 100) + 10).toFloat()).coerceAtLeast(minVal + 20f)
        val range = (maxVal - minVal).coerceAtLeast(10f)

        // Draw subtle horizontal 50ms reference line
        if (50f in minVal..maxVal) {
            val y50 = h - ((50f - minVal) / range) * h
            drawLine(
                color = Color(0xFF334155),
                start = Offset(0f, y50),
                end = Offset(w, y50),
                strokeWidth = 1f
            )
        }

        // Connect adjacent points within 75 min (handles Samsung Watch's ~60-min sleep HRV windows cleanly)
        for (i in 1 until points.size) {
            val prev = points[i - 1]
            val cur = points[i]
            if (cur.offsetMin - prev.offsetMin <= 75) {
                val x1 = (prev.offsetMin / safeDur).coerceIn(0f, 1f) * w
                val y1 = h - ((prev.hrvMs - minVal) / range) * h
                val x2 = (cur.offsetMin / safeDur).coerceIn(0f, 1f) * w
                val y2 = h - ((cur.hrvMs - minVal) / range) * h
                drawLine(
                    color = SomaTierColors.forHrv(cur.hrvMs, isSleep = true).copy(alpha = 0.85f),
                    start = Offset(x1, y1),
                    end = Offset(x2, y2),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        points.forEach { p ->
            val x = (p.offsetMin / safeDur).coerceIn(0f, 1f) * w
            val y = h - ((p.hrvMs - minVal) / range) * h
            drawCircle(
                color = SomaTierColors.forHrv(p.hrvMs, isSleep = true),
                radius = 3.dp.toPx(),
                center = Offset(x, y)
            )
        }
    }
}

@Composable
private fun TierKpiTile(
    title: String,
    value: String,
    subtitle: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = CardInner,
        border = BorderStroke(1.dp, CardStroke),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = title, color = InkSecondary, fontSize = 11.sp, maxLines = 1)
            Text(text = value, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(text = subtitle, color = InkSecondary, fontSize = 10.sp, maxLines = 1)
        }
    }
}
