package com.aisling.somawatch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class MobileGestureItem(
    val id: String,
    val name: String,
    val actionId: String = "test_haptic",
    val samples: Int = 0,
    val intra: Float = 0.45f
)

data class MobileGestureConfig(
    val bgMode: String = "wake_window",
    val sensitivity: String = "balanced",
    val gestures: List<MobileGestureItem> = listOf(
        MobileGestureItem("double_twist", "Double Twist", "test_haptic", 0, 0.45f),
        MobileGestureItem("wrist_flick", "Wrist Flick", "toggle_dance", 0, 0.45f)
    )
)

data class MobileGestureEvent(
    val timestamp: Long,
    val name: String,
    val actionId: String,
    val matched: Boolean,
    val confidence: Int,
    val distance: Float,
    val threshold: Float
)

object MobileGestureCodec {
    val ACTIONS = listOf(
        "test_haptic" to "Haptic Test",
        "toggle_dance" to "Toggle Dance",
        "start_hrr" to "HRR Cooldown",
        "voice_idea" to "Voice Idea",
        "bookmark" to "Log Bookmark",
        "spotify_1" to "Music Slot 1",
        "spotify_2" to "Music Slot 2"
    )

    fun actionLabel(id: String): String =
        ACTIONS.firstOrNull { it.first == id }?.second ?: "Haptic Test"

    fun nextActionId(current: String): String {
        val idx = ACTIONS.indexOfFirst { it.first == current }.coerceAtLeast(0)
        return ACTIONS[(idx + 1) % ACTIONS.size].first
    }

    fun parseConfig(jsonStr: String): MobileGestureConfig? = runCatching {
        val o = JSONObject(jsonStr)
        val arr = o.optJSONArray("gestures")
        val list = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val g = arr.optJSONObject(i) ?: continue
                    add(
                        MobileGestureItem(
                            id = g.optString("id", UUID.randomUUID().toString().take(8)),
                            name = g.optString("name", "Gesture"),
                            actionId = g.optString("action", "test_haptic"),
                            samples = g.optInt("samples", 0),
                            intra = g.optDouble("intra", 0.45).toFloat()
                        )
                    )
                }
            }
        }
        MobileGestureConfig(
            bgMode = o.optString("bgMode", "wake_window"),
            sensitivity = o.optString("sensitivity", "balanced"),
            gestures = list
        )
    }.getOrNull()

    fun encodeConfig(cfg: MobileGestureConfig): String = JSONObject().apply {
        put("bgMode", cfg.bgMode)
        put("sensitivity", cfg.sensitivity)
        val arr = JSONArray()
        cfg.gestures.forEach { g ->
            arr.put(
                JSONObject().apply {
                    put("id", g.id)
                    put("name", g.name)
                    put("action", g.actionId)
                }
            )
        }
        put("gestures", arr)
    }.toString()

    fun parseEvent(jsonStr: String): MobileGestureEvent? = runCatching {
        val o = JSONObject(jsonStr)
        MobileGestureEvent(
            timestamp = o.optLong("timestamp", System.currentTimeMillis()),
            name = o.optString("name", "Gesture"),
            actionId = o.optString("action", "test_haptic"),
            matched = o.optBoolean("matched", false),
            confidence = o.optInt("confidence", 0),
            distance = o.optDouble("distance", 0.0).toFloat(),
            threshold = o.optDouble("threshold", 0.6).toFloat()
        )
    }.getOrNull()
}

private val StudioSurface = Color(0xFF0C121E)
private val StudioInner = Color(0xFF111A2B)
private val StudioBorder = Color(0xFF1C273D)
private val StudioCyan = Color(0xFF38BDF8)
private val StudioEmerald = Color(0xFF10B981)
private val StudioAmber = Color(0xFFF59E0B)
private val StudioMagenta = Color(0xFFEC4899)
private val StudioInk = Color(0xFFF8FAFC)
private val StudioMuted = Color(0xFF94A3B8)

@Composable
fun GestureStudioCard(
    config: MobileGestureConfig,
    recentEvents: List<MobileGestureEvent>,
    onUpdateConfig: (MobileGestureConfig) -> Unit,
    onRefreshFromWatch: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, StudioBorder),
        colors = CardDefaults.cardColors(containerColor = StudioSurface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Sensors,
                        contentDescription = null,
                        tint = StudioMagenta,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Custom Gesture Studio (6-Axis IMU)",
                        color = StudioInk,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Sync from watch",
                    tint = StudioCyan,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable { onRefreshFromWatch() }
                )
            }

            Text(
                text = "Create custom wrist gestures here, assign actions, then record 5 takes on Galaxy Watch 8 (Gestures).",
                color = StudioMuted,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )

            // Background Detection Mode selector
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Background Detection", color = StudioMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("off" to "Off", "wake_window" to "Wake 6s", "continuous" to "Always On").forEach { (id, label) ->
                        StudioPillOption(
                            label = label,
                            selected = config.bgMode == id,
                            accent = StudioEmerald,
                            onClick = { onUpdateConfig(config.copy(bgMode = id)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Sensitivity selector
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Match Sensitivity", color = StudioMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("strict" to "Strict", "balanced" to "Balanced", "sensitive" to "Sensitive").forEach { (id, label) ->
                        StudioPillOption(
                            label = label,
                            selected = config.sensitivity == id,
                            accent = StudioCyan,
                            onClick = { onUpdateConfig(config.copy(sensitivity = id)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Add new custom gesture
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it.take(24) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    placeholder = { Text("New gesture name...", color = Color(0xFF64748B), fontSize = 12.sp) },
                    singleLine = true
                )
                Button(
                    onClick = {
                        val trimmed = newName.trim()
                        if (trimmed.isNotEmpty()) {
                            val item = MobileGestureItem(
                                id = UUID.randomUUID().toString().take(8),
                                name = trimmed,
                                actionId = "test_haptic",
                                samples = 0
                            )
                            newName = ""
                            onUpdateConfig(config.copy(gestures = config.gestures + item))
                        }
                    },
                    enabled = newName.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = StudioMagenta, contentColor = Color.White)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Add", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Gesture vocabulary list
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                config.gestures.forEach { g ->
                    val trained = g.samples >= 3
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = StudioInner,
                        border = BorderStroke(1.dp, if (trained) StudioBorder else StudioAmber.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = g.name,
                                        color = StudioInk,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (trained) "${g.samples} takes ✓" else "Record on watch",
                                        color = if (trained) StudioEmerald else StudioAmber,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = StudioCyan.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.35f)),
                                    modifier = Modifier.clickable {
                                        val nextAction = MobileGestureCodec.nextActionId(g.actionId)
                                        val updated = config.gestures.map { item ->
                                            if (item.id == g.id) item.copy(actionId = nextAction) else item
                                        }
                                        onUpdateConfig(config.copy(gestures = updated))
                                    }
                                ) {
                                    Text(
                                        text = "Action: ${MobileGestureCodec.actionLabel(g.actionId)}",
                                        color = StudioCyan,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete gesture",
                                tint = Color(0xFF64748B),
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable {
                                        onUpdateConfig(config.copy(gestures = config.gestures.filterNot { it.id == g.id }))
                                    }
                            )
                        }
                    }
                }
            }

            // Live Gesture Debug Feed from Galaxy Watch 8
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = StudioInner,
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Live Gesture Debug Feed",
                        color = StudioCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (recentEvents.isEmpty()) {
                        Text(
                            text = "Trigger any trained gesture on your watch to inspect match confidence & DTW distance live here.",
                            color = StudioMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    } else {
                        recentEvents.take(6).forEach { ev ->
                            val col = if (ev.matched) StudioEmerald else StudioAmber
                            val mark = if (ev.matched) "✓" else "~"
                            Text(
                                text = "${timeFmt.format(Date(ev.timestamp))} $mark ${ev.name} (${ev.confidence}% • d=${"%.2f".format(ev.distance)}/${"%.2f".format(ev.threshold)})",
                                color = col,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioPillOption(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = if (selected) accent.copy(alpha = 0.16f) else StudioInner,
        border = BorderStroke(1.dp, if (selected) accent else StudioBorder),
        modifier = modifier.clickable { onClick() }
    ) {
        Box(
            modifier = Modifier.padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) accent else StudioMuted,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
