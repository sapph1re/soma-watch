package com.aisling.somawatch

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HealthDbStats(
    val workoutCount: Int = 0,
    val sleepCount: Int = 0,
    val hrvDaysCount: Int = 0,
    val hrrEventsCount: Int = 0,
    val noiseEventsCount: Int = 0,
    val telemetryCount: Int = 0,
    val latestSleepSummary: String? = null,
    val avgHrv7d: Int? = null,
    val avgHrv30d: Int? = null
)

class SomaHealthDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE workouts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                duration_sec INTEGER NOT NULL,
                avg_hr INTEGER NOT NULL,
                peak_hr INTEGER NOT NULL,
                hrv_ms INTEGER,
                hrr1 INTEGER,
                hrr2 INTEGER,
                z2_sec INTEGER NOT NULL,
                z3_sec INTEGER NOT NULL,
                vig_sec INTEGER NOT NULL,
                activity_type TEXT NOT NULL DEFAULT 'run',
                avg_db INTEGER NOT NULL DEFAULT 0,
                peak_db INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE telemetry_samples (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                hr INTEGER NOT NULL,
                hrv_ms INTEGER,
                zone INTEGER NOT NULL,
                noise_db INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE hrr_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                source TEXT NOT NULL,
                peak_hr INTEGER NOT NULL,
                hrr1 INTEGER,
                hrr2 INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE noise_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                db INTEGER NOT NULL,
                threshold_db INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE sleep_sessions (
                start_ms INTEGER PRIMARY KEY,
                end_ms INTEGER NOT NULL,
                duration_min INTEGER NOT NULL,
                avg_hr INTEGER,
                min_hr INTEGER,
                avg_hrv_ms INTEGER,
                deep_min INTEGER NOT NULL,
                rem_min INTEGER NOT NULL,
                light_min INTEGER NOT NULL,
                awake_min INTEGER NOT NULL,
                hr_series_json TEXT,
                hrv_series_json TEXT,
                analysis_json TEXT
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE daily_hrv (
                day_iso TEXT PRIMARY KEY,
                avg_hrv_ms INTEGER NOT NULL,
                min_hrv_ms INTEGER NOT NULL,
                max_hrv_ms INTEGER NOT NULL,
                sample_count INTEGER NOT NULL
            )
            """.trimIndent()
        )
        createRecoveryBoutsTable(db)
        createWatchOvernightAndLogsTables(db)
    }

    private fun createWatchOvernightAndLogsTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS watch_sleep_samples (
                timestamp INTEGER PRIMARY KEY,
                hr INTEGER NOT NULL,
                hrv_ms INTEGER,
                ibi_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS watch_event_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                message TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun createRecoveryBoutsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS recovery_bouts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp INTEGER NOT NULL,
                peak_hr INTEGER NOT NULL,
                end_hr INTEGER NOT NULL,
                drop_bpm INTEGER NOT NULL,
                observed_sec INTEGER NOT NULL,
                tau_sec INTEGER NOT NULL,
                slope_bpm_min INTEGER NOT NULL,
                projected_hrr60 INTEGER NOT NULL,
                confidence TEXT NOT NULL,
                rest_type TEXT NOT NULL,
                context TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createRecoveryBoutsTable(db)
        }
        if (oldVersion < 3) {
            runCatching { db.execSQL("ALTER TABLE sleep_sessions ADD COLUMN hr_series_json TEXT") }
            runCatching { db.execSQL("ALTER TABLE sleep_sessions ADD COLUMN hrv_series_json TEXT") }
            runCatching { db.execSQL("ALTER TABLE sleep_sessions ADD COLUMN analysis_json TEXT") }
        }
        if (oldVersion < 4) {
            createWatchOvernightAndLogsTables(db)
        }
        if (oldVersion < 5) {
            runCatching { db.execSQL("ALTER TABLE workouts ADD COLUMN activity_type TEXT NOT NULL DEFAULT 'run'") }
            runCatching { db.execSQL("ALTER TABLE workouts ADD COLUMN avg_db INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE workouts ADD COLUMN peak_db INTEGER NOT NULL DEFAULT 0") }
        }
    }

    fun insertWorkout(s: SyncedBiometricsSummary, z3Sec: Int = 0) {
        val cv = ContentValues().apply {
            put("timestamp", s.timestamp)
            put("duration_sec", s.durationSec)
            put("avg_hr", s.avgHr)
            put("peak_hr", s.peakHr)
            if (s.hrvMs > 0) put("hrv_ms", s.hrvMs)
            if (s.hrr1 >= 0) put("hrr1", s.hrr1)
            if (s.hrr2 >= 0) put("hrr2", s.hrr2)
            put("z2_sec", s.sessionZ2Sec)
            put("z3_sec", z3Sec)
            put("vig_sec", s.sessionVigSec)
            put("activity_type", s.activityType)
            put("avg_db", s.avgDb)
            put("peak_db", s.peakDb)
        }
        writableDatabase.insert("workouts", null, cv)
        if (s.hrr1 >= 0 || s.hrr2 >= 0) {
            insertHrrEvent(s.timestamp, "workout", s.peakHr, s.hrr1.takeIf { it >= 0 }, s.hrr2.takeIf { it >= 0 })
        }
    }

    fun insertTelemetry(timestamp: Long, hr: Int, hrvMs: Int?, zone: Int, noiseDb: Int?) {
        val cv = ContentValues().apply {
            put("timestamp", timestamp)
            put("hr", hr)
            if (hrvMs != null && hrvMs > 0) put("hrv_ms", hrvMs)
            put("zone", zone)
            if (noiseDb != null && noiseDb > 0) put("noise_db", noiseDb)
        }
        writableDatabase.insert("telemetry_samples", null, cv)

        if (hrvMs != null && hrvMs > 0) {
            val dayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timestamp))
            upsertDailyHrvSample(dayIso, hrvMs)
        }
    }

    fun insertHrrEvent(timestamp: Long, source: String, peakHr: Int, hrr1: Int?, hrr2: Int?) {
        val cv = ContentValues().apply {
            put("timestamp", timestamp)
            put("source", source)
            put("peak_hr", peakHr)
            if (hrr1 != null) put("hrr1", hrr1)
            if (hrr2 != null) put("hrr2", hrr2)
        }
        writableDatabase.insert("hrr_events", null, cv)
    }

    fun insertRecoveryBout(
        timestamp: Long,
        peakHr: Int,
        endHr: Int,
        dropBpm: Int,
        observedSec: Int,
        tauSec: Int,
        slopeBpmMin: Int,
        projectedHrr60: Int,
        confidence: String,
        restType: String,
        context: String
    ) {
        val cv = ContentValues().apply {
            put("timestamp", timestamp)
            put("peak_hr", peakHr)
            put("end_hr", endHr)
            put("drop_bpm", dropBpm)
            put("observed_sec", observedSec)
            put("tau_sec", tauSec)
            put("slope_bpm_min", slopeBpmMin)
            put("projected_hrr60", projectedHrr60)
            put("confidence", confidence)
            put("rest_type", restType)
            put("context", context)
        }
        writableDatabase.insert("recovery_bouts", null, cv)
    }

    fun insertNoiseEvent(timestamp: Long, dbVal: Int, thresholdDb: Int) {
        val cv = ContentValues().apply {
            put("timestamp", timestamp)
            put("db", dbVal)
            put("threshold_db", thresholdDb)
        }
        writableDatabase.insert("noise_events", null, cv)
    }

    fun upsertSleepSession(
        startMs: Long,
        endMs: Long,
        durationMin: Int,
        avgHr: Int?,
        minHr: Int?,
        avgHrvMs: Int?,
        deepMin: Int,
        remMin: Int,
        lightMin: Int,
        awakeMin: Int,
        hrSeriesJson: String? = null,
        hrvSeriesJson: String? = null,
        analysisJson: String? = null
    ) {
        val cv = ContentValues().apply {
            put("start_ms", startMs)
            put("end_ms", endMs)
            put("duration_min", durationMin)
            if (avgHr != null) put("avg_hr", avgHr)
            if (minHr != null) put("min_hr", minHr)
            if (avgHrvMs != null) put("avg_hrv_ms", avgHrvMs)
            put("deep_min", deepMin)
            put("rem_min", remMin)
            put("light_min", lightMin)
            put("awake_min", awakeMin)
            if (hrSeriesJson != null) put("hr_series_json", hrSeriesJson)
            if (hrvSeriesJson != null) put("hrv_series_json", hrvSeriesJson)
            if (analysisJson != null) put("analysis_json", analysisJson)
        }
        writableDatabase.insertWithOnConflict("sleep_sessions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun insertWatchSleepSamplesBatch(jsonArrayStr: String): Int {
        var inserted = 0
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        runCatching {
            val arr = JSONArray(jsonArrayStr)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val ts = o.optLong("timestamp", 0L)
                val hr = o.optInt("hr", 0)
                if (ts <= 0L || hr !in 30..160) continue
                val hrvRaw = o.optInt("hrvMs", -1)
                val hrvMs = hrvRaw.takeIf { it in 5..220 }
                val ibiCount = o.optInt("ibiCount", 0)
                val cv = ContentValues().apply {
                    put("timestamp", ts)
                    put("hr", hr)
                    if (hrvMs != null) put("hrv_ms", hrvMs)
                    put("ibi_count", ibiCount)
                }
                writableDatabase.insertWithOnConflict("watch_sleep_samples", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                if (hrvMs != null) {
                    upsertDailyHrvSample(dayFmt.format(Date(ts)), hrvMs)
                }
                inserted++
            }
        }
        return inserted
    }

    fun insertWatchHardwareSleepSessionsBatch(jsonArrayStr: String): Int {
        var inserted = 0
        runCatching {
            val arr = JSONArray(jsonArrayStr)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val startMs = o.optLong("startMs", 0L)
                val endMs = o.optLong("endMs", 0L)
                if (startMs <= 0L || endMs <= startMs) continue
                val durMin = ((endMs - startMs) / 60_000L).toInt()
                if (durMin < 60 || durMin > 16 * 60) continue
                // Upsert exact hardware onset..wake bounds; loadRecentSleepNights() automatically
                // enriches this session with BioActive HR & optical PPG HRV curves inside [startMs..endMs]!
                upsertSleepSession(
                    startMs = startMs,
                    endMs = endMs,
                    durationMin = durMin,
                    avgHr = null,
                    minHr = null,
                    avgHrvMs = null,
                    deepMin = 0,
                    remMin = 0,
                    lightMin = 0,
                    awakeMin = 0
                )
                inserted++
            }
        }
        return inserted
    }

    /**
     * Trims a recorded sleep night to (newStartMs..newEndMs), OR deletes the entire night when
     * newStartMs/newEndMs are null. Recomputes affected daily_hrv rows and returns the pruned
     * timestamp ranges so the watch can purge the exact same samples from sleep_samples_history.json.
     */
    fun trimOrDeleteSleepNight(
        origStartMs: Long,
        origEndMs: Long,
        newStartMs: Long?,
        newEndMs: Long?
    ): List<Pair<Long, Long>> {
        val db = writableDatabase
        val prunedRanges = mutableListOf<Pair<Long, Long>>()
        val pad = 10 * 60_000L

        if (newStartMs == null || newEndMs == null || newEndMs <= newStartMs) {
            val from = origStartMs - pad
            val to = origEndMs + pad
            db.delete("watch_sleep_samples", "timestamp >= ? AND timestamp <= ?", arrayOf(from.toString(), to.toString()))
            db.delete("sleep_sessions", "start_ms >= ? AND start_ms <= ?", arrayOf(from.toString(), to.toString()))
            prunedRanges.add(from to to)
        } else {
            if (newStartMs > origStartMs) {
                val from = origStartMs - pad
                val to = newStartMs - 1L
                db.delete("watch_sleep_samples", "timestamp >= ? AND timestamp <= ?", arrayOf(from.toString(), to.toString()))
                prunedRanges.add(from to to)
            }
            if (newEndMs < origEndMs) {
                val from = newEndMs + 1L
                val to = origEndMs + pad
                db.delete("watch_sleep_samples", "timestamp >= ? AND timestamp <= ?", arrayOf(from.toString(), to.toString()))
                prunedRanges.add(from to to)
            }
            // If a matching sleep_sessions record exists, update its bounds to the trimmed window
            val hadSession = db.delete(
                "sleep_sessions",
                "start_ms >= ? AND start_ms <= ?",
                arrayOf((origStartMs - pad).toString(), (origStartMs + pad).toString())
            ) > 0
            if (hadSession) {
                val durMin = ((newEndMs - newStartMs) / 60_000L).toInt().coerceAtLeast(1)
                upsertSleepSession(
                    startMs = newStartMs,
                    endMs = newEndMs,
                    durationMin = durMin,
                    avgHr = null,
                    minHr = null,
                    avgHrvMs = null,
                    deepMin = 0,
                    remMin = 0,
                    lightMin = 0,
                    awakeMin = 0
                )
            }
        }

        // Recompute daily_hrv for affected day(s) so trimmed pre-sleep HRV doesn't skew baseline
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val affectedDays = setOf(dayFmt.format(Date(origStartMs)), dayFmt.format(Date(origEndMs)))
        affectedDays.forEach { dayIso ->
            val cal = java.util.Calendar.getInstance().apply {
                time = runCatching { dayFmt.parse(dayIso) }.getOrNull() ?: Date(origEndMs)
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            val dayStart = cal.timeInMillis
            val dayEnd = dayStart + 24 * 3600_000L - 1L
            val hrvs = mutableListOf<Int>()
            db.rawQuery(
                "SELECT hrv_ms FROM watch_sleep_samples WHERE timestamp >= ? AND timestamp <= ? AND hrv_ms IS NOT NULL",
                arrayOf(dayStart.toString(), dayEnd.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val v = c.getInt(0)
                    if (v in 5..220) hrvs.add(v)
                }
            }
            if (hrvs.isNotEmpty()) {
                val cv = ContentValues().apply {
                    put("day_iso", dayIso)
                    put("avg_hrv_ms", hrvs.average().toInt())
                    put("min_hrv_ms", hrvs.min())
                    put("max_hrv_ms", hrvs.max())
                    put("sample_count", hrvs.size)
                }
                db.insertWithOnConflict("daily_hrv", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
        return prunedRanges
    }

    /**
     * Removes watch_sleep_samples inside (fromMs..toMs) and recomputes affected daily_hrv rows.
     */
    fun pruneWatchSamplesInRange(fromMs: Long, toMs: Long): Int {
        val db = writableDatabase
        val deleted = db.delete(
            "watch_sleep_samples",
            "timestamp >= ? AND timestamp <= ?",
            arrayOf(fromMs.toString(), toMs.toString())
        )
        if (deleted > 0) {
            val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            setOf(dayFmt.format(Date(fromMs)), dayFmt.format(Date(toMs))).forEach { dayIso ->
                val cal = java.util.Calendar.getInstance().apply {
                    time = runCatching { dayFmt.parse(dayIso) }.getOrNull() ?: Date(toMs)
                    set(java.util.Calendar.HOUR_OF_DAY, 0)
                    set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }
                val dayStart = cal.timeInMillis
                val dayEnd = dayStart + 24 * 3600_000L - 1L
                val hrvs = mutableListOf<Int>()
                db.rawQuery(
                    "SELECT hrv_ms FROM watch_sleep_samples WHERE timestamp >= ? AND timestamp <= ? AND hrv_ms IS NOT NULL",
                    arrayOf(dayStart.toString(), dayEnd.toString())
                ).use { c ->
                    while (c.moveToNext()) {
                        val v = c.getInt(0)
                        if (v in 5..220) hrvs.add(v)
                    }
                }
                if (hrvs.isNotEmpty()) {
                    val cv = ContentValues().apply {
                        put("day_iso", dayIso)
                        put("avg_hrv_ms", hrvs.average().toInt())
                        put("min_hrv_ms", hrvs.min())
                        put("max_hrv_ms", hrvs.max())
                        put("sample_count", hrvs.size)
                    }
                    db.insertWithOnConflict("daily_hrv", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
        }
        return deleted
    }

    fun insertWatchEventLog(message: String, timestamp: Long = System.currentTimeMillis()) {
        val cv = ContentValues().apply {
            put("timestamp", timestamp)
            put("message", message)
        }
        writableDatabase.insert("watch_event_logs", null, cv)
        // Prune to keep last 120 logs
        runCatching {
            writableDatabase.execSQL(
                "DELETE FROM watch_event_logs WHERE id NOT IN (SELECT id FROM watch_event_logs ORDER BY timestamp DESC LIMIT 120)"
            )
        }
    }

    fun loadRecentWatchLogs(limit: Int = 30): List<WatchLogEntry> {
        val out = mutableListOf<WatchLogEntry>()
        readableDatabase.rawQuery(
            "SELECT timestamp, message FROM watch_event_logs ORDER BY timestamp DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(WatchLogEntry(timestamp = c.getLong(0), message = c.getString(1)))
            }
        }
        return out
    }

    fun loadRecentWorkouts(limit: Int = 30): List<WorkoutRecord> {
        val out = mutableListOf<WorkoutRecord>()
        readableDatabase.rawQuery(
            """
            SELECT timestamp, duration_sec, avg_hr, peak_hr, hrv_ms, hrr1, hrr2, z2_sec, z3_sec, vig_sec,
                   activity_type, avg_db, peak_db
            FROM workouts
            ORDER BY timestamp DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    WorkoutRecord(
                        timestamp = c.getLong(0),
                        durationSec = c.getInt(1),
                        avgHr = c.getInt(2),
                        peakHr = c.getInt(3),
                        hrvMs = if (c.isNull(4)) null else c.getInt(4),
                        hrr1 = if (c.isNull(5)) null else c.getInt(5),
                        hrr2 = if (c.isNull(6)) null else c.getInt(6),
                        z2Sec = c.getInt(7),
                        z3Sec = c.getInt(8),
                        vigSec = c.getInt(9),
                        activityType = if (c.isNull(10)) "run" else c.getString(10),
                        avgDb = if (c.isNull(11)) 0 else c.getInt(11),
                        peakDb = if (c.isNull(12)) 0 else c.getInt(12)
                    )
                )
            }
        }
        return out
    }

    /**
     * Recomputes rolling 7-day Blueprint Load directly from recorded SQLite workouts
     * (rolling 7 calendar days including today) so the phone never displays a stale
     * pre-rollover snapshot even while offline from the watch!
     */
    fun computeRolling7dFromWorkouts(): QuadrupleInt {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_YEAR, -6)
        }
        val cutoffMs = cal.timeInMillis
        var z2Sec = 0L
        var z3Sec = 0L
        var vigSec = 0L
        readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(z2_sec),0), COALESCE(SUM(z3_sec),0), COALESCE(SUM(vig_sec),0) FROM workouts WHERE timestamp >= ?",
            arrayOf(cutoffMs.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                z2Sec = c.getLong(0)
                z3Sec = c.getLong(1)
                vigSec = c.getLong(2)
            }
        }
        val loadMin = MobileBiometricsStore.computeCardioLoadMinutes(z2Sec, z3Sec, vigSec)
        return QuadrupleInt((z2Sec / 60L).toInt(), (z3Sec / 60L).toInt(), (vigSec / 60L).toInt(), loadMin)
    }

    data class QuadrupleInt(val z2Min: Int, val z3Min: Int, val vigMin: Int, val loadMin: Int)

    fun loadDailyHrvTrend(limit: Int = 30): List<DailyHrvPoint> {
        val out = mutableListOf<DailyHrvPoint>()
        readableDatabase.rawQuery(
            "SELECT day_iso, avg_hrv_ms, min_hrv_ms, max_hrv_ms, sample_count FROM daily_hrv ORDER BY day_iso DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    DailyHrvPoint(
                        dayIso = c.getString(0),
                        avgHrvMs = c.getInt(1),
                        minHrvMs = c.getInt(2),
                        maxHrvMs = c.getInt(3),
                        sampleCount = c.getInt(4)
                    )
                )
            }
        }
        return out.reversed() // chronological for trend chart
    }

    private data class RawWatchSleepSample(val ts: Long, val hr: Int, val hrvMs: Int?)

    fun countWatchSleepSamples(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM watch_sleep_samples", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun loadWatchSleepSamplesSince(sinceMs: Long): List<RawWatchSleepSample> {
        val out = mutableListOf<RawWatchSleepSample>()
        readableDatabase.rawQuery(
            "SELECT timestamp, hr, hrv_ms FROM watch_sleep_samples WHERE timestamp >= ? ORDER BY timestamp ASC",
            arrayOf(sinceMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    RawWatchSleepSample(
                        ts = c.getLong(0),
                        hr = c.getInt(1),
                        hrvMs = if (c.isNull(2)) null else c.getInt(2)
                    )
                )
            }
        }
        return out
    }

    private fun loadTelemetrySamplesInRange(fromMs: Long, toMs: Long): List<RawWatchSleepSample> {
        val out = mutableListOf<RawWatchSleepSample>()
        readableDatabase.rawQuery(
            "SELECT timestamp, hr, hrv_ms FROM telemetry_samples WHERE timestamp >= ? AND timestamp <= ? ORDER BY timestamp ASC",
            arrayOf(fromMs.toString(), toMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    RawWatchSleepSample(
                        ts = c.getLong(0),
                        hr = c.getInt(1),
                        hrvMs = if (c.isNull(2)) null else c.getInt(2)
                    )
                )
            }
        }
        return out
    }

    fun loadRecentSleepNights(limit: Int = 14): List<SleepNightDetail> {
        val watchSamples = loadWatchSleepSamplesSince(System.currentTimeMillis() - 35L * 24L * 3600_000L)
        val hcNights = mutableListOf<SleepNightDetail>()
        readableDatabase.rawQuery(
            """
            SELECT start_ms, end_ms, duration_min, avg_hr, min_hr, avg_hrv_ms,
                   deep_min, rem_min, light_min, awake_min,
                   hr_series_json, hrv_series_json, analysis_json
            FROM sleep_sessions
            ORDER BY start_ms DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val startMs = c.getLong(0)
                val endMs = c.getLong(1)
                val durMin = c.getInt(2)
                var hrSeries = SleepDynamicsAnalyzer.parseHrSeries(if (c.isNull(10)) null else c.getString(10))
                var hrvSeries = SleepDynamicsAnalyzer.parseHrvSeries(if (c.isNull(11)) null else c.getString(11))
                val deepMin = c.getInt(6)
                val remMin = c.getInt(7)
                val lightMin = c.getInt(8)
                val awakeMin = c.getInt(9)
                val isWatchHardwareBounds = (deepMin == 0 && remMin == 0 && lightMin == 0 && awakeMin == 0 && hrSeries.isEmpty())
                val matchingWatch = watchSamples.filter { it.ts in (startMs - 10 * 60_000L)..(endMs + 10 * 60_000L) }
                var source = if (isWatchHardwareBounds) "Watch Sensor Hub" else "Health Connect"
                var enriched = false

                if (matchingWatch.isNotEmpty()) {
                    source = if (isWatchHardwareBounds) "Watch Sensor Hub" else "HC + Watch"
                    if (hrSeries.size < 4) {
                        hrSeries = matchingWatch.map { s ->
                            SleepHrPoint(
                                offsetMin = ((s.ts - startMs) / 60_000L).toInt().coerceIn(0, durMin),
                                hr = s.hr
                            )
                        }
                        enriched = true
                    }
                    val watchHrvPts = matchingWatch.mapNotNull { s ->
                        s.hrvMs?.let { v ->
                            SleepHrvPoint(
                                offsetMin = ((s.ts - startMs) / 60_000L).toInt().coerceIn(0, durMin),
                                hrvMs = v
                            )
                        }
                    }
                    if (watchHrvPts.size > hrvSeries.size) {
                        hrvSeries = watchHrvPts
                        enriched = true
                    }
                }

                // Fallback recovery: if watch_sleep_samples was sparse (<4 pts) for a recorded sleep window,
                // backfill overnight HR (and dynamic HRV if updated) from 3-min telemetry_samples in SQLite!
                if (hrSeries.size < 4) {
                    val telePts = loadTelemetrySamplesInRange(startMs - 5 * 60_000L, endMs + 5 * 60_000L)
                    if (telePts.size >= 4) {
                        // Bucket into 15-minute bins (median HR per bin) for clean overnight curve
                        val hrByBin = linkedMapOf<Int, MutableList<Int>>()
                        val hrvByBin = linkedMapOf<Int, MutableList<Int>>()
                        telePts.forEach { s ->
                            val offset = ((s.ts - startMs) / 60_000L).toInt().coerceIn(0, durMin)
                            val binMin = (offset / 15) * 15
                            if (s.hr in 32..145) {
                                hrByBin.getOrPut(binMin) { mutableListOf() }.add(s.hr)
                            }
                            if (s.hrvMs != null && s.hrvMs in 5..220) {
                                hrvByBin.getOrPut(binMin) { mutableListOf() }.add(s.hrvMs)
                            }
                        }
                        if (hrByBin.size >= 3) {
                            hrSeries = hrByBin.entries.sortedBy { it.key }.map { (binMin, list) ->
                                val sorted = list.sorted()
                                SleepHrPoint(
                                    offsetMin = binMin,
                                    hr = sorted[sorted.size / 2],
                                    minHr = sorted.first(),
                                    maxHr = sorted.last()
                                )
                            }
                            enriched = true
                            if (source == "Watch Sensor Hub") source = "Watch Telemetry"
                        }
                        // Only backfill HRV from telemetry if HRV actually varied overnight (not a single frozen cached value)
                        val distinctHrv = telePts.mapNotNull { it.hrvMs }.filter { it in 5..220 }.toSet()
                        if (hrvSeries.size < 2 && hrvByBin.size >= 3 && distinctHrv.size >= 3) {
                            hrvSeries = hrvByBin.entries.sortedBy { it.key }.map { (binMin, list) ->
                                SleepHrvPoint(offsetMin = binMin, hrvMs = list.average().toInt())
                            }
                            enriched = true
                        }
                    }
                }

                val parsedAnalysis = if (!c.isNull(12)) SleepDynamicsAnalyzer.parseAnalysis(c.getString(12)) else null
                val analysis = if (parsedAnalysis == null || enriched || (hrSeries.size >= 4 && parsedAnalysis.baselineHr == null)) {
                    SleepDynamicsAnalyzer.analyze(durMin, hrSeries, hrvSeries)
                } else {
                    parsedAnalysis
                }
                val avgHr = if (!c.isNull(3)) c.getInt(3) else hrSeries.map { it.hr }.takeIf { it.isNotEmpty() }?.average()?.toInt()
                val minHr = if (!c.isNull(4)) c.getInt(4) else hrSeries.minOfOrNull { it.hr }
                val avgHrv = analysis.hrvCleanAvgMs ?: if (c.isNull(5)) null else c.getInt(5)

                hcNights.add(
                    SleepNightDetail(
                        startMs = startMs,
                        endMs = endMs,
                        durationMin = durMin,
                        avgHr = avgHr,
                        minHr = minHr,
                        avgHrvMs = avgHrv,
                        deepMin = deepMin,
                        remMin = remMin,
                        lightMin = lightMin,
                        awakeMin = awakeMin,
                        hrSeries = hrSeries,
                        hrvSeries = hrvSeries,
                        analysis = analysis,
                        source = source
                    )
                )
            }
        }

        // Auto-assemble watch-native sleep nights for any contiguous overnight clusters not covered by Health Connect
        val orphanSamples = watchSamples.filter { s ->
            hcNights.none { n -> s.ts in (n.startMs - 30 * 60_000L)..(n.endMs + 30 * 60_000L) }
        }
        val clusters = mutableListOf<MutableList<RawWatchSleepSample>>()
        for (s in orphanSamples) {
            val lastCluster = clusters.lastOrNull()
            if (lastCluster == null || (s.ts - lastCluster.last().ts) > 90 * 60_000L) {
                clusters.add(mutableListOf(s))
            } else {
                lastCluster.add(s)
            }
        }
        val watchNativeNights = clusters.mapNotNull { cl ->
            if (cl.size < 5) return@mapNotNull null
            val startMs = cl.first().ts
            val endMs = cl.last().ts
            val durMin = ((endMs - startMs) / 60_000L).toInt()
            if (durMin < 90) return@mapNotNull null
            val hrSeries = cl.map { s ->
                SleepHrPoint(
                    offsetMin = ((s.ts - startMs) / 60_000L).toInt().coerceAtLeast(0),
                    hr = s.hr
                )
            }
            val hrvSeries = cl.mapNotNull { s ->
                s.hrvMs?.let { v ->
                    SleepHrvPoint(
                        offsetMin = ((s.ts - startMs) / 60_000L).toInt().coerceAtLeast(0),
                        hrvMs = v
                    )
                }
            }
            val analysis = SleepDynamicsAnalyzer.analyze(durMin, hrSeries, hrvSeries)
            SleepNightDetail(
                startMs = startMs,
                endMs = endMs,
                durationMin = durMin,
                avgHr = cl.map { it.hr }.average().toInt(),
                minHr = cl.minOf { it.hr },
                avgHrvMs = analysis.hrvCleanAvgMs,
                deepMin = 0,
                remMin = 0,
                lightMin = 0,
                awakeMin = 0,
                hrSeries = hrSeries,
                hrvSeries = hrvSeries,
                analysis = analysis,
                source = "Soma Watch"
            )
        }

        return (hcNights + watchNativeNights)
            .sortedByDescending { it.startMs }
            .take(limit)
    }

    fun loadRecoveryAggregate(): RecoveryAggregate {
        val db = readableDatabase
        val bouts = mutableListOf<RecoveryBoutRecord>()
        db.rawQuery(
            """
            SELECT timestamp, peak_hr, end_hr, drop_bpm, observed_sec, tau_sec,
                   slope_bpm_min, projected_hrr60, confidence, rest_type, context
            FROM recovery_bouts
            ORDER BY timestamp DESC
            LIMIT 100
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                bouts.add(
                    RecoveryBoutRecord(
                        timestamp = c.getLong(0),
                        peakHr = c.getInt(1),
                        endHr = c.getInt(2),
                        dropBpm = c.getInt(3),
                        observedSec = c.getInt(4),
                        tauSec = c.getInt(5),
                        slopeBpmMin = c.getInt(6),
                        projectedHrr60 = c.getInt(7),
                        confidence = c.getString(8),
                        restType = c.getString(9),
                        context = c.getString(10)
                    )
                )
            }
        }
        val now = System.currentTimeMillis()
        val cut7 = now - 7L * 24L * 60L * 60L * 1000L
        val cut30 = now - 30L * 24L * 60L * 60L * 1000L
        val b7 = bouts.filter { it.timestamp >= cut7 && it.tauSec > 0 }
        val b30 = bouts.filter { it.timestamp >= cut30 && it.tauSec > 0 }

        var latestHrr1: Int? = null
        db.rawQuery(
            "SELECT hrr1 FROM hrr_events WHERE hrr1 IS NOT NULL ORDER BY timestamp DESC LIMIT 1",
            null
        ).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) latestHrr1 = c.getInt(0)
        }

        return RecoveryAggregate(
            avgTau7d = if (b7.isNotEmpty()) b7.map { it.tauSec }.average().toInt() else null,
            avgEhrr7d = if (b7.isNotEmpty()) b7.map { it.projectedHrr60 }.average().toInt() else null,
            avgTau30d = if (b30.isNotEmpty()) b30.map { it.tauSec }.average().toInt() else null,
            avgEhrr30d = if (b30.isNotEmpty()) b30.map { it.projectedHrr60 }.average().toInt() else null,
            latestHrr1 = latestHrr1,
            count7d = b7.size,
            count30d = b30.size,
            recentBouts = bouts
        )
    }

    fun upsertDailyHrv(dayIso: String, avgMs: Int, minMs: Int, maxMs: Int, count: Int) {
        val cv = ContentValues().apply {
            put("day_iso", dayIso)
            put("avg_hrv_ms", avgMs)
            put("min_hrv_ms", minMs)
            put("max_hrv_ms", maxMs)
            put("sample_count", count)
        }
        writableDatabase.insertWithOnConflict("daily_hrv", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun upsertDailyHrvSample(dayIso: String, hrvMs: Int) {
        val c = readableDatabase.rawQuery(
            "SELECT avg_hrv_ms, min_hrv_ms, max_hrv_ms, sample_count FROM daily_hrv WHERE day_iso = ?",
            arrayOf(dayIso)
        )
        c.use {
            if (it.moveToFirst()) {
                val oldAvg = it.getInt(0)
                val oldMin = it.getInt(1)
                val oldMax = it.getInt(2)
                val oldCnt = it.getInt(3)
                val newCnt = oldCnt + 1
                val newAvg = ((oldAvg * oldCnt) + hrvMs) / newCnt
                upsertDailyHrv(dayIso, newAvg, minOf(oldMin, hrvMs), maxOf(oldMax, hrvMs), newCnt)
            } else {
                upsertDailyHrv(dayIso, hrvMs, hrvMs, hrvMs, 1)
            }
        }
    }

    fun loadStats(): HealthDbStats {
        val db = readableDatabase
        fun count(table: String): Int {
            db.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
                return if (c.moveToFirst()) c.getInt(0) else 0
            }
        }

        var latestSleep: String? = null
        db.rawQuery(
            "SELECT start_ms, duration_min, avg_hr, avg_hrv_ms, deep_min, rem_min FROM sleep_sessions ORDER BY start_ms DESC LIMIT 1",
            null
        ).use { c ->
            if (c.moveToFirst()) {
                val dateStr = SimpleDateFormat("MMM dd", Locale.US).format(Date(c.getLong(0)))
                val durMin = c.getInt(1)
                val hrs = durMin / 60
                val mins = durMin % 60
                val hrPart = if (!c.isNull(2)) " • HR ${c.getInt(2)}" else ""
                val hrvPart = if (!c.isNull(3)) " • HRV ${c.getInt(3)}ms" else ""
                latestSleep = "$dateStr: ${hrs}h ${mins}m$hrPart$hrvPart"
            }
        }

        fun avgHrvLastDays(days: Int): Int? {
            db.rawQuery(
                "SELECT AVG(avg_hrv_ms) FROM (SELECT avg_hrv_ms FROM daily_hrv ORDER BY day_iso DESC LIMIT ?)",
                arrayOf(days.toString())
            ).use { c ->
                return if (c.moveToFirst() && !c.isNull(0)) c.getDouble(0).toInt() else null
            }
        }

        return HealthDbStats(
            workoutCount = count("workouts"),
            sleepCount = count("sleep_sessions"),
            hrvDaysCount = count("daily_hrv"),
            hrrEventsCount = count("hrr_events"),
            noiseEventsCount = count("noise_events"),
            telemetryCount = count("telemetry_samples"),
            latestSleepSummary = latestSleep,
            avgHrv7d = avgHrvLastDays(7),
            avgHrv30d = avgHrvLastDays(30)
        )
    }

    fun buildFullExportJson(context: Context): JSONObject {
        val db = readableDatabase
        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)

        val root = JSONObject()
        root.put("schema", "soma-watch-health-export/v1")
        root.put("exported_at", isoFmt.format(Date()))
        root.put("app_version", BuildConfig.VERSION_NAME)

        val goals = MobileBiometricsStore.loadGoals(context)
        root.put("goals", JSONObject().apply {
            put("max_hr", goals.first)
            put("weekly_zone2_goal_min", goals.second)
            put("weekly_vigorous_goal_min", goals.third)
        })

        val stats = loadStats()
        root.put("summary", JSONObject().apply {
            put("workouts_total", stats.workoutCount)
            put("sleep_sessions_total", stats.sleepCount)
            put("hrv_days_tracked", stats.hrvDaysCount)
            put("avg_hrv_7d_ms", stats.avgHrv7d ?: JSONObject.NULL)
            put("avg_hrv_30d_ms", stats.avgHrv30d ?: JSONObject.NULL)
            put("hrr_events_total", stats.hrrEventsCount)
            put("noise_alerts_total", stats.noiseEventsCount)
        })

        val dailyHrvArr = JSONArray()
        db.rawQuery("SELECT day_iso, avg_hrv_ms, min_hrv_ms, max_hrv_ms, sample_count FROM daily_hrv ORDER BY day_iso DESC LIMIT 365", null).use { c ->
            while (c.moveToNext()) {
                dailyHrvArr.put(JSONObject().apply {
                    put("day", c.getString(0))
                    put("avg_hrv_ms", c.getInt(1))
                    put("min_hrv_ms", c.getInt(2))
                    put("max_hrv_ms", c.getInt(3))
                    put("samples", c.getInt(4))
                })
            }
        }
        root.put("daily_hrv_trend", dailyHrvArr)

        val sleepArr = JSONArray()
        db.rawQuery(
            "SELECT start_ms, end_ms, duration_min, avg_hr, min_hr, avg_hrv_ms, deep_min, rem_min, light_min, awake_min, hr_series_json, hrv_series_json, analysis_json FROM sleep_sessions ORDER BY start_ms DESC LIMIT 90",
            null
        ).use { c ->
            var idx = 0
            while (c.moveToNext()) {
                val obj = JSONObject().apply {
                    put("start", isoFmt.format(Date(c.getLong(0))))
                    put("end", isoFmt.format(Date(c.getLong(1))))
                    put("duration_min", c.getInt(2))
                    put("avg_hr", if (c.isNull(3)) JSONObject.NULL else c.getInt(3))
                    put("min_hr", if (c.isNull(4)) JSONObject.NULL else c.getInt(4))
                    put("avg_hrv_ms", if (c.isNull(5)) JSONObject.NULL else c.getInt(5))
                    put("deep_min", c.getInt(6))
                    put("rem_min", c.getInt(7))
                    put("light_min", c.getInt(8))
                    put("awake_min", c.getInt(9))
                    if (!c.isNull(12)) {
                        runCatching { put("dynamics_analysis", JSONObject(c.getString(12))) }
                    }
                    // Include full overnight HR & HRV time-series curves for the most recent 14 nights
                    if (idx < 14) {
                        if (!c.isNull(10)) runCatching { put("hr_curve_5m", JSONArray(c.getString(10))) }
                        if (!c.isNull(11)) runCatching { put("hrv_curve", JSONArray(c.getString(11))) }
                    }
                }
                sleepArr.put(obj)
                idx++
            }
        }
        root.put("sleep_sessions", sleepArr)

        val recAgg = loadRecoveryAggregate()
        root.put("recovery_kinetics_summary", JSONObject().apply {
            put("avg_tau_7d_sec", recAgg.avgTau7d ?: JSONObject.NULL)
            put("avg_ehrr60_7d_bpm", recAgg.avgEhrr7d ?: JSONObject.NULL)
            put("avg_tau_30d_sec", recAgg.avgTau30d ?: JSONObject.NULL)
            put("avg_ehrr60_30d_bpm", recAgg.avgEhrr30d ?: JSONObject.NULL)
            put("latest_hrr1_bpm", recAgg.latestHrr1 ?: JSONObject.NULL)
            put("bouts_7d", recAgg.count7d)
            put("bouts_30d", recAgg.count30d)
        })

        val workoutsArr = JSONArray()
        db.rawQuery("SELECT timestamp, duration_sec, avg_hr, peak_hr, hrv_ms, hrr1, hrr2, z2_sec, z3_sec, vig_sec FROM workouts ORDER BY timestamp DESC LIMIT 200", null).use { c ->
            while (c.moveToNext()) {
                val z2Sec = c.getInt(7)
                val z3Sec = c.getInt(8)
                val vigSec = c.getInt(9)
                val loadEqMin = MobileBiometricsStore.computeCardioLoadMinutes(
                    z2Sec.toLong(),
                    z3Sec.toLong(),
                    vigSec.toLong()
                )
                workoutsArr.put(JSONObject().apply {
                    put("timestamp", isoFmt.format(Date(c.getLong(0))))
                    put("duration_sec", c.getInt(1))
                    put("avg_hr", c.getInt(2))
                    put("peak_hr", c.getInt(3))
                    put("hrv_ms", if (c.isNull(4)) JSONObject.NULL else c.getInt(4))
                    put("hrr1_bpm_drop", if (c.isNull(5)) JSONObject.NULL else c.getInt(5))
                    put("hrr2_bpm_drop", if (c.isNull(6)) JSONObject.NULL else c.getInt(6))
                    put("zone2_sec", z2Sec)
                    put("zone3_sec", z3Sec)
                    put("vigorous_sec", vigSec)
                    put("cardio_load_eq_min", loadEqMin)
                })
            }
        }
        root.put("workouts", workoutsArr)

        val hrrArr = JSONArray()
        db.rawQuery("SELECT timestamp, source, peak_hr, hrr1, hrr2 FROM hrr_events ORDER BY timestamp DESC LIMIT 200", null).use { c ->
            while (c.moveToNext()) {
                hrrArr.put(JSONObject().apply {
                    put("timestamp", isoFmt.format(Date(c.getLong(0))))
                    put("source", c.getString(1))
                    put("peak_hr", c.getInt(2))
                    put("hrr1_drop", if (c.isNull(3)) JSONObject.NULL else c.getInt(3))
                    put("hrr2_drop", if (c.isNull(4)) JSONObject.NULL else c.getInt(4))
                })
            }
        }
        root.put("hrr_events", hrrArr)

        val boutsArr = JSONArray()
        db.rawQuery(
            "SELECT timestamp, peak_hr, end_hr, drop_bpm, observed_sec, tau_sec, slope_bpm_min, projected_hrr60, confidence, rest_type, context FROM recovery_bouts ORDER BY timestamp DESC LIMIT 200",
            null
        ).use { c ->
            while (c.moveToNext()) {
                boutsArr.put(JSONObject().apply {
                    put("timestamp", isoFmt.format(Date(c.getLong(0))))
                    put("peak_hr", c.getInt(1))
                    put("end_hr", c.getInt(2))
                    put("drop_bpm", c.getInt(3))
                    put("observed_sec", c.getInt(4))
                    put("tau_sec", c.getInt(5))
                    put("slope_bpm_per_min", c.getInt(6))
                    put("projected_hrr60", c.getInt(7))
                    put("confidence", c.getString(8))
                    put("rest_type", c.getString(9))
                    put("context", c.getString(10))
                })
            }
        }
        root.put("continuous_recovery_bouts", boutsArr)

        val noiseArr = JSONArray()
        db.rawQuery("SELECT timestamp, db, threshold_db FROM noise_events ORDER BY timestamp DESC LIMIT 200", null).use { c ->
            while (c.moveToNext()) {
                noiseArr.put(JSONObject().apply {
                    put("timestamp", isoFmt.format(Date(c.getLong(0))))
                    put("db", c.getInt(1))
                    put("threshold_db", c.getInt(2))
                })
            }
        }
        root.put("noise_alerts", noiseArr)

        val telArr = JSONArray()
        db.rawQuery("SELECT timestamp, hr, hrv_ms, zone, noise_db FROM telemetry_samples ORDER BY timestamp DESC LIMIT 500", null).use { c ->
            while (c.moveToNext()) {
                telArr.put(JSONObject().apply {
                    put("timestamp", isoFmt.format(Date(c.getLong(0))))
                    put("hr", c.getInt(1))
                    put("hrv_ms", if (c.isNull(2)) JSONObject.NULL else c.getInt(2))
                    put("zone", c.getInt(3))
                    put("noise_db", if (c.isNull(4)) JSONObject.NULL else c.getInt(4))
                })
            }
        }
        root.put("recent_telemetry", telArr)

        val logArr = JSONArray()
        loadRecentWatchLogs(40).forEach { entry ->
            logArr.put(JSONObject().apply {
                put("timestamp", isoFmt.format(Date(entry.timestamp)))
                put("message", entry.message)
            })
        }
        root.put("watch_event_logs", logArr)

        return root
    }

    fun buildClaudeMarkdownDigest(context: Context): String {
        val stats = loadStats()
        val recAgg = loadRecoveryAggregate()
        val latestNight = loadRecentSleepNights(1).firstOrNull()
        val export = buildFullExportJson(context)
        return buildString {
            appendLine("# Soma Watch — Health Telemetry Digest")
            appendLine("Exported: ${export.optString("exported_at")}")
            appendLine()
            appendLine("## Key Biomarkers")
            appendLine("- **HRV 7-day avg:** ${stats.avgHrv7d?.let { "$it ms" } ?: "n/a"} | **30-day avg:** ${stats.avgHrv30d?.let { "$it ms" } ?: "n/a"}")
            appendLine("- **Recovery Kinetics (7d):** Avg τ = ${recAgg.avgTau7d?.let { "${it}s" } ?: "n/a"} | Avg eHRR-60 = ${recAgg.avgEhrr7d?.let { "-$it bpm" } ?: "n/a"} | Latest HRR-1 = ${recAgg.latestHrr1?.let { "-$it bpm" } ?: "n/a"} (${recAgg.count7d} bouts)")
            appendLine("- **Latest Sleep:** ${stats.latestSleepSummary ?: "no sleep data synced yet"}")
            if (latestNight != null && latestNight.analysis.insights.isNotEmpty()) {
                appendLine("- **Sleep Dynamics:** ${latestNight.analysis.insights.joinToString(" | ")}")
            }
            appendLine("- **Recorded Workouts:** ${stats.workoutCount} | **HRR Events:** ${stats.hrrEventsCount} | **Noise Alerts:** ${stats.noiseEventsCount}")
            appendLine()
            appendLine("## Raw JSON Payload")
            appendLine("```json")
            appendLine(export.toString(2))
            appendLine("```")
        }
    }

    fun writeExportFile(context: Context): File {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val outFile = File(dir, "soma_health_export.json")
        outFile.writeText(buildFullExportJson(context).toString(2), Charsets.UTF_8)
        return outFile
    }

    companion object {
        private const val DB_NAME = "soma_health.db"
        private const val DB_VERSION = 5

        @Volatile
        private var instance: SomaHealthDb? = null

        fun get(context: Context): SomaHealthDb =
            instance ?: synchronized(this) {
                instance ?: SomaHealthDb(context).also { instance = it }
            }
    }
}
