package com.smap.feature.map

import androidx.compose.ui.graphics.toArgb
import com.smap.core.designsystem.tokens.RouteLinePalette
import com.smap.core.designsystem.tokens.RouteLineTokens
import com.smap.core.domain.model.GeoPoint
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

internal object RouteLineLayers {
    fun install(style: Style, palette: RouteLinePalette, tokens: RouteLineTokens) {
        style.addSource(GeoJsonSource(ALTERNATIVE_SOURCE_ID, emptyFeatures()))
        style.addSource(GeoJsonSource(SELECTED_SOURCE_ID, emptyFeatures()))
        style.addSource(GeoJsonSource(BRIDGE_SOURCE_ID, emptyFeatures()))
        style.addLayer(
            LineLayer(ALTERNATIVE_LAYER_ID, ALTERNATIVE_SOURCE_ID).withProperties(
                PropertyFactory.lineColor(palette.alternative.toArgb()),
                PropertyFactory.lineWidth(tokens.alternativeWidth.value),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer(CASING_LAYER_ID, SELECTED_SOURCE_ID).withProperties(
                PropertyFactory.lineColor(palette.casing.toArgb()),
                PropertyFactory.lineWidth(tokens.casingWidth.value),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer(MAIN_LAYER_ID, SELECTED_SOURCE_ID).withProperties(
                PropertyFactory.lineColor(palette.main.toArgb()),
                PropertyFactory.lineWidth(tokens.mainWidth.value),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer(BRIDGE_CASING_LAYER_ID, BRIDGE_SOURCE_ID).withProperties(
                PropertyFactory.lineColor(palette.bridgeCasing.toArgb()),
                PropertyFactory.lineWidth(tokens.casingWidth.value),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer(BRIDGE_MAIN_LAYER_ID, BRIDGE_SOURCE_ID).withProperties(
                PropertyFactory.lineColor(palette.bridgeMain.toArgb()),
                PropertyFactory.lineWidth(tokens.mainWidth.value),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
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
