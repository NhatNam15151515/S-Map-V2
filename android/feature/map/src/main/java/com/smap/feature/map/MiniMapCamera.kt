package com.smap.feature.map

import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint

object MiniMapCameraDefaults {
    const val SINGLE_POINT_ZOOM = 17.0
    const val MAX_FIT_ZOOM = 17.5
    const val MIN_SPAN_METERS = 15.0
    const val PADDING_DIVISOR = 4
}

sealed interface MiniMapCameraTarget {
    data class CenterZoom(
        val center: GeoPoint,
        val zoom: Double
    ) : MiniMapCameraTarget

    data class FitBounds(
        val points: List<GeoPoint>,
        val paddingPx: Int,
        val maxZoom: Double
    ) : MiniMapCameraTarget
}

@Suppress("LongParameterList")
fun resolveMiniMapCameraTarget(
    linePoints: List<GeoPoint>,
    primaryPoint: GeoPoint?,
    secondaryPoint: GeoPoint?,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    desiredPaddingPx: Int,
    singlePointZoom: Double = MiniMapCameraDefaults.SINGLE_POINT_ZOOM,
    maxFitZoom: Double = MiniMapCameraDefaults.MAX_FIT_ZOOM
): MiniMapCameraTarget? {
    if (viewportWidthPx <= 0 || viewportHeightPx <= 0) return null
    val allPoints = (linePoints + listOfNotNull(primaryPoint, secondaryPoint)).distinct()
    if (allPoints.isEmpty()) return null

    val maxSpanMeters = computeMaxSpanMeters(allPoints)
    return if (allPoints.size == 1 || maxSpanMeters < MiniMapCameraDefaults.MIN_SPAN_METERS) {
        MiniMapCameraTarget.CenterZoom(
            center = computeCenterPoint(allPoints),
            zoom = singlePointZoom
        )
    } else {
        val maxSafePadding = minOf(viewportWidthPx, viewportHeightPx) / MiniMapCameraDefaults.PADDING_DIVISOR
        val safePadding = desiredPaddingPx.coerceIn(0, maxSafePadding)
        MiniMapCameraTarget.FitBounds(
            points = allPoints,
            paddingPx = safePadding,
            maxZoom = maxFitZoom
        )
    }
}

fun clampMiniMapZoom(
    computedZoom: Double,
    maxZoom: Double = MiniMapCameraDefaults.MAX_FIT_ZOOM
): Double = computedZoom.coerceAtMost(maxZoom)

private fun computeMaxSpanMeters(points: List<GeoPoint>): Double {
    if (points.size < 2) return 0.0
    var minLat = Double.POSITIVE_INFINITY
    var maxLat = Double.NEGATIVE_INFINITY
    var minLon = Double.POSITIVE_INFINITY
    var maxLon = Double.NEGATIVE_INFINITY
    points.forEach { pt ->
        if (pt.lat < minLat) minLat = pt.lat
        if (pt.lat > maxLat) maxLat = pt.lat
        if (pt.lon < minLon) minLon = pt.lon
        if (pt.lon > maxLon) maxLon = pt.lon
    }
    return MapGeometryUtils.haversineMeters(GeoPoint(minLat, minLon), GeoPoint(maxLat, maxLon))
}

private fun computeCenterPoint(points: List<GeoPoint>): GeoPoint {
    val avgLat = points.map(GeoPoint::lat).average()
    val avgLon = points.map(GeoPoint::lon).average()
    return GeoPoint(avgLat, avgLon)
}
