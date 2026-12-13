package com.example.locator

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import com.example.core.permissions.PermissionManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class PhoneLocationPoint(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val timestampMs: Long
)

class LastKnownLocationProvider(private val context: Context) {

    @SuppressLint("MissingPermission")
    suspend fun captureCurrentPhoneLocation(): PhoneLocationPoint? {
        if (!PermissionManager.hasLocation(context)) return null

        val fusedResult = tryFusedLocation()
        if (fusedResult != null) return fusedResult

        // Fallback to Android LocationManager last known location
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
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
                )
            }
        } catch (_: SecurityException) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryFusedLocation(): PhoneLocationPoint? = suspendCancellableCoroutine { cont ->
        try {
            val client = LocationServices.getFusedLocationProviderClient(context)
            client.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        if (cont.isActive) {
                            cont.resume(
                                PhoneLocationPoint(
                                    latitude = loc.latitude,
                                    longitude = loc.longitude,
                                    accuracyMeters = loc.accuracy,
                                    timestampMs = loc.time.takeIf { t -> t > 0L } ?: System.currentTimeMillis()
                                )
                            )
                        }
                    } else {
                        client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                            .addOnSuccessListener { current ->
                                if (cont.isActive) {
                                    cont.resume(
                                        current?.let {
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
                    }
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        } catch (_: Throwable) {
            if (cont.isActive) cont.resume(null)
        }
    }
}
