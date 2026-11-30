package com.aisling.somawatch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

data class WearOfflineMapMeta(
    val centerLat: Double,
    val centerLon: Double,
    val style: String,
    val tileCount: Int,
    val syncedAtMs: Long
)

/**
 * Local offline Slippy-Tile store on Galaxy Watch 8 (`filesDir/offline_map/{z}/{x}/{y}.png`)
 * with LRU bitmap cache and exact Web-Mercator coordinate math.
 */
object OfflineMapStore {
    private const val TAG = "SomaOfflineMapStore"
    private const val DIR_NAME = "offline_map"

    private val tileCache = LruCache<String, Bitmap>(36)

    @Volatile
    private var cachedMeta: WearOfflineMapMeta? = null

    fun mapDir(context: Context): File = File(context.applicationContext.filesDir, DIR_NAME)

    fun loadMeta(context: Context): WearOfflineMapMeta? {
        cachedMeta?.let { return it }
        val metaFile = File(mapDir(context), "meta.json")
        if (!metaFile.exists()) return null
        return runCatching {
            val j = JSONObject(metaFile.readText(Charsets.UTF_8))
            WearOfflineMapMeta(
                centerLat = j.optDouble("centerLat", 0.0),
                centerLon = j.optDouble("centerLon", 0.0),
                style = j.optString("style", "voyager"),
                tileCount = j.optInt("tileCount", 0),
                syncedAtMs = j.optLong("syncedAtMs", 0L)
            ).also { cachedMeta = it }
        }.getOrNull()
    }

    fun installFromZipStream(context: Context, inputStream: InputStream): WearOfflineMapMeta? {
        val ctx = context.applicationContext
        val root = ctx.filesDir
        val tempDir = File(root, "${DIR_NAME}_tmp")
        if (tempDir.exists()) tempDir.deleteRecursively()
        tempDir.mkdirs()

        var extractedTiles = 0
        try {
            ZipInputStream(inputStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (!entry.isDirectory && !name.contains("..")) {
                        val outFile = File(tempDir, name)
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out ->
                            zis.copyTo(out)
                        }
                        if (name.endsWith(".png")) extractedTiles++
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val targetDir = mapDir(ctx)
            if (targetDir.exists()) targetDir.deleteRecursively()
            if (!tempDir.renameTo(targetDir)) {
                tempDir.copyRecursively(targetDir, overwrite = true)
                tempDir.deleteRecursively()
            }

            tileCache.evictAll()
            cachedMeta = null
            val meta = loadMeta(ctx)
            Log.i(TAG, "Installed offline map pack: $extractedTiles tiles (meta=$meta)")
            return meta
        } catch (e: Exception) {
            Log.e(TAG, "Failed extracting offline map ZIP", e)
            tempDir.deleteRecursively()
            return null
        }
    }

    fun getTileBitmap(context: Context, zoom: Int, x: Int, y: Int): Bitmap? {
        val key = "$zoom/$x/$y"
        tileCache.get(key)?.let { return it }
        val file = File(mapDir(context), "$key.png")
        if (!file.exists()) return null
        val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return null
        tileCache.put(key, bmp)
        return bmp
    }

    /** Exact fractional Web-Mercator tile coordinates (x, y) in [0, 2^zoom). */
    fun latLonToTileFloat(lat: Double, lon: Double, zoom: Int): Pair<Double, Double> {
        val n = (1 shl zoom).toDouble()
        val clampedLat = lat.coerceIn(-85.0511, 85.0511)
        val latRad = Math.toRadians(clampedLat)
        val x = (lon + 180.0) / 360.0 * n
        val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
        return x to y
    }

    fun tileFloatToLatLon(tileX: Double, tileY: Double, zoom: Int): Pair<Double, Double> {
        val n = (1 shl zoom).toDouble()
        val lon = tileX / n * 360.0 - 180.0
        val latRad = atan(sinh(PI * (1.0 - 2.0 * tileY / n)))
        val lat = Math.toDegrees(latRad)
        return lat to lon
    }
}
