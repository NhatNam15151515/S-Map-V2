package com.smap.core.domain.geometry

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PolylineProjection
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object MapGeometryUtils {
    private const val DEG_TO_RAD: Double = PI / NavigationConfig.HALF_CIRCLE_DEGREES
    private const val RAD_TO_DEG: Double = NavigationConfig.HALF_CIRCLE_DEGREES / PI
    private const val MIN_DENOM_EPS: Double = 1e-12

    fun haversineMeters(a: GeoPoint, b: GeoPoint): Double {
        val phi1 = a.lat * DEG_TO_RAD
        val phi2 = b.lat * DEG_TO_RAD
        val dPhi = (b.lat - a.lat) * DEG_TO_RAD
        val dLon = (b.lon - a.lon) * DEG_TO_RAD
        val sinDPhi = sin(dPhi / 2.0)
        val sinDLon = sin(dLon / 2.0)
        val h = sinDPhi * sinDPhi + cos(phi1) * cos(phi2) * sinDLon * sinDLon
        return 2.0 * NavigationConfig.EARTH_RADIUS_METERS * atan2(sqrt(h), sqrt(1.0 - h))
    }

    fun bearingDegrees(from: GeoPoint, to: GeoPoint): Double {
        val phi1 = from.lat * DEG_TO_RAD
        val phi2 = to.lat * DEG_TO_RAD
        val dLon = (to.lon - from.lon) * DEG_TO_RAD
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        val raw = atan2(y, x) * RAD_TO_DEG
        return (raw + NavigationConfig.FULL_CIRCLE_DEGREES) % NavigationConfig.FULL_CIRCLE_DEGREES
    }

    fun angularDiffDegrees(a: Double, b: Double): Double {
        val diff = abs(a - b) % NavigationConfig.FULL_CIRCLE_DEGREES
        return if (diff > NavigationConfig.HALF_CIRCLE_DEGREES) {
            NavigationConfig.FULL_CIRCLE_DEGREES - diff
        } else {
            diff
        }
    }

    fun polylineLengthMeters(polyline: List<GeoPoint>): Double {
        var total = 0.0
        for (i in 0 until polyline.lastIndex) {
            total += haversineMeters(polyline[i], polyline[i + 1])
        }
        return total
    }

    /**
     * Projects [point] onto [polyline], returning the closest snapped point, segment index,
     * cross-track distance (meters), and cumulative along-track distance from polyline start.
     */
    fun projectPointOntoPolyline(
        point: GeoPoint,
        polyline: List<GeoPoint>,
        alongTrackRange: ClosedFloatingPointRange<Double>? = null
    ): PolylineProjection? {
        if (polyline.isEmpty()) return null
        if (polyline.size == 1) {
            return PolylineProjection(
                snappedPoint = polyline.first(),
                segmentIndex = 0,
                crossTrackMeters = haversineMeters(point, polyline.first()),
                alongTrackMeters = 0.0
            )
        }

        var bestProjection: PolylineProjection? = null
        var cumulative = 0.0
        for (i in 0 until polyline.lastIndex) {
            val segStart = polyline[i]
            val segEnd = polyline[i + 1]
            val segLen = haversineMeters(segStart, segEnd)
            val snapped = closestPointOnSegment(point, segStart, segEnd)
            val crossTrack = haversineMeters(point, snapped)
            val alongTrack = cumulative + haversineMeters(segStart, snapped)
            val inRange = alongTrackRange == null || alongTrack in alongTrackRange
            if (inRange && (bestProjection == null || crossTrack < bestProjection.crossTrackMeters)) {
                bestProjection = PolylineProjection(
                    snappedPoint = snapped,
                    segmentIndex = i,
                    crossTrackMeters = crossTrack,
                    alongTrackMeters = alongTrack
                )
            }
            cumulative += segLen
        }
        return bestProjection
    }

    /**
     * Computes a smoothed lookahead bearing [lookaheadMeters] ahead along [polyline]
     * from [startAlongTrackMeters] (defaults to 22m for 60fps heading-up camera stability).
     */
    fun lookaheadBearingDegrees(
        polyline: List<GeoPoint>,
        startAlongTrackMeters: Double,
        lookaheadMeters: Double = NavigationConfig.LOOKAHEAD_BEARING_METERS
    ): Double? {
        if (polyline.size < 2) return null
        val origin = pointAtDistance(polyline, startAlongTrackMeters)
        val target = pointAtDistance(polyline, startAlongTrackMeters + lookaheadMeters)
        val dist = haversineMeters(origin, target)
        return if (dist > MIN_DENOM_EPS) bearingDegrees(origin, target) else null
    }

    fun pointAtDistance(polyline: List<GeoPoint>, targetMeters: Double): GeoPoint {
        if (polyline.size <= 1 || targetMeters <= 0.0) return polyline.first()
        var walked = 0.0
        for (i in 0 until polyline.lastIndex) {
            val a = polyline[i]
            val b = polyline[i + 1]
            val segLen = haversineMeters(a, b)
            if (walked + segLen >= targetMeters && segLen > MIN_DENOM_EPS) {
                val ratio = ((targetMeters - walked) / segLen).coerceIn(0.0, 1.0)
                return GeoPoint(
                    lat = a.lat + (b.lat - a.lat) * ratio,
                    lon = a.lon + (b.lon - a.lon) * ratio
                )
            }
            walked += segLen
        }
        return polyline.last()
    }

    private fun closestPointOnSegment(p: GeoPoint, a: GeoPoint, b: GeoPoint): GeoPoint {
        val cosLat = cos(((a.lat + b.lat) / 2.0) * DEG_TO_RAD)
        val ax = a.lon * cosLat
        val ay = a.lat
        val bx = b.lon * cosLat
        val by = b.lat
        val px = p.lon * cosLat
        val py = p.lat

        val dx = bx - ax
        val dy = by - ay
        val denom = dx * dx + dy * dy
        if (denom < MIN_DENOM_EPS) return a

        val t = (((px - ax) * dx + (py - ay) * dy) / denom).coerceIn(0.0, 1.0)
        return GeoPoint(
            lat = a.lat + (b.lat - a.lat) * t,
            lon = a.lon + (b.lon - a.lon) * t
        )
    }
}
