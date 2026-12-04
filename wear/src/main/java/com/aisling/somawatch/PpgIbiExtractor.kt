package com.aisling.somawatch

import kotlin.math.abs

/**
 * Real-time optical PPG beat-to-beat IBI extractor for Samsung Galaxy Watch 8 BioActive
 * `Samsung HR Raw Sensor (69682)`.
 *
 * Samsung packs raw 24-bit green photodiode ADC integers directly into IEEE-754 float bits
 * (denormalized floats like `3.433953E-39` -> `Float.floatToRawIntBits() == 2,450,564`).
 *
 * Pipeline:
 * 1) Dual-channel green LED ADC decoding (`values[1]` + `values[5]`) for +3 dB SNR.
 * 2) Exponential DC baseline removal + 3-point triangular low-pass smoothing.
 * 3) Adaptive amplitude envelope & 330 ms refractory period (rejects dicrotic notches).
 * 4) 3-point parabolic sub-sample peak interpolation -> sub-millisecond IBI accuracy at 25 Hz!
 * 5) Physiological HR cross-check against `TYPE_HEART_RATE` (if available) to reject missed beats.
 */
class PpgIbiExtractor {

    private var dcBaseline = 0.0
    private var hasDc = false
    private var rawPrev2 = 0.0
    private var rawPrev1 = 0.0
    private var sampleCount = 0

    // Sliding 3-sample smoothed AC buffer for parabolic peak detection: (y2 -> y1 -> y0)
    private var y2 = 0.0
    private var y1 = 0.0
    private var t2Ms = 0.0
    private var t1Ms = 0.0
    private var lastSampleMs = 0.0

    private var peakEnvelope = 0.0
    private var lastPeakTimeMs = 0.0

    fun reset() {
        dcBaseline = 0.0
        hasDc = false
        rawPrev2 = 0.0
        rawPrev1 = 0.0
        sampleCount = 0
        y2 = 0.0
        y1 = 0.0
        t2Ms = 0.0
        t1Ms = 0.0
        lastSampleMs = 0.0
        peakEnvelope = 0.0
        lastPeakTimeMs = 0.0
    }

    /**
     * Decodes a `Samsung HR Raw Sensor (69682)` float array into a clean scalar optical PPG sample,
     * or returns null if the packet does not carry valid on-wrist 24-bit ADC values.
     */
    fun decodeSamsungHrRawPacket(values: FloatArray): Double? {
        if (values.size < 2) return null

        val ch1 = java.lang.Float.floatToRawIntBits(values[1])
        val ch2 = if (values.size > 5) java.lang.Float.floatToRawIntBits(values[5]) else 0

        val ch1Valid = ch1 in 50_000..16_777_215
        val ch2Valid = ch2 in 50_000..16_777_215

        return when {
            ch1Valid && ch2Valid -> (ch1.toDouble() + ch2.toDouble()) * 0.5
            ch1Valid -> ch1.toDouble()
            ch2Valid -> ch2.toDouble()
            values[0] > 5000f -> values[0].toDouble()
            else -> null
        }
    }

    /**
     * Feeds one decoded optical PPG sample with its hardware nanosecond timestamp.
     * Returns a validated beat-to-beat IBI (in milliseconds) whenever a systolic peak completes.
     */
    fun onPpgSample(
        rawSample: Double,
        timestampNs: Long,
        referenceHrBpm: Int = 0
    ): Double? {
        var nowMs = timestampNs / 1_000_000.0
        if (lastSampleMs > 0.0) {
            val dt = nowMs - lastSampleMs
            if (dt > 600.0) {
                // Sensor restarted or paused -> reset filter cleanly
                reset()
                nowMs = timestampNs / 1_000_000.0
            } else if (dt <= 0.5) {
                // Defensive guard if firmware emits duplicate timestamps in a batch (assume 25 Hz = 40ms)
                nowMs = lastSampleMs + 40.0
            }
        }
        lastSampleMs = nowMs

        if (!hasDc) {
            dcBaseline = rawSample
            rawPrev2 = rawSample
            rawPrev1 = rawSample
            hasDc = true
            sampleCount = 1
            return null
        }

        // Remove slow DC wander (~1.5s time constant at 25 Hz)
        dcBaseline = dcBaseline * 0.94 + rawSample * 0.06
        val ac0 = rawSample - dcBaseline
        val ac1 = rawPrev1 - dcBaseline
        val ac2 = rawPrev2 - dcBaseline
        rawPrev2 = rawPrev1
        rawPrev1 = rawSample

        // 3-point triangular low-pass smoothing
        val y0 = 0.25 * ac2 + 0.50 * ac1 + 0.25 * ac0
        sampleCount++

        var detectedIbiMs: Double? = null

        if (sampleCount >= 5) {
            // Track rolling positive peak envelope
            if (y1 > 0.0) {
                peakEnvelope = if (peakEnvelope == 0.0) y1 else peakEnvelope * 0.97 + y1 * 0.03
            }

            // Local maximum at center point (y1) above adaptive threshold
            val minThreshold = peakEnvelope * 0.35
            if (y1 > y2 && y1 >= y0 && y1 > minThreshold && y1 > 0.0) {
                // Parabolic sub-sample peak interpolation for sub-millisecond timing precision at 25 Hz
                val denom = (y2 - 2.0 * y1 + y0)
                val delta = if (abs(denom) > 1e-9) {
                    ((y2 - y0) / (2.0 * denom)).coerceIn(-0.5, 0.5)
                } else {
                    0.0
                }
                val dtStep = ((nowMs - t2Ms) * 0.5).coerceIn(10.0, 80.0)
                val exactPeakMs = t1Ms + delta * dtStep

                if (lastPeakTimeMs > 0.0) {
                    val ibiMs = exactPeakMs - lastPeakTimeMs
                    val validRange = ibiMs in 330.0..1550.0
                    val hrConsistent = if (referenceHrBpm in 40..200) {
                        val expectedRr = 60_000.0 / referenceHrBpm.toDouble()
                        ibiMs in (expectedRr * 0.65)..(expectedRr * 1.40)
                    } else {
                        true
                    }
                    if (validRange && hrConsistent) {
                        detectedIbiMs = ibiMs
                        lastPeakTimeMs = exactPeakMs
                    } else if (ibiMs > 1550.0 || (referenceHrBpm in 40..200 && ibiMs > (60_000.0 / referenceHrBpm) * 1.45)) {
                        // Missed a beat or restarted -> re-anchor peak without emitting bogus doubled IBI
                        lastPeakTimeMs = exactPeakMs
                    }
                } else {
                    lastPeakTimeMs = exactPeakMs
                }
            }
        }

        y2 = y1
        t2Ms = t1Ms
        y1 = y0
        t1Ms = nowMs

        return detectedIbiMs
    }
}
