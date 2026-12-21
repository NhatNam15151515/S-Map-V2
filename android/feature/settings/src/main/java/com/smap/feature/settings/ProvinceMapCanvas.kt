@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import android.content.Context
import android.os.Bundle
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smap.core.data.manifest.RemoteProvincePack
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.designsystem.tokens.ProvinceMapPalette
import com.smap.core.domain.model.GeoPoint
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

private const val MAP_ASPECT_RATIO = 0.68f
private const val BOUNDS_SIZE = 4
private const val MIN_RING_POINTS = 3
private const val MIN_LON_INDEX = 0
private const val MIN_LAT_INDEX = 1
private const val MAX_LON_INDEX = 2
private const val MAX_LAT_INDEX = 3

private const val POLYGON_SOURCE_ID = "province-polygons-source"
private const val LABEL_SOURCE_ID = "province-labels-source"
private const val FILL_LAYER_ID = "province-fill-layer"
private const val OUTLINE_LAYER_ID = "province-outline-layer"
private const val INSTALLED_LAYER_ID = "province-installed-layer"
private const val LABEL_LAYER_ID = "province-label-layer"

private const val PROP_CODE = "province_code"
private const val PROP_DOWNLOADABLE = "downloadable"
private const val PROP_FILL_COLOR = "fill_color"
private const val PROP_STROKE_COLOR = "stroke_color"
private const val PROP_FILL_OPACITY = "fill_opacity"
private const val PROP_LABEL = "label"
private const val PROP_INSTALLED = "installed"

private const val LABEL_MIN_ZOOM = 6.0f
private const val LABEL_TEXT_SIZE = 12.5f
private const val LABEL_HALO_WIDTH = 1.6f
private const val OUTLINE_WIDTH_PX = 1.4f
private const val INSTALLED_DOT_RADIUS = 5.0f
private const val FILL_OPACITY_DEFAULT = 0.36
private const val FILL_OPACITY_SELECTED = 0.62
private const val FIT_ANIMATION_MS = 450
private const val BYTES_PER_MEGABYTE = 1_048_576.0
private const val MAP_MAX_ZOOM = 12.0
private const val MAP_MIN_ZOOM = 4.0
private const val RGB_MASK = 0xFFFFFF
private const val FONT_STACK = "Noto Sans Regular"
private const val LABEL_OFFSET_Y = 0.45f

private const val OPENFREEMAP_LIGHT_STYLE_URL = "https://tiles.openfreemap.org/styles/positron"
private const val OPENFREEMAP_DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"

@Composable
@Suppress("LongMethod", "LongParameterList", "CyclomaticComplexMethod")
internal fun ProvinceMapCanvas(
    provinces: List<ProvinceBoundary>,
    manifest: Map<String, RemoteProvincePack> = emptyMap(),
    selectedCode: String?,
    focusedCode: String?,
    installed: Set<String>,
    onProvinceSelected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val isDark = SMapTheme.colors.surface == ColorTokens.dark.surface ||
        SMapTheme.colors.surface == ColorTokens.mapOverlayDark.surface
    val palette = if (isDark) ColorTokens.provinceMapDark else ColorTokens.provinceMapLight
    val labelTextColor = SMapTheme.colors.content
    val labelHaloColor = SMapTheme.colors.surface
    val fitPaddingPx = with(density) { SMapTheme.spacing.md.roundToPx() }
    val sizeTemplate = context.getString(R.string.province_size_mb)
    val unknownSize = context.getString(R.string.province_size_unknown)

    var mapView by remember { mutableStateOf<MapView?>(null) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }
    var initialFitDone by remember { mutableStateOf(false) }
    val latestProvinces by rememberUpdatedState(provinces)
    val latestOnSelected by rememberUpdatedState(onProvinceSelected)

    DisposableEffect(lifecycleOwner) {
        val options = MapLibreMapOptions.createFromAttributes(context)
        val nativeMapView = NestedScrollMapView(context, options).apply { onCreate(Bundle()) }
        mapView = nativeMapView
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> nativeMapView.onStart()
                Lifecycle.Event.ON_RESUME -> nativeMapView.onResume()
                Lifecycle.Event.ON_PAUSE -> nativeMapView.onPause()
                Lifecycle.Event.ON_STOP -> nativeMapView.onStop()
                Lifecycle.Event.ON_DESTROY -> nativeMapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (!nativeMapView.isDestroyed) nativeMapView.onDestroy()
            mapView = null
            map = null
            styleReady = false
        }
    }

    LaunchedEffect(mapView, isDark, palette) {
        val currentMapView = mapView ?: return@LaunchedEffect
        currentMapView.getMapAsync { readyMap ->
            if (map !== readyMap) {
                readyMap.setMinZoomPreference(MAP_MIN_ZOOM)
                readyMap.setMaxZoomPreference(MAP_MAX_ZOOM)
                readyMap.uiSettings.isCompassEnabled = false
                readyMap.uiSettings.isRotateGesturesEnabled = false
                readyMap.uiSettings.isTiltGesturesEnabled = false
                readyMap.addOnMapClickListener { latLng ->
                    val screenPoint = readyMap.projection.toScreenLocation(latLng)
                    val feature = readyMap.queryRenderedFeatures(screenPoint, FILL_LAYER_ID).firstOrNull()
                    val code = feature?.getStringProperty(PROP_CODE)
                    val downloadable = feature?.getBooleanProperty(PROP_DOWNLOADABLE) == true
                    if (downloadable && code != null) {
                        latestOnSelected(code)
                        true
                    } else {
                        val geo = GeoPoint(latLng.latitude, latLng.longitude)
                        val hit = latestProvinces.firstOrNull { it.downloadable && it.containsPoint(geo) }
                        if (hit != null) {
                            latestOnSelected(hit.code)
                            true
                        } else {
                            false
                        }
                    }
                }
            }
            map = readyMap
            styleReady = false
            val styleUrl = if (isDark) OPENFREEMAP_DARK_STYLE_URL else OPENFREEMAP_LIGHT_STYLE_URL
            readyMap.setStyle(Style.Builder().fromUri(styleUrl)) { style ->
                installProvinceLayers(style, palette, labelTextColor, labelHaloColor)
                styleReady = true
            }
        }
    }

    LaunchedEffect(styleReady, provinces, manifest, selectedCode, focusedCode, installed, palette) {
        if (!styleReady) return@LaunchedEffect
        val style = map?.style ?: return@LaunchedEffect
        val polygonJson = buildProvincePolygonsGeoJson(provinces, selectedCode, focusedCode, palette)
        val labelJson = buildProvinceLabelsGeoJson(provinces, manifest, installed, sizeTemplate, unknownSize)
        style.getSourceAs<GeoJsonSource>(POLYGON_SOURCE_ID)?.setGeoJson(polygonJson)
        style.getSourceAs<GeoJsonSource>(LABEL_SOURCE_ID)?.setGeoJson(labelJson)
    }

    LaunchedEffect(styleReady, provinces, focusedCode) {
        val currentMap = map ?: return@LaunchedEffect
        if (!styleReady || provinces.isEmpty()) return@LaunchedEffect
        if (!initialFitDone || focusedCode != null) {
            val bounds = projectionBounds(provinces, focusedCode)
            val latLngBounds = LatLngBounds.from(
                bounds[MAX_LAT_INDEX],
                bounds[MAX_LON_INDEX],
                bounds[MIN_LAT_INDEX],
                bounds[MIN_LON_INDEX]
            )
            val update = CameraUpdateFactory.newLatLngBounds(latLngBounds, fitPaddingPx)
            if (initialFitDone) {
                currentMap.animateCamera(update, FIT_ANIMATION_MS)
            } else {
                currentMap.moveCamera(update)
                initialFitDone = true
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(MAP_ASPECT_RATIO)
            .clip(SMapTheme.radius.card)
    ) {
        val nativeView = mapView
        if (nativeView != null) {
            AndroidView(
                factory = { nativeView },
                modifier = Modifier.matchParentSize(),
                update = { }
            )
        }
    }
}

private fun installProvinceLayers(
    style: Style,
    palette: ProvinceMapPalette,
    labelTextColor: Color,
    labelHaloColor: Color
) {
    val emptyCollection = """{"type":"FeatureCollection","features":[]}"""
    style.addSource(GeoJsonSource(POLYGON_SOURCE_ID, emptyCollection))
    style.addSource(GeoJsonSource(LABEL_SOURCE_ID, emptyCollection))

    style.addLayer(
        FillLayer(FILL_LAYER_ID, POLYGON_SOURCE_ID).withProperties(
            PropertyFactory.fillColor(Expression.toColor(Expression.get(PROP_FILL_COLOR))),
            PropertyFactory.fillOpacity(Expression.get(PROP_FILL_OPACITY))
        )
    )
    style.addLayer(
        LineLayer(OUTLINE_LAYER_ID, POLYGON_SOURCE_ID).withProperties(
            PropertyFactory.lineColor(Expression.toColor(Expression.get(PROP_STROKE_COLOR))),
            PropertyFactory.lineWidth(OUTLINE_WIDTH_PX)
        )
    )
    style.addLayer(
        CircleLayer(INSTALLED_LAYER_ID, LABEL_SOURCE_ID)
            .withFilter(Expression.eq(Expression.get(PROP_INSTALLED), Expression.literal(true)))
            .withProperties(
                PropertyFactory.circleColor(palette.downloadedMarker.toArgb()),
                PropertyFactory.circleRadius(INSTALLED_DOT_RADIUS),
                PropertyFactory.circleStrokeColor(labelHaloColor.toArgb()),
                PropertyFactory.circleStrokeWidth(OUTLINE_WIDTH_PX)
            )
    )
    style.addLayer(
        SymbolLayer(LABEL_LAYER_ID, LABEL_SOURCE_ID).apply {
            minZoom = LABEL_MIN_ZOOM
            setProperties(
                PropertyFactory.textField(Expression.get(PROP_LABEL)),
                PropertyFactory.textFont(arrayOf(FONT_STACK)),
                PropertyFactory.textSize(LABEL_TEXT_SIZE),
                PropertyFactory.textColor(labelTextColor.toArgb()),
                PropertyFactory.textHaloColor(labelHaloColor.toArgb()),
                PropertyFactory.textHaloWidth(LABEL_HALO_WIDTH),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOffset(arrayOf(0f, LABEL_OFFSET_Y)),
                PropertyFactory.textAllowOverlap(false)
            )
        }
    )
}

internal fun buildProvinceBaseStyleUrl(isDark: Boolean): String = if (isDark) {
    OPENFREEMAP_DARK_STYLE_URL
} else {
    OPENFREEMAP_LIGHT_STYLE_URL
}

private fun buildProvincePolygonsGeoJson(
    provinces: List<ProvinceBoundary>,
    selectedCode: String?,
    focusedCode: String?,
    palette: ProvinceMapPalette
): String {
    val features = JSONArray()
    provinces.forEach { province ->
        val selected = province.code == selectedCode || province.code == focusedCode
        val properties = JSONObject()
            .put(PROP_CODE, province.code)
            .put(PROP_DOWNLOADABLE, province.downloadable)
            .put(PROP_FILL_COLOR, palette.fill(province.colorSlot, selected).toHexRgb())
            .put(PROP_STROKE_COLOR, palette.stroke(province.colorSlot, selected).toHexRgb())
            .put(PROP_FILL_OPACITY, if (selected) FILL_OPACITY_SELECTED else FILL_OPACITY_DEFAULT)
        val geometry = JSONObject()
            .put("type", "MultiPolygon")
            .put("coordinates", province.polygons.toMultiPolygonJson())
        features.put(
            JSONObject()
                .put("type", "Feature")
                .put("properties", properties)
                .put("geometry", geometry)
        )
    }
    return JSONObject()
        .put("type", "FeatureCollection")
        .put("features", features)
        .toString()
}

internal fun buildProvinceLabelsGeoJson(
    provinces: List<ProvinceBoundary>,
    manifest: Map<String, RemoteProvincePack>,
    installed: Set<String>,
    sizeTemplate: String,
    unknownSize: String
): String {
    val features = JSONArray()
    provinces.filter(ProvinceBoundary::downloadable).forEach { province ->
        val pack = manifest[province.code]
        val totalBytes = pack?.let { (it.basePack?.sizeBytes ?: 0L) + (it.overlayPack?.sizeBytes ?: 0L) }
            ?.takeIf { it > 0L }
        val sizeText = totalBytes?.let {
            String.format(Locale.getDefault(), sizeTemplate, it / BYTES_PER_MEGABYTE)
        } ?: unknownSize
        val label = "${province.name}\n$sizeText"
        val properties = JSONObject()
            .put(PROP_CODE, province.code)
            .put(PROP_LABEL, label)
            .put(PROP_INSTALLED, province.code in installed)
        val geometry = JSONObject()
            .put("type", "Point")
            .put("coordinates", JSONArray().put(province.center.lon).put(province.center.lat))
        features.put(
            JSONObject()
                .put("type", "Feature")
                .put("properties", properties)
                .put("geometry", geometry)
        )
    }
    return JSONObject()
        .put("type", "FeatureCollection")
        .put("features", features)
        .toString()
}

private fun List<List<List<GeoPoint>>>.toMultiPolygonJson(): JSONArray = JSONArray().apply {
    forEach { polygon ->
        put(
            JSONArray().apply {
                polygon.forEach { ring ->
                    put(
                        JSONArray().apply {
                            ring.forEach { point ->
                                put(JSONArray().put(point.lon).put(point.lat))
                            }
                        }
                    )
                }
            }
        )
    }
}

private fun Color.toHexRgb(): String = String.format(Locale.US, "#%06X", toArgb() and RGB_MASK)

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

private class NestedScrollMapView(
    context: Context,
    options: MapLibreMapOptions
) : MapView(context, options) {
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_MOVE -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return super.dispatchTouchEvent(ev)
    }
}
