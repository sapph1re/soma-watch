package com.aisling.somawatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

class PpgIbiExtractorTest {

    @Test
    fun decodesSamsungDenormalizedFloatBits() {
        val extractor = PpgIbiExtractor()
        val packet = floatArrayOf(
            java.lang.Float.intBitsToFloat(2),
            java.lang.Float.intBitsToFloat(2_450_564),
            0f,
            0f,
            0f,
            java.lang.Float.intBitsToFloat(2_092_684)
        )
        val decoded = extractor.decodeSamsungHrRawPacket(packet)
        assertNotNull(decoded)
        assertEquals((2_450_564.0 + 2_092_684.0) / 2.0, decoded!!, 0.1)
    }

    @Test
    fun parabolicInterpolationRecoversAccurateRmssdAt25Hz() {
        val extractor = PpgIbiExtractor()
        // Exact systolic peak times with alternating 800ms / 860ms IBI -> exact true RMSSD = 60.0 ms
        val peakTimes = mutableListOf(500.0)
        for (i in 0 until 24) {
            peakTimes.add(peakTimes.last() + if (i % 2 == 0) 800.0 else 860.0)
        }

        val ibis = mutableListOf<Double>()
        val dtMs = 40.0 // 25 Hz
        var tMs = 0.0
        while (tMs <= peakTimes.last() + 400.0) {
            var ac = 0.0
            for (pt in peakTimes) {
                val dSys = (tMs - pt) / 65.0
                if (abs(dSys) < 5.0) ac += 1500.0 * exp(-0.5 * dSys * dSys)
                // Secondary dicrotic notch 210ms after systolic peak (must be rejected by refractory gate)
                val dDic = (tMs - (pt + 210.0)) / 55.0
                if (abs(dDic) < 5.0) ac += 380.0 * exp(-0.5 * dDic * dDic)
            }
            val rawAdc = 2_450_000.0 + ac
            extractor.onPpgSample(rawAdc, (tMs * 1_000_000.0).toLong(), referenceHrBpm = 72)?.let {
                ibis.add(it)
            }
            tMs += dtMs
        }

        val steady = ibis.drop(3)
        assertTrue("Expected >= 16 IBIs, got ${steady.size}", steady.size >= 16)
        var sumSq = 0.0
        for (i in 1 until steady.size) {
            val d = steady[i] - steady[i - 1]
            sumSq += d * d
        }
        val rmssd = sqrt(sumSq / (steady.size - 1))
        assertTrue("Expected RMSSD near 60.0ms (±3.0ms), got $rmssd ms", abs(rmssd - 60.0) <= 3.0)
    }
}
