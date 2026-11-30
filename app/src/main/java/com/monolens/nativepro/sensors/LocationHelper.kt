package com.monolens.nativepro.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.abs

class LocationHelper(private val context: Context) {

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _currentLocation = MutableStateFlow<Location?>(null)
    val currentLocation: StateFlow<Location?> = _currentLocation.asStateFlow()

    private var listening = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            updateIfBetter(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun start() {
        val lm = locationManager ?: return
        if (!hasLocationPermission()) {
            _currentLocation.value = null
            return
        }

        seedFromLastKnown(lm)
        if (listening) return

        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }

        var registeredAny = false
        for (p in providers) {
            runCatching {
                if (lm.isProviderEnabled(p)) {
                    lm.requestLocationUpdates(p, 10_000L, 10f, listener, Looper.getMainLooper())
                    registeredAny = true
                }
            }
        }
        listening = registeredAny
    }

    fun stop() {
        if (!listening) return
        listening = false
        runCatching { locationManager?.removeUpdates(listener) }
    }

    @SuppressLint("MissingPermission")
    private fun seedFromLastKnown(lm: LocationManager) {
        val providers = runCatching { lm.getProviders(true) }.getOrNull().orEmpty()
        var best: Location? = _currentLocation.value
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (isBetterLocation(loc, best)) {
                best = loc
            }
        }
        if (best != null) {
            _currentLocation.value = best
        }
    }

    private fun updateIfBetter(candidate: Location) {
        if (isBetterLocation(candidate, _currentLocation.value)) {
            _currentLocation.value = candidate
        }
    }

    private fun isBetterLocation(candidate: Location, current: Location?): Boolean {
        if (current == null) return true
        val timeDelta = candidate.time - current.time
        val isMuchNewer = timeDelta > 120_000L
        val isMuchOlder = timeDelta < -120_000L
        if (isMuchNewer) return true
        if (isMuchOlder) return false

        val accDelta = candidate.accuracy - current.accuracy
        val isMoreAccurate = accDelta < 0f
        val isSignificantlyLessAccurate = accDelta > 200f
        val isNewer = timeDelta > 0L

        return when {
            isMoreAccurate -> true
            isNewer && !isSignificantlyLessAccurate -> true
            else -> false
        }
    }

    companion object {
        fun formatCoordinates(lat: Double, lon: Double): String {
            val latHem = if (lat >= 0.0) "N" else "S"
            val lonHem = if (lon >= 0.0) "E" else "W"
            return String.format(Locale.US, "%.4f° %s, %.4f° %s", abs(lat), latHem, abs(lon), lonHem)
        }
    }
}
