package com.smap.core.navigation

import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.ActiveBridgeGuidance
import com.smap.core.domain.model.ActiveLaneGuidance
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.TripLeg
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.domain.safety.MatchedHazard
import com.smap.core.domain.safety.SpeedAlertDecision
import com.smap.core.domain.safety.SpeedAlertKind
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.VehicleProfile

data class GpsTick(
    val point: GeoPoint,
    val speedMps: Double,
    val bearingDeg: Double?,
    val accuracyMeters: Double,
    val timestampMs: Long
) {
    val speedKmh: Double
        get() = speedMps * MPS_TO_KMH

    companion object {
        const val MPS_TO_KMH: Double = 3.6
    }
}

enum class NavigationStatus {
    IDLE,
    NAVIGATING,
    REROUTING,
    ARRIVED
}

data class TripMetrics(
    val distanceMeters: Double = 0.0,
    val elapsedSeconds: Long = 0L,
    val averageSpeedKmh: Double = 0.0,
    val maxSpeedKmh: Double = 0.0
)

data class ActiveTripSnapshot(
    val savedAtMs: Long,
    val lastPosition: GeoPoint,
    val metrics: TripMetrics,
    val remainingDistanceMeters: Double
)

data class CompletedTripRecord(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val metrics: TripMetrics,
    val originName: String,
    val destinationName: String,
    val recordedPolyline: List<GeoPoint>,
    val legs: List<TripLeg>
)

data class WaypointSkipProposal(val waypointIndices: List<Int>)

data class NavigationState(
    val status: NavigationStatus = NavigationStatus.IDLE,
    val activeRoute: CalculatedRoute? = null,
    val snappedPosition: GeoPoint? = null,
    val cameraBearingDeg: Double? = null,
    val currentStepIndex: Int = 0,
    val currentStreetName: String = "",
    val distanceToNextTurnMeters: Double = 0.0,
    val remainingDistanceMeters: Double = 0.0,
    val remainingDurationSeconds: Double = 0.0,
    val currentSpeedKmh: Double = 0.0,
    val activeSpeedLimitKmh: Int? = null,
    val speedAlert: SpeedAlertDecision = SpeedAlertDecision(SpeedAlertKind.NONE, null),
    val matchedHazards: List<MatchedHazard> = emptyList(),
    val tripMetrics: TripMetrics = TripMetrics(),
    val rerouteCount: Int = 0,
    val latestSnapshot: ActiveTripSnapshot? = null,
    val currentManeuver: TurnManeuver = TurnManeuver.STRAIGHT,
    val nextManeuver: TurnManeuver? = null,
    val nextStreetName: String = "",
    val routeSegmentIndex: Int? = null,
    val originalSpeedLimitKmh: Int? = null,
    val waypointSkipProposal: WaypointSkipProposal? = null,
    val skippedWaypointIndices: Set<Int> = emptySet(),
    val travelBearingDeg: Double? = null,
    val speedLimitConflict: SpeedLimitConflict? = null,
    val activeBridgeGuidance: ActiveBridgeGuidance? = null,
    val activeProfile: VehicleProfile = VehicleProfile.MOTORCYCLE,
    val activeLaneGuidance: ActiveLaneGuidance? = null
) {
    val remainingPolyline: List<GeoPoint>?
        get() {
            val line = activeRoute?.polyline ?: return null
            val segment = routeSegmentIndex ?: return line
            val start = snappedPosition ?: return line
            val tail = line.subList(segment + 1, line.size)
            return if (tail.firstOrNull() == start) tail else listOf(start) + tail
        }

    fun resolveSpeedSegmentEndPoint(maxMeters: Double = DEFAULT_SPEED_SEGMENT_METERS): GeoPoint? {
        val line = remainingPolyline?.takeIf { it.size >= 2 } ?: return null
        val targetMeters = distanceToNextTurnMeters
            .takeIf { it >= MIN_SPEED_SEGMENT_METERS }
            ?.coerceAtMost(maxMeters)
            ?: maxMeters
        var accumulated = 0.0
        var resolved: GeoPoint? = null
        for (i in 0 until line.lastIndex) {
            val a = line[i]
            val b = line[i + 1]
            val seg = MapGeometryUtils.haversineMeters(a, b)
            if (accumulated + seg >= targetMeters && seg > 0.0) {
                val fraction = ((targetMeters - accumulated) / seg).coerceIn(0.0, 1.0)
                resolved = GeoPoint(
                    lat = a.lat + (b.lat - a.lat) * fraction,
                    lon = a.lon + (b.lon - a.lon) * fraction
                )
                break
            }
            accumulated += seg
        }
        return resolved ?: line.last().takeIf { accumulated >= MIN_SPEED_SEGMENT_METERS }
    }

    companion object {
        const val DEFAULT_SPEED_SEGMENT_METERS: Double = 120.0
        const val MIN_SPEED_SEGMENT_METERS: Double = 5.0
    }
}
