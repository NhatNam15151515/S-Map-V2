package com.smap.core.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint

/**
 * Tracks real distance, elapsed duration, average/max speed while clamping stationary GPS drift,
 * and emits an [ActiveTripSnapshot] every 10s so OS process death can recover the trip.
 */
class TripMetricsTracker(
    private val autoSaveIntervalMs: Long = AUTO_SAVE_INTERVAL_MS
) {
    private var startedAtMs: Long? = null
    private var lastPoint: GeoPoint? = null
    private var lastSavedAtMs: Long? = null
    private var distanceMeters: Double = 0.0
    private var maxSpeedKmh: Double = 0.0

    fun onLocation(tick: GpsTick, remainingDistanceMeters: Double): Pair<TripMetrics, ActiveTripSnapshot?> {
        val start = startedAtMs ?: tick.timestampMs.also { startedAtMs = it }
        val prev = lastPoint
        if (prev != null) {
            val stepMeters = MapGeometryUtils.haversineMeters(prev, tick.point)
            val isStationaryDrift = tick.speedMps < NavigationConfig.STATIONARY_SPEED_MPS &&
                stepMeters < NavigationConfig.STATIONARY_DRIFT_METERS
            if (!isStationaryDrift) {
                distanceMeters += stepMeters
                lastPoint = tick.point
            }
        } else {
            lastPoint = tick.point
        }

        val speedKmh = tick.speedKmh
        if (speedKmh > maxSpeedKmh) {
            maxSpeedKmh = speedKmh
        }

        val elapsedSec = ((tick.timestampMs - start) / MILLIS_PER_SECOND).coerceAtLeast(0L)
        val avgKmh = if (elapsedSec > 0L) (distanceMeters / elapsedSec) * GpsTick.MPS_TO_KMH else 0.0
        val metrics = TripMetrics(
            distanceMeters = distanceMeters,
            elapsedSeconds = elapsedSec,
            averageSpeedKmh = avgKmh,
            maxSpeedKmh = maxSpeedKmh
        )

        val prevSave = lastSavedAtMs
        val snapshot = if (prevSave == null || tick.timestampMs - prevSave >= autoSaveIntervalMs) {
            lastSavedAtMs = tick.timestampMs
            ActiveTripSnapshot(
                savedAtMs = tick.timestampMs,
                lastPosition = tick.point,
                metrics = metrics,
                remainingDistanceMeters = remainingDistanceMeters
            )
        } else {
            null
        }
        return metrics to snapshot
    }

    fun reset() {
        startedAtMs = null
        lastPoint = null
        lastSavedAtMs = null
        distanceMeters = 0.0
        maxSpeedKmh = 0.0
    }

    companion object {
        const val AUTO_SAVE_INTERVAL_MS: Long = 10_000L
        private const val MILLIS_PER_SECOND: Long = 1_000L
    }
}
