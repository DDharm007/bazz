package com.example.locator

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import com.example.core.permissions.PermissionManager
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class PhoneLocationPoint(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timestampMs: Long
)

data class GpsBearingTarget(
    val distanceMeters: Float,
    val bearingDegrees: Float,
    val phoneAccuracyMeters: Float
)

class LastKnownLocationProvider(private val context: Context) {

    private val fusedClient by lazy { LocationServices.getFusedLocationProviderClient(context) }

    private val _liveLocation = MutableStateFlow<PhoneLocationPoint?>(null)
    val liveLocation: StateFlow<PhoneLocationPoint?> = _liveLocation.asStateFlow()

    private val _locationServiceEnabled = MutableStateFlow(isLocationServiceEnabled())
    val locationServiceEnabled: StateFlow<Boolean> = _locationServiceEnabled.asStateFlow()

    private var activeCallback: LocationCallback? = null

    fun isLocationServiceEnabled(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return runCatching {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }

    /**
     * Starts high-accuracy live GPS updates (every ~1.5s) while Precision Finding or Map screen is open.
     */
    @SuppressLint("MissingPermission")
    fun startLiveLocationUpdates() {
        _locationServiceEnabled.value = isLocationServiceEnabled()
        if (!PermissionManager.hasLocation(context)) return
        if (activeCallback != null) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_500L)
            .setMinUpdateIntervalMillis(800L)
            .setWaitForAccurateLocation(false)
            .build()

        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                _liveLocation.value = PhoneLocationPoint(
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    accuracyMeters = loc.accuracy,
                    timestampMs = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
                )
            }
        }
        activeCallback = cb

        runCatching {
            fusedClient.requestLocationUpdates(request, cb, Looper.getMainLooper())
            // Seed immediately with lastLocation if available while high-accuracy fix acquires
            fusedClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null && _liveLocation.value == null) {
                    _liveLocation.value = PhoneLocationPoint(
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        accuracyMeters = loc.accuracy,
                        timestampMs = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
                    )
                }
            }
        }
    }

    fun stopLiveLocationUpdates() {
        val cb = activeCallback ?: return
        activeCallback = null
        runCatching { fusedClient.removeLocationUpdates(cb) }
    }

    /**
     * Captures the freshest accurate phone GPS fix:
     * 1) Fresh live location if < 10s old
     * 2) High-accuracy getCurrentLocation() with 5s timeout
     * 3) Fused lastLocation fallback
     * 4) Android LocationManager (GPS / Network / Passive) fallback
     */
    @SuppressLint("MissingPermission")
    suspend fun captureCurrentPhoneLocation(): PhoneLocationPoint? {
        _locationServiceEnabled.value = isLocationServiceEnabled()
        if (!PermissionManager.hasLocation(context)) return null

        val recentLive = _liveLocation.value
        if (recentLive != null && (System.currentTimeMillis() - recentLive.timestampMs) < 10_000L) {
            return recentLive
        }

        // Try fresh high-accuracy fix with 5s timeout
        val freshFix = withTimeoutOrNull(5_000L) {
            tryCurrentHighAccuracyLocation()
        }
        if (freshFix != null) {
            _liveLocation.value = freshFix
            return freshFix
        }

        // Try fused lastLocation
        val fusedLast = withTimeoutOrNull(2_000L) {
            tryFusedLastLocation()
        }
        if (fusedLast != null) {
            _liveLocation.value = fusedLast
            return fusedLast
        }

        // Fallback to Android LocationManager (GPS, Network, Passive)
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            var best: Location? = null
            for (provider in providers) {
                val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
                if (best == null || loc.time > best.time) best = loc
            }
            best?.let {
                PhoneLocationPoint(
                    latitude = it.latitude,
                    longitude = it.longitude,
                    accuracyMeters = it.accuracy,
                    timestampMs = it.time.takeIf { t -> t > 0L } ?: System.currentTimeMillis()
                ).also { pt -> _liveLocation.value = pt }
            }
        } catch (_: SecurityException) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryCurrentHighAccuracyLocation(): PhoneLocationPoint? =
        suspendCancellableCoroutine { cont ->
            val cts = CancellationTokenSource()
            cont.invokeOnCancellation { cts.cancel() }
            try {
                fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                    .addOnSuccessListener { loc ->
                        if (cont.isActive) {
                            cont.resume(
                                loc?.let {
                                    PhoneLocationPoint(
                                        latitude = it.latitude,
                                        longitude = it.longitude,
                                        accuracyMeters = it.accuracy,
                                        timestampMs = System.currentTimeMillis()
                                    )
                                }
                            )
                        }
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            } catch (_: Throwable) {
                if (cont.isActive) cont.resume(null)
            }
        }

    @SuppressLint("MissingPermission")
    private suspend fun tryFusedLastLocation(): PhoneLocationPoint? =
        suspendCancellableCoroutine { cont ->
            try {
                fusedClient.lastLocation
                    .addOnSuccessListener { loc ->
                        if (cont.isActive) {
                            cont.resume(
                                loc?.let {
                                    PhoneLocationPoint(
                                        latitude = it.latitude,
                                        longitude = it.longitude,
                                        accuracyMeters = it.accuracy,
                                        timestampMs = it.time.takeIf { t -> t > 0L } ?: System.currentTimeMillis()
                                    )
                                }
                            )
                        }
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            } catch (_: Throwable) {
                if (cont.isActive) cont.resume(null)
            }
        }

    companion object {
        /**
         * Computes real-world distance (meters) and true compass bearing (0..360° clockwise from North)
         * from the user's live phone GPS location to the earbuds' saved GPS coordinates.
         */
        fun computeBearingToTarget(
            from: PhoneLocationPoint,
            targetLat: Double,
            targetLng: Double
        ): GpsBearingTarget {
            val results = FloatArray(2)
            Location.distanceBetween(from.latitude, from.longitude, targetLat, targetLng, results)
            val distance = results[0].coerceAtLeast(0f)
            val bearing = (results[1] + 360f) % 360f
            return GpsBearingTarget(
                distanceMeters = distance,
                bearingDegrees = bearing,
                phoneAccuracyMeters = from.accuracyMeters
            )
        }
    }
}
