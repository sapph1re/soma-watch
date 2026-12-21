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
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CardSurface = Color(0xFF0C121E)
private val CardInner = Color(0xFF111A2B)
private val CardStroke = Color(0xFF1C273D)
private val InkPrimary = Color(0xFFF8FAFC)
private val InkSecondary = Color(0xFF94A3B8)
private val InkMuted = Color(0xFF64748B)
private val DeepSleepColor = Color(0xFF6366F1)
private val RemSleepColor = Color(0xFFA855F7)
private val LightSleepColor = Color(0xFF38BDF8)
private val AwakeColor = Color(0xFFF43F5E)

@Composable
fun BlueprintHeroCard(
    summary: SyncedBiometricsSummary?,
    onClick: (() -> Unit)? = null
) {
    val loadMin = summary?.weeklyCardioLoadMin ?: 0
    val loadGoal = (summary?.weeklyCardioLoadGoal ?: 150).coerceAtLeast(1)
    val loadPct = (loadMin.toFloat() / loadGoal.toFloat()).coerceIn(0f, 1f)
    val pctInt = ((loadMin * 100) / loadGoal).coerceAtMost(999)

    val aeroMin = summary?.weeklyAerobicMin ?: 0
    val aeroGoal = (summary?.weeklyZ2Goal ?: 150).coerceAtLeast(1)
    val hiitMin = summary?.weeklyVigMin ?: 0
    val hiitGoal = (summary?.weeklyVigGoal ?: 75).coerceAtLeast(1)

    val ringColor = when {
        pctInt >= 100 -> SomaTierColors.Top
        pctInt >= 70 -> SomaTierColors.Good
        pctInt >= 35 -> SomaTierColors.Fair
        else -> Color(0xFF38BDF8)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, CardStroke),
        colors = CardDefaults.cardColors(containerColor = CardSurface)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = ringColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "7-DAY BLUEPRINT LOAD",
                        color = InkSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ringColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, ringColor.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "$pctInt% of goal",
                        color = ringColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Hero circular progress ring (matches Watch Complication Ring!)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(116.dp)
                ) {
                    Canvas(modifier = Modifier.size(116.dp)) {
                        val stroke = 11.dp.toPx()
                        val pad = stroke / 2f
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        drawArc(
                            color = Color(0xFF192438),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(pad, pad),
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        if (loadPct > 0f) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    listOf(Color(0xFF38BDF8), Color(0xFF10B981), Color(0xFF38BDF8))
                                ),
                                startAngle = -90f,
                                sweepAngle = (loadPct * 360f).coerceAtLeast(8f),
                                useCenter = false,
                                topLeft = Offset(pad, pad),
                                size = arcSize,
                                style = Stroke(width = stroke, cap = StrokeCap.Round)
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "$loadMin",
                            color = InkPrimary,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "/ $loadGoal eq",
                            color = InkSecondary,
                            fontSize = 11.sp
                        )
                    }
                }

                // Dual Zone Breakdown Bars
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ZoneProgressRow(
                        label = "Aerobic (Z2–3)",
                        current = "${aeroMin}m",
                        target = "${aeroGoal}m",
                        fraction = (aeroMin.toFloat() / aeroGoal.toFloat()).coerceIn(0f, 1f),
                        color = SomaTierColors.Good
                    )
                    ZoneProgressRow(
                        label = "Vigorous (Z4–5)",
                        current = "${hiitMin}m",
                        target = "${hiitGoal}m",
                        fraction = (hiitMin.toFloat() / hiitGoal.toFloat()).coerceIn(0f, 1f),
                        color = SomaTierColors.Poor
                    )
                    val lastText = if (summary != null && summary.durationSec > 0) {
                        "Last: ${summary.durationSec / 60}m • Avg ${summary.avgHr} / Peak ${summary.peakHr}"
                    } else {
                        "Rolling 7d • Z2–3 (1×) + Z4–5 (2×)"
                    }
                    Text(
                        text = lastText,
                        color = InkMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoneProgressRow(
    label: String,
    current: String,
    target: String,
    fraction: Float,
    color: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, color = InkSecondary, fontSize = 12.sp)
            Text(
                text = "$current / $target",
                color = InkPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF1A2538))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceAtLeast(if (fraction > 0f) 0.04f else 0f))
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(color)
            )
        }
    }
}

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
        shape = RoundedCornerShape(22.dp),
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
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Recovery Kinetics (τ & eHRR)",
                        color = InkPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Toggle history",
                    tint = InkSecondary
                )
            }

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

            if (aggregate.recentBouts.size >= 2) {
                val chrono = aggregate.recentBouts.take(20).reversed()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "eHRR-60 Trajectory (${chrono.size} bouts)",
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
                            .height(72.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardInner)
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        val w = size.width
                        val h = size.height
                        val vals = chrono.map { it.projectedHrr60.toFloat() }
                        val minV = (vals.minOrNull() ?: 10f).coerceAtMost(15f)
                        val maxV = (vals.maxOrNull() ?: 45f).coerceAtLeast(minV + 10f)
                        val range = (maxV - minV).coerceAtLeast(1f)
                        val stepX = w / (vals.size - 1).coerceAtLeast(1)

                        val linePath = Path()
                        val fillPath = Path()
                        vals.forEachIndexed { i, v ->
                            val x = i * stepX
                            val y = h - ((v - minV) / range) * h
                            if (i == 0) {
                                linePath.moveTo(x, y)
                                fillPath.moveTo(x, h)
                                fillPath.lineTo(x, y)
                            } else {
                                linePath.lineTo(x, y)
                                fillPath.lineTo(x, y)
                            }
                            if (i == vals.lastIndex) {
                                fillPath.lineTo(x, h)
                                fillPath.close()
                            }
                        }
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(listOf(SomaTierColors.Top.copy(alpha = 0.20f), Color.Transparent))
                        )
                        drawPath(
                            path = linePath,
                            color = SomaTierColors.Top.copy(alpha = 0.9f),
                            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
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
                    text = "Continuous recovery bouts (τ & eHRR-60) and 7s-averaged cooldowns from your watch aggregate here.",
                    color = InkSecondary,
                    fontSize = 12.sp
                )
            }

            if (expanded && aggregate.recentBouts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    aggregate.recentBouts.take(10).forEach { b ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CardInner,
                            border = BorderStroke(1.dp, CardStroke),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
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
    nights: List<SleepNightDetail>,
    onTrimNight: ((origStartMs: Long, origEndMs: Long, newStartMs: Long?, newEndMs: Long?) -> Unit)? = null
) {
    var selectedIdx by remember(nights.size) { mutableIntStateOf(0) }
    var showTrimDialog by remember { mutableStateOf(false) }
    val dayFmt = remember { SimpleDateFormat("MMM dd", Locale.US) }
    val clockFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CardStroke),
        colors = CardDefaults.cardColors(containerColor = CardSurface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.NightsStay,
                        contentDescription = null,
                        tint = RemSleepColor,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Overnight Sleep Dynamics",
                        color = InkPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (nights.isNotEmpty()) {
                    val safe = selectedIdx.coerceIn(0, nights.take(7).lastIndex)
                    val src = nights.take(7)[safe].source
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = RemSleepColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, RemSleepColor.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = src,
                            color = RemSleepColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (nights.isEmpty()) {
                Text(
                    text = "No overnight curves synced yet. Tap \"Sync Health Connect\" below (ensure Samsung Health → Health Connect is allowed), or wear Galaxy Watch 8 tonight for Soma's built-in 15-min BioActive HR & HRV logger.",
                    color = InkSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                return@Column
            }

            val displayNights = nights.take(7)
            val safeIdx = selectedIdx.coerceIn(0, displayNights.lastIndex)
            val night = displayNights[safeIdx]
            val analysis = night.analysis

            // Night Selector Pills + Trim Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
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
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                if (onTrimNight != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = CardInner,
                        border = BorderStroke(1.dp, CardStroke),
                        modifier = Modifier.clickable { showTrimDialog = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCut,
                                contentDescription = "Trim sleep window",
                                tint = InkSecondary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Trim",
                                color = InkSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (showTrimDialog && onTrimNight != null) {
                TrimSleepWindowDialog(
                    night = night,
                    onDismiss = { showTrimDialog = false },
                    onApplyTrim = { newStart, newEnd ->
                        showTrimDialog = false
                        onTrimNight(night.startMs, night.endMs, newStart, newEnd)
                    },
                    onDeleteNight = {
                        showTrimDialog = false
                        onTrimNight(night.startMs, night.endMs, null, null)
                    }
                )
            }

            // KPI Row
            val hrs = night.durationMin / 60
            val mins = night.durationMin % 60
            val cleanHrv = analysis.hrvCleanAvgMs ?: night.avgHrvMs
            val hrvTierColor = SomaTierColors.forHrv(cleanHrv, isSleep = true)
            val patternColor = SomaTierColors.forTierName(analysis.hrPatternTier)
            val startClock = clockFmt.format(Date(night.startMs))
            val midClock = clockFmt.format(Date(night.startMs + (night.durationMin / 2L) * 60_000L))
            val endClock = clockFmt.format(Date(night.endMs))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TierKpiTile(
                    title = "Sleep",
                    value = "${hrs}h ${mins}m",
                    subtitle = "$startClock–$endClock",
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

            // Sleep Stages Bar (when Health Connect stages are present)
            val stageSum = night.deepMin + night.remMin + night.lightMin + night.awakeMin
            if (stageSum > 0) {
                SleepStagesBar(
                    deepMin = night.deepMin,
                    remMin = night.remMin,
                    lightMin = night.lightMin,
                    awakeMin = night.awakeMin
                )
            }

            // 1. Overnight HR Curve + Mid-Night Elevated Episode Highlights
            if (night.hrSeries.size >= 2) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Overnight Heart Rate", color = InkPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = analysis.hrPatternLabel,
                            color = patternColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OvernightHrGraph(
                        points = night.hrSeries,
                        durationMin = night.durationMin,
                        baselineHr = analysis.baselineHr,
                        elevatedEpisodes = analysis.elevatedEpisodes,
                        accentColor = patternColor
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(startClock, color = InkMuted, fontSize = 10.sp)
                        Text(midClock, color = InkMuted, fontSize = 10.sp)
                        Text(endClock, color = InkMuted, fontSize = 10.sp)
                    }
                }
            }

            // Mid-Night Sustained HR Elevation Alerts (with actual wall-clock times!)
            if (analysis.elevatedEpisodes.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    analysis.elevatedEpisodes.forEach { ep ->
                        val epStartClock = clockFmt.format(Date(night.startMs + ep.startOffsetMin * 60_000L))
                        val epEndClock = clockFmt.format(Date(night.startMs + ep.endOffsetMin * 60_000L))
                        val dh = ep.durationMin / 60
                        val dm = ep.durationMin % 60
                        val durStr = if (dh > 0) "${dh}h ${dm}m" else "${dm}m"
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SomaTierColors.Fair.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, SomaTierColors.Fair.copy(alpha = 0.40f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = SomaTierColors.Fair,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Elevated HR $epStartClock–$epEndClock ($durStr): avg ${ep.avgHr} bpm (+${ep.deltaAboveBaseline} vs ${analysis.baselineHr ?: "--"} baseline)",
                                    color = InkPrimary,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // 2. Overnight HRV Curve
            val cleanHrvPts = night.hrvSeries.filter { it.hrvMs in 5..220 }
            if (cleanHrvPts.size >= 2) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(startClock, color = InkMuted, fontSize = 10.sp)
                        Text(midClock, color = InkMuted, fontSize = 10.sp)
                        Text(endClock, color = InkMuted, fontSize = 10.sp)
                    }
                }
            }

            // 3. Automated Sleep Dynamics Insights
            if (analysis.insights.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CardInner,
                    border = BorderStroke(1.dp, CardStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Dynamics Insights",
                            color = SomaTierColors.Top,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                        analysis.insights.forEach { line ->
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 5.dp)
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(SomaTierColors.Top)
                                )
                                Text(text = line, color = InkSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SleepStagesBar(
    deepMin: Int,
    remMin: Int,
    lightMin: Int,
    awakeMin: Int
) {
    val total = (deepMin + remMin + lightMin + awakeMin).coerceAtLeast(1).toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50)),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (deepMin > 0) Box(modifier = Modifier.weight(deepMin / total).height(8.dp).background(DeepSleepColor))
            if (remMin > 0) Box(modifier = Modifier.weight(remMin / total).height(8.dp).background(RemSleepColor))
            if (lightMin > 0) Box(modifier = Modifier.weight(lightMin / total).height(8.dp).background(LightSleepColor))
            if (awakeMin > 0) Box(modifier = Modifier.weight(awakeMin / total).height(8.dp).background(AwakeColor))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StageLegendDot("Deep ${deepMin}m", DeepSleepColor)
            StageLegendDot("REM ${remMin}m", RemSleepColor)
            StageLegendDot("Light ${lightMin}m", LightSleepColor)
            StageLegendDot("Awake ${awakeMin}m", AwakeColor)
        }
    }
}

@Composable
private fun StageLegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(text = label, color = InkSecondary, fontSize = 10.sp)
    }
}

@Composable
fun Sleep30DayTrendCard(
    dailyHrv: List<DailyHrvPoint>,
    nights: List<SleepNightDetail>
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CardStroke),
        colors = CardDefaults.cardColors(containerColor = CardSurface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Timeline,
                    contentDescription = null,
                    tint = SomaTierColors.Top,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Longitudinal Trends (30d)",
                    color = InkPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (dailyHrv.size < 2 && nights.size < 2) {
                Text(
                    text = "Trends populate automatically after 2+ nights of sleep HRV and resting HR tracking.",
                    color = InkSecondary,
                    fontSize = 12.sp
                )
                return@Column
            }

            if (dailyHrv.size >= 2) {
                val avgAll = dailyHrv.map { it.avgHrvMs }.average().toInt()
                val hrvColor = SomaTierColors.forHrv(avgAll, isSleep = true)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Daily HRV Baseline (${dailyHrv.size}d)", color = InkSecondary, fontSize = 12.sp)
                        Text("Avg ${avgAll}ms", color = hrvColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    SimpleTrendSparkline(
                        values = dailyHrv.map { it.avgHrvMs.toFloat() },
                        lineColor = hrvColor,
                        pointColor = { SomaTierColors.forHrv(it.toInt(), isSleep = true) }
                    )
                }
            }

            val chronoNights = nights.filter { it.minHr != null }.reversed()
            if (chronoNights.size >= 2) {
                val avgMinHr = chronoNights.mapNotNull { it.minHr }.average().toInt()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Nightly Min HR (${chronoNights.size} nights)", color = InkSecondary, fontSize = 12.sp)
                        Text("Avg $avgMinHr bpm", color = SomaTierColors.Top, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    SimpleTrendSparkline(
                        values = chronoNights.mapNotNull { it.minHr?.toFloat() },
                        lineColor = SomaTierColors.Top,
                        pointColor = { SomaTierColors.Top }
                    )
                }
            }
        }
    }
}

@Composable
private fun SimpleTrendSparkline(
    values: List<Float>,
    lineColor: Color,
    pointColor: (Float) -> Color
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(CardInner)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        val w = size.width
        val h = size.height
        val minV = (values.minOrNull() ?: 30f) - 4f
        val maxV = ((values.maxOrNull() ?: 80f) + 4f).coerceAtLeast(minV + 10f)
        val range = (maxV - minV).coerceAtLeast(1f)
        val stepX = w / (values.size - 1).coerceAtLeast(1)

        val line = Path()
        val fill = Path()
        values.forEachIndexed { i, v ->
            val x = i * stepX
            val y = h - ((v - minV) / range) * h
            if (i == 0) {
                line.moveTo(x, y)
                fill.moveTo(x, h)
                fill.lineTo(x, y)
            } else {
                line.lineTo(x, y)
                fill.lineTo(x, y)
            }
            if (i == values.lastIndex) {
                fill.lineTo(x, h)
                fill.close()
            }
        }
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.22f), Color.Transparent))
        )
        drawPath(
            path = line,
            color = lineColor,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        values.forEachIndexed { i, v ->
            val x = i * stepX
            val y = h - ((v - minV) / range) * h
            drawCircle(color = pointColor(v), radius = 3.dp.toPx(), center = Offset(x, y))
        }
    }
}

@Composable
fun WorkoutHistoryCard(
    workouts: List<WorkoutRecord>
) {
    val fmt = remember { SimpleDateFormat("MMM dd • HH:mm", Locale.US) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CardStroke),
        colors = CardDefaults.cardColors(containerColor = CardSurface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.DirectionsRun,
                        contentDescription = null,
                        tint = SomaTierColors.Good,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Recent Sessions",
                        color = InkPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "${workouts.size} logged",
                    color = InkMuted,
                    fontSize = 11.sp
                )
            }

            if (workouts.isEmpty()) {
                Text(
                    text = "Recorded and Auto-Cardio sessions from Galaxy Watch 8 appear here automatically.",
                    color = InkSecondary,
                    fontSize = 12.sp
                )
                return@Column
            }

            workouts.take(8).forEach { w ->
                val durMin = (w.durationSec / 60).coerceAtLeast(1)
                val loadEq = MobileBiometricsStore.computeCardioLoadMinutes(
                    w.z2Sec.toLong(),
                    w.z3Sec.toLong(),
                    w.vigSec.toLong()
                )
                val aeroMin = (w.z2Sec + w.z3Sec) / 60
                val hiitMin = w.vigSec / 60
                val isDance = w.activityType.equals("dance", ignoreCase = true)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CardInner,
                    border = BorderStroke(1.dp, if (isDance) Color(0xFFEC4899).copy(alpha = 0.45f) else CardStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 13.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = fmt.format(Date(w.timestamp)),
                                    color = InkSecondary,
                                    fontSize = 11.sp
                                )
                                if (isDance) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = Color(0xFFEC4899).copy(alpha = 0.18f)
                                    ) {
                                        Text(
                                            text = if (w.avgDb > 0) "Dance • ${w.avgDb} dB" else "Dance",
                                            color = Color(0xFFEC4899),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "${durMin}m • Avg ${w.avgHr} / Peak ${w.peakHr} bpm",
                                color = InkPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Z2–3 ${aeroMin}m • HIIT ${hiitMin}m",
                                color = InkMuted,
                                fontSize = 11.sp
                            )
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = SomaTierColors.Good.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "+${loadEq} eq",
                                    color = SomaTierColors.Good,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            if (w.hrr1 != null && w.hrr1 > 0) {
                                Text(
                                    text = "HRR1 -${w.hrr1}",
                                    color = SomaTierColors.forHrr60(w.hrr1),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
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
    baselineHr: Int?,
    elevatedEpisodes: List<ElevatedHrEpisode>,
    accentColor: Color
) {
    val safeDur = durationMin.coerceAtLeast(1).toFloat()
    val minPt = points.minByOrNull { it.hr }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CardInner)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        val w = size.width
        val h = size.height
        val minVal = ((points.minOfOrNull { it.minHr } ?: 45) - 4).toFloat()
        val maxVal = ((points.maxOfOrNull { it.maxHr } ?: 80) + 4).toFloat()
        val range = (maxVal - minVal).coerceAtLeast(10f)

        // Highlight sustained mid-night HR elevation zones in warm amber!
        elevatedEpisodes.forEach { ep ->
            val x1 = (ep.startOffsetMin / safeDur).coerceIn(0f, 1f) * w
            val x2 = (ep.endOffsetMin / safeDur).coerceIn(0f, 1f) * w
            if (x2 > x1) {
                drawRect(
                    color = SomaTierColors.Fair.copy(alpha = 0.18f),
                    topLeft = Offset(x1, 0f),
                    size = Size(x2 - x1, h)
                )
                drawLine(
                    color = SomaTierColors.Fair.copy(alpha = 0.65f),
                    start = Offset(x1, 0f),
                    end = Offset(x2, 0f),
                    strokeWidth = 2.dp.toPx()
                )
            }
        }

        // Draw subtle dashed sleep baseline HR line
        if (baselineHr != null && baselineHr.toFloat() in minVal..maxVal) {
            val yBase = h - ((baselineHr - minVal) / range) * h
            drawLine(
                color = Color(0xFF475569),
                start = Offset(0f, yBase),
                end = Offset(w, yBase),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            )
        }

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
            brush = Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.24f), Color.Transparent))
        )
        drawPath(
            path = linePath,
            color = accentColor,
            style = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Highlight Nadir point
        minPt?.let { np ->
            val nx = (np.offsetMin / safeDur).coerceIn(0f, 1f) * w
            val ny = h - ((np.hr - minVal) / range) * h
            drawCircle(color = Color.White, radius = 4.5.dp.toPx(), center = Offset(nx, ny))
            drawCircle(color = accentColor, radius = 2.8.dp.toPx(), center = Offset(nx, ny))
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
            .height(84.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CardInner)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        val w = size.width
        val h = size.height
        val minVal = ((points.minOfOrNull { it.hrvMs } ?: 20) - 8).coerceAtLeast(0).toFloat()
        val maxVal = (((points.maxOfOrNull { it.hrvMs } ?: 100) + 10).toFloat()).coerceAtLeast(minVal + 20f)
        val range = (maxVal - minVal).coerceAtLeast(10f)

        if (50f in minVal..maxVal) {
            val y50 = h - ((50f - minVal) / range) * h
            drawLine(
                color = Color(0xFF334155),
                start = Offset(0f, y50),
                end = Offset(w, y50),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            )
        }

        for (i in 1 until points.size) {
            val prev = points[i - 1]
            val cur = points[i]
            if (cur.offsetMin - prev.offsetMin <= 75) {
                val x1 = (prev.offsetMin / safeDur).coerceIn(0f, 1f) * w
                val y1 = h - ((prev.hrvMs - minVal) / range) * h
                val x2 = (cur.offsetMin / safeDur).coerceIn(0f, 1f) * w
                val y2 = h - ((cur.hrvMs - minVal) / range) * h
                drawLine(
                    color = SomaTierColors.forHrv(cur.hrvMs, isSleep = true).copy(alpha = 0.9f),
                    start = Offset(x1, y1),
                    end = Offset(x2, y2),
                    strokeWidth = 2.3.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        points.forEach { p ->
            val x = (p.offsetMin / safeDur).coerceIn(0f, 1f) * w
            val y = h - ((p.hrvMs - minVal) / range) * h
            drawCircle(
                color = SomaTierColors.forHrv(p.hrvMs, isSleep = true),
                radius = 3.2.dp.toPx(),
                center = Offset(x, y)
            )
        }
    }
}

@Composable
private fun TrimSleepWindowDialog(
    night: SleepNightDetail,
    onDismiss: () -> Unit,
    onApplyTrim: (Long, Long) -> Unit,
    onDeleteNight: () -> Unit
) {
    val step15 = 15 * 60_000L
    val minDur = 60 * 60_000L
    var newStartMs by remember(night.startMs) { mutableLongStateOf(night.startMs) }
    var newEndMs by remember(night.endMs) { mutableLongStateOf(night.endMs) }
    val clockFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
    val dateFmt = remember { SimpleDateFormat("EEE, MMM dd", Locale.US) }
    val durMin = ((newEndMs - newStartMs) / 60_000L).toInt().coerceAtLeast(0)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0E1624),
        titleContentColor = InkPrimary,
        textContentColor = InkSecondary,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Trim Sleep Window",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = InkPrimary
                )
                Text(
                    text = "${dateFmt.format(Date(night.endMs))} • ${durMin / 60}h ${durMin % 60}m",
                    fontSize = 12.sp,
                    color = SomaTierColors.Top
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    text = "Remove awake time before sleep onset or after waking. Trimmed samples are also pruned from Galaxy Watch 8.",
                    fontSize = 12.sp,
                    color = InkSecondary,
                    lineHeight = 16.sp
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Fell Asleep", color = InkSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = clockFmt.format(Date(newStartMs)),
                            color = InkPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { newStartMs = (newStartMs - step15).coerceAtLeast(night.startMs) },
                            enabled = newStartMs > night.startMs,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("-15m", fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = { newStartMs = (newStartMs + step15).coerceAtMost(newEndMs - minDur) },
                            enabled = newStartMs + step15 <= newEndMs - minDur,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("+15m", fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = { newStartMs = (newStartMs + 4 * step15).coerceAtMost(newEndMs - minDur) },
                            enabled = newStartMs + 4 * step15 <= newEndMs - minDur,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("+1h", fontSize = 11.sp) }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Woke Up", color = InkSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = clockFmt.format(Date(newEndMs)),
                            color = InkPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { newEndMs = (newEndMs - 4 * step15).coerceAtLeast(newStartMs + minDur) },
                            enabled = newEndMs - 4 * step15 >= newStartMs + minDur,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("-1h", fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = { newEndMs = (newEndMs - step15).coerceAtLeast(newStartMs + minDur) },
                            enabled = newEndMs - step15 >= newStartMs + minDur,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("-15m", fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = { newEndMs = (newEndMs + step15).coerceAtMost(night.endMs) },
                            enabled = newEndMs < night.endMs,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("+15m", fontSize = 11.sp) }
                    }
                }

                TextButton(
                    onClick = onDeleteNight,
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFF43F5E))
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Delete Entire Night", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApplyTrim(newStartMs, newEndMs) },
                enabled = (newStartMs != night.startMs || newEndMs != night.endMs),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SomaTierColors.Top, contentColor = Color.Black)
            ) {
                Text("Save Trim", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = InkSecondary)
            }
        }
    )
}

@Composable
fun TierKpiTile(
    title: String,
    value: String,
    subtitle: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardInner,
        border = BorderStroke(1.dp, CardStroke),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = title, color = InkSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text = value, color = color, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(text = subtitle, color = InkMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
