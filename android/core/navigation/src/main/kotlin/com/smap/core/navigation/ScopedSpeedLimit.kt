package com.smap.core.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.SpeedSource
import com.smap.core.domain.safety.SpeedLimitContributionMatcher

/** Bridges brief map-matching gaps while keeping the personal default independent of the road. */
class ScopedSpeedLimit<Road> {
    private var confirmed: ConfirmedLimit<Road>? = null

    fun resolve(
        road: Road?,
        tick: GpsTick,
        position: GeoPoint,
        roadLimitKmh: Int?,
        signs: List<SpeedLimitContribution>
    ): SpeedLimitReading {
        val personalLimit = personalDefault(signs)
        val previous = confirmed
        if (road == null) {
            if (previous != null && previous.canBridge(tick)) {
                return SpeedLimitReading(previous.roadLimitKmh, personalLimit)
            }
            clear()
        } else if (previous?.road != road) {
            clear()
        }

        val roadData = roadLimitKmh ?: SpeedLimitContributionMatcher.resolveBestMatch(
            position,
            tick.bearingDeg,
            signs.filter { !it.isLocal && it.source == SpeedSource.OSM }
        )?.speedLimitKmh
        if (road != null) {
            confirm(road, tick, roadData)
        }
        val fallback = SpeedLimitContributionMatcher.resolveBestMatch(
            position,
            tick.bearingDeg,
            signs.filter { !it.isLocal && it.source != SpeedSource.OSM }
        )
        return SpeedLimitReading(
            roadLimitKmh = roadData ?: confirmed?.roadLimitKmh,
            personalLimitKmh = personalLimit,
            fallbackLimitKmh = fallback?.speedLimitKmh
        )
    }

    private fun confirm(road: Road, tick: GpsTick, roadLimitKmh: Int?) {
        val recent = confirmed?.takeIf { it.road == road && it.canBridge(tick) }
        confirmed = if (roadLimitKmh == null && recent != null) recent else ConfirmedLimit(road, tick, roadLimitKmh)
    }

    // Room supplies local rows newest first. Community signs never alter the personal default.
    private fun personalDefault(signs: List<SpeedLimitContribution>): Int? = signs
        .firstOrNull { it.isLocal && it.source == SpeedSource.USER_MANUAL }
        ?.speedLimitKmh

    fun clear() {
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
