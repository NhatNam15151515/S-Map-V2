package com.smap.core.domain.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.ActiveBridgeGuidance
import com.smap.core.domain.model.BridgeGuidancePhase
import com.smap.core.domain.model.BridgeSegment
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep

/**
 * Extracts significant bridge/overpass segments (>= 30m) along a route polyline together with
 * their 180m pre-bridge approach zone, and evaluates live driver guidance within 300m.
 */
object BridgeSegmentExtractor {
    fun extract(
        polyline: List<GeoPoint>,
        steps: List<RouteStep>,
        bridgeSpans: List<Pair<Int, Int>>,
        streetNameSpans: List<Triple<Int, Int, String>> = emptyList()
    ): List<BridgeSegment> {
        if (polyline.size < 2 || bridgeSpans.isEmpty()) return emptyList()
        val cumulative = computeCumulativeMeters(polyline)
        val merged = mergeContiguousSpans(bridgeSpans, polyline.lastIndex)
        return merged.mapNotNull { (startIdx, endIdx) ->
            val startM = cumulative[startIdx]
            val endM = cumulative[endIdx]
            val lengthM = endM - startM
            if (lengthM < NavigationConfig.BRIDGE_MIN_LENGTH_METERS) return@mapNotNull null

            val targetApproachM = (startM - NavigationConfig.BRIDGE_APPROACH_METERS).coerceAtLeast(0.0)
            val approachIdx = findIndexAtDistance(cumulative, targetApproachM)
            val points = sliceWithInterpolatedStart(polyline, cumulative, targetApproachM, approachIdx, endIdx)
            val name = resolveBridgeName(steps, streetNameSpans, startIdx, endIdx)
            BridgeSegment(
                bridgeStartIndex = startIdx,
                bridgeEndIndex = endIdx,
                approachStartIndex = approachIdx,
                bridgeStartMeters = startM,
                bridgeEndMeters = endM,
                approachStartMeters = targetApproachM,
                bridgeLengthMeters = lengthM,
                name = name,
                approachAndBridgePoints = points
            )
        }
    }

    fun evaluateActiveBridge(
        segments: List<BridgeSegment>,
        alongTrackMeters: Double,
        leadMeters: Double = NavigationConfig.BRIDGE_BANNER_LEAD_METERS
    ): ActiveBridgeGuidance? {
        val onBridge = segments.firstOrNull { alongTrackMeters in it.bridgeStartMeters..it.bridgeEndMeters }
        val upcoming = segments
            .filter { it.bridgeStartMeters > alongTrackMeters }
            .minByOrNull { it.bridgeStartMeters }
        val remaining = upcoming?.let { it.bridgeStartMeters - alongTrackMeters }
        return when {
            onBridge != null -> ActiveBridgeGuidance(
                phase = BridgeGuidancePhase.ON_BRIDGE,
                distanceToBridgeMeters = 0.0,
                bridgeName = onBridge.name
            )
            upcoming != null && remaining != null && remaining <= leadMeters -> ActiveBridgeGuidance(
                phase = BridgeGuidancePhase.APPROACHING,
                distanceToBridgeMeters = remaining,
                bridgeName = upcoming.name
            )
            else -> null
        }
    }

    private fun computeCumulativeMeters(polyline: List<GeoPoint>): DoubleArray {
        val dist = DoubleArray(polyline.size)
        var acc = 0.0
        for (i in 1 until polyline.size) {
            acc += MapGeometryUtils.haversineMeters(polyline[i - 1], polyline[i])
            dist[i] = acc
        }
        return dist
    }

    private fun mergeContiguousSpans(
        spans: List<Pair<Int, Int>>,
        maxIndex: Int
    ): List<Pair<Int, Int>> {
        val normalized = spans.mapNotNull { (rawStart, rawEnd) ->
            val start = rawStart.coerceIn(0, maxIndex)
            val end = rawEnd.coerceIn(0, maxIndex)
            if (end > start) start to end else null
        }.sortedBy { it.first }
        if (normalized.isEmpty()) return emptyList()
        val result = mutableListOf(normalized.first())
        for (i in 1 until normalized.size) {
            val prev = result.last()
            val curr = normalized[i]
            if (curr.first <= prev.second) {
                result[result.lastIndex] = prev.first to maxOf(prev.second, curr.second)
            } else {
                result.add(curr)
            }
        }
        return result
    }

    private fun findIndexAtDistance(cumulative: DoubleArray, targetMeters: Double): Int {
        var idx = 0
        while (idx < cumulative.lastIndex && cumulative[idx + 1] <= targetMeters) {
            idx++
        }
        return idx
    }

    private fun sliceWithInterpolatedStart(
        polyline: List<GeoPoint>,
        cumulative: DoubleArray,
        targetStartMeters: Double,
        startSegIdx: Int,
        endIdx: Int
    ): List<GeoPoint> {
        val points = ArrayList<GeoPoint>((endIdx - startSegIdx + 2).coerceAtLeast(2))
        val segStartM = cumulative[startSegIdx]
        val nextIdx = (startSegIdx + 1).coerceAtMost(endIdx)
        val segEndM = cumulative[nextIdx]
        if (targetStartMeters > segStartM && segEndM > segStartM) {
            val fraction = ((targetStartMeters - segStartM) / (segEndM - segStartM)).coerceIn(0.0, 1.0)
            val a = polyline[startSegIdx]
            val b = polyline[nextIdx]
            points.add(GeoPoint(a.lat + (b.lat - a.lat) * fraction, a.lon + (b.lon - a.lon) * fraction))
            for (i in nextIdx..endIdx) points.add(polyline[i])
        } else {
            for (i in startSegIdx..endIdx) points.add(polyline[i])
        }
        return points
    }

    private fun resolveBridgeName(
        steps: List<RouteStep>,
        streetNameSpans: List<Triple<Int, Int, String>>,
        startIdx: Int,
        endIdx: Int
    ): String {
        val fromDetails = streetNameSpans.firstOrNull { (s, e, label) ->
            label.isNotBlank() && e > startIdx && s < endIdx
        }?.third?.trim().orEmpty()
        if (fromDetails.isNotBlank()) return fromDetails
        return steps.firstOrNull { step ->
            step.streetName.isNotBlank() && step.endIndex > startIdx && step.startIndex < endIdx
        }?.streetName?.trim().orEmpty()
    }
}
