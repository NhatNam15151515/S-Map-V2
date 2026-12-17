package com.smap.core.location

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.navigation.GpsTick
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Zero-invasion Dev GPS Simulator (enabled only in `dev` flavor):
 * replaces [LocationSource] without touching any navigation or routing logic.
 * Supports 1Hz route stepping, speed slider, D-pad movement, 0 km/h drop, and 50m lateral offset injection.
 */
class DevGpsSimulatorController(
    initialPosition: GeoPoint = GeoPoint(DEFAULT_LAT, DEFAULT_LON)
) : LocationSource {
    private val _ticks = MutableSharedFlow<GpsTick>(replay = 1, extraBufferCapacity = 16)
    override val ticks: Flow<GpsTick> = _ticks.asSharedFlow()

    var currentPosition: GeoPoint = initialPosition
        private set
    var speedKmh: Double = DEFAULT_SPEED_KMH
    var headingDeg: Double = 0.0
        private set

    private var routePolyline: List<GeoPoint> = emptyList()
    private var alongTrackMeters: Double = 0.0
    private var simClockMs: Long = START_CLOCK_MS

    fun setPosition(point: GeoPoint, bearingDeg: Double = headingDeg) {
        currentPosition = point
        headingDeg = bearingDeg
        emitTick(speedMps = speedKmh / GpsTick.MPS_TO_KMH)
    }

    fun attachRoute(polyline: List<GeoPoint>) {
        routePolyline = polyline
        alongTrackMeters = 0.0
        if (polyline.isNotEmpty()) {
            currentPosition = polyline.first()
            headingDeg = MapGeometryUtils.lookaheadBearingDegrees(polyline, 0.0) ?: 0.0
        }
    }

    /** Advances 1 second along the attached route at [speedKmh] (1Hz tick). */
    fun stepRouteOneSecond(): GpsTick {
        val speedMps = speedKmh / GpsTick.MPS_TO_KMH
        if (routePolyline.size >= 2) {
            alongTrackMeters += speedMps
            currentPosition = MapGeometryUtils.pointAtDistance(routePolyline, alongTrackMeters)
            headingDeg = MapGeometryUtils.lookaheadBearingDegrees(routePolyline, alongTrackMeters) ?: headingDeg
        }
        return emitTick(speedMps)
    }

    /** Moves manually in [directionDeg] (D-pad 8 directions) for 1 second. */
    fun moveManual(directionDeg: Double, distanceMeters: Double = MANUAL_STEP_METERS): GpsTick {
        headingDeg = directionDeg
        currentPosition = offsetPoint(currentPosition, directionDeg, distanceMeters)
        return emitTick(speedMps = speedKmh / GpsTick.MPS_TO_KMH)
    }

    /** Injects a 50m lateral GPS jump to test Off-Route & Unified Incremental Rerouting at home. */
    fun injectLateralNoise(offsetMeters: Double = NOISE_JUMP_METERS): GpsTick {
        val perpendicularDeg = (headingDeg + RIGHT_ANGLE_DEG) % NavigationConfig.FULL_CIRCLE_DEGREES
        currentPosition = offsetPoint(currentPosition, perpendicularDeg, offsetMeters)
        return emitTick(speedMps = speedKmh / GpsTick.MPS_TO_KMH)
    }

    /** Injects a 0 km/h stationary tick (red-light / GPS drop simulation). */
    fun injectZeroSpeedDrop(): GpsTick = emitTick(speedMps = 0.0)

    private fun emitTick(speedMps: Double): GpsTick {
        simClockMs += ONE_SECOND_MS
        val tick = GpsTick(
            point = currentPosition,
            speedMps = speedMps,
            bearingDeg = headingDeg,
            accuracyMeters = SIM_ACCURACY_METERS,
            timestampMs = simClockMs
        )
        _ticks.tryEmit(tick)
        return tick
    }

    private fun offsetPoint(origin: GeoPoint, bearingDeg: Double, meters: Double): GeoPoint {
        val rad = bearingDeg * (PI / NavigationConfig.HALF_CIRCLE_DEGREES)
        val dLat = (meters * cos(rad)) / METERS_PER_LAT_DEGREE
        val cosLat = cos(origin.lat * (PI / NavigationConfig.HALF_CIRCLE_DEGREES)).coerceAtLeast(MIN_COS_LAT)
        val dLon = (meters * sin(rad)) / (METERS_PER_LAT_DEGREE * cosLat)
        return GeoPoint(origin.lat + dLat, origin.lon + dLon)
    }

    companion object {
        const val DEFAULT_LAT: Double = 10.7769
        const val DEFAULT_LON: Double = 106.7009
        const val DEFAULT_SPEED_KMH: Double = 25.0
        const val MANUAL_STEP_METERS: Double = 15.0
        const val NOISE_JUMP_METERS: Double = 50.0
        private const val RIGHT_ANGLE_DEG: Double = 90.0
        private const val ONE_SECOND_MS: Long = 1_000L
        private const val START_CLOCK_MS: Long = 1_000_000L
        private const val SIM_ACCURACY_METERS: Double = 5.0
        private const val METERS_PER_LAT_DEGREE: Double = 111_320.0
        private const val MIN_COS_LAT: Double = 1e-6
    }
}
