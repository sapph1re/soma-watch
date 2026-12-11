package com.aisling.somawatch

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object HealthConnectManager {
    private const val TAG = "SomaHealthConnect"

    val REQUIRED_PERMISSIONS = setOf(
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
        HealthPermission.getReadPermission(RestingHeartRateRecord::class)
    )

    fun isAvailable(context: Context): Boolean {
        return HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }

    fun createHealthConnectSettingsIntent(): Intent {
        return Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun hasAllPermissions(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!isAvailable(context)) return@withContext false
        runCatching {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            granted.containsAll(REQUIRED_PERMISSIONS)
        }.getOrDefault(false)
    }

    suspend fun syncLast30Days(context: Context): Result<String> = withContext(Dispatchers.IO) {
        if (!isAvailable(context)) {
            return@withContext Result.failure(IllegalStateException("Health Connect is not installed on this phone"))
        }

        try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            if (granted.none { it in REQUIRED_PERMISSIONS }) {
                return@withContext Result.failure(IllegalStateException("Health Connect permissions required"))
            }

            val now = Instant.now()
            val start30d = now.minus(30, ChronoUnit.DAYS)
            val db = SomaHealthDb.get(context)
            val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

            // 1. Read HRV RMSSD records for last 30 days & aggregate by day
            val hrvRecords = runCatching {
                client.readRecords(
                    ReadRecordsRequest(
                        recordType = HeartRateVariabilityRmssdRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start30d, now)
                    )
                ).records
            }.getOrDefault(emptyList())

            val hrvByDay = hrvRecords.groupBy { dayFmt.format(Date.from(it.time)) }
            hrvByDay.forEach { (day, list) ->
                val values = list.map { it.heartRateVariabilityMillis.roundToInt() }.filter { it > 0 }
                if (values.isNotEmpty()) {
                    db.upsertDailyHrv(
                        dayIso = day,
                        avgMs = values.average().roundToInt(),
                        minMs = values.min(),
                        maxMs = values.max(),
                        count = values.size
                    )
                }
            }

            // 2. Read Sleep Sessions for last 30 days and correlate with Sleep HR & Sleep HRV
            val sleepRecords = runCatching {
                client.readRecords(
                    ReadRecordsRequest(
                        recordType = SleepSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start30d, now)
                    )
                ).records
            }.getOrDefault(emptyList())

            for (session in sleepRecords) {
                val startMs = session.startTime.toEpochMilli()
                val endMs = session.endTime.toEpochMilli()
                val durationMin = ((endMs - startMs) / 60_000L).toInt().coerceAtLeast(1)

                var deepMin = 0
                var remMin = 0
                var lightMin = 0
                var awakeMin = 0
                for (stage in session.stages) {
                    val mins = ((stage.endTime.toEpochMilli() - stage.startTime.toEpochMilli()) / 60_000L).toInt()
                    when (stage.stage) {
                        SleepSessionRecord.STAGE_TYPE_DEEP -> deepMin += mins
                        SleepSessionRecord.STAGE_TYPE_REM -> remMin += mins
                        SleepSessionRecord.STAGE_TYPE_LIGHT, SleepSessionRecord.STAGE_TYPE_SLEEPING -> lightMin += mins
                        SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> awakeMin += mins
                    }
                }

                // Query timestamped Heart Rate samples inside this sleep window & bucket into 5-min curve
                val rawHrSamples = runCatching {
                    client.readRecords(
                        ReadRecordsRequest(
                            recordType = HeartRateRecord::class,
                            timeRangeFilter = TimeRangeFilter.between(session.startTime, session.endTime)
                        )
                    ).records.flatMap { it.samples }
                        .filter { it.beatsPerMinute in 30L..200L }
                        .sortedBy { it.time }
                }.getOrDefault(emptyList())

                val hrBuckets = rawHrSamples.groupBy { s ->
                    val offsetMin = ((s.time.toEpochMilli() - startMs) / 60_000L).toInt().coerceAtLeast(0)
                    (offsetMin / 5) * 5
                }
                val hrSeries = hrBuckets.entries.sortedBy { it.key }.map { (binMin, samples) ->
                    val bpms = samples.map { it.beatsPerMinute.toInt() }
                    SleepHrPoint(
                        offsetMin = binMin,
                        hr = bpms.average().roundToInt(),
                        minHr = bpms.min(),
                        maxHr = bpms.max()
                    )
                }

                val hrvSeries = hrvRecords
                    .filter { !it.time.isBefore(session.startTime) && !it.time.isAfter(session.endTime) }
                    .sortedBy { it.time }
                    .mapNotNull { rec ->
                        val ms = rec.heartRateVariabilityMillis.roundToInt()
                        if (ms > 0) {
                            val offsetMin = ((rec.time.toEpochMilli() - startMs) / 60_000L).toInt().coerceAtLeast(0)
                            SleepHrvPoint(offsetMin = offsetMin, hrvMs = ms)
                        } else null
                    }

                val analysis = SleepDynamicsAnalyzer.analyze(durationMin, hrSeries, hrvSeries)
                val hrValues = rawHrSamples.map { it.beatsPerMinute.toInt() }
                val cleanHrvAvg = analysis.hrvCleanAvgMs
                    ?: hrvSeries.map { it.hrvMs }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()

                db.upsertSleepSession(
                    startMs = startMs,
                    endMs = endMs,
                    durationMin = durationMin,
                    avgHr = if (hrValues.isNotEmpty()) hrValues.average().roundToInt() else null,
                    minHr = hrValues.minOrNull(),
                    avgHrvMs = cleanHrvAvg,
                    deepMin = deepMin,
                    remMin = remMin,
                    lightMin = lightMin,
                    awakeMin = awakeMin,
                    hrSeriesJson = SleepDynamicsAnalyzer.hrSeriesToJson(hrSeries),
                    hrvSeriesJson = SleepDynamicsAnalyzer.hrvSeriesToJson(hrvSeries),
                    analysisJson = SleepDynamicsAnalyzer.analysisToJson(analysis)
                )
            }

            // Refresh export JSON file automatically for ADB/Claude Code pulling
            db.writeExportFile(context)

            val watchNights = db.loadRecentSleepNights(14).size
            val msg = if (sleepRecords.isEmpty()) {
                if (watchNights > 0) {
                    "HC: 0 sessions (enable Samsung Health → Health Connect) • $watchNights Soma Watch night(s) loaded"
                } else {
                    "0 sleep nights in Health Connect — open Samsung Health → Settings → Health Connect → Allow all. Soma Watch also logs overnight HR/HRV automatically tonight."
                }
            } else {
                "Synced ${sleepRecords.size} HC sleep nights, ${hrvRecords.size} HC HRV samples (+ Soma Watch overnight curves)"
            }
            Log.i(TAG, msg)
            Result.success(msg)
        } catch (e: Exception) {
            Log.e(TAG, "Health Connect sync error", e)
            Result.failure(e)
        }
    }
}
