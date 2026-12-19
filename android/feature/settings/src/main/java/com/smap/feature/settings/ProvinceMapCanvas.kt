@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.domain.model.GeoPoint
import kotlin.math.min

private const val MAP_ASPECT_RATIO = 0.68f
private const val BOUNDS_SIZE = 4

@Composable
internal fun ProvinceMapCanvas(
    provinces: List<ProvinceBoundary>,
    selectedCode: String?,
    focusedCode: String?,
    installed: Set<String>,
    onProvinceSelected: (String) -> Unit
) {
    val palette = if (SMapTheme.colors.surface == ColorTokens.dark.surface ||
        SMapTheme.colors.surface == ColorTokens.mapOverlayDark.surface
    ) {
        ColorTokens.provinceMapDark
    } else {
        ColorTokens.provinceMapLight
    }
    val borderWidth = with(androidx.compose.ui.platform.LocalDensity.current) {
        SMapTheme.glass.borderWidth.toPx()
    }
    val markerRadius = with(androidx.compose.ui.platform.LocalDensity.current) { SMapTheme.spacing.xxs.toPx() }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(MAP_ASPECT_RATIO)
            .clip(SMapTheme.radius.card)
            .pointerInput(provinces, focusedCode) {
                detectTapGestures { position ->
                    val bounds = projectionBounds(provinces, focusedCode)
                    val point = inverseProject(position, size.width.toFloat(), size.height.toFloat(), bounds)
                    provinces.firstOrNull {
                        it.downloadable && it.containsPoint(point)
                    }?.let { onProvinceSelected(it.code) }
                }
            }
            .drawWithCache {
                val bounds = projectionBounds(provinces, focusedCode)
                val paths = provinces.map { it.toPath(size.width, size.height, bounds) }
                onDrawBehind {
                    drawRect(palette.background)
                    provinces.forEachIndexed { index, province ->
                        val selected = province.code == selectedCode || province.code == focusedCode
                        val path = paths[index]
                        drawPath(path, palette.fill(province.colorSlot, selected))
                        drawPath(
                            path,
                            palette.stroke(province.colorSlot, selected),
                            style = Stroke(width = borderWidth)
                        )
                        if (province.code in installed) {
                            val marker = project(province.center, size.width, size.height, bounds)
                            drawCircle(palette.downloadedMarker, radius = markerRadius, center = marker)
                        }
                    }
                }
            }
    )
}

fun ProvinceBoundary.containsPoint(point: GeoPoint): Boolean = polygons.any { polygon ->
    val exteriorContains = polygon.firstOrNull()?.containsPointInRing(point) == true
    exteriorContains && polygon.drop(1).none { it.containsPointInRing(point) }
}

private fun List<GeoPoint>.containsPointInRing(point: GeoPoint): Boolean {
    if (size < MIN_RING_POINTS) return false
    var inside = false
    var previous = last()
    for (current in this) {
        val crosses = (current.lat > point.lat) != (previous.lat > point.lat) &&
            point.lon < (previous.lon - current.lon) * (point.lat - current.lat) /
            (previous.lat - current.lat) + current.lon
        if (crosses) inside = !inside
        previous = current
    }
    return inside
}

private fun ProvinceBoundary.toPath(width: Float, height: Float, bounds: List<Double>): Path = Path().apply {
    fillType = PathFillType.EvenOdd
    polygons.forEach { polygon ->
        polygon.forEach { ring ->
            ring.forEachIndexed { index, point ->
                val offset = project(point, width, height, bounds)
                if (index == 0) moveTo(offset.x, offset.y) else lineTo(offset.x, offset.y)
            }
            close()
        }
    }
}

private fun projectionBounds(provinces: List<ProvinceBoundary>, focus: String?): List<Double> {
    val target = provinces.firstOrNull { it.code == focus }
    if (target != null && target.bounds.size == BOUNDS_SIZE) return target.bounds
    return listOf(
        provinces.minOf { it.bounds[MIN_LON_INDEX] },
        provinces.minOf { it.bounds[MIN_LAT_INDEX] },
        provinces.maxOf { it.bounds[MAX_LON_INDEX] },
        provinces.maxOf { it.bounds[MAX_LAT_INDEX] }
    )
}

private fun project(point: GeoPoint, width: Float, height: Float, bounds: List<Double>): Offset {
    val lonSpan = (bounds[MAX_LON_INDEX] - bounds[MIN_LON_INDEX]).toFloat()
    val latSpan = (bounds[MAX_LAT_INDEX] - bounds[MIN_LAT_INDEX]).toFloat()
    val scale = min(width / lonSpan, height / latSpan)
    val left = (width - lonSpan * scale) / 2f
    val top = (height - latSpan * scale) / 2f
    return Offset(
        left + (point.lon - bounds[MIN_LON_INDEX]).toFloat() * scale,
        top + (bounds[MAX_LAT_INDEX] - point.lat).toFloat() * scale
    )
}

private fun inverseProject(position: Offset, width: Float, height: Float, bounds: List<Double>): GeoPoint {
    val lonSpan = (bounds[MAX_LON_INDEX] - bounds[MIN_LON_INDEX]).toFloat()
    val latSpan = (bounds[MAX_LAT_INDEX] - bounds[MIN_LAT_INDEX]).toFloat()
    val scale = min(width / lonSpan, height / latSpan)
    val left = (width - lonSpan * scale) / 2f
    val top = (height - latSpan * scale) / 2f
    return GeoPoint(
        lat = bounds[MAX_LAT_INDEX] - (position.y - top) / scale,
        lon = bounds[MIN_LON_INDEX] + (position.x - left) / scale
    )
}

private const val MIN_RING_POINTS = 3
private const val MIN_LON_INDEX = 0
private const val MIN_LAT_INDEX = 1
private const val MAX_LON_INDEX = 2
private const val MAX_LAT_INDEX = 3
