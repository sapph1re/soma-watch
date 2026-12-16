package com.aisling.somawatch

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Local JSON persistence + Phone Data Layer sync for the user's custom gesture vocabulary.
 */
object GestureStore {
    private const val TAG = "SomaGestureStore"
    private const val FILE_NAME = "custom_gestures_v1.json"
    private const val PREFS = "soma_gesture_prefs_v1"

    private fun defaultStarters(): List<CustomGesture> = listOf(
        CustomGesture(
            id = "double_twist",
            name = "Double Twist",
            action = GestureAction.TEST_HAPTIC,
            templates = emptyList()
        ),
        CustomGesture(
            id = "wrist_flick",
            name = "Wrist Flick",
            action = GestureAction.TOGGLE_DANCE,
            templates = emptyList()
        )
    )

    @Synchronized
    fun loadAll(context: Context): List<CustomGesture> {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) {
            val starters = defaultStarters()
            saveAll(context, starters)
            return starters
        }
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").ifBlank { UUID.randomUUID().toString().take(8) }
                    val name = o.optString("name", "Gesture").ifBlank { "Gesture" }
                    val action = GestureAction.fromId(o.optString("action"))
                    val intra = o.optDouble("intra", 0.45).toFloat()
                    val created = o.optLong("createdAt", System.currentTimeMillis())
                    val tmplArr = o.optJSONArray("templates")
                    val templates = buildList {
                        if (tmplArr != null) {
                            for (t in 0 until tmplArr.length()) {
                                val fa = tmplArr.optJSONArray(t) ?: continue
                                val floats = FloatArray(fa.length()) { k -> fa.optDouble(k, 0.0).toFloat() }
                                if (floats.size == GestureDtwMath.TARGET_FRAMES * GestureDtwMath.CHANNELS) {
                                    add(floats)
                                }
                            }
                        }
                    }
                    add(CustomGesture(id, name, action, templates, intra, created))
                }
            }
        }.getOrElse {
            Log.w(TAG, "Failed parsing gestures JSON, resetting defaults: ${it.localizedMessage}")
            defaultStarters()
        }
    }

    @Synchronized
    fun saveAll(context: Context, gestures: List<CustomGesture>) {
        runCatching {
            val arr = JSONArray()
            gestures.forEach { g ->
                val tmplArr = JSONArray()
                g.templates.forEach { t ->
                    val fa = JSONArray()
                    for (v in t) fa.put(v.toDouble())
                    tmplArr.put(fa)
                }
                arr.put(
                    JSONObject().apply {
                        put("id", g.id)
                        put("name", g.name)
                        put("action", g.action.id)
                        put("intra", g.intraDistance.toDouble())
                        put("createdAt", g.createdAtMs)
                        put("templates", tmplArr)
                    }
                )
            }
            File(context.applicationContext.filesDir, FILE_NAME)
                .writeText(arr.toString(), Charsets.UTF_8)
        }.onFailure { Log.e(TAG, "Failed saving gestures: ${it.localizedMessage}") }
    }

    fun loadBgMode(context: Context): GestureBgMode {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("bg_mode", GestureBgMode.WAKE_WINDOW.id)
        return GestureBgMode.fromId(raw)
    }

    fun saveBgMode(context: Context, mode: GestureBgMode) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("bg_mode", mode.id).apply()
    }

    fun loadSensitivity(context: Context): GestureSensitivity {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("sensitivity", GestureSensitivity.BALANCED.id)
        return GestureSensitivity.fromId(raw)
    }

    fun saveSensitivity(context: Context, sensitivity: GestureSensitivity) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("sensitivity", sensitivity.id).apply()
    }

    fun buildSummaryJson(context: Context): String {
        val gestures = loadAll(context)
        val arr = JSONArray()
        gestures.forEach { g ->
            arr.put(
                JSONObject().apply {
                    put("id", g.id)
                    put("name", g.name)
                    put("action", g.action.id)
                    put("samples", g.sampleCount)
                    put("intra", g.intraDistance.toDouble())
                }
            )
        }
        return JSONObject().apply {
            put("bgMode", loadBgMode(context).id)
            put("sensitivity", loadSensitivity(context).id)
            put("gestures", arr)
        }.toString()
    }

    /**
     * Merges gesture definitions & settings edited from the Phone Gesture Studio
     * while preserving all recorded 6-axis IMU templates on the watch!
     */
    @Synchronized
    fun applyConfigFromPhone(context: Context, payloadJson: String): List<CustomGesture> {
        val existingById = loadAll(context).associateBy { it.id }
        val o = JSONObject(payloadJson)
        if (o.has("bgMode")) saveBgMode(context, GestureBgMode.fromId(o.optString("bgMode")))
        if (o.has("sensitivity")) saveSensitivity(context, GestureSensitivity.fromId(o.optString("sensitivity")))

        val arr = o.optJSONArray("gestures")
        val updated = if (arr != null) {
            buildList {
                for (i in 0 until arr.length()) {
                    val go = arr.optJSONObject(i) ?: continue
                    val id = go.optString("id", "").ifBlank { UUID.randomUUID().toString().take(8) }
                    val name = go.optString("name", "Gesture").trim().ifBlank { "Gesture" }
                    val action = GestureAction.fromId(go.optString("action"))
                    val prev = existingById[id]
                    val clearTemplates = go.optBoolean("clearTemplates", false)
                    add(
                        CustomGesture(
                            id = id,
                            name = name,
                            action = action,
                            templates = if (clearTemplates) emptyList() else (prev?.templates ?: emptyList()),
                            intraDistance = if (clearTemplates) 0.45f else (prev?.intraDistance ?: 0.45f),
                            createdAtMs = prev?.createdAtMs ?: System.currentTimeMillis()
                        )
                    )
                }
            }
        } else {
            loadAll(context)
        }
        saveAll(context, updated)
        return updated
    }

    suspend fun syncSummaryToPhone(context: Context) {
        runCatching {
            val payload = buildSummaryJson(context).toByteArray(Charsets.UTF_8)
            val nodes = Wearable.getNodeClient(context).connectedNodes.await()
            nodes.forEach { node ->
                Wearable.getMessageClient(context)
                    .sendMessage(node.id, "/soma/gestures_state", payload)
                    .await()
            }
        }
    }
}
