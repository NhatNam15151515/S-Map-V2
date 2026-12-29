package com.smap.feature.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.DisplayMetrics
import androidx.compose.ui.graphics.toArgb
import com.smap.core.designsystem.tokens.RouteLinePalette
import com.smap.core.designsystem.tokens.RouteLineTokens
import com.smap.core.domain.model.GeoPoint
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

internal data class RouteLineStop(val zoom: Float, val scale: Float) {
    fun main(tokens: RouteLineTokens): Float = tokens.mainWidth.value * scale

    fun casing(tokens: RouteLineTokens): Float = main(tokens) + (tokens.casingWidth - tokens.mainWidth).value

    fun alternative(tokens: RouteLineTokens): Float = tokens.alternativeWidth.value * scale
}

internal const val ARROW_MIN_ZOOM = 13f

internal val routeLineStops = listOf(
    RouteLineStop(10f, 0.45f),
    RouteLineStop(ARROW_MIN_ZOOM, 0.75f),
    RouteLineStop(14f, 1f),
    RouteLineStop(16f, 1f),
    RouteLineStop(17f, 1.5f),
    RouteLineStop(18f, 1.8f),
    RouteLineStop(20f, 2.2f)
)

internal object RouteLineLayers {
    fun install(style: Style, palette: RouteLinePalette, tokens: RouteLineTokens) {
        style.addSource(GeoJsonSource(ALTERNATIVE_SOURCE_ID, emptyFeatures()))
        style.addSource(GeoJsonSource(SELECTED_SOURCE_ID, emptyFeatures()))
        style.addSource(GeoJsonSource(BRIDGE_SOURCE_ID, emptyFeatures()))
        val alternative = byZoom { it.alternative(tokens) }
        val casing = byZoom { it.casing(tokens) }
        val main = byZoom { it.main(tokens) }
        val labelAnchor = BASE_ROAD_LABEL_ANCHOR_IDS.firstOrNull { style.getLayer(it) != null }
        val layers = listOf(
            lineLayer(ALTERNATIVE_LAYER_ID, ALTERNATIVE_SOURCE_ID, palette.alternative.toArgb(), alternative),
            lineLayer(CASING_LAYER_ID, SELECTED_SOURCE_ID, palette.casing.toArgb(), casing),
            lineLayer(MAIN_LAYER_ID, SELECTED_SOURCE_ID, palette.main.toArgb(), main),
            lineLayer(BRIDGE_CASING_LAYER_ID, BRIDGE_SOURCE_ID, palette.bridgeCasing.toArgb(), casing),
            lineLayer(BRIDGE_MAIN_LAYER_ID, BRIDGE_SOURCE_ID, palette.bridgeMain.toArgb(), main),
            style.arrowLayer()
        )
        layers.forEach { layer ->
            if (labelAnchor != null) style.addLayerBelow(layer, labelAnchor) else style.addLayer(layer)
        }
    }

    private fun byZoom(value: (RouteLineStop) -> Float): Expression {
        val stops = routeLineStops.iterator()
        fun nextStop(): Expression.Stop = stops.next().let { Expression.stop(it.zoom, value(it)) }
        return Expression.interpolate(
            Expression.exponential(ZOOM_BASE),
            Expression.zoom(),
            nextStop(),
            nextStop(),
            nextStop(),
            nextStop(),
            nextStop(),
            nextStop(),
            nextStop()
        )
    }

    private fun lineLayer(
        id: String,
        source: String,
        color: Int,
        width: Expression
    ): LineLayer = LineLayer(id, source).withProperties(
        PropertyFactory.lineColor(color),
        PropertyFactory.lineWidth(width),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
    )

    private fun Style.arrowLayer(): SymbolLayer {
        addImage(ARROW_IMAGE_ID, arrowBitmap())
        val arrows = SymbolLayer(ARROW_LAYER_ID, SELECTED_SOURCE_ID).withProperties(
            PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
            PropertyFactory.symbolSpacing(ARROW_SPACING),
            PropertyFactory.iconImage(ARROW_IMAGE_ID),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
            PropertyFactory.iconKeepUpright(false),
            PropertyFactory.iconSize(byZoom(RouteLineStop::scale))
        )
        arrows.minZoom = ARROW_MIN_ZOOM
        return arrows
    }

    private fun arrowBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(ARROW_SIDE, ARROW_SIDE, Bitmap.Config.ARGB_8888)
        bitmap.density = DisplayMetrics.DENSITY_XXXHIGH
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = ARROW_STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        // MapLibre aligns the image's positive X axis with the direction of the line.
        val path = Path().apply {
            moveTo(ARROW_TAIL, ARROW_INSET)
            lineTo(ARROW_SIDE - ARROW_TAIL, ARROW_SIDE / 2f)
            lineTo(ARROW_TAIL, ARROW_SIDE - ARROW_INSET)
        }
        Canvas(bitmap).drawPath(path, paint)
        return bitmap
    }

    fun update(style: Style, routes: List<MapRouteLine>) {
        val selected = routes.filter(MapRouteLine::selected)
        style.getSourceAs<GeoJsonSource>(ALTERNATIVE_SOURCE_ID)
            ?.setGeoJson(routes.filterNot(MapRouteLine::selected).toFeatures())
        style.getSourceAs<GeoJsonSource>(SELECTED_SOURCE_ID)
            ?.setGeoJson(selected.toFeatures())
        style.getSourceAs<GeoJsonSource>(BRIDGE_SOURCE_ID)
            ?.setGeoJson(selected.flatMap(MapRouteLine::bridgeHighlights).toPointListFeatures())
    }

    private fun emptyFeatures(): FeatureCollection = FeatureCollection.fromFeatures(emptyList())

    private fun List<MapRouteLine>.toFeatures(): FeatureCollection = FeatureCollection.fromFeatures(
        mapNotNull { route ->
            route.points.takeIf { it.size >= MIN_LINE_POINTS }?.toFeature()
        }
    )

    private fun List<List<GeoPoint>>.toPointListFeatures(): FeatureCollection = FeatureCollection.fromFeatures(
        mapNotNull { segment ->
            segment.takeIf { it.size >= MIN_LINE_POINTS }?.toFeature()
        }
    )

    private fun List<GeoPoint>.toFeature(): Feature = Feature.fromGeometry(
        LineString.fromLngLats(map { Point.fromLngLat(it.lon, it.lat) })
    )

    private val BASE_ROAD_LABEL_ANCHOR_IDS = listOf(
        "smap-road-labels-alley",
        "smap-road-labels-secondary",
        "smap-road-labels-major"
    )

    private const val ZOOM_BASE = 1.5f
    private const val ARROW_IMAGE_ID = "smap-route-chevron"
    private const val ARROW_LAYER_ID = "smap-route-arrows"
    private const val ARROW_SPACING = 84f
    private const val ARROW_SIDE = 32
    private const val ARROW_TAIL = 10f
    private const val ARROW_INSET = 5f
    private const val ARROW_STROKE = 7f
    private const val MIN_LINE_POINTS = 2
    private const val ALTERNATIVE_SOURCE_ID = "smap-route-alternatives"
    private const val SELECTED_SOURCE_ID = "smap-route-selected"
    private const val BRIDGE_SOURCE_ID = "smap-route-bridge"
    private const val ALTERNATIVE_LAYER_ID = "smap-route-alternatives-line"
    private const val CASING_LAYER_ID = "smap-route-casing"
    private const val MAIN_LAYER_ID = "smap-route-main"
    private const val BRIDGE_CASING_LAYER_ID = "smap-route-bridge-casing"
    private const val BRIDGE_MAIN_LAYER_ID = "smap-route-bridge-main"
}
