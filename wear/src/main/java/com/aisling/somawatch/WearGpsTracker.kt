package com.aisling.somawatch

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class WearGpsState(
    val hasFix: Boolean = false,
    val isTracking: Boolean = false,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val accuracyM: Float = 0f,
    val speedMps: Float = 0f,
    val bearingDeg: Float? = null,
    val lastFixMs: Long = 0L,
    val trail: List<Pair<Double, Double>> = emptyList()
)

/**
 * 100% standalone phone-free GNSS/GPS tracker using Galaxy Watch 8's built-in L1+L5 GPS chip.
 */
object WearGpsTracker : LocationListener {
    private const val TAG = "SomaWearGps"

    private val _state = MutableStateFlow(WearGpsState())
    val state: StateFlow<WearGpsState> = _state

    private var locationManager: LocationManager? = null
    private var lastTrailLocation: Location? = null

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        if (!hasLocationPermission(context)) return
        val lm = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        locationManager = lm

        // Seed from last known GPS location immediately if available
        val providers = buildList {
            add(LocationManager.GPS_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        var bestLast: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (bestLast == null || loc.time > bestLast.time) {
                bestLast = loc
            }
        }
        bestLast?.let { applyLocation(it, addToTrail = false) }

        runCatching { lm.removeUpdates(this) }
        var registered = false
        if (runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
            runCatching {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    2000L,
                    2f,
                    this,
                    Looper.getMainLooper()
                )
                registered = true
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
        ) {
            runCatching {
                lm.requestLocationUpdates(
                    LocationManager.FUSED_PROVIDER,
                    3000L,
                    3f,
                    this,
                    Looper.getMainLooper()
                )
                registered = true
            }
        }

        _state.update { it.copy(isTracking = registered) }
        Log.i(TAG, "Standalone watch GPS started (registered=$registered)")
    }

    fun stop() {
        runCatching { locationManager?.removeUpdates(this) }
        _state.update { it.copy(isTracking = false) }
        Log.i(TAG, "Standalone watch GPS stopped")
    }

    fun clearTrail() {
        lastTrailLocation = null
        _state.update { it.copy(trail = emptyList()) }
    }

    override fun onLocationChanged(location: Location) {
        applyLocation(location, addToTrail = true)
    }

    private fun applyLocation(location: Location, addToTrail: Boolean) {
        val shouldAppend = addToTrail &&
            location.accuracy <= 60f &&
            (lastTrailLocation == null || location.distanceTo(lastTrailLocation!!) >= 6f)
        if (shouldAppend) {
            lastTrailLocation = Location(location)
        }

        _state.update { cur ->
            val updatedTrail = if (shouldAppend) {
                (cur.trail + (location.latitude to location.longitude)).takeLast(400)
            } else {
                cur.trail
            }
            cur.copy(
                hasFix = true,
                lat = location.latitude,
                lon = location.longitude,
                accuracyM = location.accuracy,
                speedMps = if (location.hasSpeed()) location.speed else cur.speedMps,
                bearingDeg = if (location.hasBearing()) location.bearing else cur.bearingDeg,
                lastFixMs = System.currentTimeMillis(),
                trail = updatedTrail
            )
        }
    }
}
