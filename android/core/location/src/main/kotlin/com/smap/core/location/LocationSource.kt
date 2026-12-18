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

    fun filter(raw: GpsTick): GpsTick? {
        if (raw.accuracyMeters > NavigationConfig.MAX_ACCEPTABLE_ACCURACY_METERS) {
            return null
        }

        val prev = lastStablePoint
        val isStationary = raw.speedMps < NavigationConfig.STATIONARY_SPEED_MPS
        val stabilizedPoint = if (
            prev != null &&
            isStationary &&
            MapGeometryUtils.haversineMeters(prev, raw.point) < NavigationConfig.STATIONARY_DRIFT_METERS
        ) {
            prev
        } else {
            lastStablePoint = raw.point
            raw.point
        }

        val rawBearing = raw.bearingDeg
        val cleanedBearing = if (isStationary && (rawBearing == null || rawBearing == 0.0)) {
            lastValidBearing
        } else {
            if (rawBearing != null) {
                lastValidBearing = rawBearing
            }
            rawBearing
        }

        return raw.copy(
            point = stabilizedPoint,
            bearingDeg = cleanedBearing
        )
    }

    fun reset() {
        lastStablePoint = null
        lastValidBearing = null
    }
}
