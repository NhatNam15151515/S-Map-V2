package com.smap.core.domain.safety

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.TrafficHazard

data class MatchedHazard(
    val hazard: TrafficHazard,
    val aheadMeters: Double,
    val crossTrackMeters: Double
)

data class HazardMatchConfig(
    val minAheadMeters: Double = NavigationConfig.HAZARD_MIN_AHEAD_METERS,
    val maxAheadMeters: Double = NavigationConfig.HAZARD_MAX_AHEAD_METERS,
    val maxCrossTrackMeters: Double = NavigationConfig.HAZARD_MAX_CROSS_TRACK_METERS,
    val headingToleranceDeg: Double = NavigationConfig.HAZARD_HEADING_TOLERANCE_DEG
)

/**
 * Matches speed cameras and railway crossings ahead on the active route (50–100m),
 * filtering out parallel roads (> 25m cross-track) and opposite travel directions (> 45 deg).
 */
object TrafficHazardRouteMatcher {
    fun matchAhead(
        routePolyline: List<GeoPoint>,
        userAlongTrackMeters: Double,
        userHeadingDeg: Double?,
        hazards: List<TrafficHazard>,
        config: HazardMatchConfig = HazardMatchConfig()
    ): List<MatchedHazard> {
        if (routePolyline.size < 2 || hazards.isEmpty()) return emptyList()

        val matched = mutableListOf<MatchedHazard>()
        for (hazard in hazards) {
            val proj = MapGeometryUtils.projectPointOntoPolyline(hazard.point, routePolyline) ?: continue
            val ahead = proj.alongTrackMeters - userAlongTrackMeters
            val inRange = ahead in config.minAheadMeters..config.maxAheadMeters
            val onRoad = proj.crossTrackMeters <= config.maxCrossTrackMeters
            val directionMatches = hazard.directionDeg == null ||
                userHeadingDeg == null ||
                MapGeometryUtils.angularDiffDegrees(userHeadingDeg, hazard.directionDeg) <= config.headingToleranceDeg

            if (inRange && onRoad && directionMatches) {
                matched.add(
                    MatchedHazard(
                        hazard = hazard,
                        aheadMeters = ahead,
                        crossTrackMeters = proj.crossTrackMeters
                    )
                )
            }
        }
        return matched.sortedBy { it.aheadMeters }
    }
}
