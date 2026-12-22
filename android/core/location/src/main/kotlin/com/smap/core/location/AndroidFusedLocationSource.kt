package com.smap.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.GeoPoint
import com.smap.core.navigation.GpsTick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Resilient dual-provider 1Hz location source combining FusedLocationProviderClient and hardware
 * LocationManager.GPS_PROVIDER with a hot shared stream, last-known seed, permission polling,
 * and automatic stale-stream watchdog recovery.
 */
@Suppress("LongParameterList")
class AndroidFusedLocationSource(
    private val fusedClient: FusedLocationProviderClient,
    private val noiseFilter: GpsNoiseFilter = GpsNoiseFilter(),
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val locationManager: LocationManager? = null,
    private val permissionChecker: () -> Boolean = { true },
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val clockElapsedMs: () -> Long = { SystemClock.elapsedRealtime() }
) : LocationSource {
    constructor(context: Context) : this(
        fusedClient = LocationServices.getFusedLocationProviderClient(context.applicationContext),
        locationManager = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager,
        permissionChecker = { hasLocationPermission(context.applicationContext) }
    )

    private val arbiter = DualProviderLocationArbiter()

    @SuppressLint("MissingPermission")
    override val ticks: Flow<GpsTick> = callbackFlow {
        while (!permissionChecker()) {
            delay(PERMISSION_POLL_INTERVAL_MS)
        }
        val request = buildLocationRequest(intervalMs)
        val emitFiltered: (Location) -> Unit = { location ->
            noiseFilter.filter(location.toGpsTick())?.let { trySend(it) }
        }
        val fusedCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                for (location in result.locations) {
                    if (arbiter.onFusedTick(clockElapsedMs())) emitFiltered(location)
                }
            }

            override fun onLocationAvailability(availability: LocationAvailability) {
                if (!availability.isLocationAvailable) arbiter.onFusedUnavailable()
            }
        }
        val gpsListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (arbiter.onHardwareGpsTick(clockElapsedMs())) emitFiltered(location)
            }

            override fun onProviderDisabled(provider: String) = Unit
            override fun onProviderEnabled(provider: String) = Unit

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        arbiter.reset()
        arbiter.markSessionStarted(clockElapsedMs())
        seedLastKnownLocations(emitFiltered)
        registerProviders(request, fusedCallback, gpsListener)

        val watchdog = launch {
            while (isActive) {
                delay(NavigationConfig.GPS_WATCHDOG_CHECK_INTERVAL_MS)
                if (permissionChecker() && arbiter.needsRestart(clockElapsedMs())) {
                    unregisterProviders(fusedCallback, gpsListener)
                    arbiter.markSessionStarted(clockElapsedMs())
                    registerProviders(request, fusedCallback, gpsListener)
                }
            }
        }
        awaitClose {
            watchdog.cancel()
            unregisterProviders(fusedCallback, gpsListener)
        }
    }.shareIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(
            stopTimeoutMillis = NavigationConfig.GPS_STREAM_STOP_TIMEOUT_MS,
            replayExpirationMillis = 0L
        ),
        replay = 1
    )

    @SuppressLint("MissingPermission")
    private fun seedLastKnownLocations(emit: (Location) -> Unit) {
        runCatching {
            fusedClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null && isRecentLocation(loc, clockElapsedMs())) emit(loc)
            }
        }
        runCatching {
            val gpsLoc = locationManager?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            if (gpsLoc != null && isRecentLocation(gpsLoc, clockElapsedMs())) emit(gpsLoc)
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerProviders(
        request: LocationRequest,
        fusedCallback: LocationCallback,
        gpsListener: LocationListener
    ) {
        runCatching {
            fusedClient.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
                .addOnFailureListener { arbiter.onFusedUnavailable() }
        }.onFailure {
            arbiter.onFusedUnavailable()
        }
        runCatching {
            locationManager?.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                intervalMs,
                0f,
                gpsListener,
                Looper.getMainLooper()
            )
        }
    }

    private fun unregisterProviders(
        fusedCallback: LocationCallback,
        gpsListener: LocationListener
    ) {
        runCatching { fusedClient.removeLocationUpdates(fusedCallback) }
        runCatching { locationManager?.removeUpdates(gpsListener) }
    }

    companion object {
        const val DEFAULT_INTERVAL_MS: Long = 1_000L
        private const val PERMISSION_POLL_INTERVAL_MS: Long = 2_000L
        private const val NANOS_PER_MILLISECOND: Long = 1_000_000L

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

        fun Location.toGpsTick(): GpsTick = GpsTick(
            point = GeoPoint(lat = latitude, lon = longitude),
            speedMps = if (hasSpeed()) speed.toDouble() else 0.0,
            bearingDeg = if (hasBearing()) bearing.toDouble() else null,
            accuracyMeters = if (hasAccuracy()) accuracy.toDouble() else Double.POSITIVE_INFINITY,
            timestampMs = time
        )

        private fun buildLocationRequest(
            intervalMs: Long
        ): LocationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs)
            .setMinUpdateDistanceMeters(0f)
            .setMaxUpdateAgeMillis(0L)
            .setGranularity(Granularity.GRANULARITY_FINE)
            .setWaitForAccurateLocation(false)
            .build()

        private fun isRecentLocation(location: Location, nowElapsedMs: Long): Boolean {
            val ageMs = if (location.elapsedRealtimeNanos > 0L) {
                (nowElapsedMs - location.elapsedRealtimeNanos / NANOS_PER_MILLISECOND).coerceAtLeast(0L)
            } else if (location.time > 0L) {
                (System.currentTimeMillis() - location.time).coerceAtLeast(0L)
            } else {
                Long.MAX_VALUE
            }
            return ageMs <= NavigationConfig.GPS_LAST_KNOWN_MAX_AGE_MS
        }
    }
}
