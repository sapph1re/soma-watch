package com.aisling.somawatch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Re-arms SomaMonitorService after watch reboot so Auto-Cardio and Noise complication
 * updates stay active on the watch face without manually opening the app.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Log.i("SomaBoot", "ACTION_BOOT_COMPLETED -> starting SomaMonitorService & hardware sleep listener")
        SomaHealthServicesPassiveService.registerAsync(context.applicationContext, force = true)
        if (SomaBiometricsStore.isAutoDetectEnabled(context) || SomaMonitorService.hasMicPermission(context)) {
            SomaMonitorService.start(context.applicationContext)
        }
    }
}
