package com.aisling.somawatch

import androidx.compose.ui.graphics.Color

/**
 * Unified 4-tier longevity color scale across Watch & Phone:
 *   Athletic Top = Light Blue (#38BDF8)
 *   Good         = Green      (#10B981)
 *   Fair         = Yellow     (#F59E0B)
 *   Poor         = Red        (#F43F5E)
 */
object SomaTierColors {
    val Top = Color(0xFF38BDF8)
    val Good = Color(0xFF10B981)
    val Fair = Color(0xFFF59E0B)
    val Poor = Color(0xFFF43F5E)
    val Neutral = Color(0xFF94A3B8)

    /** Lower tau (vagal brake time constant in seconds) is better. */
    fun forTau(tauSec: Int?): Color = when {
        tauSec == null || tauSec <= 0 -> Neutral
        tauSec < 45 -> Top
        tauSec <= 70 -> Good
        tauSec <= 95 -> Fair
        else -> Poor
    }

    fun tauLabel(tauSec: Int?): String = when {
        tauSec == null || tauSec <= 0 -> "--"
        tauSec < 45 -> "Top"
        tauSec <= 70 -> "Good"
        tauSec <= 95 -> "Fair"
        else -> "Low"
    }

    /** Higher 60s HRR / eHRR-60 drop (BPM) is better. */
    fun forHrr60(dropBpm: Int?): Color = when {
        dropBpm == null || dropBpm <= 0 -> Neutral
        dropBpm >= 35 -> Top
        dropBpm >= 25 -> Good
        dropBpm >= 15 -> Fair
        else -> Poor
    }

    fun hrrLabel(dropBpm: Int?): String = when {
        dropBpm == null || dropBpm <= 0 -> "--"
        dropBpm >= 35 -> "Top"
        dropBpm >= 25 -> "Good"
        dropBpm >= 15 -> "Fair"
        else -> "Low"
    }

    /** Higher RMSSD HRV (ms) is better; thresholds adjust for sleep vs awake daytime reading. */
    fun forHrv(hrvMs: Int?, isSleep: Boolean = false): Color = when {
        hrvMs == null || hrvMs <= 0 -> Neutral
        isSleep -> when {
            hrvMs >= 75 -> Top
            hrvMs >= 50 -> Good
            hrvMs >= 30 -> Fair
            else -> Poor
        }
        else -> when {
            hrvMs >= 55 -> Top
            hrvMs >= 35 -> Good
            hrvMs >= 20 -> Fair
            else -> Poor
        }
    }
}
