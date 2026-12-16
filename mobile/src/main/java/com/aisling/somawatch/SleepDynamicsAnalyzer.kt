package com.aisling.somawatch

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

data class SleepHrPoint(
    val offsetMin: Int,
    val hr: Int,
    val minHr: Int = hr,
    val maxHr: Int = hr
)

data class SleepHrvPoint(
    val offsetMin: Int,
    val hrvMs: Int
)

data class ElevatedHrEpisode(
    val startOffsetMin: Int,
    val endOffsetMin: Int,
    val durationMin: Int,
    val avgHr: Int,
    val deltaAboveBaseline: Int
)

data class SleepDynamicsAnalysis(
    val nadirHr: Int? = null,
    val nadirPctOfNight: Int? = null,
    val baselineHr: Int? = null,
    val hrStartAvg: Int? = null,
    val hrDipPct: Int? = null,
    val hrPatternLabel: String = "Insufficient HR data",
    val hrPatternTier: String = "neutral", // "top", "good", "fair", "poor"
    val hrvFirstHalfMs: Int? = null,
    val hrvSecondHalfMs: Int? = null,
    val hrvSlopeDeltaMs: Int? = null,
    val hrvCleanAvgMs: Int? = null,
    val artifactSpikeCount: Int = 0,
    val elevatedEpisodes: List<ElevatedHrEpisode> = emptyList(),
    val insights: List<String> = emptyList()
)

data class SleepNightDetail(
    val startMs: Long,
    val endMs: Long,
    val durationMin: Int,
    val avgHr: Int?,
    val minHr: Int?,
    val avgHrvMs: Int?,
    val deepMin: Int,
    val remMin: Int,
    val lightMin: Int,
    val awakeMin: Int,
    val hrSeries: List<SleepHrPoint> = emptyList(),
    val hrvSeries: List<SleepHrvPoint> = emptyList(),
    val analysis: SleepDynamicsAnalysis = SleepDynamicsAnalysis(),
    val source: String = "Health Connect"
)

data class WorkoutRecord(
    val timestamp: Long,
    val durationSec: Int,
    val avgHr: Int,
    val peakHr: Int,
    val hrvMs: Int?,
    val hrr1: Int?,
    val hrr2: Int?,
    val z2Sec: Int,
    val z3Sec: Int,
    val vigSec: Int,
    val activityType: String = "run",
    val avgDb: Int = 0,
    val peakDb: Int = 0
)

data class DailyHrvPoint(
    val dayIso: String,
    val avgHrvMs: Int,
    val minHrvMs: Int,
    val maxHrvMs: Int,
    val sampleCount: Int
)

data class WatchLogEntry(
    val timestamp: Long,
    val message: String
)

data class RecoveryBoutRecord(
    val timestamp: Long,
    val peakHr: Int,
    val endHr: Int,
    val dropBpm: Int,
    val observedSec: Int,
    val tauSec: Int,
    val slopeBpmMin: Int,
    val projectedHrr60: Int,
    val confidence: String,
    val restType: String,
    val context: String
)

data class RecoveryAggregate(
    val avgTau7d: Int? = null,
    val avgEhrr7d: Int? = null,
    val avgTau30d: Int? = null,
    val avgEhrr30d: Int? = null,
    val latestHrr1: Int? = null,
    val count7d: Int = 0,
    val count30d: Int = 0,
    val recentBouts: List<RecoveryBoutRecord> = emptyList()
)

/**
 * Analyzes full-night HR & HRV time-series dynamics beyond simple nightly averages:
 *  - HR nadir timing ("hammock" early dip vs late sympathetic load)
 *  - Overnight HR dip % (first 45 min vs nadir)
 *  - HRV first-half vs second-half vagal recovery slope + PPG missed-beat artifact filtering (>220 ms)
 */
object SleepDynamicsAnalyzer {

    fun analyze(
        durationMin: Int,
        hrSeries: List<SleepHrPoint>,
        hrvSeries: List<SleepHrvPoint>
    ): SleepDynamicsAnalysis {
        val safeDur = durationMin.coerceAtLeast(1)
        val insights = mutableListOf<String>()

        var nadirHr: Int? = null
        var nadirPct: Int? = null
        var baselineHr: Int? = null
        var hrStartAvg: Int? = null
        var hrDipPct: Int? = null
        var hrPatternLabel = "No overnight HR curve"
        var hrPatternTier = "neutral"
        val elevatedEpisodes = mutableListOf<ElevatedHrEpisode>()

        if (hrSeries.size >= 4) {
            val sortedSeries = hrSeries.sortedBy { it.offsetMin }
            val minPt = sortedSeries.minBy { it.hr }
            nadirHr = minPt.hr
            nadirPct = ((minPt.offsetMin.toDouble() / safeDur.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)

            // Robust resting sleep baseline = 25th percentile of overnight HR
            val sortedHrs = sortedSeries.map { it.hr }.sorted()
            val p25Idx = ((sortedHrs.size - 1) * 0.25).roundToInt().coerceIn(0, sortedHrs.lastIndex)
            val p25Baseline = sortedHrs[p25Idx]
            baselineHr = p25Baseline

            val earlyPts = sortedSeries.filter { it.offsetMin <= 45 }.ifEmpty { sortedSeries.take(3) }
            hrStartAvg = earlyPts.map { it.hr }.average().roundToInt()
            if (hrStartAvg > 0) {
                hrDipPct = (((hrStartAvg - nadirHr).toDouble() / hrStartAvg.toDouble()) * 100.0).roundToInt()
            }

            // Detect sustained mid-night HR elevation episodes (>= 30 min where HR >= baseline + 8 bpm)
            val thresholdHr = p25Baseline + 8
            var runStartIdx = -1
            var gapCount = 0

            fun flushEpisode(startIdx: Int, endIdx: Int) {
                if (startIdx < 0 || endIdx <= startIdx) return
                val slice = sortedSeries.subList(startIdx, endIdx + 1)
                val highPts = slice.filter { it.hr >= thresholdHr }
                if (highPts.size < 2) return
                val startMin = highPts.first().offsetMin
                val endMin = highPts.last().offsetMin
                // Estimate window width including sampling bin (15m for watch logger, 5m for HC)
                val avgStep = if (sortedSeries.size >= 2) {
                    ((sortedSeries.last().offsetMin - sortedSeries.first().offsetMin) / (sortedSeries.size - 1)).coerceIn(5, 20)
                } else 10
                val durMin = (endMin - startMin) + avgStep
                if (durMin >= 30) {
                    val avg = highPts.map { it.hr }.average().roundToInt()
                    val delta = avg - p25Baseline
                    if (delta >= 7) {
                        elevatedEpisodes.add(
                            ElevatedHrEpisode(
                                startOffsetMin = startMin,
                                endOffsetMin = (endMin + avgStep).coerceAtMost(safeDur),
                                durationMin = durMin,
                                avgHr = avg,
                                deltaAboveBaseline = delta
                            )
                        )
                    }
                }
            }

            for (i in sortedSeries.indices) {
                val p = sortedSeries[i]
                if (p.hr >= thresholdHr) {
                    if (runStartIdx < 0) runStartIdx = i
                    gapCount = 0
                } else if (runStartIdx >= 0) {
                    gapCount++
                    if (gapCount >= 2) {
                        flushEpisode(runStartIdx, i - gapCount)
                        runStartIdx = -1
                        gapCount = 0
                    }
                }
            }
            if (runStartIdx >= 0) {
                flushEpisode(runStartIdx, sortedSeries.lastIndex - gapCount)
            }

            when {
                nadirPct <= 48 -> {
                    hrPatternLabel = "Early HR hammock (nadir @ $nadirPct%)"
                    hrPatternTier = "top"
                    insights.add("Early HR nadir at $nadirPct% of sleep ($nadirHr bpm) — strong autonomic recovery")
                }
                nadirPct <= 68 -> {
                    hrPatternLabel = "Mid-night HR dip (nadir @ $nadirPct%)"
                    hrPatternTier = "good"
                    insights.add("Mid-night HR nadir at $nadirPct% ($nadirHr bpm) — solid overnight recovery")
                }
                nadirPct <= 82 -> {
                    hrPatternLabel = "Late HR dip (nadir @ $nadirPct%)"
                    hrPatternTier = "fair"
                    insights.add("Late HR nadir at $nadirPct% ($nadirHr bpm) — possible late meal, stress, or late workout")
                }
                else -> {
                    hrPatternLabel = "Delayed HR recovery (nadir @ $nadirPct%)"
                    hrPatternTier = "poor"
                    insights.add("HR stayed elevated until $nadirPct% of sleep — high evening sympathetic load")
                }
            }

            elevatedEpisodes.forEach { ep ->
                val sh = ep.startOffsetMin / 60
                val sm = ep.startOffsetMin % 60
                val eh = ep.endOffsetMin / 60
                val em = ep.endOffsetMin % 60
                val dh = ep.durationMin / 60
                val dm = ep.durationMin % 60
                val durTxt = if (dh > 0) "${dh}h${dm}m" else "${dm}m"
                insights.add(
                    "Sustained HR elevation +${sh}h%02d–+${eh}h%02d ($durTxt): avg ${ep.avgHr} vs ${p25Baseline} bpm baseline (+${ep.deltaAboveBaseline} bpm)".format(sm, em)
                )
            }

            if (hrDipPct != null && hrDipPct < 8) {
                insights.add("Shallow overnight HR dip ($hrDipPct%, $hrStartAvg→$nadirHr bpm)")
            } else if (hrDipPct != null && hrDipPct >= 14) {
                insights.add("Deep restorative HR dip (-$hrDipPct%, $hrStartAvg→$nadirHr bpm)")
            }
        }

        val cleanHrv = hrvSeries.filter { it.hrvMs in 5..220 }
        val artifactCount = hrvSeries.size - cleanHrv.size
        var hrvFirst: Int? = null
        var hrvSecond: Int? = null
        var hrvDelta: Int? = null
        val hrvCleanAvg = if (cleanHrv.isNotEmpty()) cleanHrv.map { it.hrvMs }.average().roundToInt() else null

        if (cleanHrv.size >= 4) {
            val midMin = safeDur / 2
            val firstHalf = cleanHrv.filter { it.offsetMin <= midMin }
            val secondHalf = cleanHrv.filter { it.offsetMin > midMin }
            if (firstHalf.isNotEmpty() && secondHalf.isNotEmpty()) {
                hrvFirst = firstHalf.map { it.hrvMs }.average().roundToInt()
                hrvSecond = secondHalf.map { it.hrvMs }.average().roundToInt()
                hrvDelta = hrvSecond - hrvFirst
                when {
                    hrvDelta >= 8 -> insights.add("HRV climbed +${hrvDelta}ms in 2nd half (${hrvFirst}→${hrvSecond}ms) — strong vagal rebound")
                    hrvDelta <= -10 -> insights.add("HRV dropped ${hrvDelta}ms in 2nd half (${hrvFirst}→${hrvSecond}ms) — lighter/fragmented morning sleep")
                    else -> insights.add("Steady overnight HRV (${hrvFirst}→${hrvSecond}ms)")
                }
            }
        }
        if (artifactCount > 0) {
            insights.add("Filtered $artifactCount optical PPG spike(s) >220ms for clean trend")
        }

        return SleepDynamicsAnalysis(
            nadirHr = nadirHr,
            nadirPctOfNight = nadirPct,
            baselineHr = baselineHr,
            hrStartAvg = hrStartAvg,
            hrDipPct = hrDipPct,
            hrPatternLabel = hrPatternLabel,
            hrPatternTier = hrPatternTier,
            hrvFirstHalfMs = hrvFirst,
            hrvSecondHalfMs = hrvSecond,
            hrvSlopeDeltaMs = hrvDelta,
            hrvCleanAvgMs = hrvCleanAvg,
            artifactSpikeCount = artifactCount,
            elevatedEpisodes = elevatedEpisodes,
            insights = insights
        )
    }

    fun hrSeriesToJson(list: List<SleepHrPoint>): String {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("t", p.offsetMin)
                    put("hr", p.hr)
                    put("min", p.minHr)
                    put("max", p.maxHr)
                }
            )
        }
        return arr.toString()
    }

    fun parseHrSeries(raw: String?): List<SleepHrPoint> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val hr = o.optInt("hr", 0)
                    if (hr > 0) {
                        add(
                            SleepHrPoint(
                                offsetMin = o.optInt("t", 0),
                                hr = hr,
                                minHr = o.optInt("min", hr),
                                maxHr = o.optInt("max", hr)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun hrvSeriesToJson(list: List<SleepHrvPoint>): String {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("t", p.offsetMin)
                    put("v", p.hrvMs)
                }
            )
        }
        return arr.toString()
    }

    fun parseHrvSeries(raw: String?): List<SleepHrvPoint> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val v = o.optInt("v", 0)
                    if (v > 0) add(SleepHrvPoint(offsetMin = o.optInt("t", 0), hrvMs = v))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun analysisToJson(a: SleepDynamicsAnalysis): String = JSONObject().apply {
        put("nadir_hr", a.nadirHr ?: JSONObject.NULL)
        put("nadir_pct", a.nadirPctOfNight ?: JSONObject.NULL)
        put("baseline_hr", a.baselineHr ?: JSONObject.NULL)
        put("hr_start_avg", a.hrStartAvg ?: JSONObject.NULL)
        put("hr_dip_pct", a.hrDipPct ?: JSONObject.NULL)
        put("hr_pattern", a.hrPatternLabel)
        put("hr_tier", a.hrPatternTier)
        put("hrv_first_half", a.hrvFirstHalfMs ?: JSONObject.NULL)
        put("hrv_second_half", a.hrvSecondHalfMs ?: JSONObject.NULL)
        put("hrv_delta", a.hrvSlopeDeltaMs ?: JSONObject.NULL)
        put("hrv_clean_avg", a.hrvCleanAvgMs ?: JSONObject.NULL)
        put("artifacts", a.artifactSpikeCount)
        val epArr = JSONArray()
        a.elevatedEpisodes.forEach { ep ->
            epArr.put(
                JSONObject().apply {
                    put("start_min", ep.startOffsetMin)
                    put("end_min", ep.endOffsetMin)
                    put("dur_min", ep.durationMin)
                    put("avg_hr", ep.avgHr)
                    put("delta", ep.deltaAboveBaseline)
                }
            )
        }
        put("elevated_episodes", epArr)
        put("insights", JSONArray(a.insights))
    }.toString()

    fun parseAnalysis(raw: String?): SleepDynamicsAnalysis {
        if (raw.isNullOrBlank()) return SleepDynamicsAnalysis()
        return runCatching {
            val o = JSONObject(raw)
            val insArr = o.optJSONArray("insights")
            val ins = buildList {
                if (insArr != null) {
                    for (i in 0 until insArr.length()) {
                        insArr.optString(i)?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
            val epArr = o.optJSONArray("elevated_episodes")
            val eps = buildList {
                if (epArr != null) {
                    for (i in 0 until epArr.length()) {
                        val eo = epArr.optJSONObject(i) ?: continue
                        add(
                            ElevatedHrEpisode(
                                startOffsetMin = eo.optInt("start_min", 0),
                                endOffsetMin = eo.optInt("end_min", 0),
                                durationMin = eo.optInt("dur_min", 0),
                                avgHr = eo.optInt("avg_hr", 0),
                                deltaAboveBaseline = eo.optInt("delta", 0)
                            )
                        )
                    }
                }
            }
            SleepDynamicsAnalysis(
                nadirHr = if (o.isNull("nadir_hr")) null else o.optInt("nadir_hr"),
                nadirPctOfNight = if (o.isNull("nadir_pct")) null else o.optInt("nadir_pct"),
                baselineHr = if (o.isNull("baseline_hr")) null else o.optInt("baseline_hr"),
                hrStartAvg = if (o.isNull("hr_start_avg")) null else o.optInt("hr_start_avg"),
                hrDipPct = if (o.isNull("hr_dip_pct")) null else o.optInt("hr_dip_pct"),
                hrPatternLabel = o.optString("hr_pattern", "Insufficient HR data"),
                hrPatternTier = o.optString("hr_tier", "neutral"),
                hrvFirstHalfMs = if (o.isNull("hrv_first_half")) null else o.optInt("hrv_first_half"),
                hrvSecondHalfMs = if (o.isNull("hrv_second_half")) null else o.optInt("hrv_second_half"),
                hrvSlopeDeltaMs = if (o.isNull("hrv_delta")) null else o.optInt("hrv_delta"),
                hrvCleanAvgMs = if (o.isNull("hrv_clean_avg")) null else o.optInt("hrv_clean_avg"),
                artifactSpikeCount = o.optInt("artifacts", 0),
                elevatedEpisodes = eps,
                insights = ins
            )
        }.getOrDefault(SleepDynamicsAnalysis())
    }
}
