package com.smap.core.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.smap.core.domain.model.GeoPoint
import com.smap.core.navigation.GpsTick
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Native Android 1Hz FusedLocationProviderClient source (no lagging Kalman filter).
 * Applies [GpsNoiseFilter] (3 noise rules + zero-velocity clamp + drop fake 0.0 bearing).
 */
class AndroidFusedLocationSource(
    private val fusedClient: FusedLocationProviderClient,
    private val noiseFilter: GpsNoiseFilter = GpsNoiseFilter(),
    private val intervalMs: Long = DEFAULT_INTERVAL_MS
) : LocationSource {
    constructor(context: Context) : this(
        LocationServices.getFusedLocationProviderClient(context.applicationContext)
    )

    @SuppressLint("MissingPermission")
    override val ticks: Flow<GpsTick> = callbackFlow {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs)
            .setWaitForAccurateLocation(false)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                for (location in result.locations) {
                    val filtered = noiseFilter.filter(location.toGpsTick())
                    if (filtered != null) {
                        trySend(filtered)
                    }
                }
            }
        }

        fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        awaitClose {
            fusedClient.removeLocationUpdates(callback)
        }
    }

    companion object {
        const val DEFAULT_INTERVAL_MS: Long = 1_000L

        fun Location.toGpsTick(): GpsTick = GpsTick(
            point = GeoPoint(lat = latitude, lon = longitude),
            speedMps = if (hasSpeed()) speed.toDouble() else 0.0,
            bearingDeg = if (hasBearing()) bearing.toDouble() else null,
            accuracyMeters = if (hasAccuracy()) accuracy.toDouble() else Double.POSITIVE_INFINITY,
            timestampMs = time
        )
    }
}
