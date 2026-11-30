package com.aisling.somawatch

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

data class WeeklyCardioStats(
    val weekKey: String,        // "7d-rolling" window label
    val zone2Seconds: Long,     // Rolling last 7 days (today + previous 6 days)
    val zone3Seconds: Long,
    val vigorousSeconds: Long,  // Zone 4 + Zone 5
    val zone2GoalMin: Int,
    val vigorousGoalMin: Int,
    val maxHr: Int,
    val lastHrr1: Int?,
    val lastHrr2: Int?,
    val lastTauSec: Int?,
    val lastProjectedHrr60: Int?,
    val lastHrvMs: Int?
) {
    val zone2Minutes: Int get() = (zone2Seconds / 60.0).roundToInt()
    val zone3Minutes: Int get() = (zone3Seconds / 60.0).roundToInt()
    val vigorousMinutes: Int get() = (vigorousSeconds / 60.0).roundToInt()
    val aerobicSeconds: Long get() = zone2Seconds + zone3Seconds
    val aerobicMinutes: Int get() = (aerobicSeconds / 60.0).roundToInt()

    /**
     * Bryan Johnson Blueprint / WHO MVPA weighted Cardio Load (equivalent moderate minutes)
     * over a rolling 7-day window:
     * Z2 (60-70%) = 1.0x, Z3 Tempo (70-80%) = 1.5x, Z4-5 Vigorous (80-100%) = 2.0x.
     */
    val cardioLoadMinutes: Int
        get() = SomaBiometricsStore.computeCardioLoadMinutes(zone2Seconds, zone3Seconds, vigorousSeconds)

    val cardioLoadGoalMin: Int
        get() = zone2GoalMin + vigorousGoalMin * 2
}

object SomaBiometricsStore {
    private const val PREFS = "soma_biometrics_v1"
    private const val ROLLING_DAYS = 7
    private const val RETENTION_DAYS = 14

    fun computeCardioLoadMinutes(zone2Sec: Long, zone3Sec: Long, vigorousSec: Long): Int {
        val weightedSec = zone2Sec * 1.0 + zone3Sec * 1.5 + vigorousSec * 2.0
        return (weightedSec / 60.0).roundToInt()
    }

    private fun dateKeyDaysAgo(daysAgo: Int): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }

    private fun legacyCurrentWeekKey(): String {
        val cal = Calendar.getInstance()
        cal.firstDayOfWeek = Calendar.MONDAY
        return "${cal.get(Calendar.YEAR)}-W${cal.get(Calendar.WEEK_OF_YEAR)}"
    }

    private fun ensureRollingMigration(prefs: android.content.SharedPreferences) {
        if (prefs.getBoolean("rolling7d_migrated", false)) return
        val editor = prefs.edit()
        val savedWeek = prefs.getString("week_key", "") ?: ""
        val legacyZ2 = prefs.getLong("z2_sec", 0L)
        val legacyZ3 = prefs.getLong("z3_sec", 0L)
        val legacyVig = prefs.getLong("vig_sec", 0L)
        // Preserve any accumulated minutes from the current calendar week so user loses nothing on upgrade
        if (savedWeek == legacyCurrentWeekKey() && (legacyZ2 > 0L || legacyZ3 > 0L || legacyVig > 0L)) {
            val today = dateKeyDaysAgo(0)
            editor.putLong("day_${today}_z2", prefs.getLong("day_${today}_z2", 0L) + legacyZ2)
            editor.putLong("day_${today}_z3", prefs.getLong("day_${today}_z3", 0L) + legacyZ3)
            editor.putLong("day_${today}_vig", prefs.getLong("day_${today}_vig", 0L) + legacyVig)
        }
        editor.putBoolean("rolling7d_migrated", true).apply()
    }

    private fun pruneOldDayBuckets(prefs: android.content.SharedPreferences) {
        val keepKeys = (0 until RETENTION_DAYS).map { dateKeyDaysAgo(it) }.toSet()
        val toRemove = prefs.all.keys.filter { key ->
            key.startsWith("day_") && keepKeys.none { d -> key.startsWith("day_${d}_") }
        }
        if (toRemove.isNotEmpty()) {
            val editor = prefs.edit()
            toRemove.forEach { editor.remove(it) }
            editor.apply()
        }
    }

    fun load(context: Context): WeeklyCardioStats {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        ensureRollingMigration(prefs)

        var z2Sum = 0L
        var z3Sum = 0L
        var vigSum = 0L
        for (d in 0 until ROLLING_DAYS) {
            val dk = dateKeyDaysAgo(d)
            z2Sum += prefs.getLong("day_${dk}_z2", 0L)
            z3Sum += prefs.getLong("day_${dk}_z3", 0L)
            vigSum += prefs.getLong("day_${dk}_vig", 0L)
        }

        val hrr1 = prefs.getInt("last_hrr1", -1).takeIf { it >= 0 }
        val hrr2 = prefs.getInt("last_hrr2", -1).takeIf { it >= 0 }
        val tau = prefs.getInt("last_tau_sec", -1).takeIf { it > 0 }
        val projHrr = prefs.getInt("last_proj_hrr60", -1).takeIf { it > 0 }
        val hrv = prefs.getInt("last_hrv", -1).takeIf { it > 0 }

        return WeeklyCardioStats(
            weekKey = "7D Rolling",
            zone2Seconds = z2Sum,
            zone3Seconds = z3Sum,
            vigorousSeconds = vigSum,
            zone2GoalMin = prefs.getInt("z2_goal_min", 150),
            vigorousGoalMin = prefs.getInt("vig_goal_min", 75),
            maxHr = prefs.getInt("max_hr", 185),
            lastHrr1 = hrr1,
            lastHrr2 = hrr2,
            lastTauSec = tau,
            lastProjectedHrr60 = projHrr,
            lastHrvMs = hrv
        )
    }

    fun addZoneSeconds(context: Context, zone: Int, seconds: Long) {
        if (seconds <= 0L) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        ensureRollingMigration(prefs)
        val today = dateKeyDaysAgo(0)
        val key = when (zone) {
            2 -> "day_${today}_z2"
            3 -> "day_${today}_z3"
            4, 5 -> "day_${today}_vig"
            else -> return
        }
        val current = prefs.getLong(key, 0L)
        prefs.edit().putLong(key, current + seconds).apply()

        val lastPruneDay = prefs.getString("last_prune_day", "")
        if (lastPruneDay != today) {
            pruneOldDayBuckets(prefs)
            prefs.edit().putString("last_prune_day", today).apply()
        }
    }

    fun saveLastHrr(context: Context, hrr1: Int?, hrr2: Int?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        if (hrr1 != null) editor.putInt("last_hrr1", hrr1)
        if (hrr2 != null) editor.putInt("last_hrr2", hrr2)
        editor.apply()
    }

    fun saveRecoveryBout(context: Context, bout: RecoveryBout) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit()
            .putInt("last_tau_sec", bout.tauSec)
            .putInt("last_proj_hrr60", bout.projectedHrr60)
        if (bout.confidence == "measured_60s") {
            editor.putInt("last_hrr1", bout.projectedHrr60)
        }
        editor.apply()
    }

    fun saveLastHrv(context: Context, hrvMs: Int) {
        if (hrvMs <= 0) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putInt("last_hrv", hrvMs).apply()
    }

    fun updateGoals(context: Context, maxHr: Int, z2GoalMin: Int, vigGoalMin: Int) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt("max_hr", maxHr.coerceIn(140, 220))
            .putInt("z2_goal_min", z2GoalMin.coerceIn(30, 600))
            .putInt("vig_goal_min", vigGoalMin.coerceIn(15, 300))
            .apply()
    }

    fun getNoiseThresholdDb(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("noise_threshold_db", 85)

    fun setNoiseThresholdDb(context: Context, db: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt("noise_threshold_db", db.coerceIn(60, 110)).apply()
    }

    fun isNoiseAlertEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("noise_alert_enabled", false)

    fun setNoiseAlertEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("noise_alert_enabled", enabled).apply()
    }

    fun isAutoDetectEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("auto_detect_enabled", true)

    fun setAutoDetectEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("auto_detect_enabled", enabled).apply()
    }

    private fun currentDayKey(): String {
        val cal = Calendar.getInstance()
        return "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
    }

    fun saveNoiseReading(context: Context, db: Int, timestampMs: Long) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = currentDayKey()
        val savedDay = prefs.getString("peak_noise_day", "")
        val prevPeak = if (savedDay == today) prefs.getInt("peak_noise_db", 0) else 0
        val newPeak = maxOf(prevPeak, db)
        prefs.edit()
            .putInt("last_noise_db", db)
            .putLong("last_noise_ts", timestampMs)
            .putString("peak_noise_day", today)
            .putInt("peak_noise_db", newPeak)
            .apply()
    }

    fun getLastNoiseDb(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("last_noise_db", 0)

    fun getLastNoiseTimestamp(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("last_noise_ts", 0L)

    fun getPeakNoiseDbToday(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (prefs.getString("peak_noise_day", "") == currentDayKey()) {
            prefs.getInt("peak_noise_db", 0)
        } else {
            0
        }
    }
}
