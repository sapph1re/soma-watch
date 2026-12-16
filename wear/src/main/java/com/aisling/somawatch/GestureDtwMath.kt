package com.aisling.somawatch

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin 6-axis IMU gesture signal processing & Sakoe-Chiba banded DTW matcher.
 *
 * Each input frame is FloatArray(6): [gyroX, gyroY, gyroZ, accelX, accelY, accelZ].
 * Output template is a flat FloatArray(TARGET_FRAMES * 6) = 192 floats, resampled via
 * linear interpolation and RMS-normalized so gesture kinematics match cleanly across
 * slight speed and amplitude variations while keeping CPU inference < 0.5 ms on Wear OS.
 */
object GestureDtwMath {
    const val CHANNELS = 6
    const val TARGET_FRAMES = 32
    const val DTW_BAND = 6

    // Scale gyro (rad/s, typical 3..10) and linear accel (m/s^2, typical 4..18) onto balanced unit scale
    private const val GYRO_SCALE = 1f / 4.0f
    private const val ACCEL_SCALE = 1f / 6.5f

    fun resampleAndNormalize(rawFrames: List<FloatArray>, targetFrames: Int = TARGET_FRAMES): FloatArray {
        val out = FloatArray(targetFrames * CHANNELS)
        if (rawFrames.size < 2) return out

        val srcLast = rawFrames.size - 1
        val mean = FloatArray(CHANNELS)

        for (i in 0 until targetFrames) {
            val pos = (i.toFloat() / (targetFrames - 1).coerceAtLeast(1)) * srcLast
            val idx0 = pos.toInt().coerceIn(0, srcLast)
            val idx1 = (idx0 + 1).coerceAtMost(srcLast)
            val frac = pos - idx0
            val f0 = rawFrames[idx0]
            val f1 = rawFrames[idx1]
            val base = i * CHANNELS
            for (c in 0 until CHANNELS) {
                val scale = if (c < 3) GYRO_SCALE else ACCEL_SCALE
                val v = ((f0[c] * (1f - frac) + f1[c] * frac)) * scale
                out[base + c] = v
                mean[c] += v
            }
        }

        // Remove per-channel DC offset (makes gestures invariant to static wrist tilt / gravity bleed)
        for (c in 0 until CHANNELS) mean[c] /= targetFrames.toFloat()

        var sumSq = 0.0
        for (i in 0 until targetFrames) {
            val base = i * CHANNELS
            for (c in 0 until CHANNELS) {
                val centered = out[base + c] - mean[c]
                out[base + c] = centered
                sumSq += (centered * centered).toDouble()
            }
        }

        val rms = sqrt(sumSq / out.size.toDouble()).toFloat().coerceAtLeast(1e-4f)
        for (k in out.indices) {
            out[k] /= rms
        }
        return out
    }

    /**
     * Sakoe-Chiba banded 6-axis Euclidean Dynamic Time Warping distance normalized by path length.
     * Lower distance = closer match (identical = 0.0; strong human match typically 0.25..0.65).
     */
    fun dtwDistance(
        a: FloatArray,
        b: FloatArray,
        frames: Int = TARGET_FRAMES,
        band: Int = DTW_BAND
    ): Float {
        if (a.size < frames * CHANNELS || b.size < frames * CHANNELS) return Float.MAX_VALUE
        val inf = 1e9f
        var prev = FloatArray(frames + 1) { inf }
        var curr = FloatArray(frames + 1) { inf }
        prev[0] = 0f

        for (i in 1..frames) {
            curr.fill(inf)
            val jStart = max(1, i - band)
            val jEnd = min(frames, i + band)
            val aOff = (i - 1) * CHANNELS
            for (j in jStart..jEnd) {
                val bOff = (j - 1) * CHANNELS
                var sq = 0f
                for (c in 0 until CHANNELS) {
                    val d = a[aOff + c] - b[bOff + c]
                    sq += d * d
                }
                val cost = sqrt(sq)
                val bestPrev = min(prev[j], min(curr[j - 1], prev[j - 1]))
                curr[j] = cost + bestPrev
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }

        // Normalize by frame count * sqrt(CHANNELS) so distance is clean 0..2 scale
        return prev[frames] / (frames.toFloat() * sqrt(CHANNELS.toFloat()))
    }

    /**
     * Average pairwise DTW distance among a user's recorded training takes for one gesture.
     */
    fun computeIntraClassDistance(templates: List<FloatArray>): Float {
        if (templates.size < 2) return 0.45f
        var sum = 0f
        var count = 0
        for (i in templates.indices) {
            for (j in i + 1 until templates.size) {
                sum += dtwDistance(templates[i], templates[j])
                count++
            }
        }
        return if (count > 0) (sum / count).coerceIn(0.15f, 1.2f) else 0.45f
    }

    /**
     * Evaluates a captured 32x6 gesture stroke against all trained custom gestures.
     * Always returns the closest candidate (with `matched = true/false`) for live debugging!
     */
    fun evaluateCandidate(
        candidate: FloatArray,
        gestures: List<CustomGesture>,
        sensitivity: GestureSensitivity = GestureSensitivity.BALANCED
    ): GestureMatchResult? {
        val trained = gestures.filter { it.isTrained }
        if (trained.isEmpty()) return null

        var bestGesture: CustomGesture? = null
        var bestDist = Float.MAX_VALUE
        var secondBestDist = Float.MAX_VALUE

        for (g in trained) {
            val dists = g.templates.map { tmpl -> dtwDistance(candidate, tmpl) }.sorted()
            // Average of best 2 templates balances robustness against single outlier takes
            val score = if (dists.size >= 2) (dists[0] + dists[1]) * 0.5f else dists[0]
            if (score < bestDist) {
                secondBestDist = bestDist
                bestDist = score
                bestGesture = g
            } else if (score < secondBestDist) {
                secondBestDist = score
            }
        }

        val winner = bestGesture ?: return null
        val adaptiveThreshold = (max(0.46f, winner.intraDistance * 1.45f).coerceAtMost(0.86f)) *
            sensitivity.thresholdMultiplier

        // If 2+ gestures exist, require a tiny margin so ambiguous strokes don't misfire
        val marginOk = trained.size == 1 || (secondBestDist - bestDist) >= 0.04f || bestDist < adaptiveThreshold * 0.72f
        val isMatch = bestDist <= adaptiveThreshold && marginOk

        val conf = (((1f - (bestDist / (adaptiveThreshold * 1.45f))) * 100f).roundToInt()).coerceIn(10, 99)

        return GestureMatchResult(
            gestureId = winner.id,
            gestureName = winner.name,
            action = winner.action,
            distance = bestDist,
            threshold = adaptiveThreshold,
            confidencePct = conf,
            matched = isMatch
        )
    }

    fun frameEnergy(gyroX: Float, gyroY: Float, gyroZ: Float, ax: Float, ay: Float, az: Float): Float {
        val gMag = sqrt(gyroX * gyroX + gyroY * gyroY + gyroZ * gyroZ)
        val aMag = sqrt(ax * ax + ay * ay + az * az)
        return gMag + aMag * 0.35f
    }
}
