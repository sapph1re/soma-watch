package com.aisling.somawatch

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.util.Log
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

data class OfflineMapPackInfo(
    val centerLat: Double,
    val centerLon: Double,
    val style: String,
    val tileCount: Int,
    val sizeBytes: Int,
    val syncedAtMs: Long
)

/**
 * Downloads a compact multi-zoom offline tile pack (z13..z16, ~132 tiles, ~1-2 MB ZIP)
 * around the phone's current location and pushes it to Galaxy Watch 8 over Wearable DataClient
 * so the watch can render a full phone-free GPS map during runs.
 */
object OfflineMapPackManager {
    private const val TAG = "SomaOfflineMap"
    private const val PREFS = "soma_offline_map_v1"

    // Zoom -> half-radius in tiles around center:
    // z13: 3x3 (~14km), z14: 5x5 (~12km), z15: 7x7 (~8.4km), z16: 7x7 (~4.2km) => 132 tiles total
    private val ZOOM_RADII = listOf(
        13 to 1,
        14 to 2,
        15 to 3,
        16 to 3
    )

    fun loadSavedInfo(context: Context): OfflineMapPackInfo? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val count = p.getInt("tile_count", 0)
        if (count <= 0) return null
        return OfflineMapPackInfo(
            centerLat = p.getFloat("center_lat", 0f).toDouble(),
            centerLon = p.getFloat("center_lon", 0f).toDouble(),
            style = p.getString("style", "voyager") ?: "voyager",
            tileCount = count,
            sizeBytes = p.getInt("size_bytes", 0),
            syncedAtMs = p.getLong("synced_at", 0L)
        )
    }

    private fun saveInfo(context: Context, info: OfflineMapPackInfo) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("center_lat", info.centerLat.toFloat())
            .putFloat("center_lon", info.centerLon.toFloat())
            .putString("style", info.style)
            .putInt("tile_count", info.tileCount)
            .putInt("size_bytes", info.sizeBytes)
            .putLong("synced_at", info.syncedAtMs)
            .apply()
    }

    fun latLonToTile(lat: Double, lon: Double, zoom: Int): Pair<Int, Int> {
        val n = 1 shl zoom
        val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        val x = floor((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
        val y = floor((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
        return x to y
    }

    @SuppressLint("MissingPermission")
    suspend fun getBestPhoneLocation(context: Context): Location? = withContext(Dispatchers.Main) {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }

        // First try recent cached location (<10 min old)
        var bestCached: Location? = null
        val now = System.currentTimeMillis()
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (now - loc.time < 10 * 60 * 1000L) {
                if (bestCached == null || loc.accuracy < bestCached.accuracy) {
                    bestCached = loc
                }
            }
        }
        if (bestCached != null) return@withContext bestCached

        // Otherwise request a fresh single location fix (up to 8s)
        val fresh = withTimeoutOrNull(8_000L) {
            suspendCancellableCoroutine<Location?> { cont ->
                val activeProvider = providers.firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
                if (activeProvider == null) {
                    cont.resume(null)
                    return@suspendCancellableCoroutine
                }
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { lm.removeUpdates(this) }
                        if (cont.isActive) cont.resume(location)
                    }
                }
                runCatching {
                    lm.requestLocationUpdates(activeProvider, 0L, 0f, listener, Looper.getMainLooper())
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
                cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
            }
        }
        if (fresh != null) return@withContext fresh

        // Fall back to any cached location regardless of age
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull()
            if (loc != null) return@withContext loc
        }
        null
    }

    suspend fun downloadAndSyncArea(
        context: Context,
        style: String, // "voyager" (Daylight) or "dark" (Dark OLED)
        onProgress: (String) -> Unit
    ): Result<OfflineMapPackInfo> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress("Getting phone GPS location...")
            val loc = getBestPhoneLocation(context)
                ?: error("Could not get phone location — enable GPS/Location and retry")

            val lat = loc.latitude
            val lon = loc.longitude

            val coords = mutableListOf<Triple<Int, Int, Int>>()
            for ((z, radius) in ZOOM_RADII) {
                val (cx, cy) = latLonToTile(lat, lon, z)
                val maxIdx = (1 shl z) - 1
                for (dx in -radius..radius) {
                    for (dy in -radius..radius) {
                        val tx = (cx + dx).coerceIn(0, maxIdx)
                        val ty = (cy + dy).coerceIn(0, maxIdx)
                        coords.add(Triple(z, tx, ty))
                    }
                }
            }
            val uniqueCoords = coords.distinct()
            val total = uniqueCoords.size
            var done = 0
            // Polite concurrency: 2 for OpenStreetMap, 4 for Esri ArcGIS CDN
            val sem = Semaphore(if (style == "dark") 4 else 2)

            onProgress("Downloading $total tiles (${if (style == "dark") "Dark OLED" else "OpenStreetMap"})...")

            val downloaded = coroutineScope {
                uniqueCoords.map { (z, x, y) ->
                    async {
                        sem.withPermit {
                            val bytes = fetchTileBytes(style, z, x, y)
                            synchronized(uniqueCoords) {
                                done++
                                if (done % 10 == 0 || done == total) {
                                    onProgress("Downloading tiles: $done / $total...")
                                }
                            }
                            if (bytes != null) Triple(z, x, y) to bytes else null
                        }
                    }
                }.awaitAll().filterNotNull()
            }

            if (downloaded.isEmpty()) {
                error("Failed to download map tiles — check internet connection")
            }

            onProgress("Packing ${downloaded.size} tiles...")
            val nowMs = System.currentTimeMillis()
            val metaJson = JSONObject().apply {
                put("centerLat", lat)
                put("centerLon", lon)
                put("style", style)
                put("tileCount", downloaded.size)
                put("syncedAtMs", nowMs)
            }.toString()

            val baos = ByteArrayOutputStream()
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("meta.json"))
                zos.write(metaJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                for ((coord, bytes) in downloaded) {
                    val (z, x, y) = coord
                    zos.putNextEntry(ZipEntry("$z/$x/$y.png"))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
            val zipBytes = baos.toByteArray()
            val kb = zipBytes.size / 1024
            onProgress("Syncing ${kb} KB map to Galaxy Watch 8...")

            val asset = Asset.createFromBytes(zipBytes)
            val req = PutDataMapRequest.create("/soma/offline_map_pack").apply {
                dataMap.putAsset("map_zip", asset)
                dataMap.putDouble("center_lat", lat)
                dataMap.putDouble("center_lon", lon)
                dataMap.putString("style", style)
                dataMap.putInt("tile_count", downloaded.size)
                dataMap.putLong("timestamp", nowMs)
            }.asPutDataRequest().setUrgent()

            Wearable.getDataClient(context).putDataItem(req).await()

            val info = OfflineMapPackInfo(
                centerLat = lat,
                centerLon = lon,
                style = style,
                tileCount = downloaded.size,
                sizeBytes = zipBytes.size,
                syncedAtMs = nowMs
            )
            saveInfo(context, info)
            Log.i(TAG, "Synced offline map pack: ${downloaded.size} tiles (${kb} KB) @ $lat,$lon")
            info
        }
    }

    private fun fetchTileBytes(style: String, z: Int, x: Int, y: Int): ByteArray? {
        return if (style == "dark") {
            // Esri World Dark Gray Base (free, no API key, note {z}/{y}/{x} tile order)
            val arcDark = "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/$z/$y/$x"
            val arcStreet = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$z/$y/$x"
            downloadUrl(arcDark) ?: downloadUrl(arcStreet)
        } else {
            // OpenStreetMap standard tiles (richest parks/paths/streets for running, free, no API key)
            // with Esri World Street Map fallback
            val osmUrl = "https://tile.openstreetmap.org/$z/$x/$y.png"
            val arcStreet = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$z/$y/$x"
            downloadUrl(osmUrl) ?: downloadUrl(arcStreet)
        }
    }

    private fun downloadUrl(urlStr: String): ByteArray? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "SomaWatch/1.0 (+https://github.com/sapph1re/soma-watch)")
            }
            try {
                if (conn.responseCode == 200) {
                    conn.inputStream.use { it.readBytes() }
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}
