package com.smap.core.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep

/**
 * Tracks real distance, elapsed duration, average/max speed, actual GPS breadcrumb polyline,
 * and per-street segments while clamping stationary GPS drift. Emits an [ActiveTripSnapshot]
 * every 10s so OS process death can recover the trip.
 */
class TripMetricsTracker(
    private val autoSaveIntervalMs: Long = AUTO_SAVE_INTERVAL_MS
) {
    private var startedAtMs: Long? = null
    private var lastTickAtMs: Long? = null
    private var lastPoint: GeoPoint? = null
    private var lastSavedAtMs: Long? = null
    private var distanceMeters: Double = 0.0
    private var maxSpeedKmh: Double = 0.0
    private var lastMetrics: TripMetrics = TripMetrics()
    private val recordedPoints = mutableListOf<GeoPoint>()
    private val recordedSteps = mutableListOf<RouteStep>()
    private val dwellTracker = DwellPauseTracker()

    fun onLocation(
        tick: GpsTick,
        remainingDistanceMeters: Double,
        streetName: String = ""
    ): Pair<TripMetrics, ActiveTripSnapshot?> {
        val start = startedAtMs ?: tick.timestampMs.also { startedAtMs = it }
        val prevTickMs = lastTickAtMs
        val prev = lastPoint
        val dwell = dwellTracker.onTick(tick, prevTickMs)
        if (dwell.pauseSeconds > 0.0) {
            attributePause(dwell.pauseSeconds, dwell.pauseEndMs)
        }
        if (prev != null) {
            val stepMeters = MapGeometryUtils.haversineMeters(prev, tick.point)
            val isStationaryDrift = tick.speedMps < NavigationConfig.STATIONARY_SPEED_MPS &&
                stepMeters < NavigationConfig.STATIONARY_DRIFT_METERS
            if (!isStationaryDrift) {
                distanceMeters += stepMeters
                appendRecordedSegment(tick, prevTickMs, stepMeters, streetName, dwell.gapWasPause)
                lastPoint = tick.point
            }
        } else {
            lastPoint = tick.point
            recordedPoints.add(tick.point)
        }
        lastTickAtMs = tick.timestampMs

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
        lastMetrics = metrics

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

    fun startedAtMs(): Long? = startedAtMs
    fun lastTimestampMs(): Long? = lastTickAtMs
    fun currentMetrics(): TripMetrics = lastMetrics
    fun snapshotRecordedPoints(): List<GeoPoint> = recordedPoints.toList()

    fun snapshotRecordedSteps(): List<RouteStep> {
        val lastMs = lastTickAtMs
        val trailingPauseSec = dwellTracker.trailingPauseSeconds(lastMs)
        if (trailingPauseSec > 0.0 && lastMs != null && recordedSteps.isNotEmpty()) {
            val copy = recordedSteps.toMutableList()
            val last = copy.last()
            copy[copy.lastIndex] = last.copy(
                endedAtMs = maxOf(last.endedAtMs, lastMs),
                pausedDurationSeconds = last.pausedDurationSeconds + trailingPauseSec
            )
            return copy
        }
        return recordedSteps.toList()
    }

    private fun attributePause(pauseSeconds: Double, pauseEndMs: Long) {
        if (recordedSteps.isNotEmpty()) {
            val last = recordedSteps.last()
            recordedSteps[recordedSteps.lastIndex] = last.copy(
                endedAtMs = maxOf(last.endedAtMs, pauseEndMs),
                pausedDurationSeconds = last.pausedDurationSeconds + pauseSeconds
            )
        } else {
            dwellTracker.stashInitialPause(pauseSeconds)
        }
    }

    private fun appendRecordedSegment(
        tick: GpsTick,
        prevTickMs: Long?,
        stepMeters: Double,
        streetName: String,
        gapWasPause: Boolean
    ) {
        val dtSec = when {
            gapWasPause && tick.speedMps > 0.0 -> stepMeters / tick.speedMps
            gapWasPause -> 0.0
            prevTickMs != null -> ((tick.timestampMs - prevTickMs) / MILLIS_PER_SECOND_DOUBLE).coerceAtLeast(0.0)
            else -> 0.0
        }
        val startIdx = (recordedPoints.size - 1).coerceAtLeast(0)
        val fallbackStartMs = prevTickMs ?: startedAtMs ?: tick.timestampMs
        val segStartMs = if (gapWasPause) {
            (tick.timestampMs - (dtSec * MILLIS_PER_SECOND_DOUBLE).toLong()).coerceAtLeast(fallbackStartMs)
        } else {
            fallbackStartMs
        }
        val segEndMs = tick.timestampMs.coerceAtLeast(segStartMs)
        recordedPoints.add(tick.point)
        recordedSteps.add(
            RouteStep(
                streetName = streetName,
                distanceMeters = stepMeters,
                durationSeconds = dtSec,
                startIndex = startIdx,
                endIndex = recordedPoints.lastIndex,
                startedAtMs = segStartMs,
                endedAtMs = segEndMs,
                pausedDurationSeconds = dwellTracker.drainInitialPause()
            )
        )
    }

    fun reset() {
        startedAtMs = null
        lastTickAtMs = null
        lastPoint = null
        lastSavedAtMs = null
        distanceMeters = 0.0
        maxSpeedKmh = 0.0
        lastMetrics = TripMetrics()
        recordedPoints.clear()
        recordedSteps.clear()
        dwellTracker.reset()
    }

    companion object {
        const val AUTO_SAVE_INTERVAL_MS: Long = 10_000L
        private const val MILLIS_PER_SECOND: Long = 1_000L
        private const val MILLIS_PER_SECOND_DOUBLE: Double = 1_000.0
    }
}
