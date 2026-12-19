package com.aisling.somawatch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.max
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
 * On-watch music / dance-floor classifier & beat-tempo estimator using 3.5s of 8 kHz mono PCM:
 *  1) Calibrated dB SPL for live club hearing awareness.
 *  2) 1-pole IIR low-pass (<180 Hz) isolating sub-bass & kick drums -> bassRatio.
 *  3) 100 Hz (10ms hop) half-wave rectified Onset Strength Flux (`max(0, env[t] - env[t-1])`)
 *     + strict local-peak-only autocorrelation over 85..185 BPM (NEVER locks onto a boundary lag
 *     like 188 BPM on smooth bass pads!).
 *  4) Optional Debug WAV capture (toggled from Phone Studio) saves 3.5s 8kHz WAV clips (~56 KB)
 *     for real-world club audio inspection and algorithm tuning.
 */
object DanceActivityClassifier {
    private const val TAG = "SomaDanceClassifier"
    private const val PREFS = "soma_dance_debug_v1"
    private const val SAMPLE_RATE = 8000
    private const val CAPTURE_SAMPLES = 28_000 // 3.5 seconds @ 8 kHz

    fun isAudioDebugEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("audio_debug_enabled", false)

    fun setAudioDebugEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("audio_debug_enabled", enabled).apply()
        Log.i(TAG, "Dance audio debug capture -> $enabled")
    }

    /**
     * Pure DSP analysis on 16-bit PCM samples (exposed for unit tests).
     */
    fun analyzePcm(samples: ShortArray, count: Int = samples.size, sampleRate: Int = SAMPLE_RATE): AudioMusicAnalysis {
        if (count < sampleRate * 2) return AudioMusicAnalysis()

        // 1-pole IIR low-pass at ~180 Hz to isolate sub-bass & kick drum energy
        val dt = 1.0 / sampleRate.toDouble()
        val rc = 1.0 / (2.0 * PI * 180.0)
        val alpha = dt / (rc + dt)

        var lp = 0.0
        var sumSqTotal = 0.0
        var sumSqBass = 0.0

        // 10 ms hop -> 100 Hz envelope (fine ±1.5 BPM resolution across 85..185 BPM!)
        val hop = (sampleRate / 100).coerceAtLeast(1)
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
        val dbSpl = (20.0 * log10(rms / 32767.0) + 106.0).roundToInt().coerceIn(28, 120)
        val bassRatio = if (sumSqTotal > 1e-6) {
            sqrt(sumSqBass / sumSqTotal).toFloat().coerceIn(0f, 1f)
        } else 0f

        // Half-wave rectified Onset Strength Flux isolates sharp kick/snare attacks and eliminates
        // monotonic DC/pad correlation lobes that previously caused false edge-locks at 188 BPM!
        val rawFlux = DoubleArray(frameIdx)
        for (i in 1 until frameIdx) {
            rawFlux[i] = max(0.0, bassEnv[i] - bassEnv[i - 1])
        }
        // 3-tap triangular smoothing prevents fractional lags (e.g. 34.48 for 174 BPM) from losing
        // correlation sharpness relative to their integer double-period subharmonic (68.96 ~= 69).
        val flux = DoubleArray(frameIdx)
        for (i in 1 until frameIdx - 1) {
            flux[i] = 0.25 * rawFlux[i - 1] + 0.5 * rawFlux[i] + 0.25 * rawFlux[i + 1]
        }

        // Autocorrelate flux across lags 31..72 (~83..193 BPM @ 100 Hz)
        val minLag = 31
        val maxLag = 72
        val corrs = DoubleArray(maxLag + 2)
        if (frameIdx >= maxLag + 40) {
            var mean = 0.0
            for (i in 0 until frameIdx) mean += flux[i]
            mean /= frameIdx
            val centered = DoubleArray(frameIdx) { flux[it] - mean }

            for (lag in minLag..maxLag) {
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
                corrs[lag] = if (denom > 1e-6) (acc / denom).coerceIn(-1.0, 1.0) else 0.0
            }
        }

        // STRICT LOCAL MAXIMUM ONLY (interior lags 32..70 -> 86..187 BPM):
        // Never accept a monotonically sloping boundary edge!
        var bestScore = 0.0
        var bestRawCorr = 0.0
        var bestLag = 0
        for (lag in (minLag + 1) until maxLag) {
            val c = corrs[lag]
            if (c > corrs[lag - 1] && c >= corrs[lag + 1] && c > 0.22) {
                // Reinforce fundamental tempo if double-period harmonic (2*lag +- 1) also peaks
                var harmonicPeak = 0.0
                for (d in -1..1) {
                    val hLag = lag * 2 + d
                    if (hLag in minLag..maxLag) {
                        harmonicPeak = max(harmonicPeak, corrs[hLag])
                    }
                }
                val harmonicBonus = harmonicPeak * 0.30
                // Penalize half-time subharmonics (e.g. 87 BPM when true 174 BPM peak exists at lag/2)
                var halfPeak = 0.0
                for (d in -1..1) {
                    val fLag = (lag / 2) + d
                    if (fLag in (minLag + 1) until maxLag) {
                        halfPeak = max(halfPeak, corrs[fLag])
                    }
                }
                val subharmonicPenalty = if (halfPeak >= c * 0.72) halfPeak * 0.35 else 0.0
                val score = c + harmonicBonus - subharmonicPenalty
                if (score > bestScore) {
                    bestScore = score
                    bestRawCorr = c
                    bestLag = lag
                }
            }
        }

        val beatStrength = bestRawCorr.toFloat().coerceIn(0f, 1f)
        val detectedBpm = if (bestLag > 0 && beatStrength >= 0.28f) {
            // Parabolic sub-frame lag refinement for ±1 BPM precision
            val y0 = corrs[bestLag - 1]
            val y1 = corrs[bestLag]
            val y2 = corrs[bestLag + 1]
            val denom = (y0 - 2.0 * y1 + y2)
            val delta = if (kotlin.math.abs(denom) > 1e-9) {
                ((y0 - y2) / (2.0 * denom)).coerceIn(-0.5, 0.5)
            } else 0.0
            val refinedLag = bestLag + delta
            (6000.0 / refinedLag).roundToInt().coerceIn(85, 188)
        } else null

        val isMusic = (dbSpl >= 74 && beatStrength >= 0.26f && bassRatio >= 0.20f) ||
            (dbSpl >= 84 && bassRatio >= 0.34f && beatStrength >= 0.16f)

        return AudioMusicAnalysis(
            dbSpl = dbSpl,
            bassRatio = bassRatio,
            beatStrength = beatStrength,
            detectedBpm = detectedBpm,
            isMusicDanceFloor = isMusic
        )
    }

    /**
     * Captures a short 3.5-second mic snippet (skips if voice recording is active or no mic perm).
     * When Dance Audio Debug is enabled, also saves & syncs a compact 8 kHz WAV clip for tuning!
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

        if (offset < SAMPLE_RATE * 2) return@withContext null
        val analysis = analyzePcm(pcm, offset, SAMPLE_RATE)
        Log.i(
            TAG,
            "Audio check: ${analysis.dbSpl} dB, bass=${(analysis.bassRatio * 100).toInt()}%, beat=${(analysis.beatStrength * 100).toInt()}%, bpm=${analysis.detectedBpm}, music=${analysis.isMusicDanceFloor}"
        )

        if (isAudioDebugEnabled(context)) {
            saveAndSyncDebugWav(context, pcm, offset, analysis)
        }
        analysis
    }

    private suspend fun saveAndSyncDebugWav(
        context: Context,
        pcm: ShortArray,
        count: Int,
        analysis: AudioMusicAnalysis
    ) {
        runCatching {
            val wavBytes = encodePcmToWav(pcm, count, SAMPLE_RATE)
            val dir = File(context.applicationContext.filesDir, "dance_debug").apply { mkdirs() }
            val name = "dance_${System.currentTimeMillis()}_${analysis.dbSpl}db_${analysis.detectedBpm ?: 0}bpm.wav"
            val outFile = File(dir, name)
            outFile.writeBytes(wavBytes)
            // Keep at most 6 recent clips on watch (~330 KB total)
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(6)?.forEach { it.delete() }

            // Also send compact WAV bytes (~56 KB) to phone for easy inspection/export
            val nodes = Wearable.getNodeClient(context).connectedNodes.await()
            nodes.forEach { node ->
                Wearable.getMessageClient(context)
                    .sendMessage(node.id, "/soma/dance_debug_wav/$name", wavBytes)
                    .await()
            }
            Log.i(TAG, "Saved & synced debug WAV: $name (${wavBytes.size / 1024} KB)")
        }.onFailure { Log.w(TAG, "Debug WAV save/sync skipped: ${it.localizedMessage}") }
    }

    private fun encodePcmToWav(samples: ShortArray, count: Int, sampleRate: Int): ByteArray {
        val dataSize = count * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(sampleRate * 2) // Byte rate
            putShort(2) // Block align
            putShort(16) // Bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }
        out.write(hdr.array())
        val pcmBuf = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) pcmBuf.putShort(samples[i])
        out.write(pcmBuf.array())
        return out.toByteArray()
    }
}
