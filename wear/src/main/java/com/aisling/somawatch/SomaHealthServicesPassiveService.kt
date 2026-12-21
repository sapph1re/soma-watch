package com.aisling.somawatch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.data.UserActivityInfo
import androidx.health.services.client.data.UserActivityState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Native Wear OS Health Services PassiveListenerService backed by Galaxy Watch 8's
 * Exynos Sensor Hub hardware `SLEEP_DETECTION` (the exact same system HAL service
 * that Samsung Health binds to!).
 *
 * Delivers hardware-verified `USER_ACTIVITY_ASLEEP` / awake transitions along with
 * backdated `stateChangeTime` so Soma Watch NEVER guesses bedtime from sitting still at 21:00!
 */
class SomaHealthServicesPassiveService : PassiveListenerService() {

    override fun onUserActivityInfoReceived(info: UserActivityInfo) {
        val state = info.userActivityState
        val changeMs = info.stateChangeTime.toEpochMilli()
        Log.i(TAG, "Hardware UserActivityInfo: state=$state, stateChangeTime=$changeMs")

        when (state) {
            UserActivityState.USER_ACTIVITY_ASLEEP -> {
                OvernightSleepLogger.onHardwareSleepStateChanged(
                    context = applicationContext,
                    isAsleep = true,
                    stateChangeMs = changeMs
                )
            }
            UserActivityState.USER_ACTIVITY_PASSIVE,
            UserActivityState.USER_ACTIVITY_EXERCISE -> {
                OvernightSleepLogger.onHardwareSleepStateChanged(
                    context = applicationContext,
                    isAsleep = false,
                    stateChangeMs = changeMs
                )
            }
            else -> {
                Log.d(TAG, "Ignoring transient/unknown UserActivityState: $state")
            }
        }
    }

    companion object {
        private const val TAG = "SomaHealthServices"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var lastRegistrationMs = 0L

        fun registerAsync(context: Context, force: Boolean = false) {
            val ctx = context.applicationContext
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val hasActivityPerm = ContextCompat.checkSelfPermission(
                    ctx,
                    Manifest.permission.ACTIVITY_RECOGNITION
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasActivityPerm) {
                    Log.w(TAG, "Cannot register Health Services sleep listener: missing ACTIVITY_RECOGNITION")
                    return
                }
            }
            val now = System.currentTimeMillis()
            if (!force && OvernightSleepLogger.isHardwareSleepSubscribed() && now - lastRegistrationMs < 30 * 60_000L) {
                return
            }
            lastRegistrationMs = now
            scope.launch {
                registerSuspend(ctx)
            }
        }

        private suspend fun registerSuspend(ctx: Context) {
            runCatching {
                val passiveClient = HealthServices.getClient(ctx).passiveMonitoringClient
                val caps = passiveClient.getCapabilitiesAsync().await()
                val supportsSleep = UserActivityState.USER_ACTIVITY_ASLEEP in caps.supportedUserActivityStates
                Log.i(TAG, "Wear Health Services capabilities: supportedStates=${caps.supportedUserActivityStates}, supportsSleep=$supportsSleep")

                if (!supportsSleep) {
                    OvernightSleepLogger.setHardwareSleepSubscribed(ctx, false)
                    SomaEventLog.record(ctx, "Wear Health Services does not support USER_ACTIVITY_ASLEEP")
                    return
                }

                val config = PassiveListenerConfig.builder()
                    .setShouldUserActivityInfoBeRequested(true)
                    .build()

                passiveClient.setPassiveListenerServiceAsync(
                    SomaHealthServicesPassiveService::class.java,
                    config
                ).await()

                val wasSubscribed = OvernightSleepLogger.isHardwareSleepSubscribed()
                OvernightSleepLogger.setHardwareSleepSubscribed(ctx, true)
                Log.i(TAG, "Registered SomaHealthServicesPassiveService for hardware SLEEP_DETECTION ✓")
                if (!wasSubscribed) {
                    SomaEventLog.record(
                        ctx,
                        "Hardware Sleep Detection ON (Wear Health Services)",
                        syncToPhone = true
                    )
                }
            }.onFailure { err ->
                Log.e(TAG, "Failed registering Health Services passive sleep listener: ${err.localizedMessage}", err)
            }
        }
    }
}
