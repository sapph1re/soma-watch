package com.aisling.somawatch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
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
                var scrubbedBoutIdx by remember(chrono.size) { mutableStateOf<Int?>(null) }
                val activeBout = scrubbedBoutIdx?.let { chrono.getOrNull(it) }
                val boutDateFmt = remember { SimpleDateFormat("MMM dd HH:mm", Locale.US) }
                val vals = chrono.map { it.projectedHrr60.toFloat() }
                val (yMin, yMax) = niceAxisBounds(vals, step = 10f, minSpan = 20f, floorZero = true)

                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "eHRR-60 Trajectory (${chrono.size} bouts)",
                            color = InkSecondary,
                            fontSize = 11.sp
                        )
                        if (activeBout != null) {
                            ScrubReadoutPill(
                                text = "${boutDateFmt.format(Date(activeBout.timestamp))} • -${activeBout.projectedHrr60} • τ ${activeBout.tauSec}s",
                                color = SomaTierColors.forHrr60(activeBout.projectedHrr60),
                                onClear = { scrubbedBoutIdx = null }
                            )
                        } else {
                            Text(
                                text = if (expanded) "Hide history" else "Tap for history",
                                color = SomaTierColors.Top,
                                fontSize = 11.sp
                            )
                        }
                    }
                    ChartWithYAxis(
                        height = 92.dp,
                        topLabel = "-${yMax.roundToInt()}",
                        midLabel = "-${((yMin + yMax) / 2f).roundToInt()}",
                        bottomLabel = "-${yMin.roundToInt()}"
                    ) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight()
                                .pointerInput(chrono) {
                                    detectTapGestures { offset ->
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val idx = ((offset.x / w) * (chrono.size - 1)).roundToInt().coerceIn(0, chrono.lastIndex)
                                        scrubbedBoutIdx = if (scrubbedBoutIdx == idx) null else idx
                                    }
                                }
                                .pointerInput(chrono) {
                                    detectHorizontalDragGestures { change, _ ->
                                        change.consume()
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val idx = ((change.position.x / w) * (chrono.size - 1)).roundToInt().coerceIn(0, chrono.lastIndex)
                                        scrubbedBoutIdx = idx
                                    }
                                }
                        ) {
                            val w = size.width
                            val h = size.height
                            val range = (yMax - yMin).coerceAtLeast(1f)
                            val stepX = w / (vals.size - 1).coerceAtLeast(1)

                            drawChartGridLines(w, h)

                            val linePath = Path()
                            val fillPath = Path()
                            vals.forEachIndexed { i, v ->
                                val x = i * stepX
                                val y = h - ((v - yMin) / range) * h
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
                                val y = h - ((v - yMin) / range) * h
                                drawCircle(
                                    color = SomaTierColors.forHrr60(v.toInt()),
                                    radius = 3.2.dp.toPx(),
                                    center = Offset(x, y)
                                )
                            }
                            scrubbedBoutIdx?.let { idx ->
                                val v = vals.getOrNull(idx) ?: return@let
                                val sx = idx * stepX
                                val sy = h - ((v - yMin) / range) * h
                                drawScrubCursor(sx, sy, h, SomaTierColors.forHrr60(v.toInt()))
                            }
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
    onTrimNight: ((origStartMs: Long, origEndMs: Long, newStartMs: Long?, newEndMs: Long?) -> Unit)? = null,
    initialTrimMode: Boolean = false
) {
    var selectedIdx by remember(nights.size) { mutableIntStateOf(0) }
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

            // Night Selector Pills (dates only — clean!)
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
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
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

            // 1. Overnight HR Curve + Inline Draggable Timeline Trimmer + Touch Scrubbing
            if (night.hrSeries.size >= 2) {
                var scrubbedHrIdx by remember(night.startMs, night.hrSeries.size) { mutableStateOf<Int?>(null) }
                var isTrimMode by remember(night.startMs) { mutableStateOf(initialTrimMode) }
                var trimStartMin by remember(night.startMs, night.durationMin) { mutableIntStateOf(0) }
                var trimEndMin by remember(night.startMs, night.durationMin) { mutableIntStateOf(night.durationMin) }
                val activeHrPt = if (!isTrimMode) scrubbedHrIdx?.let { night.hrSeries.getOrNull(it) } else null
                val trimDurMin = (trimEndMin - trimStartMin).coerceAtLeast(0)
                val trimStartClock = clockFmt.format(Date(night.startMs + trimStartMin * 60_000L))
                val trimEndClock = clockFmt.format(Date(night.startMs + trimEndMin * 60_000L))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Overnight Heart Rate", color = InkPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            if (onTrimNight != null) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (isTrimMode) SomaTierColors.Top.copy(alpha = 0.22f) else CardInner,
                                    border = BorderStroke(1.dp, if (isTrimMode) SomaTierColors.Top else CardStroke),
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clickable {
                                            isTrimMode = !isTrimMode
                                            if (isTrimMode) {
                                                scrubbedHrIdx = null
                                                trimStartMin = 0
                                                trimEndMin = night.durationMin
                                            }
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCut,
                                            contentDescription = "Trim sleep timeline",
                                            tint = if (isTrimMode) SomaTierColors.Top else InkMuted,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                        if (isTrimMode) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = SomaTierColors.Top.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, SomaTierColors.Top.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = "$trimStartClock–$trimEndClock • ${trimDurMin / 60}h ${trimDurMin % 60}m",
                                    color = InkPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        } else if (activeHrPt != null) {
                            val ptClock = clockFmt.format(Date(night.startMs + activeHrPt.offsetMin * 60_000L))
                            ScrubReadoutPill(
                                text = "$ptClock • ${activeHrPt.hr} bpm",
                                color = patternColor,
                                onClear = { scrubbedHrIdx = null }
                            )
                        } else {
                            Text(
                                text = analysis.hrPatternLabel,
                                color = patternColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    OvernightHrGraph(
                        points = night.hrSeries,
                        durationMin = night.durationMin,
                        baselineHr = analysis.baselineHr,
                        elevatedEpisodes = analysis.elevatedEpisodes,
                        accentColor = patternColor,
                        selectedIdx = if (isTrimMode) null else scrubbedHrIdx,
                        onSelectIdx = { if (!isTrimMode) scrubbedHrIdx = it },
                        isTrimMode = isTrimMode,
                        trimStartMin = trimStartMin,
                        trimEndMin = trimEndMin,
                        onTrimRangeChange = { s, e ->
                            trimStartMin = s
                            trimEndMin = e
                        }
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 34.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(if (isTrimMode) trimStartClock else startClock, color = if (isTrimMode) SomaTierColors.Top else InkMuted, fontSize = 10.sp)
                        Text(midClock, color = InkMuted, fontSize = 10.sp)
                        Text(if (isTrimMode) trimEndClock else endClock, color = if (isTrimMode) SomaTierColors.Top else InkMuted, fontSize = 10.sp)
                    }

                    if (isTrimMode && onTrimNight != null) {
                        val hasChanged = trimStartMin > 0 || trimEndMin < night.durationMin
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = CardInner,
                                    border = BorderStroke(1.dp, CardStroke),
                                    modifier = Modifier.clickable { isTrimMode = false }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Cancel trim", tint = InkSecondary, modifier = Modifier.size(14.dp))
                                        Text("Cancel", color = InkSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFF3A121D),
                                    border = BorderStroke(1.dp, Color(0xFFF43F5E).copy(alpha = 0.45f)),
                                    modifier = Modifier.clickable {
                                        isTrimMode = false
                                        onTrimNight(night.startMs, night.endMs, null, null)
                                    }
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete night", tint = Color(0xFFF43F5E), modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (hasChanged) SomaTierColors.Top else CardInner,
                                border = BorderStroke(1.dp, if (hasChanged) SomaTierColors.Top else CardStroke),
                                modifier = Modifier.clickable(enabled = hasChanged) {
                                    isTrimMode = false
                                    val newStart = night.startMs + trimStartMin * 60_000L
                                    val newEnd = night.startMs + trimEndMin * 60_000L
                                    onTrimNight(night.startMs, night.endMs, newStart, newEnd)
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "Apply trim",
                                        tint = if (hasChanged) Color.Black else InkMuted,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        "Apply",
                                        color = if (hasChanged) Color.Black else InkMuted,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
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

            // 2. Overnight HRV Curve (with Y-axis & touch scrubbing!)
            val cleanHrvPts = night.hrvSeries.filter { it.hrvMs in 5..220 }
            if (cleanHrvPts.size >= 2) {
                var scrubbedHrvIdx by remember(night.startMs, cleanHrvPts.size) { mutableStateOf<Int?>(null) }
                val activeHrvPt = scrubbedHrvIdx?.let { cleanHrvPts.getOrNull(it) }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Overnight HRV (RMSSD)", color = InkPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (activeHrvPt != null) {
                            val ptClock = clockFmt.format(Date(night.startMs + activeHrvPt.offsetMin * 60_000L))
                            ScrubReadoutPill(
                                text = "$ptClock • ${activeHrvPt.hrvMs} ms",
                                color = SomaTierColors.forHrv(activeHrvPt.hrvMs, isSleep = true),
                                onClear = { scrubbedHrvIdx = null }
                            )
                        } else {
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
                    }
                    OvernightHrvGraph(
                        points = cleanHrvPts,
                        durationMin = night.durationMin,
                        selectedIdx = scrubbedHrvIdx,
                        onSelectIdx = { scrubbedHrvIdx = it }
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 34.dp),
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
                var scrubbedHrvDayIdx by remember(dailyHrv.size) { mutableStateOf<Int?>(null) }
                val activeDay = scrubbedHrvDayIdx?.let { dailyHrv.getOrNull(it) }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Daily HRV Baseline (${dailyHrv.size}d)", color = InkSecondary, fontSize = 12.sp)
                        if (activeDay != null) {
                            val shortDate = activeDay.dayIso.takeLast(5)
                            ScrubReadoutPill(
                                text = "$shortDate • ${activeDay.avgHrvMs} ms",
                                color = SomaTierColors.forHrv(activeDay.avgHrvMs, isSleep = true),
                                onClear = { scrubbedHrvDayIdx = null }
                            )
                        } else {
                            Text("Avg ${avgAll}ms", color = hrvColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    SimpleTrendSparkline(
                        values = dailyHrv.map { it.avgHrvMs.toFloat() },
                        lineColor = hrvColor,
                        pointColor = { SomaTierColors.forHrv(it.toInt(), isSleep = true) },
                        selectedIdx = scrubbedHrvDayIdx,
                        onSelectIdx = { scrubbedHrvDayIdx = it }
                    )
                }
            }

            val chronoNights = nights.filter { it.minHr != null }.reversed()
            if (chronoNights.size >= 2) {
                val avgMinHr = chronoNights.mapNotNull { it.minHr }.average().toInt()
                val dayFmt = remember { SimpleDateFormat("MMM dd", Locale.US) }
                var scrubbedMinHrIdx by remember(chronoNights.size) { mutableStateOf<Int?>(null) }
                val activeNight = scrubbedMinHrIdx?.let { chronoNights.getOrNull(it) }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Nightly Min HR (${chronoNights.size} nights)", color = InkSecondary, fontSize = 12.sp)
                        if (activeNight != null) {
                            ScrubReadoutPill(
                                text = "${dayFmt.format(Date(activeNight.endMs))} • ${activeNight.minHr} bpm",
                                color = SomaTierColors.Top,
                                onClear = { scrubbedMinHrIdx = null }
                            )
                        } else {
                            Text("Avg $avgMinHr bpm", color = SomaTierColors.Top, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    SimpleTrendSparkline(
                        values = chronoNights.mapNotNull { it.minHr?.toFloat() },
                        lineColor = SomaTierColors.Top,
                        pointColor = { SomaTierColors.Top },
                        selectedIdx = scrubbedMinHrIdx,
                        onSelectIdx = { scrubbedMinHrIdx = it }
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
    pointColor: (Float) -> Color,
    selectedIdx: Int? = null,
    onSelectIdx: ((Int?) -> Unit)? = null
) {
    val (yMin, yMax) = niceAxisBounds(values, step = 10f, minSpan = 20f, floorZero = true)
    ChartWithYAxis(
        height = 82.dp,
        topLabel = "${yMax.roundToInt()}",
        midLabel = "${((yMin + yMax) / 2f).roundToInt()}",
        bottomLabel = "${yMin.roundToInt()}"
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .pointerInput(values) {
                    detectTapGestures { offset ->
                        if (onSelectIdx == null || values.isEmpty()) return@detectTapGestures
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val idx = ((offset.x / w) * (values.size - 1)).roundToInt().coerceIn(0, values.lastIndex)
                        onSelectIdx(if (selectedIdx == idx) null else idx)
                    }
                }
                .pointerInput(values) {
                    detectHorizontalDragGestures { change, _ ->
                        if (onSelectIdx == null || values.isEmpty()) return@detectHorizontalDragGestures
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val idx = ((change.position.x / w) * (values.size - 1)).roundToInt().coerceIn(0, values.lastIndex)
                        onSelectIdx(idx)
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val range = (yMax - yMin).coerceAtLeast(1f)
            val stepX = w / (values.size - 1).coerceAtLeast(1)

            drawChartGridLines(w, h)

            val line = Path()
            val fill = Path()
            values.forEachIndexed { i, v ->
                val x = i * stepX
                val y = h - ((v - yMin) / range) * h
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
                val y = h - ((v - yMin) / range) * h
                drawCircle(color = pointColor(v), radius = 2.8.dp.toPx(), center = Offset(x, y))
            }
            selectedIdx?.let { idx ->
                val v = values.getOrNull(idx) ?: return@let
                val sx = idx * stepX
                val sy = h - ((v - yMin) / range) * h
                drawScrubCursor(sx, sy, h, pointColor(v))
            }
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

private fun niceAxisBounds(
    values: List<Float>,
    step: Float = 10f,
    minSpan: Float = 20f,
    floorZero: Boolean = false
): Pair<Float, Float> {
    val rawMin = values.minOrNull() ?: 40f
    val rawMax = values.maxOrNull() ?: 80f
    var lo = floor((rawMin - step * 0.25f) / step) * step
    if (floorZero) lo = lo.coerceAtLeast(0f)
    var hi = ceil((rawMax + step * 0.25f) / step) * step
    if (hi - lo < minSpan) {
        hi = lo + minSpan
    }
    return lo to hi
}

@Composable
private fun ScrubReadoutPill(
    text: String,
    color: Color,
    onClear: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
        modifier = Modifier.clickable { onClear() }
    ) {
        Text(
            text = text,
            color = InkPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}

@Composable
private fun ChartWithYAxis(
    height: Dp,
    topLabel: String,
    midLabel: String,
    bottomLabel: String,
    content: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
            .background(CardInner)
            .padding(start = 6.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .width(28.dp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = topLabel,
                color = InkMuted,
                fontSize = 9.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.End
            )
            Text(
                text = midLabel,
                color = InkMuted.copy(alpha = 0.85f),
                fontSize = 9.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.End
            )
            Text(
                text = bottomLabel,
                color = InkMuted,
                fontSize = 9.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                textAlign = TextAlign.End
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            content()
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawChartGridLines(w: Float, h: Float) {
    val gridColor = Color(0xFF1F2D46)
    val dash = PathEffect.dashPathEffect(floatArrayOf(4f, 6f), 0f)
    listOf(0f, h * 0.5f, h).forEach { y ->
        drawLine(
            color = gridColor,
            start = Offset(0f, y),
            end = Offset(w, y),
            strokeWidth = 0.8.dp.toPx(),
            pathEffect = dash
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawScrubCursor(
    x: Float,
    y: Float,
    h: Float,
    dotColor: Color
) {
    drawLine(
        color = Color.White.copy(alpha = 0.45f),
        start = Offset(x, 0f),
        end = Offset(x, h),
        strokeWidth = 1.2.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
    )
    drawCircle(color = dotColor.copy(alpha = 0.30f), radius = 9.dp.toPx(), center = Offset(x, y))
    drawCircle(color = Color.White, radius = 4.8.dp.toPx(), center = Offset(x, y))
    drawCircle(color = dotColor, radius = 2.8.dp.toPx(), center = Offset(x, y))
}

@Composable
private fun OvernightHrGraph(
    points: List<SleepHrPoint>,
    durationMin: Int,
    baselineHr: Int?,
    elevatedEpisodes: List<ElevatedHrEpisode>,
    accentColor: Color,
    selectedIdx: Int? = null,
    onSelectIdx: ((Int?) -> Unit)? = null,
    isTrimMode: Boolean = false,
    trimStartMin: Int = 0,
    trimEndMin: Int = durationMin,
    onTrimRangeChange: ((Int, Int) -> Unit)? = null
) {
    val safeDur = durationMin.coerceAtLeast(1).toFloat()
    val minPt = points.minByOrNull { it.hr }
    val (minVal, maxVal) = niceAxisBounds(
        points.flatMap { listOf(it.minHr.toFloat(), it.maxHr.toFloat()) },
        step = 5f,
        minSpan = 20f,
        floorZero = false
    )
    var activeTrimHandle by remember(isTrimMode) { mutableIntStateOf(0) } // 0 = none, 1 = left, 2 = right
    val currentTrimStart by androidx.compose.runtime.rememberUpdatedState(trimStartMin)
    val currentTrimEnd by androidx.compose.runtime.rememberUpdatedState(trimEndMin)

    fun nearestIndexForX(xPx: Float, widthPx: Float): Int {
        val frac = (xPx / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val targetMin = frac * safeDur
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        points.forEachIndexed { i, p ->
            val d = abs(p.offsetMin - targetMin)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    fun xToSnappedMin(xPx: Float, widthPx: Float): Int {
        val frac = (xPx / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val raw = (frac * durationMin).roundToInt()
        return ((raw + 2) / 5 * 5).coerceIn(0, durationMin)
    }

    ChartWithYAxis(
        height = 116.dp,
        topLabel = "${maxVal.roundToInt()}",
        midLabel = "${((minVal + maxVal) / 2f).roundToInt()}",
        bottomLabel = "${minVal.roundToInt()}"
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .pointerInput(points, durationMin, isTrimMode) {
                    detectTapGestures { offset ->
                        if (isTrimMode) {
                            if (onTrimRangeChange == null) return@detectTapGestures
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val leftX = (currentTrimStart / safeDur) * w
                            val rightX = (currentTrimEnd / safeDur) * w
                            val minGap = 60.coerceAtMost(durationMin)
                            val targetMin = xToSnappedMin(offset.x, w)
                            if (abs(offset.x - leftX) <= abs(offset.x - rightX)) {
                                onTrimRangeChange(targetMin.coerceIn(0, (currentTrimEnd - minGap).coerceAtLeast(0)), currentTrimEnd)
                            } else {
                                onTrimRangeChange(currentTrimStart, targetMin.coerceIn((currentTrimStart + minGap).coerceAtMost(durationMin), durationMin))
                            }
                        } else {
                            if (onSelectIdx == null || points.isEmpty()) return@detectTapGestures
                            val idx = nearestIndexForX(offset.x, size.width.toFloat())
                            onSelectIdx(if (selectedIdx == idx) null else idx)
                        }
                    }
                }
                .pointerInput(points, durationMin, isTrimMode) {
                    detectHorizontalDragGestures(
                        onDragStart = { startOffset ->
                            if (isTrimMode) {
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val leftX = (currentTrimStart / safeDur) * w
                                val rightX = (currentTrimEnd / safeDur) * w
                                activeTrimHandle = if (abs(startOffset.x - leftX) <= abs(startOffset.x - rightX)) 1 else 2
                            }
                        },
                        onDragEnd = { activeTrimHandle = 0 },
                        onDragCancel = { activeTrimHandle = 0 }
                    ) { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        if (isTrimMode) {
                            if (onTrimRangeChange == null) return@detectHorizontalDragGestures
                            val minGap = 60.coerceAtMost(durationMin)
                            val snapped = xToSnappedMin(change.position.x, w)
                            if (activeTrimHandle == 1) {
                                onTrimRangeChange(
                                    snapped.coerceIn(0, (currentTrimEnd - minGap).coerceAtLeast(0)),
                                    currentTrimEnd
                                )
                            } else if (activeTrimHandle == 2) {
                                onTrimRangeChange(
                                    currentTrimStart,
                                    snapped.coerceIn((currentTrimStart + minGap).coerceAtMost(durationMin), durationMin)
                                )
                            }
                        } else {
                            if (onSelectIdx == null || points.isEmpty()) return@detectHorizontalDragGestures
                            onSelectIdx(nearestIndexForX(change.position.x, w))
                        }
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val range = (maxVal - minVal).coerceAtLeast(10f)

            drawChartGridLines(w, h)

            // Highlight sustained mid-night HR elevation zones in warm amber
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

            // Subtle dashed sleep baseline HR line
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
                drawCircle(color = Color.White, radius = 4.2.dp.toPx(), center = Offset(nx, ny))
                drawCircle(color = accentColor, radius = 2.6.dp.toPx(), center = Offset(nx, ny))
            }

            if (isTrimMode) {
                val leftX = (trimStartMin / safeDur).coerceIn(0f, 1f) * w
                val rightX = (trimEndMin / safeDur).coerceIn(0f, 1f) * w
                val scrimColor = Color(0xBD060A12)
                if (leftX > 0f) {
                    drawRect(color = scrimColor, topLeft = Offset(0f, 0f), size = Size(leftX, h))
                }
                if (rightX < w) {
                    drawRect(color = scrimColor, topLeft = Offset(rightX, 0f), size = Size(w - rightX, h))
                }
                // Active trim window top & bottom neon rails
                drawLine(
                    color = SomaTierColors.Top.copy(alpha = 0.85f),
                    start = Offset(leftX, 1.dp.toPx()),
                    end = Offset(rightX, 1.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
                drawLine(
                    color = SomaTierColors.Top.copy(alpha = 0.85f),
                    start = Offset(leftX, h - 1.dp.toPx()),
                    end = Offset(rightX, h - 1.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
                // Draggable left & right pill handles
                listOf(leftX to (activeTrimHandle == 1), rightX to (activeTrimHandle == 2)).forEach { (hx, active) ->
                    val pillW = (if (active) 12.dp else 10.dp).toPx()
                    val pillH = (if (active) 34.dp else 28.dp).toPx()
                    val clampedX = hx.coerceIn(pillW * 0.5f, w - pillW * 0.5f)
                    drawLine(
                        color = SomaTierColors.Top,
                        start = Offset(clampedX, 0f),
                        end = Offset(clampedX, h),
                        strokeWidth = 2.dp.toPx()
                    )
                    drawRoundRect(
                        color = if (active) Color.White else SomaTierColors.Top,
                        topLeft = Offset(clampedX - pillW * 0.5f, (h - pillH) * 0.5f),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(pillW * 0.5f, pillW * 0.5f)
                    )
                    // Center grip tick inside handle
                    drawLine(
                        color = Color(0xFF0A101D),
                        start = Offset(clampedX, (h - pillH * 0.42f) * 0.5f),
                        end = Offset(clampedX, (h + pillH * 0.42f) * 0.5f),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            } else {
                // Active interactive scrub cursor
                selectedIdx?.let { idx ->
                    val p = points.getOrNull(idx) ?: return@let
                    val sx = (p.offsetMin / safeDur).coerceIn(0f, 1f) * w
                    val sy = h - ((p.hr - minVal) / range) * h
                    drawScrubCursor(sx, sy, h, accentColor)
                }
            }
        }
    }
}

@Composable
private fun OvernightHrvGraph(
    points: List<SleepHrvPoint>,
    durationMin: Int,
    selectedIdx: Int? = null,
    onSelectIdx: ((Int?) -> Unit)? = null
) {
    val safeDur = durationMin.coerceAtLeast(1).toFloat()
    val (minVal, maxVal) = niceAxisBounds(
        points.map { it.hrvMs.toFloat() },
        step = 10f,
        minSpan = 30f,
        floorZero = true
    )

    fun nearestIndexForX(xPx: Float, widthPx: Float): Int {
        val frac = (xPx / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val targetMin = frac * safeDur
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        points.forEachIndexed { i, p ->
            val d = abs(p.offsetMin - targetMin)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    ChartWithYAxis(
        height = 104.dp,
        topLabel = "${maxVal.roundToInt()}",
        midLabel = "${((minVal + maxVal) / 2f).roundToInt()}",
        bottomLabel = "${minVal.roundToInt()}"
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .pointerInput(points, durationMin) {
                    detectTapGestures { offset ->
                        if (onSelectIdx == null || points.isEmpty()) return@detectTapGestures
                        val idx = nearestIndexForX(offset.x, size.width.toFloat())
                        onSelectIdx(if (selectedIdx == idx) null else idx)
                    }
                }
                .pointerInput(points, durationMin) {
                    detectHorizontalDragGestures { change, _ ->
                        if (onSelectIdx == null || points.isEmpty()) return@detectHorizontalDragGestures
                        change.consume()
                        onSelectIdx(nearestIndexForX(change.position.x, size.width.toFloat()))
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val range = (maxVal - minVal).coerceAtLeast(10f)

            drawChartGridLines(w, h)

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
                    radius = 3.dp.toPx(),
                    center = Offset(x, y)
                )
            }
            selectedIdx?.let { idx ->
                val p = points.getOrNull(idx) ?: return@let
                val sx = (p.offsetMin / safeDur).coerceIn(0f, 1f) * w
                val sy = h - ((p.hrvMs - minVal) / range) * h
                drawScrubCursor(sx, sy, h, SomaTierColors.forHrv(p.hrvMs, isSleep = true))
            }
        }
    }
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
