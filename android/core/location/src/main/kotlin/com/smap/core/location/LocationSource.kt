package com.smap.core.location

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.navigation.GpsTick
import kotlinx.coroutines.flow.Flow

interface LocationSource {
    val ticks: Flow<GpsTick>
}

/**
 * Optional dev-only simulated [LocationSource] hook.
 * Bound via Hilt `@BindsOptionalOf` in `:core:location` and implemented ONLY in `:core:location-dev`
 * (linked via `devImplementation`), ensuring `sta` and `pro` APKs contain zero simulator bytecode.
 */
interface SimulatedLocationSource : LocationSource {
    fun attachRoute(polyline: List<GeoPoint>)
}

/**
 * Field-hardened 3-rule GPS noise filter (no lagging Kalman filter):
 * 1. Reject ticks with accuracy > 35m.
 * 2. Zero-velocity clamp: when speed < 1.5 m/s and displacement < 4m, keep last stable point.
 * 3. Drop synthetic `bearing == 0.0` when stationary so heading-up camera does not snap North.
 */
class GpsNoiseFilter {
    private var lastStablePoint: GeoPoint? = null
    private var lastValidBearing: Double? = null
    private var lastRawPoint: GeoPoint? = null
    private var lastRawTimestampMs: Long = 0L
    private var lastGoodAccuracyTimestampMs: Long = 0L
    private var firstDegradedTimestampMs: Long = 0L

    @Synchronized
    fun filter(raw: GpsTick): GpsTick? {
        if (raw.timestampMs > 0L && lastRawTimestampMs > 0L && raw.timestampMs < lastRawTimestampMs) {
            return null
        }

        val isHighAccuracy = raw.accuracyMeters <= NavigationConfig.MAX_ACCEPTABLE_ACCURACY_METERS
        if (!acceptAccuracy(raw.accuracyMeters, raw.timestampMs, isHighAccuracy)) {
            return null
        }

        val prevRaw = lastRawPoint
        val prevRawTs = lastRawTimestampMs
        val effectiveSpeedMps = deriveSpeedMps(raw, prevRaw, prevRawTs, isHighAccuracy)
        val isStationary = effectiveSpeedMps < NavigationConfig.STATIONARY_SPEED_MPS

        val prevStable = lastStablePoint
        val stabilizedPoint = if (
            prevStable != null &&
            isStationary &&
            MapGeometryUtils.haversineMeters(prevStable, raw.point) < NavigationConfig.STATIONARY_DRIFT_METERS
        ) {
            prevStable
        } else {
            lastStablePoint = raw.point
            raw.point
        }

        val cleanedBearing = resolveBearing(raw, prevRaw, isStationary)
        lastRawPoint = raw.point
        lastRawTimestampMs = raw.timestampMs

        return raw.copy(
            point = stabilizedPoint,
            speedMps = effectiveSpeedMps,
            bearingDeg = cleanedBearing
        )
    }

    @Synchronized
    fun reset() {
        lastStablePoint = null
        lastValidBearing = null
        lastRawPoint = null
        lastRawTimestampMs = 0L
        lastGoodAccuracyTimestampMs = 0L
        firstDegradedTimestampMs = 0L
    }

    private fun acceptAccuracy(accuracyMeters: Double, timestampMs: Long, isHighAccuracy: Boolean): Boolean {
        if (isHighAccuracy) {
            lastGoodAccuracyTimestampMs = timestampMs
            firstDegradedTimestampMs = 0L
            return true
        }
        if (accuracyMeters > NavigationConfig.MAX_DEGRADED_ACCURACY_METERS) {
            return false
        }
        if (firstDegradedTimestampMs == 0L) {
            firstDegradedTimestampMs = timestampMs
        }
        val referenceMs = if (lastGoodAccuracyTimestampMs > 0L) {
            lastGoodAccuracyTimestampMs
        } else {
            firstDegradedTimestampMs
        }
        return timestampMs - referenceMs >= NavigationConfig.DEGRADED_GPS_FALLBACK_MS
    }

    private fun deriveSpeedMps(
        raw: GpsTick,
        prevRaw: GeoPoint?,
        prevRawTs: Long,
        isHighAccuracy: Boolean
    ): Double {
        val needsFallback = isHighAccuracy &&
            raw.speedMps < NavigationConfig.DERIVED_SPEED_MIN_RAW_MPS &&
            prevRaw != null &&
            prevRawTs > 0L
        if (!needsFallback || prevRaw == null) return raw.speedMps
        val dtSec = (raw.timestampMs - prevRawTs) / MILLIS_PER_SECOND_DOUBLE
        val minDt = NavigationConfig.DERIVED_SPEED_MIN_DT_SECONDS
        val maxDt = NavigationConfig.DERIVED_SPEED_MAX_DT_SECONDS
        val validWindow = dtSec in minDt..maxDt
        val movedMeters = MapGeometryUtils.haversineMeters(prevRaw, raw.point)
        val derived = if (validWindow && movedMeters >= NavigationConfig.DERIVED_SPEED_MIN_DISPLACEMENT_METERS) {
            (movedMeters / dtSec).coerceIn(0.0, NavigationConfig.DERIVED_SPEED_MAX_MPS)
        } else {
            raw.speedMps
        }
        return if (derived >= NavigationConfig.STATIONARY_SPEED_MPS) derived else raw.speedMps
    }

    private fun resolveBearing(raw: GpsTick, prevRaw: GeoPoint?, isStationary: Boolean): Double? {
        val rawBearing = raw.bearingDeg
        val missingBearing = rawBearing == null || rawBearing == 0.0
        if (isStationary && missingBearing) return lastValidBearing
        val movedEnough = prevRaw != null &&
            MapGeometryUtils.haversineMeters(prevRaw, raw.point) >=
            NavigationConfig.DERIVED_BEARING_MIN_DISPLACEMENT_METERS
        val canDeriveBearing = !isStationary && missingBearing && movedEnough
        val resolved = if (canDeriveBearing && prevRaw != null) {
            MapGeometryUtils.bearingDegrees(prevRaw, raw.point)
        } else {
            rawBearing
        }
        if (resolved != null) lastValidBearing = resolved
        return resolved
    }

    private companion object {
        const val MILLIS_PER_SECOND_DOUBLE: Double = 1_000.0
    }
}
