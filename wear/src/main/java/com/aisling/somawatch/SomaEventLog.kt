package com.aisling.somawatch

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight persistent ring-buffer log on Galaxy Watch 8 for Auto-Cardio, Auto-Stop,
 * HRR Cooldown, and Overnight Sleep Logger events so diagnostics survive logcat rollover
 * and can be inspected from the phone even without Wireless ADB.
 */
object SomaEventLog {
    private const val TAG = "SomaEventLog"
    private const val FILE_NAME = "soma_events.log"
    private const val MAX_LINES = 60
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun record(context: Context, message: String, syncToPhone: Boolean = false) {
        val line = "${fmt.format(Date())} | $message"
        Log.i(TAG, line)
        runCatching {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            val lines = if (file.exists()) file.readLines(Charsets.UTF_8).toMutableList() else mutableListOf()
            lines.add(line)
            val trimmed = if (lines.size > MAX_LINES) lines.takeLast(MAX_LINES) else lines
            file.writeText(trimmed.joinToString("\n"), Charsets.UTF_8)
        }
        if (syncToPhone) {
            val ctx = context.applicationContext
            scope.launch {
                runCatching {
                    val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
                    nodes.forEach { node ->
                        Wearable.getMessageClient(ctx)
                            .sendMessage(node.id, "/soma/watch_event_log", line.toByteArray(Charsets.UTF_8))
                            .await()
                    }
                }
            }
        }
    }

    fun readRecent(context: Context, limit: Int = 30): List<String> {
        return runCatching {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            if (!file.exists()) emptyList() else file.readLines(Charsets.UTF_8).takeLast(limit)
        }.getOrDefault(emptyList())
    }
}
