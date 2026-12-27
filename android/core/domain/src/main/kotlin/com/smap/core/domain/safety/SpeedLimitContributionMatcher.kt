package com.smap.core.domain.safety

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.SpeedLimitContribution

/**
 * Resolves the active speed limit at [userPosition] by prioritizing:
 * User Local Contribution > Base Data (USER_MANUAL > OSM > AI_OFFLINE),
 * scoped strictly to the matching road segment (`[point, endPoint]` or local radius),
 * travel direction (`headingDeg`), bridge flag (`isBridge`), and `vehicleType`.
 */
object SpeedLimitContributionMatcher {
    private const val SEGMENT_CROSS_TRACK_METERS = 35.0
    private const val VEHICLE_ALL = "ALL"

    @Suppress("LongParameterList")
    fun resolveBestMatch(
        userPosition: GeoPoint,
        userHeadingDeg: Double?,
        candidates: List<SpeedLimitContribution>,
        maxRadiusMeters: Double = NavigationConfig.SPEED_CONTRIBUTION_RADIUS_METERS,
        headingToleranceDeg: Double = NavigationConfig.SPEED_CONTRIBUTION_HEADING_TOLERANCE_DEG,
        isOnBridge: Boolean = false,
        vehicleType: String = VEHICLE_ALL
    ): SpeedLimitContribution? {
        val suppressedTargets = candidates
            .filter { it.isLocal && !it.targetId.isNullOrBlank() }
            .mapNotNull { it.targetId }
            .toSet()

        var bestCandidate: SpeedLimitContribution? = null
        var bestDistance = Double.POSITIVE_INFINITY

        for (candidate in candidates) {
            val active = (candidate.isLocal || candidate.id !in suppressedTargets) &&
                !candidate.actionType.equals("DELETE", ignoreCase = true)
            if (!active) continue
            val dist = distanceToSegmentOrPoint(userPosition, candidate)
            val withinScope = isWithinScope(
                candidate = candidate,
                dist = dist,
                maxRadiusMeters = maxRadiusMeters,
                userHeadingDeg = userHeadingDeg,
                headingToleranceDeg = headingToleranceDeg,
                isOnBridge = isOnBridge,
                vehicleType = vehicleType
            )
            if (withinScope && isHigherPriority(candidate, dist, bestCandidate, bestDistance)) {
                bestCandidate = candidate
                bestDistance = dist
            }
        }
        return bestCandidate
    }

    private fun distanceToSegmentOrPoint(
        userPosition: GeoPoint,
        candidate: SpeedLimitContribution
    ): Double {
        val end = candidate.endPoint
            ?: return MapGeometryUtils.haversineMeters(userPosition, candidate.point)
        val projection = MapGeometryUtils.projectPointOntoPolyline(
            userPosition,
            listOf(candidate.point, end)
        )
        return projection?.crossTrackMeters ?: Double.POSITIVE_INFINITY
    }

    @Suppress("LongParameterList")
    private fun isWithinScope(
        candidate: SpeedLimitContribution,
        dist: Double,
        maxRadiusMeters: Double,
        userHeadingDeg: Double?,
        headingToleranceDeg: Double,
        isOnBridge: Boolean,
        vehicleType: String
    ): Boolean {
        val radiusLimit = if (candidate.endPoint != null) SEGMENT_CROSS_TRACK_METERS else maxRadiusMeters
        val headingOk = candidate.headingDeg == null ||
            userHeadingDeg == null ||
            MapGeometryUtils.angularDiffDegrees(userHeadingDeg, candidate.headingDeg) <= headingToleranceDeg
        val bridgeOk = candidate.isBridge == isOnBridge
        val vehicleOk = candidate.vehicleType.equals(VEHICLE_ALL, ignoreCase = true) ||
            vehicleType.equals(VEHICLE_ALL, ignoreCase = true) ||
            candidate.vehicleType.equals(vehicleType, ignoreCase = true)
        return dist <= radiusLimit && headingOk && bridgeOk && vehicleOk
    }

    private fun isHigherPriority(
        candidate: SpeedLimitContribution,
        dist: Double,
        currentBest: SpeedLimitContribution?,
        bestDist: Double
    ): Boolean = when {
        currentBest == null -> true
        candidate.isLocal != currentBest.isLocal -> candidate.isLocal
        candidate.source.priority != currentBest.source.priority ->
            candidate.source.priority > currentBest.source.priority
        else -> dist < bestDist
    }
}
