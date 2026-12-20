package com.aisling.somawatch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status

class WorkoutForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val autoStarted = intent?.getBooleanExtra(EXTRA_AUTO_STARTED, false) ?: false
        acquireCpuWakeLock()
        ensureChannel()
        val notification = buildOngoingNotification(hr = 0, zone = 0, elapsedSec = 0, autoStarted = autoStarted)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14–16 throws SecurityException if FOREGROUND_SERVICE_TYPE_MICROPHONE is requested
            // while app is in background (e.g. Auto-Cardio starting from watch face or START_STICKY restart).
            // Try HEALTH|MICROPHONE when eligible, and fall back cleanly to HEALTH-only so we NEVER crash!
            val wantsMic = SomaMonitorService.hasMicPermission(this) && !autoStarted
            val primaryType = if (wantsMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
            }
            val started = runCatching {
                startForeground(NOTIF_ID, notification, primaryType)
                true
            }.getOrElse { err ->
                android.util.Log.w("SomaWorkoutFgs", "Primary FGS start failed (${err.localizedMessage}); retrying HEALTH-only")
                runCatching {
                    startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
                    true
                }.onFailure { err2 ->
                    android.util.Log.e("SomaWorkoutFgs", "HEALTH-only FGS fallback failed: ${err2.localizedMessage}")
                }.getOrDefault(false)
            }
            if (!started) {
                stopSelf()
                return START_NOT_STICKY
            }
        } else {
            startForeground(NOTIF_ID, notification)
        }
        if (autoStarted) {
            bringWorkoutUiToFront()
        }
        return START_STICKY
    }

    private fun bringWorkoutUiToFront() {
        val launchIntent = Intent(this, WearMainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { startActivity(launchIntent) }

        // High-priority Full-Screen Intent alert ensures Android 16 / Wear OS 6 pops up Exercise screen from watch face
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val alertChannel = NotificationChannel(
                AUTO_ALERT_CHANNEL_ID,
                "Soma Auto-Cardio Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Wakes the workout display when Auto-Cardio detects Zone 2+ activity"
            }
            nm.createNotificationChannel(alertChannel)

            val fullScreenPi = PendingIntent.getActivity(
                this,
                2005,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val alertNotif = NotificationCompat.Builder(this, AUTO_ALERT_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.sym_def_app_icon)
                .setContentTitle("Auto-Cardio Active")
                .setContentText("Zone 2+ detected • Previous effort credited")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                .setAutoCancel(true)
                .setTimeoutAfter(8_000L)
                .setContentIntent(fullScreenPi)
                .setFullScreenIntent(fullScreenPi, true)
                .build()
            nm.notify(AUTO_ALERT_NOTIF_ID, alertNotif)
        }
    }

    override fun onDestroy() {
        releaseCpuWakeLock()
        super.onDestroy()
    }

    private fun acquireCpuWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = wakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "SomaWatch:WorkoutCpuWakeLock"
            ).apply {
                setReferenceCounted(false)
                wakeLock = this
            }
            if (!wl.isHeld) {
                wl.acquire(4 * 60 * 60 * 1000L) // 4h safety ceiling
            }
        }
    }

    private fun releaseCpuWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Soma Workout",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Active heart rate, HRV, and cardio zone tracking"
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildOngoingNotification(hr: Int, zone: Int, elapsedSec: Int, autoStarted: Boolean = false): Notification {
        val tapIntent = Intent(this, WearMainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            2001,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val timeText = String.format("%02d:%02d", elapsedSec / 60, elapsedSec % 60)
        val prefix = if (autoStarted) "Auto Cardio" else "Soma Run"
        val statusLine = if (hr > 0) "♥ $hr • Z$zone • $timeText" else "$prefix • $timeText"

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setContentTitle(if (autoStarted) "Soma Auto Cardio" else "Soma Workout")
            .setContentText(statusLine)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)

        val ongoingStatus = Status.Builder()
            .addTemplate(statusLine)
            .build()

        val ongoingActivity = OngoingActivity.Builder(applicationContext, NOTIF_ID, builder)
            .setTouchIntent(pendingIntent)
            .setStatus(ongoingStatus)
            .build()

        ongoingActivity.apply(applicationContext)
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "soma_workout_channel"
        private const val AUTO_ALERT_CHANNEL_ID = "soma_auto_cardio_alert"
        private const val NOTIF_ID = 7007
        private const val AUTO_ALERT_NOTIF_ID = 7009
        private const val EXTRA_AUTO_STARTED = "auto_started"

        fun start(context: Context, autoStarted: Boolean = false) {
            val intent = Intent(context, WorkoutForegroundService::class.java).apply {
                putExtra(EXTRA_AUTO_STARTED, autoStarted)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WorkoutForegroundService::class.java))
        }

        fun updateNotification(context: Context, hr: Int, zone: Int, elapsedSec: Int, autoStarted: Boolean = false) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val tapIntent = Intent(context, WearMainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    2001,
                    tapIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val timeText = String.format("%02d:%02d", elapsedSec / 60, elapsedSec % 60)
                val prefix = if (autoStarted) "Auto Cardio" else "Soma Run"
                val statusLine = if (hr > 0) "♥ $hr • Z$zone • $timeText" else "$prefix • $timeText"

                val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.sym_def_app_icon)
                    .setContentTitle(if (autoStarted) "Soma Auto Cardio" else "Soma Workout")
                    .setContentText(statusLine)
                    .setOngoing(true)
                    .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                    .setContentIntent(pendingIntent)

                val ongoingActivity = OngoingActivity.Builder(context.applicationContext, NOTIF_ID, builder)
                    .setTouchIntent(pendingIntent)
                    .setStatus(Status.Builder().addTemplate(statusLine).build())
                    .build()
                ongoingActivity.apply(context.applicationContext)
                nm.notify(NOTIF_ID, builder.build())
            }
        }
    }
}
