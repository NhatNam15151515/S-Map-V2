package com.smap.core.routing

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep

enum class VehicleProfile(val graphHopperProfile: String) {
    MOTORCYCLE("motorcycle"),
    CAR("car")
}

enum class RoadEnvironment {
    ROAD,
    TUNNEL,
    BRIDGE,
    FERRY
}

data class CalculatedRoute(
    val polyline: List<GeoPoint>,
    val steps: List<RouteStep>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val maxSpeedBySegmentKmh: List<Int?> = emptyList(),
    val roadEnvironmentBySegment: List<RoadEnvironment> = emptyList()
)

data class SnappedRoadPoint(
    val snappedPoint: GeoPoint,
    val distanceMeters: Double,
    val streetName: String = "",
    val forwardLimitKmh: Int? = null,
    val reverseLimitKmh: Int? = null,
    val forwardBearingDeg: Double? = null
) {
    fun speedLimitForHeading(headingDeg: Double?): Int? {
        if (forwardLimitKmh == reverseLimitKmh) return forwardLimitKmh
        val bearing = forwardBearingDeg ?: return null
        val heading = headingDeg ?: return null
        val angle = MapGeometryUtils.angularDiffDegrees(bearing, heading)
        val tolerance = NavigationConfig.SPEED_CONTRIBUTION_HEADING_TOLERANCE_DEG
        return when {
            angle <= tolerance -> forwardLimitKmh
            angle >= NavigationConfig.HALF_CIRCLE_DEGREES - tolerance -> reverseLimitKmh
            else -> null
        }
    }
}

enum class RoutingErrorCode {
    NOT_INITIALIZED,
    INVALID_WAYPOINTS,
    NO_ROUTE_FOUND,
    ENGINE_FAILURE
}

sealed interface RoutingOutcome {
    data class Success(
        val primary: CalculatedRoute,
        val alternatives: List<CalculatedRoute> = emptyList()
    ) : RoutingOutcome

    data class Failure(
        val code: RoutingErrorCode,
        val detail: String = ""
    ) : RoutingOutcome
}
