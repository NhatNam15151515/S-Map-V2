@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.map

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.designsystem.tokens.SMapColors
import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

data class MapUiState(
    val pmtilesUri: String?,
    val isNavigating: Boolean = false,
    val location: GeoPoint? = null,
    val headingDegrees: Double? = null,
    val viewportPois: List<PoiItem> = emptyList()
)

@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod")
fun MapLibreScreen(
    uiState: MapUiState,
    onAddPlace: () -> Unit,
    onViewportChanged: (GeoBounds) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var isDarkMap by remember { mutableStateOf(false) }
    var isFollowingUser by remember { mutableStateOf(true) }
    var manualPanSequence by remember { mutableIntStateOf(0) }
    var cameraBearing by remember { mutableFloatStateOf(0f) }
    var isHeadingUp by remember { mutableStateOf(uiState.isNavigating) }
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val spacing = SMapTheme.spacing
    val motion = SMapTheme.motion
    val colors = if (isDarkMap) ColorTokens.mapOverlayDark else ColorTokens.mapOverlayLight
    val pmtilesUri = uiState.pmtilesUri?.takeIf(String::isNotBlank)
    val panThresholdPx = with(density) { spacing.md.toPx() }

    LaunchedEffect(mapView, pmtilesUri, isDarkMap, colors) {
        val currentMapView = mapView ?: return@LaunchedEffect
        if (pmtilesUri == null) {
            styleReady = false
            return@LaunchedEffect
        }
        currentMapView.getMapAsync { readyMap ->
            if (map !== readyMap) {
                readyMap.addOnCameraMoveListener { cameraBearing = readyMap.cameraPosition.bearing.toFloat() }
                readyMap.addOnCameraIdleListener {
                    val bounds = readyMap.projection.visibleRegion.latLngBounds
                    onViewportChanged(
                        GeoBounds(
                            minLat = bounds.latitudeSouth,
                            maxLat = bounds.latitudeNorth,
                            minLon = bounds.longitudeWest,
                            maxLon = bounds.longitudeEast
                        )
                    )
                }
            }
            map = readyMap
            val styleJson = OfflineMapStyle.load(context, pmtilesUri, colors, isDarkMap)
            readyMap.setStyle(Style.Builder().fromJson(styleJson)) {
                styleReady = true
                readyMap.uiSettings.isCompassEnabled = false
                MapCameraController(readyMap, motion.mapCameraMillis).recenter(
                    uiState.location ?: MapCameraDefaults.center,
                    uiState.headingDegrees,
                    isHeadingUp && uiState.location != null
                )
            }
        }
    }

    LaunchedEffect(uiState.isNavigating) {
        isHeadingUp = uiState.isNavigating
    }

    LaunchedEffect(
        uiState.isNavigating,
        uiState.location,
        uiState.headingDegrees,
        isFollowingUser,
        isHeadingUp,
        styleReady
    ) {
        val currentMap = map ?: return@LaunchedEffect
        val location = uiState.location ?: return@LaunchedEffect
        if (styleReady && isFollowingUser) {
            MapCameraController(currentMap, motion.mapCameraMillis).recenter(
                location,
                uiState.headingDegrees,
                uiState.isNavigating && isHeadingUp
            )
        }
    }

    LaunchedEffect(manualPanSequence) {
        if (!uiState.isNavigating || manualPanSequence == 0) return@LaunchedEffect
        delay(NavigationConfig.AUTO_RECENTER_SECONDS * MILLIS_PER_SECOND)
        isFollowingUser = true
    }

    DisposableEffect(lifecycleOwner) {
        val nativeMapView = MapView(context).apply { onCreate(Bundle()) }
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surface)
            .pointerInput(uiState.isNavigating, panThresholdPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var hasMoved = false
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!hasMoved && (change.position - down.position).getDistance() >= panThresholdPx) {
                            hasMoved = true
                            if (uiState.isNavigating) {
                                isFollowingUser = false
                                manualPanSequence += 1
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        if (pmtilesUri != null) {
            AndroidView(
                factory = { mapView ?: View(context) },
                modifier = Modifier.fillMaxSize(),
                update = { }
            )
        } else {
            LiquidGlassSurface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(spacing.xl),
                tone = com.smap.core.designsystem.component.LiquidGlassTone.MapOverlay
            ) {
                Text(
                    text = stringResource(R.string.map_download_required),
                    modifier = Modifier.padding(spacing.lg),
                    color = colors.content,
                    style = SMapTheme.typography.body
                )
            }
        }

        if (styleReady && uiState.viewportPois.isNotEmpty()) {
            ViewportPoiPins(map, uiState.viewportPois)
        }

        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = spacing.md, top = spacing.md, bottom = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LiquidGlassIconButton(
                onClick = {
                    isFollowingUser = true
                    manualPanSequence = 0
                    map?.let {
                        MapCameraController(it, motion.mapCameraMillis).recenter(
                            uiState.location ?: MapCameraDefaults.center,
                            uiState.headingDegrees,
                            uiState.isNavigating && isHeadingUp
                        )
                    }
                },
                contentDescription = stringResource(R.string.map_recenter),
                icon = Icons.Default.MyLocation,
                enabled = styleReady
            )
            LiquidGlassIconButton(
                onClick = { map?.animateCamera(CameraUpdateFactory.zoomIn(), motion.quickMillis) },
                contentDescription = stringResource(R.string.map_zoom_in),
                icon = Icons.Default.Add,
                enabled = styleReady
            )
            LiquidGlassIconButton(
                onClick = { map?.animateCamera(CameraUpdateFactory.zoomOut(), motion.quickMillis) },
                contentDescription = stringResource(R.string.map_zoom_out),
                icon = Icons.Default.Remove,
                enabled = styleReady
            )
            LiquidGlassIconButton(
                onClick = { isDarkMap = !isDarkMap },
                contentDescription = stringResource(R.string.map_toggle_style),
                icon = Icons.Default.Layers,
                enabled = styleReady
            )
            LiquidGlassIconButton(
                onClick = {
                    val current = map ?: return@LiquidGlassIconButton
                    val currentCamera = current.cameraPosition
                    isHeadingUp = !isHeadingUp
                    current.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder(currentCamera)
                                .bearing(if (isHeadingUp) uiState.headingDegrees ?: cameraBearing.toDouble() else 0.0)
                                .tilt(if (isHeadingUp) MapCameraDefaults.NAVIGATION_TILT else 0.0)
                                .build()
                        ),
                        motion.mapCameraMillis
                    )
                },
                contentDescription = stringResource(R.string.map_compass),
                icon = Icons.Default.Explore,
                modifier = Modifier.graphicsLayer { rotationZ = -cameraBearing },
                enabled = styleReady
            )
            LiquidGlassIconButton(
                onClick = onAddPlace,
                contentDescription = stringResource(R.string.map_add_place),
                icon = Icons.Default.AddLocationAlt,
                enabled = styleReady
            )
        }
    }
}

@Composable
private fun ViewportPoiPins(map: MapLibreMap?, pois: List<PoiItem>) {
    val currentMap = map ?: return
    pois.forEach { poi ->
        val screenPoint = currentMap.projection.toScreenLocation(LatLng(poi.point.lat, poi.point.lon))
        LiquidGlassPill(
            modifier = Modifier.offset {
                IntOffset(screenPoint.x.toInt(), screenPoint.y.toInt())
            }
        ) {
            Text(
                text = poi.name,
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.label,
                maxLines = 1
            )
        }
    }
}

private class MapCameraController(
    private val map: MapLibreMap,
    private val animationDurationMillis: Int
) {
    fun recenter(point: GeoPoint, headingDegrees: Double?, headingUp: Boolean) {
        val bearing = if (headingUp) headingDegrees ?: 0.0 else 0.0
        val tilt = if (headingUp) MapCameraDefaults.NAVIGATION_TILT else 0.0
        val zoom = if (headingUp) MapCameraDefaults.NAVIGATION_ZOOM else MapCameraDefaults.EXPLORE_ZOOM
        map.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(point.lat, point.lon))
                    .zoom(zoom)
                    .bearing(bearing)
                    .tilt(tilt)
                    .build()
            ),
            animationDurationMillis
        )
    }
}

private object MapCameraDefaults {
    val center = GeoPoint(lat = VIETNAM_CENTER_LATITUDE, lon = VIETNAM_CENTER_LONGITUDE)
    const val VIETNAM_CENTER_LATITUDE = 16.0
    const val VIETNAM_CENTER_LONGITUDE = 106.0
    const val EXPLORE_ZOOM = 5.6
    const val NAVIGATION_ZOOM = 16.0
    const val NAVIGATION_TILT = 55.0
}

internal object OfflineMapStyle {
    fun load(context: Context, pmtilesUri: String, colors: SMapColors, isDark: Boolean): String = build(
        template = context.assets.open(if (isDark) DARK_STYLE_ASSET else LIGHT_STYLE_ASSET)
            .bufferedReader()
            .use { it.readText() },
        pmtilesUri = pmtilesUri,
        colors = colors,
        isDark = isDark
    )

    fun build(template: String, pmtilesUri: String, colors: SMapColors, isDark: Boolean): String {
        val root = JSONObject(template)
        root.put("name", if (isDark) DARK_STYLE_NAME else LIGHT_STYLE_NAME)
        root.remove("glyphs")
        root.remove("font-faces")

        val source = root.getJSONObject("sources").getJSONObject(OFFLINE_SOURCE_ID)
        source.put("url", PMTILES_PROTOCOL_PREFIX + pmtilesUri)

        val layers = root.getJSONArray("layers")
        for (index in layers.length() - 1 downTo 0) {
            if (layers.getJSONObject(index).optString("type") == SYMBOL_LAYER_TYPE) layers.remove(index)
        }

        val replacements = mapOf(
            "__MAP_BACKGROUND__" to colors.surface,
            "__LAND_WOOD__" to colors.glassSurface,
            "__LAND_GRASS__" to colors.glassFallback,
            "__LAND_SCRUB__" to colors.glassSurface,
            "__LAND_WETLAND__" to colors.glassFallback,
            "__LAND_DEFAULT__" to colors.surface,
            "__LAND_RESIDENTIAL__" to colors.glassFallback,
            "__LAND_COMMERCIAL__" to colors.glassSurface,
            "__LAND_INDUSTRIAL__" to colors.glassFallback,
            "__LAND_CEMETERY__" to colors.glassSurface,
            "__LAND_MILITARY__" to colors.glassFallback,
            "__LANDUSE_DEFAULT__" to colors.glassSurface,
            "__PARK_FILL__" to colors.glassSurface,
            "__PARK_OUTLINE__" to colors.mutedContent,
            "__WATER_FILL__" to colors.primary,
            "__WATER_OUTLINE__" to colors.primary,
            "__WATERWAY_LINE__" to colors.primary,
            "__BOUNDARY_LINE__" to colors.mutedContent,
            "__AEROWAY_FILL__" to colors.glassSurface,
            "__AEROWAY_LINE__" to colors.mutedContent,
            "__BUILDING_FILL__" to colors.glassFallback,
            "__BUILDING_OUTLINE__" to colors.mutedContent,
            "__ROAD_CASING__" to colors.mutedContent,
            "__ROAD_SURFACE__" to colors.surface,
            "__LABEL_PRIMARY__" to colors.content,
            "__LABEL_SECONDARY__" to colors.mutedContent,
            "__LABEL_WATER__" to colors.content,
            "__LABEL_HALO__" to colors.surface,
            "__PLACE_DOT__" to colors.primary,
            "__PLACE_STROKE__" to colors.surface,
            "__HOUSE_NUMBER_DOT__" to colors.content
        ).mapValues { (_, color) -> color.toStyleHex() }

        var json = root.toString()
        replacements.forEach { (token, value) -> json = json.replace(token, value) }
        json = json.replace(QUOTED_ROAD_CASING_OPACITY, ROAD_CASING_OPACITY)
            .replace(QUOTED_ROAD_SURFACE_OPACITY, ROAD_SURFACE_OPACITY)
        return json
    }

    private fun Color.toStyleHex(): String = String.format(
        Locale.ROOT,
        HEX_COLOR_FORMAT,
        toArgb() and RGB_CHANNEL_MASK
    )

    private const val DARK_STYLE_ASSET = "map/dark-style.json"
    private const val LIGHT_STYLE_ASSET = "map/light-style.json"
    private const val OFFLINE_SOURCE_ID = "smap-vietnam"
    private const val PMTILES_PROTOCOL_PREFIX = "pmtiles://"
    private const val SYMBOL_LAYER_TYPE = "symbol"
    private const val DARK_STYLE_NAME = "S-Map Offline Dark"
    private const val LIGHT_STYLE_NAME = "S-Map Offline Light"
    private const val QUOTED_ROAD_CASING_OPACITY = "\"__ROAD_CASING_OPACITY__\""
    private const val QUOTED_ROAD_SURFACE_OPACITY = "\"__ROAD_SURFACE_OPACITY__\""
    private const val ROAD_CASING_OPACITY = "0.78"
    private const val ROAD_SURFACE_OPACITY = "0.92"
    private const val HEX_COLOR_FORMAT = "#%06X"
    private const val RGB_CHANNEL_MASK = 0xFFFFFF
}

private const val MILLIS_PER_SECOND = 1_000L

@Preview(name = "Map overlay light", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
fun MapOverlayLightPreview() {
    MapOverlayPreview(isDark = false)
}

@Preview(name = "Map overlay dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun MapOverlayDarkPreview() {
    MapOverlayPreview(isDark = true)
}

@Composable
private fun MapOverlayPreview(isDark: Boolean) {
    SMapTheme(darkTheme = isDark, mapOverlay = true) {
        val colors = SMapTheme.colors
        val spacing = SMapTheme.spacing
        val glass = SMapTheme.glass
        Box(Modifier.fillMaxSize().background(colors.surface)) {
            Canvas(Modifier.fillMaxSize()) {
                drawLine(
                    color = colors.glassSurface,
                    start = Offset.Zero,
                    end = Offset(size.width, size.height * MapPreviewGeometry.ROAD_END_Y_RATIO),
                    strokeWidth = spacing.xl.toPx()
                )
                drawLine(
                    color = colors.mutedContent.copy(alpha = glass.specularBottomRightAlpha),
                    start = Offset(size.width * MapPreviewGeometry.CROSSING_START_X_RATIO, size.height),
                    end = Offset(size.width * MapPreviewGeometry.CROSSING_END_X_RATIO, 0f),
                    strokeWidth = spacing.sm.toPx()
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LiquidGlassIconButton({}, stringResource(R.string.map_recenter), Icons.Default.MyLocation)
                LiquidGlassIconButton({}, stringResource(R.string.map_zoom_in), Icons.Default.Add)
                LiquidGlassIconButton({}, stringResource(R.string.map_zoom_out), Icons.Default.Remove)
                LiquidGlassIconButton({}, stringResource(R.string.map_toggle_style), Icons.Default.Layers)
                LiquidGlassIconButton({}, stringResource(R.string.map_compass), Icons.Default.Explore)
                LiquidGlassIconButton({}, stringResource(R.string.map_add_place), Icons.Default.AddLocationAlt)
            }
        }
    }
}

private object MapPreviewGeometry {
    const val ROAD_END_Y_RATIO = 0.74f
    const val CROSSING_START_X_RATIO = 0.12f
    const val CROSSING_END_X_RATIO = 0.83f
}
