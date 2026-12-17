package com.smap.core.routing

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
    val streetName: String = ""
)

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
