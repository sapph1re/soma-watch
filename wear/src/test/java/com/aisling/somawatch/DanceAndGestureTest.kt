package com.aisling.somawatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

class DanceAndGestureTest {

    @Test
    fun danceClassifierDetects174BpmDrumAndBass128BpmHouseAndNeverSticksAt188OnSmoothDrone() {
        val sr = 8000
        val durSec = 3.5
        val n = (sr * durSec).roundToInt()

        fun synthBeat(bpm: Double): ShortArray {
            val beatPeriodSec = 60.0 / bpm
            return ShortArray(n) { i ->
                val t = i.toDouble() / sr
                val phaseInBeat = t % beatPeriodSec
                val kickEnv = exp(-phaseInBeat * 22.0)
                val sample = (sin(2.0 * PI * 68.0 * t) * 14000.0 * kickEnv) +
                    (sin(2.0 * PI * 115.0 * t) * 3200.0 * kickEnv)
                sample.roundToInt().coerceIn(-32767, 32767).toShort()
            }
        }

        // 1. Synthetic 174 BPM DnB
        val dnbRes = DanceActivityClassifier.analyzePcm(synthBeat(174.0), n, sr)
        assertTrue("Expected DnB audio to classify as dance floor, got $dnbRes", dnbRes.isMusicDanceFloor)
        assertNotNull("Expected beat BPM detection for 174 BPM DnB", dnbRes.detectedBpm)
        assertTrue("Expected detected BPM near 174, got ${dnbRes.detectedBpm}", dnbRes.detectedBpm!! in 168..180)

        // 2. Synthetic 128 BPM House/Techno
        val houseRes = DanceActivityClassifier.analyzePcm(synthBeat(128.0), n, sr)
        assertTrue("Expected 128 BPM House to classify as dance floor, got $houseRes", houseRes.isMusicDanceFloor)
        assertNotNull("Expected beat BPM detection for 128 BPM House", houseRes.detectedBpm)
        assertTrue("Expected detected BPM near 128, got ${houseRes.detectedBpm}", houseRes.detectedBpm!! in 122..134)

        // 3. Smooth un-rhythmic bass drone MUST NOT falsely lock onto 188 BPM edge!
        val drone = ShortArray(n) { i ->
            val t = i.toDouble() / sr
            val slowSwell = 0.75 + 0.25 * sin(2.0 * PI * 0.4 * t)
            (sin(2.0 * PI * 70.0 * t) * 12000.0 * slowSwell).roundToInt().coerceIn(-32767, 32767).toShort()
        }
        val droneRes = DanceActivityClassifier.analyzePcm(drone, n, sr)
        assertTrue("Smooth bass drone must NOT false-lock onto 188 BPM, got ${droneRes.detectedBpm}", droneRes.detectedBpm != 188)

        // 4. Synthetic wideband street/wind noise
        val rng = Random(42)
        val street = ShortArray(n) {
            ((rng.nextGaussian() * 1400.0)).roundToInt().coerceIn(-32767, 32767).toShort()
        }
        val streetRes = DanceActivityClassifier.analyzePcm(street, n, sr)
        assertFalse("Expected wideband street noise NOT to classify as dance music, got $streetRes", streetRes.isMusicDanceFloor)
    }

    @Test
    fun gestureDtwSeparatesTwoDistinctWristGesturesAndRejectsRandomNoise() {
        fun makeDoubleTwist(speedScale: Float, amp: Float, noiseSeed: Long): FloatArray {
            val rng = Random(noiseSeed)
            val len = (40 * speedScale).roundToInt().coerceIn(25, 65)
            val frames = List(len) { i ->
                val u = i.toFloat() / (len - 1)
                val gx = (sin(u * 4.0 * PI) * 6.0 * amp + rng.nextGaussian() * 0.25).toFloat()
                val gy = (rng.nextGaussian() * 0.3).toFloat()
                val gz = (sin(u * 2.0 * PI) * 1.2 + rng.nextGaussian() * 0.2).toFloat()
                val ax = (rng.nextGaussian() * 0.4).toFloat()
                val ay = (sin(u * 4.0 * PI) * 2.5 + rng.nextGaussian() * 0.4).toFloat()
                val az = (rng.nextGaussian() * 0.4).toFloat()
                floatArrayOf(gx, gy, gz, ax, ay, az)
            }
            return GestureDtwMath.resampleAndNormalize(frames)
        }

        fun makeWristFlick(speedScale: Float, amp: Float, noiseSeed: Long): FloatArray {
            val rng = Random(noiseSeed)
            val len = (36 * speedScale).roundToInt().coerceIn(24, 60)
            val frames = List(len) { i ->
                val u = i.toFloat() / (len - 1)
                val pulse = exp(-((u - 0.45) * (u - 0.45)) / 0.015)
                val gx = (rng.nextGaussian() * 0.25).toFloat()
                val gy = (pulse * 8.5 * amp + rng.nextGaussian() * 0.3).toFloat()
                val gz = (-pulse * 4.0 * amp + rng.nextGaussian() * 0.2).toFloat()
                val ax = (rng.nextGaussian() * 0.3).toFloat()
                val ay = (rng.nextGaussian() * 0.3).toFloat()
                val az = (pulse * 9.0 * amp + rng.nextGaussian() * 0.4).toFloat()
                floatArrayOf(gx, gy, gz, ax, ay, az)
            }
            return GestureDtwMath.resampleAndNormalize(frames)
        }

        val twistTakes = (1..5).map { k -> makeDoubleTwist(0.90f + k * 0.05f, 0.92f + k * 0.04f, k.toLong()) }
        val flickTakes = (1..5).map { k -> makeWristFlick(0.88f + k * 0.06f, 0.95f + k * 0.03f, (k + 20).toLong()) }

        val gTwist = CustomGesture(
            id = "twist",
            name = "Double Twist",
            action = GestureAction.TEST_HAPTIC,
            templates = twistTakes,
            intraDistance = GestureDtwMath.computeIntraClassDistance(twistTakes)
        )
        val gFlick = CustomGesture(
            id = "flick",
            name = "Wrist Flick",
            action = GestureAction.TOGGLE_DANCE,
            templates = flickTakes,
            intraDistance = GestureDtwMath.computeIntraClassDistance(flickTakes)
        )
        val vocab = listOf(gTwist, gFlick)

        val testTwist = makeDoubleTwist(1.12f, 0.85f, 999L)
        val resTwist = GestureDtwMath.evaluateCandidate(testTwist, vocab, GestureSensitivity.BALANCED)
        assertNotNull(resTwist)
        assertTrue("Expected Double Twist to match, got $resTwist", resTwist!!.matched)
        assertEquals("Double Twist", resTwist.gestureName)

        val testFlick = makeWristFlick(0.92f, 1.15f, 888L)
        val resFlick = GestureDtwMath.evaluateCandidate(testFlick, vocab, GestureSensitivity.BALANCED)
        assertNotNull(resFlick)
        assertTrue("Expected Wrist Flick to match, got $resFlick", resFlick!!.matched)
        assertEquals("Wrist Flick", resFlick.gestureName)

        // Random unstructured motion must NOT falsely match
        val rng = Random(777)
        val randomStroke = GestureDtwMath.resampleAndNormalize(
            List(40) { FloatArray(6) { (rng.nextGaussian() * 3.0).toFloat() } }
        )
        val resRandom = GestureDtwMath.evaluateCandidate(randomStroke, vocab, GestureSensitivity.BALANCED)
        assertNotNull(resRandom)
        assertFalse("Expected random IMU noise NOT to match, got $resRandom", resRandom!!.matched)
    }

    @Test
    fun hardwareSleepTransitionsAndFastWakeStepBurstWorkAccurately() {
        OvernightSleepLogger.resetStepStateForTest()
        val t0 = 1_000_000L
        // Seed initial step counter
        assertEquals(0, OvernightSleepLogger.recordStepCounterReading(1000f, t0))

        // Walk 38 steps in 30s -> fast-wake threshold (>= 35 steps/60s)
        val burst = OvernightSleepLogger.recordStepCounterReading(1038f, t0 + 30_000L)
        assertEquals(38, burst)

        // Hardware sleep onset -> wake after 7h 45m produces valid 465m session
        val onset = 1_797_700_000_000L
        val (asleepNow, durOnEnter) = OvernightSleepLogger.evaluateHardwareSleepTransitionForTest(
            currentlyAsleep = false,
            currentOnsetMs = 0L,
            newIsAsleep = true,
            stateChangeMs = onset
        )
        assertTrue(asleepNow)
        assertEquals(null, durOnEnter)

        val (awakeNow, durOnWake) = OvernightSleepLogger.evaluateHardwareSleepTransitionForTest(
            currentlyAsleep = true,
            currentOnsetMs = onset,
            newIsAsleep = false,
            stateChangeMs = onset + 465 * 60_000L
        )
        assertFalse(awakeNow)
        assertEquals(465, durOnWake)

        // Short 20-min false micro-nap (< 60 min) is NOT recorded as a full night
        val (_, shortDur) = OvernightSleepLogger.evaluateHardwareSleepTransitionForTest(
            currentlyAsleep = true,
            currentOnsetMs = onset,
            newIsAsleep = false,
            stateChangeMs = onset + 20 * 60_000L
        )
        assertEquals(null, shortDur)
    }
}
