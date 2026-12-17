package com.smap.core.domain.safety

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.SpeedLimitContribution

/**
 * Resolves the active speed limit at [userPosition] by prioritizing:
 * USER_MANUAL > OSM > AI_OFFLINE within [maxRadiusMeters] (45m) and [headingToleranceDeg] (45 deg).
 */
object SpeedLimitContributionMatcher {
    fun resolveBestMatch(
        userPosition: GeoPoint,
        userHeadingDeg: Double?,
        candidates: List<SpeedLimitContribution>,
        maxRadiusMeters: Double = NavigationConfig.SPEED_CONTRIBUTION_RADIUS_METERS,
        headingToleranceDeg: Double = NavigationConfig.SPEED_CONTRIBUTION_HEADING_TOLERANCE_DEG
    ): SpeedLimitContribution? {
        var bestCandidate: SpeedLimitContribution? = null
        var bestDistance = Double.POSITIVE_INFINITY

        for (candidate in candidates) {
            val dist = MapGeometryUtils.haversineMeters(userPosition, candidate.point)
            val headingOk = candidate.headingDeg == null ||
                userHeadingDeg == null ||
                MapGeometryUtils.angularDiffDegrees(userHeadingDeg, candidate.headingDeg) <= headingToleranceDeg
            if (dist > maxRadiusMeters || !headingOk) continue

            val better = bestCandidate == null ||
                candidate.source.priority > bestCandidate.source.priority ||
                (candidate.source.priority == bestCandidate.source.priority && dist < bestDistance)
            if (better) {
                bestCandidate = candidate
                bestDistance = dist
            }
        }
        return bestCandidate
    }
}
