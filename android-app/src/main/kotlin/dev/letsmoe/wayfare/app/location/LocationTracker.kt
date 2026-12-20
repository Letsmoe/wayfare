package dev.letsmoe.wayfare.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import dev.letsmoe.wayfare.engine.GeoPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The phone's position from the platform [LocationManager], without Google Play services (see
 * ARCHITECTURE.md §7): the fused provider on Android 12+, GPS and network before that.
 *
 * Updates run while [start] has been called, which the foreground service does for the length of
 * a game; outside a game the app asks only when the player opens it.
 */
class LocationTracker(
    private val context: Context,
) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val fix = MutableStateFlow<GeoPoint?>(null)
    private var running = false

    val location: StateFlow<GeoPoint?> get() = fix

    private val listener = LocationListener { location -> accept(location) }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Starts updates if permitted; safe to call repeatedly (for example after a permission grant). */
    @SuppressLint("MissingPermission")
    fun start() {
        if (running || !hasPermission()) return
        running = true
        providers().forEach { provider ->
            manager.getLastKnownLocation(provider)?.let(::accept)
            manager.requestLocationUpdates(provider, INTERVAL_MS, MIN_DISTANCE_M, listener, Looper.getMainLooper())
        }
    }

    fun stop() {
        if (!running) return
        running = false
        manager.removeUpdates(listener)
    }

    private fun providers(): List<String> {
        val enabled = manager.getProviders(true)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocationManager.FUSED_PROVIDER in enabled) {
            listOf(LocationManager.FUSED_PROVIDER)
        } else {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { it in enabled }
        }
    }

    /** Keeps the better of two close fixes: a newer one unless it is much less accurate. */
    private fun accept(location: Location) {
        val point = GeoPoint.fromDegrees(location.latitude, location.longitude, location.accuracy.toDouble())
        val current = fix.value
        val newerByEnough = current == null || location.time - lastFixTime > STALE_AFTER_MS
        if (newerByEnough || point.accuracyMeters <= current.accuracyMeters * 2) {
            fix.value = point
            lastFixTime = location.time
        }
    }

    private var lastFixTime = 0L

    private companion object {
        const val INTERVAL_MS = 10_000L
        const val MIN_DISTANCE_M = 5f
        const val STALE_AFTER_MS = 60_000L
    }
}
