package com.smap.core.routing

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.BridgeSegment
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RoadClassKind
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
    val roadEnvironmentBySegment: List<RoadEnvironment> = emptyList(),
    val roadClassBySegment: List<RoadClassKind> = emptyList(),
    val bridgeSegments: List<BridgeSegment> = emptyList()
)

data class RoadEdgeKey(val graphGeneration: Long, val edgeId: Int)

data class SnappedRoadPoint(
    val snappedPoint: GeoPoint,
    val distanceMeters: Double,
    val streetName: String = "",
    val forwardLimitKmh: Int? = null,
    val reverseLimitKmh: Int? = null,
    val forwardBearingDeg: Double? = null,
    val edgeKey: RoadEdgeKey? = null
) {
    fun speedLimitForHeading(headingDeg: Double?): Int? {
        if (forwardLimitKmh == null || reverseLimitKmh == null || forwardLimitKmh == reverseLimitKmh) {
            return forwardLimitKmh ?: reverseLimitKmh
        }
        return when (isForwardTravel(headingDeg)) {
            true -> forwardLimitKmh
            false -> reverseLimitKmh
            null -> null
        }
    }

    fun isForwardTravel(headingDeg: Double?): Boolean? {
        if (headingDeg == null || forwardBearingDeg == null) return null
        val angle = MapGeometryUtils.angularDiffDegrees(forwardBearingDeg, headingDeg)
        val tolerance = NavigationConfig.SPEED_CONTRIBUTION_HEADING_TOLERANCE_DEG
        return when {
            angle <= tolerance -> true
            angle >= NavigationConfig.HALF_CIRCLE_DEGREES - tolerance -> false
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
