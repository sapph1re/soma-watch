package com.aisling.somawatch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class CardioActivityType(val wireValue: String, val displayLabel: String) {
    RUN("run", "Run"),
    DANCE("dance", "Dance");

    companion object {
        fun fromWire(value: String?): CardioActivityType =
            if (value.equals("dance", ignoreCase = true)) DANCE else RUN
    }
}

data class AudioMusicAnalysis(
    val dbSpl: Int = 0,
    val bassRatio: Float = 0f,
    val beatStrength: Float = 0f,
    val detectedBpm: Int? = null,
    val isMusicDanceFloor: Boolean = false
)

/**
 * Lightweight on-watch music / dance-floor classifier using 2.2s of 8 kHz mono PCM:
 *  1) Computes calibrated dB SPL (for live club hearing awareness).
 *  2) Splits sub-bass/kick band (<180 Hz) vs full band via 1-pole IIR low-pass filter.
 *  3) Computes normalized autocorrelation of the 50 Hz bass energy envelope across
 *     95..185 BPM (covers house, techno, pop, AND 170–178 BPM Drum'n'Bass!).
 *
 * Street traffic/wind is wideband and aperiodic (low beatStrength), whereas a club / party
 * has high SPL + strong sub-bass + periodic beat pulse -> reliable Run vs Dance separation!
 */
object DanceActivityClassifier {
    private const val TAG = "SomaDanceClassifier"
    private const val SAMPLE_RATE = 8000
    private const val CAPTURE_SAMPLES = 17_600 // 2.2 seconds @ 8 kHz

    /**
     * Pure DSP analysis on 16-bit PCM samples (exposed for unit tests).
     */
    fun analyzePcm(samples: ShortArray, count: Int = samples.size, sampleRate: Int = SAMPLE_RATE): AudioMusicAnalysis {
        if (count < sampleRate) return AudioMusicAnalysis()

        // 1-pole IIR low-pass at ~180 Hz to isolate sub-bass & kick drum energy
        val dt = 1.0 / sampleRate.toDouble()
        val rc = 1.0 / (2.0 * PI * 180.0)
        val alpha = dt / (rc + dt)

        var lp = 0.0
        var sumSqTotal = 0.0
        var sumSqBass = 0.0

        // 20 ms hop -> 50 Hz energy envelope for beat autocorrelation
        val hop = (sampleRate / 50).coerceAtLeast(1)
        val envFrames = count / hop
        val bassEnv = DoubleArray(envFrames)

        var frameIdx = 0
        var frameInCount = 0
        var frameBassAcc = 0.0

        for (i in 0 until count) {
            val x = samples[i].toDouble()
            lp += alpha * (x - lp)
            sumSqTotal += x * x
            sumSqBass += lp * lp
            frameBassAcc += lp * lp
            frameInCount++
            if (frameInCount >= hop && frameIdx < envFrames) {
                bassEnv[frameIdx++] = sqrt(frameBassAcc / frameInCount)
                frameBassAcc = 0.0
                frameInCount = 0
            }
        }

        val rms = sqrt(sumSqTotal / count.toDouble()).coerceAtLeast(1.0)
        // Match SomaNoiseMonitor calibration (~32..118 dB SPL)
        val dbSpl = (20.0 * log10(rms / 32767.0) + 106.0).roundToInt().coerceIn(28, 120)
        val bassRatio = if (sumSqTotal > 1e-6) {
            sqrt(sumSqBass / sumSqTotal).toFloat().coerceIn(0f, 1f)
        } else 0f

        // Compute normalized autocorrelation of mean-centered bass envelope over 95..185 BPM
        // At 50 Hz envelope: lag = round(60 * 50 / bpm) -> 185 BPM = lag 16, 95 BPM = lag 32
        var bestCorr = 0.0
        var bestLag = 0
        if (frameIdx >= 70) {
            var mean = 0.0
            for (i in 0 until frameIdx) mean += bassEnv[i]
            mean /= frameIdx
            val centered = DoubleArray(frameIdx) { bassEnv[it] - mean }
            var norm0 = 0.0
            for (i in 0 until frameIdx) norm0 += centered[i] * centered[i]

            if (norm0 > 1e-6) {
                for (lag in 16..32) {
                    var acc = 0.0
                    var n1 = 0.0
                    var n2 = 0.0
                    val limit = frameIdx - lag
                    for (i in 0 until limit) {
                        val a = centered[i]
                        val b = centered[i + lag]
                        acc += a * b
                        n1 += a * a
                        n2 += b * b
                    }
                    val denom = sqrt(n1 * n2)
                    if (denom > 1e-6) {
                        val corr = acc / denom
                        if (corr > bestCorr) {
                            bestCorr = corr
                            bestLag = lag
                        }
                    }
                }
            }
        }

        val beatStrength = bestCorr.toFloat().coerceIn(0f, 1f)
        val detectedBpm = if (bestLag > 0 && beatStrength >= 0.28f) {
            (3000.0 / bestLag.toDouble()).roundToInt().coerceIn(90, 190)
        } else null

        // Music/party detection: loud + rhythmic beat OR very loud bass-heavy club environment
        val isMusic = (dbSpl >= 74 && beatStrength >= 0.30f && bassRatio >= 0.22f) ||
            (dbSpl >= 84 && bassRatio >= 0.34f && beatStrength >= 0.18f)

        return AudioMusicAnalysis(
            dbSpl = dbSpl,
            bassRatio = bassRatio,
            beatStrength = beatStrength,
            detectedBpm = detectedBpm,
            isMusicDanceFloor = isMusic
        )
    }

    /**
     * Captures a short 2.2-second mic snippet (skips if voice recording is active or no mic perm).
     */
    suspend fun sampleLiveEnvironment(context: Context): AudioMusicAnalysis? = withContext(Dispatchers.IO) {
        if (SomaNoiseMonitor.isVoiceRecordingActive) return@withContext null
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) return@withContext null

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return@withContext null

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, 4096)
            )
        }.getOrNull() ?: return@withContext null

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return@withContext null
        }

        val pcm = ShortArray(CAPTURE_SAMPLES)
        var offset = 0
        try {
            recorder.startRecording()
            while (offset < CAPTURE_SAMPLES) {
                val read = recorder.read(pcm, offset, minOf(1024, CAPTURE_SAMPLES - offset))
                if (read <= 0) break
                offset += read
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio capture error: ${e.localizedMessage}")
            return@withContext null
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }

        if (offset < SAMPLE_RATE) return@withContext null
        val analysis = analyzePcm(pcm, offset, SAMPLE_RATE)
        Log.i(
            TAG,
            "Audio check: ${analysis.dbSpl} dB, bass=${(analysis.bassRatio * 100).toInt()}%, beat=${(analysis.beatStrength * 100).toInt()}%, bpm=${analysis.detectedBpm}, music=${analysis.isMusicDanceFloor}"
        )
        analysis
    }
}
