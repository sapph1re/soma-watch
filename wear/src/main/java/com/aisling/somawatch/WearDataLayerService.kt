package com.aisling.somawatch

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class WearDataLayerService : WearableListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        super.onMessageReceived(messageEvent)
        val payload = String(messageEvent.data, Charsets.UTF_8)
        Log.i(TAG, "Message received on path=${messageEvent.path}: $payload")

        when (messageEvent.path) {
            "/soma/ping" -> {
                vibrate(100)
                SomaWearState.recordPing(payload.ifEmpty { "Phone" })
                scope.launch {
                    runCatching {
                        val reply = "Soma Watch v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE}) online!"
                        Wearable.getMessageClient(this@WearDataLayerService)
                            .sendMessage(
                                messageEvent.sourceNodeId,
                                "/soma/pong",
                                reply.toByteArray(Charsets.UTF_8)
                            ).await()
                    }
                }
            }
            "/soma/request_sleep_sync" -> {
                scope.launch {
                    OvernightSleepLogger.syncFullHistoryToPhone(applicationContext)
                }
            }
            "/soma/prune_sleep_samples" -> {
                runCatching {
                    val root = org.json.JSONObject(payload)
                    val arr = root.optJSONArray("ranges") ?: return@runCatching
                    val ranges = buildList {
                        for (i in 0 until arr.length()) {
                            val pair = arr.optJSONArray(i) ?: continue
                            if (pair.length() >= 2) {
                                add(pair.getLong(0) to pair.getLong(1))
                            }
                        }
                    }
                    OvernightSleepLogger.pruneSamplesInRanges(applicationContext, ranges)
                }
            }
            "/soma/request_weekly_sync" -> {
                SomaBiometricsEngine.syncWeeklyTotalsToPhone(applicationContext)
            }
            "/soma/dance_debug_toggle" -> {
                val enabled = payload.trim().equals("true", ignoreCase = true)
                DanceActivityClassifier.setAudioDebugEnabled(applicationContext, enabled)
                SomaEventLog.record(applicationContext, "Dance audio debug WAV: ${if (enabled) "ON" else "OFF"}", syncToPhone = true)
            }
            "/soma/gestures_config" -> {
                SomaGestureEngine.applyConfigFromPhone(applicationContext, payload)
                vibrate(60)
            }
            "/soma/gestures_request_state" -> {
                scope.launch {
                    SomaGestureEngine.init(applicationContext)
                    GestureStore.syncSummaryToPhone(applicationContext)
                }
            }
            "/soma/ota_available" -> {
                if (payload == "UP_TO_DATE" || payload.isBlank()) {
                    SomaWearState.setAvailableUpdate(null)
                } else {
                    // Format: "<remoteVersionCode>|<label>"
                    val parts = payload.split("|", limit = 2)
                    val remoteCode = parts.getOrNull(0)?.toIntOrNull() ?: 0
                    val label = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "OTA #$remoteCode"
                    if (remoteCode > BuildConfig.VERSION_CODE) {
                        SomaWearState.setAvailableUpdate(AvailableOta(remoteCode, label))
                    } else {
                        SomaWearState.setAvailableUpdate(null)
                    }
                }
            }
            "/soma/ota_status" -> {
                if (payload.startsWith("DONE:")) {
                    SomaWearState.finishOtaMessage(payload.removePrefix("DONE:").trim())
                } else {
                    SomaWearState.startOtaIndeterminate(payload)
                }
            }
            "/soma/ota_meta" -> {
                val parts = payload.split("|", limit = 2)
                val bytes = parts.getOrNull(0)?.toLongOrNull() ?: 0L
                val version = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
                expectedOtaBytes.set(bytes)
                SomaWearState.startOtaIndeterminate(
                    message = "Receiving update...",
                    totalBytes = bytes,
                    versionLabel = version
                )
            }
            "/soma/update_goals" -> {
                // Format: "<maxHr>|<z2GoalMin>|<vigGoalMin>|<noiseThresholdDb>|<autoDetect>"
                val parts = payload.split("|")
                val maxHr = parts.getOrNull(0)?.toIntOrNull() ?: 185
                val z2 = parts.getOrNull(1)?.toIntOrNull() ?: 150
                val vig = parts.getOrNull(2)?.toIntOrNull() ?: 75
                val noiseDb = parts.getOrNull(3)?.toIntOrNull() ?: 85
                val autoDetect = parts.getOrNull(4)?.toBooleanStrictOrNull() ?: true
                SomaBiometricsStore.updateGoals(this, maxHr, z2, vig)
                SomaNoiseMonitor.updateThreshold(this, noiseDb)
                SomaBiometricsStore.setAutoDetectEnabled(this, autoDetect)
                SomaBiometricsEngine.refreshWeeklyFromStore(this)
                vibrate(80)
                SomaWearState.updateStatus("Goals: Z2 ${z2}m • Noise >${noiseDb}dB")
            }
            "/soma/jules_result" -> {
                vibrate(140)
                SomaWearState.recordAgentResult(payload)
            }
            "/soma/voice_transcribed" -> {
                vibrate(90)
                if (payload.startsWith("ERR:")) {
                    // Keep saved .m4a intact so the user can retry with 1 tap!
                    val errText = payload.removePrefix("ERR:").trim().ifBlank { "Gemini error" }
                    SomaWearState.refreshPendingAudio(this)
                    SomaWearState.markVoiceFailed(errText)
                    SomaWearState.updateStatus(errText)
                } else {
                    SomaWearState.markVoiceSucceeded(this)
                    SomaWearState.updateStatus("Gemini transcribed")
                    SomaWearState.setPendingVoicePrompt(payload)
                }
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        super.onDataChanged(dataEvents)
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val path = event.dataItem.uri.path ?: continue
            if (path == "/soma/offline_map_pack") {
                val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
                val asset = dataMap.getAsset("map_zip") ?: continue
                Log.i(TAG, "Receiving offline map pack asset from phone...")
                scope.launch {
                    runCatching {
                        val fdResult = Wearable.getDataClient(this@WearDataLayerService)
                            .getFdForAsset(asset)
                            .await()
                        fdResult.inputStream.use { input ->
                            val meta = OfflineMapStore.installFromZipStream(this@WearDataLayerService, input)
                            if (meta != null) {
                                vibrate(80)
                                SomaWearState.updateStatus("Offline map ready (${meta.tileCount} tiles)")
                            }
                        }
                    }.onFailure { err ->
                        Log.e(TAG, "Failed receiving offline map pack", err)
                    }
                }
            }
        }
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        super.onChannelOpened(channel)
        if (channel.path == "/soma/ota_apk") {
            if (!isReceivingOta.compareAndSet(false, true)) {
                Log.w(TAG, "Ignoring duplicate OTA channel while transfer is already active")
                return
            }

            Log.i(TAG, "Receiving OTA APK over ChannelClient...")
            vibrate(90)
            val expected = expectedOtaBytes.get()
            SomaWearState.updateOtaTransfer(0L, expected)

            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SomaWatch:OtaReceive")
            wakeLock.acquire(3 * 60 * 1000L)

            scope.launch {
                try {
                    val otaFile = File(cacheDir, "soma-wear-ota.apk")
                    if (otaFile.exists()) otaFile.delete()

                    val inputStream = Wearable.getChannelClient(this@WearDataLayerService)
                        .getInputStream(channel)
                        .await()

                    var totalBytes = 0L
                    var lastReportedBytes = 0L
                    inputStream.use { input ->
                        otaFile.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                output.write(buffer, 0, read)
                                totalBytes += read
                                if (totalBytes - lastReportedBytes >= 24 * 1024) {
                                    lastReportedBytes = totalBytes
                                    SomaWearState.updateOtaTransfer(totalBytes, expectedOtaBytes.get())
                                }
                            }
                            output.flush()
                        }
                    }

                    SomaWearState.updateOtaTransfer(totalBytes, totalBytes)
                    Log.i(TAG, "OTA APK received ($totalBytes bytes). Launching installer...")
                    WearOtaInstaller.installApk(this@WearDataLayerService, otaFile)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed receiving OTA APK over channel", e)
                    SomaWearState.finishOtaMessage("OTA error: ${e.localizedMessage}")
                } finally {
                    isReceivingOta.set(false)
                    if (wakeLock.isHeld) wakeLock.release()
                }
            }
        }
    }

    private fun vibrate(ms: Long) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    companion object {
        private const val TAG = "SomaWearDataLayer"
        private val isReceivingOta = AtomicBoolean(false)
        private val expectedOtaBytes = AtomicLong(0L)
    }
}
