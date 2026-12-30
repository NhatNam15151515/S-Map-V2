@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.tokens.ColorTokens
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
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

internal const val BASE_POI_LAYER_ID = "smap-poi-markers"
private const val SOVEREIGNTY_LAYER_ID = "smap-sovereignty-layer"

internal enum class MapPlaceLayer(val id: String, val type: String, val minZoom: Float, val image: String?) {
    SAVED("smap-saved-places-layer", "saved", SAVED_MIN_ZOOM, MapPoiIconRegistry.SAVED_PLACE_IMAGE),
    RECENT("smap-recent-places-layer", "recent", RECENT_MIN_ZOOM, MapPoiIconRegistry.RECENT_PLACE_IMAGE),
    EXPLORE("smap-explore-pois-layer", "explore", EXPLORE_ICON_ZOOM_OUT, null);

    val sourceId = "smap-$type-places-source"
}

internal object MapPlaceOverlays {
    fun install(style: Style, labels: MapPlaceLabels) {
        val hasSovereigntyLayer = style.getLayer(SOVEREIGNTY_LAYER_ID) != null
        var anchor = BASE_POI_LAYER_ID.takeIf { style.getLayer(it) != null }
        for (placeLayer in MapPlaceLayer.entries.asReversed()) {
            style.addSource(GeoJsonSource(placeLayer.sourceId, FeatureCollection.fromFeatures(emptyList())))
            val layer = labels.symbolLayer(placeLayer)
            when {
                hasSovereigntyLayer -> style.addLayerBelow(layer, SOVEREIGNTY_LAYER_ID)
                anchor != null -> style.addLayerAbove(layer, anchor)
                else -> style.addLayer(layer)
            }
            anchor = placeLayer.id
        }
    }

    fun setExploreVisible(style: Style, visible: Boolean) {
        style.getLayer(MapPlaceLayer.EXPLORE.id)?.setProperties(
            PropertyFactory.visibility(if (visible) Property.VISIBLE else Property.NONE)
        )
    }
}

internal data class MapPlaceLabels(
    private val colors: SMapColors,
    private val isDark: Boolean,
    private val subtitle: String,
    private val font: String
) {
    fun symbolLayer(layer: MapPlaceLayer): SymbolLayer = SymbolLayer(layer.id, layer.sourceId).apply {
        minZoom = layer.minZoom
        setProperties(
            PropertyFactory.symbolSortKey(get(PRIORITY_PROPERTY)),
            PropertyFactory.iconImage(layer.image?.let { literal(it) } ?: get(IMAGE_PROPERTY)),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
            PropertyFactory.iconSize(iconSize(layer)),
            PropertyFactory.iconAllowOverlap(layer == MapPlaceLayer.SAVED),
            PropertyFactory.iconIgnorePlacement(false),
            PropertyFactory.textField(label(layer)),
            PropertyFactory.textFont(arrayOf(font)),
            PropertyFactory.textSize(LABEL_SIZE),
            PropertyFactory.textMaxWidth(LABEL_MAX_WIDTH),
            PropertyFactory.textVariableAnchor(LABEL_ANCHORS),
            PropertyFactory.textRadialOffset(LABEL_RADIAL_OFFSET),
            PropertyFactory.textJustify(Property.TEXT_JUSTIFY_AUTO),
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
            labelWithSubtitle(savedLabelColor()),
            format(formatEntry(get(NAME_PROPERTY)))
        )
        MapPlaceLayer.RECENT -> labelWithSubtitle(colors.content.toArgb())
        MapPlaceLayer.EXPLORE -> get(NAME_PROPERTY)
    }

    private fun labelWithSubtitle(titleColor: Int): Expression = format(
        formatEntry(get(NAME_PROPERTY), formatTextColor(titleColor)),
        formatEntry("\n$subtitle", formatFontScale(SUBTITLE_SCALE), formatTextColor(colors.mutedContent.toArgb()))
    )

    private fun labelColor(layer: MapPlaceLayer): Expression = when (layer) {
        MapPlaceLayer.SAVED -> Expression.color(savedLabelColor())
        MapPlaceLayer.RECENT -> Expression.color(colors.content.toArgb())
        MapPlaceLayer.EXPLORE -> Expression.toColor(get(LABEL_COLOR_PROPERTY))
    }

    private fun savedLabelColor(): Int {
        val color = if (isDark) ColorTokens.mapSavedLabelDark else ColorTokens.mapSavedLabelLight
        return color.toArgb()
    }
}

@Composable
internal fun MapLibreComposition.MapPlaceOverlayEffect() {
    val style = (if (camera.styleReady) camera.map?.style else null) ?: return
    val places = uiState.placeOverlays
    val isDark = camera.isDarkMap
    val exploreVisible = !uiState.drawing &&
        !uiState.replay &&
        !uiState.searchResultsActive &&
        !uiState.isNavigating &&
        !uiState.routePreviewActive &&
        !uiState.contributionEditActive
    LaunchedEffect(style, exploreVisible) { MapPlaceOverlays.setExploreVisible(style, exploreVisible) }
    LaunchedEffect(style, places.explorePois, isDark) {
        style.setPlaces(MapPlaceLayer.EXPLORE, places.explorePois) { poi, index ->
            val color = PoiMarker.forCategory(poi.category).colors.label(isDark).toArgb()
            poi.toFeature(MapPlaceLayer.EXPLORE, index).apply {
                addStringProperty(LABEL_COLOR_PROPERTY, color.toCssHex())
            }
        }
    }
    LaunchedEffect(style, places.recentPlaces) {
        style.setPlaces(MapPlaceLayer.RECENT, places.recentPlaces) { poi, index ->
            poi.toFeature(MapPlaceLayer.RECENT, index)
        }
    }
    LaunchedEffect(style, places.savedPlaces) {
        style.setPlaces(MapPlaceLayer.SAVED, places.savedPlaces) { saved, index ->
            saved.poi.toFeature(MapPlaceLayer.SAVED, index, saved.isRecentlyViewed)
        }
    }
}

@Composable
internal fun MapLibreComposition.placeLabels(): MapPlaceLabels = MapPlaceLabels(
    colors = colors,
    isDark = camera.isDarkMap,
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
): Feature = Feature.fromGeometry(Point.fromLngLat(point.lon, point.lat)).apply {
    addStringProperty(POI_KEY_PROPERTY, poiKey)
    addStringProperty(NAME_PROPERTY, name)
    addStringProperty("category", category)
    addStringProperty("address", address)
    addStringProperty("street", street)
    addStringProperty("houseNumber", houseNumber)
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
private const val NAME_PROPERTY = "name"
private const val PRIORITY_PROPERTY = "priority"
private const val RECENTLY_VIEWED_PROPERTY = "isRecentlyViewed"
private const val OFFLINE_MAP_FONT = "Montserrat-Regular"
private const val ONLINE_MAP_FONT = "Noto Sans Regular"
private const val SAVED_MIN_ZOOM = 10f
private const val RECENT_MIN_ZOOM = 13.5f
private const val SAVED_LABEL_ZOOM = 12.5f
private const val LABEL_SIZE = 11.5f
private const val LABEL_MAX_WIDTH = 12f
private const val LABEL_RADIAL_OFFSET = 0.9f
private const val LABEL_HALO_WIDTH = 1.45f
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
private val LABEL_ANCHORS = arrayOf(
    Property.TEXT_ANCHOR_LEFT,
    Property.TEXT_ANCHOR_RIGHT,
    Property.TEXT_ANCHOR_TOP,
    Property.TEXT_ANCHOR_BOTTOM
)
