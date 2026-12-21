package com.smap.core.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.SpeedSource
import com.smap.core.domain.safety.SpeedLimitContributionMatcher

/** Retains a matched manual sign within a confirmed, directed road scope. */
class ScopedSpeedLimit<Road> {
    private val signRoads = mutableMapOf<String, Road>()
    private var manualSignId: String? = null
    private var confirmed: ConfirmedLimit<Road>? = null

    fun resolve(
        road: Road?,
        tick: GpsTick,
        position: GeoPoint,
        roadLimitKmh: Int?,
        signs: List<SpeedLimitContribution>
    ): Int? {
        val previous = confirmed
        if (road == null) {
            if (previous != null && previous.canBridge(tick)) {
                val retained = signs.firstOrNull { it.id == manualSignId }
                return retained?.speedLimitKmh ?: previous.roadLimitKmh
            }
            invalidateFix()
        } else if (previous?.road != road) {
            invalidateFix()
        }

        val candidates = signs.filter { sign ->
            val boundRoad = signRoads[sign.id]
            boundRoad == null || boundRoad == road
        }
        val match = SpeedLimitContributionMatcher.resolveBestMatch(position, tick.bearingDeg, candidates)
        val retained = signs.firstOrNull { it.id == manualSignId }
        val manual = match?.takeIf { it.source == SpeedSource.USER_MANUAL } ?: retained
        if (road != null) {
            confirm(road, tick, roadLimitKmh, manual)
        }
        return manual?.speedLimitKmh ?: confirmed?.roadLimitKmh ?: roadLimitKmh ?: match?.speedLimitKmh
    }

    private fun confirm(road: Road, tick: GpsTick, roadLimitKmh: Int?, manual: SpeedLimitContribution?) {
        manualSignId = manual?.id
        manual?.let { signRoads[it.id] = road }
        val recent = confirmed?.takeIf { it.road == road && it.canBridge(tick) }
        confirmed = if (roadLimitKmh == null && recent != null) recent else ConfirmedLimit(road, tick, roadLimitKmh)
    }

    fun clear() {
        signRoads.clear()
        invalidateFix()
    }

    fun invalidateFix() {
        manualSignId = null
        confirmed = null
    }

    private data class ConfirmedLimit<Road>(val road: Road, val tick: GpsTick, val roadLimitKmh: Int?) {
        fun canBridge(next: GpsTick): Boolean {
            val previousHeading = tick.bearingDeg
            val nextHeading = next.bearingDeg
            val directionCompatible = previousHeading == null ||
                nextHeading == null ||
                MapGeometryUtils.angularDiffDegrees(previousHeading, nextHeading) <=
                NavigationConfig.SPEED_CONTRIBUTION_HEADING_TOLERANCE_DEG
            return next.timestampMs - tick.timestampMs in 0..NavigationConfig.SPEED_LIMIT_FIX_GRACE_MS &&
                MapGeometryUtils.haversineMeters(tick.point, next.point) <=
                NavigationConfig.MAX_ACCEPTABLE_ACCURACY_METERS &&
                directionCompatible
        }
    }
}
