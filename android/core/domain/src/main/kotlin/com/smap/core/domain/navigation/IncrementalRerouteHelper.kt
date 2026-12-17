package com.smap.core.domain.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint

data class RerouteAnchor(
    val anchorIndex: Int,
    val anchorPoint: GeoPoint
)

/**
 * Unified incremental rerouting helper: finds a rejoin anchor ahead on the existing
 * drawn route and splices only the changed bridge segment onto the untouched tail.
 */
object IncrementalRerouteHelper {
    private const val DUPLICATE_POINT_EPS_METERS: Double = 1.0

    fun findRejoinAnchor(
        currentPosition: GeoPoint,
        existingRoute: List<GeoPoint>,
        minAheadMeters: Double = NavigationConfig.REROUTE_ANCHOR_MIN_AHEAD_METERS,
        maxAheadMeters: Double = NavigationConfig.REROUTE_ANCHOR_MAX_AHEAD_METERS
    ): RerouteAnchor? {
        if (existingRoute.size < 2) return null
        val projection = MapGeometryUtils.projectPointOntoPolyline(currentPosition, existingRoute) ?: return null

        var walkedFromProjection = 0.0
        var anchorIdx = -1
        for (i in projection.segmentIndex until existingRoute.lastIndex) {
            val segStart = if (i == projection.segmentIndex) projection.snappedPoint else existingRoute[i]
            walkedFromProjection += MapGeometryUtils.haversineMeters(segStart, existingRoute[i + 1])
            if (walkedFromProjection >= minAheadMeters) {
                anchorIdx = i + 1
                break
            }
        }

        if (anchorIdx < 0 || walkedFromProjection > maxAheadMeters) {
            anchorIdx = existingRoute.lastIndex
        }
        return RerouteAnchor(
            anchorIndex = anchorIdx,
            anchorPoint = existingRoute[anchorIdx]
        )
    }

    /**
     * Splices [bridgeSegment] (from current position to anchor) with the untouched tail
     * of [existingRoute] starting after [anchorIndex], avoiding duplicate junction points.
     */
    fun spliceRoute(
        bridgeSegment: List<GeoPoint>,
        existingRoute: List<GeoPoint>,
        anchorIndex: Int
    ): List<GeoPoint> {
        if (bridgeSegment.isEmpty()) return existingRoute
        if (anchorIndex !in existingRoute.indices) return bridgeSegment

        val result = ArrayList<GeoPoint>(bridgeSegment.size + (existingRoute.size - anchorIndex))
        result.addAll(bridgeSegment)

        val tailStart = anchorIndex + 1
        if (tailStart < existingRoute.size) {
            val bridgeEnd = bridgeSegment.last()
            val firstTail = existingRoute[tailStart]
            if (MapGeometryUtils.haversineMeters(bridgeEnd, firstTail) <= DUPLICATE_POINT_EPS_METERS) {
                result.addAll(existingRoute.subList(tailStart + 1, existingRoute.size))
            } else {
                result.addAll(existingRoute.subList(tailStart, existingRoute.size))
            }
        }
        return result
    }
}
