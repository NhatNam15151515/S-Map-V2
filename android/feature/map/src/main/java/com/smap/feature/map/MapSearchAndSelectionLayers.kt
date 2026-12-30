@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.domain.model.PoiItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

internal object MapSearchAndSelectionLayers {
    fun install(style: Style, labels: MapPlaceLabels) {
        style.addSource(GeoJsonSource(SEARCH_RESULTS_SOURCE_ID, emptyPinFeatures()))
        style.addSource(GeoJsonSource(SELECTED_PLACE_SOURCE_ID, emptyPinFeatures()))
        style.addImage(SEARCH_PIN_IMAGE_ID, supersampledMapBitmap(PIN_SIDE) { it.drawPlacePin(selected = false) })
        style.addImage(SELECTED_PIN_IMAGE_ID, supersampledMapBitmap(PIN_SIDE) { it.drawPlacePin(selected = true) })

        val results = pinLayer(SEARCH_RESULTS_LAYER_ID, SEARCH_RESULTS_SOURCE_ID, SEARCH_PIN_IMAGE_ID)
        results.setProperties(
            PropertyFactory.textField(get(PLACE_NAME_PROPERTY)),
            PropertyFactory.textFont(arrayOf(labels.font)),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
            PropertyFactory.textOffset(arrayOf(0f, SEARCH_LABEL_OFFSET)),
            PropertyFactory.textSize(SEARCH_LABEL_SIZE),
            PropertyFactory.textMaxWidth(SEARCH_LABEL_MAX_WIDTH),
            PropertyFactory.textOptional(true),
            PropertyFactory.textAllowOverlap(false),
            PropertyFactory.textColor(labels.colors.content.toArgb()),
            PropertyFactory.textHaloColor(labels.colors.surface.toArgb()),
            PropertyFactory.textHaloWidth(SEARCH_LABEL_HALO_WIDTH)
        )
        if (style.getLayer(SOVEREIGNTY_LAYER_ID) != null) {
            style.addLayerAbove(results, SOVEREIGNTY_LAYER_ID)
        } else {
            style.addLayer(results)
        }
        val selected = pinLayer(SELECTED_PLACE_LAYER_ID, SELECTED_PLACE_SOURCE_ID, SELECTED_PIN_IMAGE_ID)
        selected.setProperties(PropertyFactory.iconSize(SELECTED_PIN_SCALE))
        style.addLayerAbove(selected, SEARCH_RESULTS_LAYER_ID)
    }

    suspend fun updateResults(style: Style, results: List<PoiItem>, selectedKey: String?) {
        val features = withContext(Dispatchers.Default) {
            FeatureCollection.fromFeatures(
                results.asSequence().filterNot { it.poiKey == selectedKey }
                    .map(PoiItem::toNativePinFeature).toList()
            )
        }
        if (style.isFullyLoaded) style.getSourceAs<GeoJsonSource>(SEARCH_RESULTS_SOURCE_ID)?.setGeoJson(features)
    }

    fun updateSelection(style: Style, selected: PoiItem?) {
        val features = FeatureCollection.fromFeatures(listOfNotNull(selected?.toNativePinFeature()))
        style.getSourceAs<GeoJsonSource>(SELECTED_PLACE_SOURCE_ID)?.setGeoJson(features)
    }

    private fun pinLayer(
        id: String,
        sourceId: String,
        imageId: String
    ): SymbolLayer = SymbolLayer(id, sourceId).withProperties(
        PropertyFactory.iconImage(imageId),
        PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
        PropertyFactory.iconOffset(arrayOf(0f, PIN_SIDE - PIN_TIP_Y)),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true)
    )
}

@Composable
internal fun MapLibreComposition.MapSearchAndSelectionEffect() {
    val style = (if (camera.styleReady) camera.map?.style else null) ?: return
    val sketchesVisible = (uiState.drawing || uiState.replay) && uiState.sketch.isNotEmpty()
    val selected = uiState.selectedPin.takeUnless { sketchesVisible }
    val results = uiState.viewportPois.takeUnless { sketchesVisible }.orEmpty()
    LaunchedEffect(style, selected) {
        MapSearchAndSelectionLayers.updateSelection(style, selected)
        MapPlaceOverlays.hideSelectedPlace(style, selected?.poiKey)
    }
    LaunchedEffect(style, results, selected?.poiKey) {
        MapSearchAndSelectionLayers.updateResults(style, results, selected?.poiKey)
    }
}

internal fun PoiItem.toNativePinFeature(): Feature {
    val geometry = Point.fromLngLat(point.lon, point.lat)
    return Feature.fromGeometry(geometry).apply {
        addStringProperty(POI_KEY_PROPERTY, poiKey)
        addStringProperty(PLACE_NAME_PROPERTY, name)
        addStringProperty("category", category)
        addStringProperty("address", address)
        addStringProperty("street", street)
        addStringProperty("houseNumber", houseNumber)
    }
}

private fun emptyPinFeatures(): FeatureCollection = FeatureCollection.fromFeatures(emptyList())

private fun Canvas.drawPlacePin(selected: Boolean) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    if (selected) {
        paint.color = ColorTokens.poiPin.copy(alpha = SELECTED_HALO_ALPHA).toArgb()
        drawOval(HALO_LEFT, PIN_TIP_Y - HALO_RADIUS_Y, HALO_RIGHT, PIN_TIP_Y + HALO_RADIUS_Y, paint)
    }
    val pin = Path().apply {
        moveTo(PIN_CENTER_X, PIN_TIP_Y)
        cubicTo(PIN_CENTER_X, PIN_TIP_Y, PIN_LEFT, PIN_SHOULDER_Y, PIN_LEFT, PIN_DOT_Y)
        cubicTo(PIN_LEFT, PIN_TOP_CONTROL_Y, PIN_LEFT_CONTROL_X, PIN_TOP_Y, PIN_CENTER_X, PIN_TOP_Y)
        cubicTo(PIN_RIGHT_CONTROL_X, PIN_TOP_Y, PIN_RIGHT, PIN_TOP_CONTROL_Y, PIN_RIGHT, PIN_DOT_Y)
        cubicTo(PIN_RIGHT, PIN_SHOULDER_Y, PIN_CENTER_X, PIN_TIP_Y, PIN_CENTER_X, PIN_TIP_Y)
        close()
    }
    paint.color = ColorTokens.poiPin.toArgb()
    drawPath(pin, paint)
    paint.color = Color.WHITE
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = PIN_BORDER_WIDTH
    paint.strokeJoin = Paint.Join.ROUND
    drawPath(pin, paint)
    paint.style = Paint.Style.FILL
    drawCircle(PIN_CENTER_X, PIN_DOT_Y, PIN_DOT_RADIUS, paint)
}

internal const val SEARCH_RESULTS_LAYER_ID = "smap-search-results-layer"
internal const val SELECTED_PLACE_LAYER_ID = "smap-selected-place-layer"
internal const val SEARCH_RESULTS_SOURCE_ID = "smap-search-results-source"
internal const val SELECTED_PLACE_SOURCE_ID = "smap-selected-place-source"
internal const val PLACE_NAME_PROPERTY = "name"
private const val SEARCH_PIN_IMAGE_ID = "smap-search-pin-icon"
private const val SELECTED_PIN_IMAGE_ID = "smap-selected-pin-icon"
private const val PIN_SIDE = 36
private const val PIN_CENTER_X = PIN_SIDE / 2f
private const val PIN_LEFT = 6f
private const val PIN_RIGHT = PIN_SIDE - PIN_LEFT
private const val PIN_TOP_Y = 2f
private const val PIN_TOP_CONTROL_Y = 7.4f
private const val PIN_LEFT_CONTROL_X = 11.4f
private const val PIN_RIGHT_CONTROL_X = PIN_SIDE - PIN_LEFT_CONTROL_X
private const val PIN_DOT_Y = 14f
private const val PIN_TIP_Y = 32f
private const val PIN_SHOULDER_Y = 24f
private const val PIN_DOT_RADIUS = 4f
private const val PIN_BORDER_WIDTH = 1.3f
private const val HALO_LEFT = 8f
private const val HALO_RIGHT = PIN_SIDE - HALO_LEFT
private const val HALO_RADIUS_Y = 2.5f
private const val SELECTED_HALO_ALPHA = 0.24f
private const val SELECTED_PIN_SCALE = 1.2f
private const val SEARCH_LABEL_OFFSET = 0.45f
private const val SEARCH_LABEL_SIZE = 12f
private const val SEARCH_LABEL_MAX_WIDTH = 15f
private const val SEARCH_LABEL_HALO_WIDTH = 1.5f
internal const val SEARCH_PIN_CENTER_OFFSET_DP = PIN_TIP_Y - PIN_DOT_Y
