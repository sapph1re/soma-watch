package com.aisling.somawatch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Wakeup receiver driven by AlarmManager.setAndAllowWhileIdle so overnight
 * BioActive HR + optical PPG HRV sampling fires reliably even when Galaxy Watch 8
 * is in deep Doze CPU suspend overnight.
 */
class SleepAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                OvernightSleepLogger.handleAlarmTick(appCtx)
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}
