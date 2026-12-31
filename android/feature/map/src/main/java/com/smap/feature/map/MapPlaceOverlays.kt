@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.tokens.SMapColors
import com.smap.core.domain.model.PoiItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.expressions.Expression.FormatOption.formatFontScale
import org.maplibre.android.style.expressions.Expression.FormatOption.formatTextColor
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.format
import org.maplibre.android.style.expressions.Expression.formatEntry
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection

internal const val BASE_POI_MAJOR_LAYER_ID = "smap-poi-markers-major"
internal const val BASE_POI_LAYER_ID = "smap-poi-markers"
internal const val SOVEREIGNTY_LAYER_ID = "smap-sovereignty-layer"
internal val NAVIGATION_HIDDEN_BASE_LAYERS: List<String> = listOf(
    BASE_POI_MAJOR_LAYER_ID,
    BASE_POI_LAYER_ID,
    "smap-house-number-labels",
    "smap-house-number-dots",
    "smap-places"
)

internal enum class MapPlaceLayer(val id: String, val type: String, val minZoom: Float, val image: String?) {
    SAVED("smap-saved-places-layer", "saved", SAVED_MIN_ZOOM, null),
    RECENT("smap-recent-places-layer", "recent", RECENT_MIN_ZOOM, MapPoiIconRegistry.RECENT_PLACE_IMAGE),
    EXPLORE("smap-explore-pois-layer", "explore", EXPLORE_ICON_ZOOM_OUT, null);

    val sourceId = "smap-$type-places-source"
}

internal object MapPlaceOverlays {
    fun install(style: Style, labels: MapPlaceLabels) {
        val hasSovereigntyLayer = style.getLayer(SOVEREIGNTY_LAYER_ID) != null
        var anchor = BASE_POI_LAYER_ID.takeIf { style.getLayer(it) != null }
        val geoJsonOptions = GeoJsonOptions()
            .withMaxZoom(PLACE_GEOJSON_MAX_ZOOM)
            .withBuffer(PLACE_GEOJSON_BUFFER)
            .withTolerance(PLACE_GEOJSON_TOLERANCE)
        for (placeLayer in MapPlaceLayer.entries.asReversed()) {
            style.addSource(
                GeoJsonSource(placeLayer.sourceId, FeatureCollection.fromFeatures(emptyList()), geoJsonOptions)
            )
            val layer = labels.symbolLayer(placeLayer)
            when {
                hasSovereigntyLayer -> style.addLayerBelow(layer, SOVEREIGNTY_LAYER_ID)
                anchor != null -> style.addLayerAbove(layer, anchor)
                else -> style.addLayer(layer)
            }
            anchor = placeLayer.id
        }
    }

    fun hideSelectedPlace(style: Style, selectedKey: String?) {
        val filter = if (selectedKey == null) {
            Expression.has(POI_KEY_PROPERTY)
        } else {
            Expression.neq(get(POI_KEY_PROPERTY), literal(selectedKey))
        }
        MapPlaceLayer.entries.forEach { style.getLayerAs<SymbolLayer>(it.id)?.setFilter(filter) }
    }

    fun updateLayerVisibility(style: Style, exploreVisible: Boolean, hideAllPlacesForNavigation: Boolean) {
        val baseVisibility = if (hideAllPlacesForNavigation) Property.NONE else Property.VISIBLE
        NAVIGATION_HIDDEN_BASE_LAYERS.forEach { layerId ->
            style.getLayer(layerId)?.setProperties(PropertyFactory.visibility(baseVisibility))
        }
        val savedAndRecentVisibility = if (hideAllPlacesForNavigation) Property.NONE else Property.VISIBLE
        style.getLayer(MapPlaceLayer.SAVED.id)?.setProperties(PropertyFactory.visibility(savedAndRecentVisibility))
        style.getLayer(MapPlaceLayer.RECENT.id)?.setProperties(PropertyFactory.visibility(savedAndRecentVisibility))
        val effectiveExploreVisible = exploreVisible && !hideAllPlacesForNavigation
        style.getLayer(MapPlaceLayer.EXPLORE.id)?.setProperties(
            PropertyFactory.visibility(if (effectiveExploreVisible) Property.VISIBLE else Property.NONE)
        )
    }
}

internal data class MapPlaceLabels(
    val colors: SMapColors,
    private val subtitle: String,
    val font: String
) {
    fun symbolLayer(layer: MapPlaceLayer): SymbolLayer = SymbolLayer(layer.id, layer.sourceId).apply {
        minZoom = layer.minZoom
        setProperties(
            PropertyFactory.symbolSortKey(get(PRIORITY_PROPERTY)),
            PropertyFactory.iconImage(layer.image?.let { literal(it) } ?: get(IMAGE_PROPERTY)),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
            PropertyFactory.iconSize(iconSize(layer)),
            PropertyFactory.iconPadding(PLACE_ICON_PADDING),
            PropertyFactory.iconAllowOverlap(layer == MapPlaceLayer.SAVED),
            PropertyFactory.iconIgnorePlacement(false),
            PropertyFactory.textField(label(layer)),
            PropertyFactory.textFont(arrayOf(font)),
            PropertyFactory.textSize(LABEL_SIZE),
            PropertyFactory.textMaxWidth(LABEL_MAX_WIDTH),
            PropertyFactory.textPadding(PLACE_TEXT_PADDING),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_LEFT),
            PropertyFactory.textOffset(arrayOf(LABEL_OFFSET_X, 0f)),
            PropertyFactory.textJustify(Property.TEXT_JUSTIFY_LEFT),
            PropertyFactory.textOptional(true),
            PropertyFactory.textAllowOverlap(false),
            PropertyFactory.textColor(labelColor(layer)),
            PropertyFactory.textHaloColor(colors.surface.toArgb()),
            PropertyFactory.textHaloWidth(LABEL_HALO_WIDTH)
        )
        if (layer == MapPlaceLayer.SAVED) {
            setProperties(
                PropertyFactory.textIgnorePlacement(
                    Expression.step(Expression.zoom(), literal(true), Expression.stop(SAVED_LABEL_ZOOM, false))
                ),
                PropertyFactory.textOpacity(Expression.step(Expression.zoom(), 0, Expression.stop(SAVED_LABEL_ZOOM, 1)))
            )
        }
    }

    private fun label(layer: MapPlaceLayer): Expression = when (layer) {
        MapPlaceLayer.SAVED -> Expression.switchCase(
            eq(get(RECENTLY_VIEWED_PROPERTY), literal(true)),
            labelWithSubtitle(),
            format(formatEntry(get(PLACE_NAME_PROPERTY)))
        )
        MapPlaceLayer.RECENT -> labelWithSubtitle()
        MapPlaceLayer.EXPLORE -> get(PLACE_NAME_PROPERTY)
    }

    private fun labelWithSubtitle(): Expression = format(
        formatEntry(get(PLACE_NAME_PROPERTY)),
        formatEntry("\n$subtitle", formatFontScale(SUBTITLE_SCALE), formatTextColor(colors.mutedContent.toArgb()))
    )

    private fun labelColor(layer: MapPlaceLayer): Expression = when (layer) {
        MapPlaceLayer.RECENT -> Expression.color(colors.content.toArgb())
        MapPlaceLayer.SAVED, MapPlaceLayer.EXPLORE -> Expression.toColor(get(LABEL_COLOR_PROPERTY))
    }
}

@Composable
internal fun MapLibreComposition.MapPlaceOverlayEffect() {
    val style = (if (camera.styleReady) camera.map?.style else null) ?: return
    val places = uiState.placeOverlays
    val isDark = camera.isDarkMap
    val isNavigating = uiState.isNavigating
    val exploreVisible = uiState.shouldShowExplorePlaces()
    LaunchedEffect(style, exploreVisible, isNavigating) {
        MapPlaceOverlays.updateLayerVisibility(
            style = style,
            exploreVisible = exploreVisible,
            hideAllPlacesForNavigation = isNavigating
        )
        if (!isNavigating && exploreVisible && !camera.cameraMovingRaw) {
            camera.map?.let { callbacks.onExploreViewportChanged(it.viewport()) }
        }
    }
    LaunchedEffect(style, places.explorePois, isDark, exploreVisible, isNavigating) {
        if (!exploreVisible || isNavigating) return@LaunchedEffect
        style.setPlaces(MapPlaceLayer.EXPLORE, places.explorePois) { poi, index ->
            val color = PoiMarker.forCategory(poi.category).colors.label(isDark).toArgb()
            poi.toFeature(MapPlaceLayer.EXPLORE, index).apply {
                addStringProperty(LABEL_COLOR_PROPERTY, color.toCssHex())
            }
        }
    }
    LaunchedEffect(style, places.recentPlaces, isNavigating) {
        if (isNavigating) return@LaunchedEffect
        style.setPlaces(MapPlaceLayer.RECENT, places.recentPlaces) { poi, index ->
            poi.toFeature(MapPlaceLayer.RECENT, index)
        }
    }
    LaunchedEffect(style, places.savedPlaces, isDark, isNavigating) {
        if (isNavigating) return@LaunchedEffect
        style.setPlaces(MapPlaceLayer.SAVED, places.savedPlaces) { saved, index ->
            val marker = SavedPlaceMarker.forLabel(saved.label)
            saved.poi.toFeature(MapPlaceLayer.SAVED, index, saved.isRecentlyViewed).apply {
                addStringProperty(IMAGE_PROPERTY, marker.imageId)
                addStringProperty(LABEL_COLOR_PROPERTY, marker.colors.label(isDark).toArgb().toCssHex())
            }
        }
    }
}

internal fun MapUiState.shouldShowExplorePlaces(): Boolean = !drawing &&
    !replay &&
    !searchResultsActive &&
    !isNavigating &&
    !routePreviewActive &&
    !contributionEditActive

@Composable
internal fun MapLibreComposition.placeLabels(): MapPlaceLabels = MapPlaceLabels(
    colors = colors,
    subtitle = stringResource(R.string.map_recently_viewed_subtitle),
    font = if (pmtilesUri == null) ONLINE_MAP_FONT else OFFLINE_MAP_FONT
)

private suspend fun <T> Style.setPlaces(
    layer: MapPlaceLayer,
    places: List<T>,
    feature: (T, Int) -> Feature
) {
    val collection = withContext(Dispatchers.Default) {
        FeatureCollection.fromFeatures(places.mapIndexed { index, place -> feature(place, index) })
    }
    if (isFullyLoaded) getSourceAs<GeoJsonSource>(layer.sourceId)?.setGeoJson(collection)
}

private fun PoiItem.toFeature(
    layer: MapPlaceLayer,
    priority: Int,
    recentlyViewed: Boolean = false
): Feature = toNativePinFeature().apply {
    addStringProperty("layerType", layer.type)
    addBooleanProperty(RECENTLY_VIEWED_PROPERTY, recentlyViewed)
    addStringProperty(IMAGE_PROPERTY, resolvePoiIconId(category))
    addNumberProperty(PRIORITY_PROPERTY, priority)
}

private fun iconSize(layer: MapPlaceLayer): Expression = if (layer == MapPlaceLayer.EXPLORE) {
    Expression.interpolate(
        Expression.linear(),
        Expression.zoom(),
        Expression.stop(EXPLORE_ICON_ZOOM_OUT, EXPLORE_ICON_SCALE_OUT),
        Expression.stop(EXPLORE_ICON_ZOOM_NEIGHBORHOOD, EXPLORE_ICON_SCALE_NEIGHBORHOOD),
        Expression.stop(EXPLORE_ICON_ZOOM_DETAIL, EXPLORE_ICON_SCALE_DETAIL),
        Expression.stop(EXPLORE_ICON_ZOOM_CLOSE, EXPLORE_ICON_SCALE_CLOSE)
    )
} else {
    literal(1)
}

private fun Int.toCssHex(): String = "#${(this and RGB_MASK).toString(HEX_RADIX).padStart(HEX_LENGTH, '0')}"

internal const val POI_KEY_PROPERTY = "poiKey"
private const val IMAGE_PROPERTY = "icon"
private const val LABEL_COLOR_PROPERTY = "labelColor"
private const val PRIORITY_PROPERTY = "priority"
private const val RECENTLY_VIEWED_PROPERTY = "isRecentlyViewed"
private const val OFFLINE_MAP_FONT = "Montserrat-Regular"
private const val ONLINE_MAP_FONT = "Noto Sans Regular"
private const val SAVED_MIN_ZOOM = 10f
private const val RECENT_MIN_ZOOM = 13.5f
private const val SAVED_LABEL_ZOOM = 12.5f
private const val LABEL_SIZE = 11.5f
private const val LABEL_MAX_WIDTH = 12f
private const val LABEL_OFFSET_X = 1.0f
private const val LABEL_HALO_WIDTH = 1.45f
private const val PLACE_ICON_PADDING = 6f
private const val PLACE_TEXT_PADDING = 5f
private const val PLACE_GEOJSON_MAX_ZOOM = 15
private const val PLACE_GEOJSON_BUFFER = 16
private const val PLACE_GEOJSON_TOLERANCE = 0.75f
private const val SUBTITLE_SCALE = 0.85
private const val EXPLORE_ICON_ZOOM_OUT = 14.5f
private const val EXPLORE_ICON_ZOOM_NEIGHBORHOOD = 16.5f
private const val EXPLORE_ICON_ZOOM_DETAIL = 18.5f
private const val EXPLORE_ICON_ZOOM_CLOSE = 20.5f
private const val EXPLORE_ICON_SCALE_OUT = 0.65f
private const val EXPLORE_ICON_SCALE_NEIGHBORHOOD = 0.82f
private const val EXPLORE_ICON_SCALE_DETAIL = 0.96f
private const val EXPLORE_ICON_SCALE_CLOSE = 1.05f
private const val RGB_MASK = 0xFFFFFF
private const val HEX_RADIX = 16
private const val HEX_LENGTH = 6
