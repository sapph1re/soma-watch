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

    val PERM_READ_SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)
    val PERM_READ_HR = HealthPermission.getReadPermission(HeartRateRecord::class)
    val PERM_READ_HRV = HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
    val PERM_READ_RHR = HealthPermission.getReadPermission(RestingHeartRateRecord::class)

    val REQUIRED_PERMISSIONS = setOf(
        PERM_READ_SLEEP,
        PERM_READ_HR,
        PERM_READ_HRV,
        PERM_READ_RHR
    )

    fun sdkStatus(context: Context): Int = HealthConnectClient.getSdkStatus(context)

    fun isAvailable(context: Context): Boolean = sdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    fun createHealthConnectSettingsIntent(): Intent {
        return Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun getGrantedPermissions(context: Context): Set<String> = withContext(Dispatchers.IO) {
        if (!isAvailable(context)) return@withContext emptySet()
        try {
            val client = HealthConnectClient.getOrCreate(context)
            client.permissionController.getGrantedPermissions()
        } catch (e: Exception) {
            Log.e(TAG, "getGrantedPermissions failed", e)
            emptySet()
        }
    }

    suspend fun hasReadablePermissions(context: Context): Boolean {
        val granted = getGrantedPermissions(context)
        return PERM_READ_SLEEP in granted || PERM_READ_HR in granted
    }

    suspend fun syncLast30Days(context: Context): Result<String> = withContext(Dispatchers.IO) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val status = sdkStatus(context)
        if (status != HealthConnectClient.SDK_AVAILABLE) {
            val reason = when (status) {
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED ->
                    "[$ts] Health Connect needs an update in Google Play"
                else ->
                    "[$ts] Health Connect SDK unavailable (code $status)"
            }
            return@withContext Result.failure(IllegalStateException(reason))
        }

        try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()

            val hasSleep = PERM_READ_SLEEP in granted
            val hasHr = PERM_READ_HR in granted
            val hasHrv = PERM_READ_HRV in granted
            val permBadge = "Perms[Sleep:${if (hasSleep) "✓" else "✗"} HR:${if (hasHr) "✓" else "✗"} HRV:${if (hasHrv) "✓" else "✗"}]"

            if (!hasSleep && !hasHr && !hasHrv) {
                return@withContext Result.failure(
                    IllegalStateException("[$ts] $permBadge — tap gear icon → App permissions → Soma Watch → Allow all")
                )
            }

            val now = Instant.now()
            val start29d = now.minus(29, ChronoUnit.DAYS)
            val db = SomaHealthDb.get(context)
            val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val errors = mutableListOf<String>()

            // 1. Read HRV RMSSD records (paginated, only if permitted)
            val hrvRecords = mutableListOf<HeartRateVariabilityRmssdRecord>()
            if (hasHrv) {
                try {
                    var token: String? = null
                    do {
                        val resp = client.readRecords(
                            ReadRecordsRequest(
                                recordType = HeartRateVariabilityRmssdRecord::class,
                                timeRangeFilter = TimeRangeFilter.between(start29d, now),
                                pageToken = token
                            )
                        )
                        hrvRecords.addAll(resp.records)
                        token = resp.pageToken
                    } while (token != null && hrvRecords.size < 5000)
                } catch (e: Exception) {
                    Log.e(TAG, "HRV read failed", e)
                    errors.add("HRV: ${e.javaClass.simpleName}: ${e.localizedMessage}")
                }
            }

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

            // 2. Read Sleep Sessions (paginated, only if permitted)
            val sleepRecords = mutableListOf<SleepSessionRecord>()
            if (hasSleep) {
                try {
                    var token: String? = null
                    do {
                        val resp = client.readRecords(
                            ReadRecordsRequest(
                                recordType = SleepSessionRecord::class,
                                timeRangeFilter = TimeRangeFilter.between(start29d, now),
                                pageToken = token
                            )
                        )
                        sleepRecords.addAll(resp.records)
                        token = resp.pageToken
                    } while (token != null && sleepRecords.size < 200)
                } catch (e: Exception) {
                    Log.e(TAG, "Sleep read failed", e)
                    errors.add("Sleep: ${e.javaClass.simpleName}: ${e.localizedMessage}")
                }
            }

            var totalSleepHrSamples = 0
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
                val rawHrSamples = if (hasHr) {
                    try {
                        val samples = mutableListOf<HeartRateRecord.Sample>()
                        var token: String? = null
                        do {
                            val resp = client.readRecords(
                                ReadRecordsRequest(
                                    recordType = HeartRateRecord::class,
                                    timeRangeFilter = TimeRangeFilter.between(session.startTime, session.endTime),
                                    pageToken = token
                                )
                            )
                            resp.records.forEach { rec -> samples.addAll(rec.samples) }
                            token = resp.pageToken
                        } while (token != null && samples.size < 10_000)
                        samples.filter { it.beatsPerMinute in 30L..200L }.sortedBy { it.time }
                    } catch (e: Exception) {
                        Log.e(TAG, "Sleep HR read failed", e)
                        emptyList()
                    }
                } else {
                    emptyList()
                }
                totalSleepHrSamples += rawHrSamples.size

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

            // Diagnostic check when 0 sleep sessions came back: check if ANY HR exists in HC (last 3 days)
            var recentHrDiag = ""
            if (sleepRecords.isEmpty() && hasHr) {
                try {
                    val hr3d = client.readRecords(
                        ReadRecordsRequest(
                            recordType = HeartRateRecord::class,
                            timeRangeFilter = TimeRangeFilter.between(now.minus(3, ChronoUnit.DAYS), now)
                        )
                    ).records
                    val totalPts = hr3d.sumOf { it.samples.size }
                    recentHrDiag = " • 3d HC HR pts: $totalPts"
                } catch (e: Exception) {
                    errors.add("HR3d: ${e.javaClass.simpleName}")
                }
            }

            db.writeExportFile(context)

            val watchNights = db.loadRecentSleepNights(14).size
            val watchSampleCount = db.countWatchSleepSamples()
            val errSuffix = if (errors.isNotEmpty()) " | Err: ${errors.joinToString("; ")}" else ""
            val msg = if (sleepRecords.isEmpty()) {
                if (watchNights > 0) {
                    "[$ts] $permBadge • HC Sleep: 0$recentHrDiag • Watch: $watchNights night(s) ($watchSampleCount pts)$errSuffix"
                } else {
                    "[$ts] $permBadge • HC Sleep: 0$recentHrDiag • Watch pts: $watchSampleCount. Watch wakes every 15m tonight (22:00–10:00) to log HR+HRV.$errSuffix"
                }
            } else {
                "[$ts] Synced ${sleepRecords.size} HC nights ($totalSleepHrSamples HR pts) + $watchSampleCount Watch pts • $permBadge$errSuffix"
            }
            Log.i(TAG, msg)
            Result.success(msg)
        } catch (e: Exception) {
            Log.e(TAG, "Health Connect sync error", e)
            Result.failure(IllegalStateException("[$ts] HC error (${e.javaClass.simpleName}): ${e.localizedMessage}"))
        }
    }
}
