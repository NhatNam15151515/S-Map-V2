@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.map

import android.content.Context
import android.content.res.Configuration
import android.graphics.PointF
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.designsystem.tokens.SMapColors
import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiItem
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.PropertyFactory

data class MapUiState(
    val pmtilesUri: String?,
    val isNavigating: Boolean = false,
    val location: GeoPoint? = null,
    val headingDegrees: Double? = null,
    val recenterRequest: Int = 0,
    val viewportPois: List<PoiItem> = emptyList(),
    val fitSearchResults: Boolean = false,
    val initialCenter: GeoPoint? = null,
    val focus: GeoPoint? = null,
    val puck: GeoPoint? = null,
    val line: List<GeoPoint> = emptyList(),
    val routeLines: List<MapRouteLine> = emptyList(),
    val routePreviewActive: Boolean = false,
    val routeFitRequest: Int = 0,
    val drawing: Boolean = false,
    val drawingInputPaused: Boolean = false,
    val sketch: List<GeoPoint> = emptyList(),
    val replay: Boolean = false,
    val destinationPin: GeoPoint? = null,
    val stopPins: List<GeoPoint> = emptyList(),
    val savedCamera: SavedCameraState? = null,
    val initialDarkMap: Boolean? = null,
    val searchResultsActive: Boolean = false
)

@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod", "LongParameterList")
fun MapLibreScreen(
    uiState: MapUiState,
    onAddPlace: (GeoPoint) -> Unit,
    onMapTap: (GeoPoint, MapFeatureHint?) -> Unit = { _, _ -> },
    onPoiSelected: (PoiItem) -> Unit = {},
    onEmptySearchMapTap: () -> Unit = {},
    onCenter: (GeoPoint?) -> Unit = {},
    centerRequest: Int = 0,
    onCenterPicked: (GeoPoint) -> Unit = {},
    onSketchPoint: (GeoPoint) -> Unit = {},
    onViewportChanged: (GeoBounds) -> Unit = {},
    onSearchResultsFitted: () -> Unit = {},
    onCameraSaved: (SavedCameraState) -> Unit = {},
    onDarkMapChanged: (Boolean) -> Unit = {},
    onActiveNavSearch: () -> Unit = {},
    onMapInteraction: () -> Unit = {},
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    simulatedLocation: Boolean = false,
    onLocationReady: () -> Unit = {}
) {
    val theme = SMapTheme.colors
    val dark = theme == ColorTokens.mapOverlayDark || theme == ColorTokens.dark
    var isDarkMap by remember(dark, uiState.initialDarkMap) { mutableStateOf(uiState.initialDarkMap ?: dark) }
    var isFollowingUser by remember { mutableStateOf(uiState.savedCamera?.isFollowingUser ?: true) }
    var locationRecenterPending by remember { mutableStateOf(false) }
    var manualPanSequence by remember { mutableIntStateOf(0) }
    var cameraBearing by remember { mutableFloatStateOf(uiState.savedCamera?.bearing?.toFloat() ?: 0f) }
    var isHeadingUp by remember { mutableStateOf(uiState.isNavigating) }
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val spacing = SMapTheme.spacing
    val haloAlpha = SMapTheme.glass.edgeDepthAlpha
    val motion = SMapTheme.motion
    val colors = if (isDarkMap) ColorTokens.mapOverlayDark else ColorTokens.mapOverlayLight
    val pmtilesUri = uiState.pmtilesUri?.takeIf(String::isNotBlank)
    var positioned by remember(mapView, pmtilesUri) { mutableStateOf(false) }
    var cameraRestored by remember(mapView, pmtilesUri) { mutableStateOf(false) }
    val panThresholdPx = with(density) { spacing.md.toPx() }
    val searchPinHitRadiusPx = with(density) { NavigationConfig.SEARCH_RESULT_PIN_HIT_RADIUS_DP.dp.toPx() }
    val pinCenterOffsetPx = with(density) { (spacing.xxl / 2f).toPx() }
    val tapGuard = remember(mapView) { MapTapGestureGuard() }
    val routePalette = if (isDarkMap) ColorTokens.routeLineDark else ColorTokens.routeLineLight
    val routeLineTokens = SMapTheme.routeLines
    val renderedRouteLines = when {
        uiState.routeLines.isNotEmpty() -> uiState.routeLines
        uiState.line.size >= MIN_ROUTE_LINE_POINTS && (uiState.drawing || uiState.isNavigating || uiState.replay) -> {
            listOf(MapRouteLine(uiState.line, selected = true))
        }
        else -> emptyList()
    }
    val routeGeometry = renderedRouteLines.map(MapRouteLine::points)

    val drawing by rememberUpdatedState(uiState.drawing)
    val drawingInputPaused by rememberUpdatedState(uiState.drawingInputPaused)
    val isMapBusy = uiState.drawing || uiState.isNavigating || uiState.routePreviewActive
    val latestSearchResultsActive by rememberUpdatedState(uiState.searchResultsActive)
    val latestViewportPois by rememberUpdatedState(uiState.viewportPois)
    val latestOnPoiSelected by rememberUpdatedState(onPoiSelected)
    val latestOnEmptySearchMapTap by rememberUpdatedState(onEmptySearchMapTap)
    val latestCanTapMap by rememberUpdatedState(!isMapBusy && !uiState.replay && !uiState.searchResultsActive)
    val latestOnMapTap by rememberUpdatedState(onMapTap)
    val append by rememberUpdatedState(onSketchPoint)
    val addPlace by rememberUpdatedState(onAddPlace)
    val latestOnCameraSaved by rememberUpdatedState(onCameraSaved)
    val latestOnMapInteraction by rememberUpdatedState(onMapInteraction)
    val latestOnSearchResultsFitted by rememberUpdatedState(onSearchResultsFitted)
    val latestIsFollowing by rememberUpdatedState(isFollowingUser)
    val latestCameraRestored by rememberUpdatedState(cameraRestored)
    var cameraFrame by remember { mutableIntStateOf(0) }
    LaunchedEffect(positioned, uiState.initialCenter, uiState.savedCamera) {
        if (!positioned || cameraRestored) return@LaunchedEffect
        val saved = uiState.savedCamera
        val currentMap = map ?: return@LaunchedEffect
        val canRestoreSaved = !uiState.isNavigating && !uiState.fitSearchResults
        if (saved != null && canRestoreSaved) {
            currentMap.moveCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(saved.target.lat, saved.target.lon))
                        .zoom(saved.zoom)
                        .bearing(saved.bearing)
                        .tilt(saved.tilt)
                        .build()
                )
            )
            cameraRestored = true
        } else if (uiState.initialCenter != null && isFollowingUser && uiState.focus == null) {
            val target = LatLng(uiState.initialCenter.lat, uiState.initialCenter.lon)
            currentMap.moveCamera(CameraUpdateFactory.newLatLngZoom(target, NavigationConfig.HOME_DEFAULT_ZOOM))
            cameraRestored = true
        }
    }

    LaunchedEffect(positioned, centerRequest) {
        if (!positioned || centerRequest == 0) return@LaunchedEffect
        val currentMap = map ?: return@LaunchedEffect
        val currentMapView = mapView ?: return@LaunchedEffect
        val target = currentMap.projection.fromScreenLocation(
            PointF(currentMapView.width / 2f, currentMapView.height / 2f)
        )
        onCenterPicked(GeoPoint(target.latitude, target.longitude))
    }
    LaunchedEffect(positioned, uiState.focus) {
        val point = uiState.focus ?: return@LaunchedEffect
        val currentMap = map ?: return@LaunchedEffect
        if (positioned) {
            isFollowingUser = false
            cameraRestored = true
            val targetZoom = maxOf(currentMap.cameraPosition.zoom, NavigationConfig.NAVIGATION_ZOOM)
            currentMap.animateCamera(
                CameraUpdateFactory.newLatLngZoom(LatLng(point.lat, point.lon), targetZoom),
                motion.mapCameraMillis
            )
        }
    }

    LaunchedEffect(mapView, pmtilesUri, isDarkMap, colors, uiState.replay) {
        val currentMapView = mapView ?: return@LaunchedEffect
        if (pmtilesUri == null && !uiState.replay) {
            styleReady = false
            return@LaunchedEffect
        }
        currentMapView.getMapAsync { readyMap ->
            if (map !== readyMap) {
                readyMap.addOnCameraMoveListener {
                    cameraBearing = readyMap.cameraPosition.bearing.toFloat()
                    cameraFrame++
                }
                readyMap.addOnCameraMoveStartedListener { reason ->
                    tapGuard.onCameraMoveStarted(
                        reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE
                    )
                    onCenter(null)
                }
                readyMap.addOnCameraIdleListener {
                    tapGuard.onCameraIdle(SystemClock.elapsedRealtime())
                    val cam = readyMap.cameraPosition
                    val target = cam.target
                    onCenter(target?.let { GeoPoint(it.latitude, it.longitude) })
                    if (latestCameraRestored && target != null) {
                        latestOnCameraSaved(
                            SavedCameraState(
                                target = GeoPoint(target.latitude, target.longitude),
                                zoom = cam.zoom,
                                bearing = cam.bearing,
                                tilt = cam.tilt,
                                isFollowingUser = latestIsFollowing
                            )
                        )
                    }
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
                readyMap.addOnMapClickListener { point ->
                    latestOnMapInteraction()
                    val tapped = GeoPoint(point.latitude, point.longitude)
                    when {
                        drawing && !drawingInputPaused -> {
                            append(tapped)
                            true
                        }
                        !tapGuard.shouldAcceptTap(SystemClock.elapsedRealtime()) -> false
                        latestSearchResultsActive -> {
                            val screenPoint = readyMap.projection.toScreenLocation(point)
                            val projected = latestViewportPois.map { poi ->
                                val pixel = readyMap.projection.toScreenLocation(LatLng(poi.point.lat, poi.point.lon))
                                ProjectedPoiPin(poi, pixel.x, pixel.y - pinCenterOffsetPx)
                            }
                            val hit = findNearestResultPoi(
                                tapX = screenPoint.x,
                                tapY = screenPoint.y,
                                pins = projected,
                                hitRadiusPx = searchPinHitRadiusPx
                            )
                            if (hit != null) latestOnPoiSelected(hit) else latestOnEmptySearchMapTap()
                            true
                        }
                        latestCanTapMap -> {
                            val screenPoint = readyMap.projection.toScreenLocation(point)
                            val hint = queryMapFeatureHint(readyMap, screenPoint, panThresholdPx, tapped)
                            latestOnMapTap(tapped, hint)
                            true
                        }
                        else -> false
                    }
                }
                readyMap.addOnMapLongClickListener { point ->
                    val allowLongPress = !drawingInputPaused &&
                        latestCanTapMap &&
                        tapGuard.shouldAcceptTap(SystemClock.elapsedRealtime())
                    if (allowLongPress) addPlace(GeoPoint(point.latitude, point.longitude))
                    allowLongPress
                }
            }
            map = readyMap
            styleReady = false
            val styleBuilder = if (pmtilesUri != null) {
                Style.Builder().fromJson(OfflineMapStyle.load(context, pmtilesUri, colors, isDarkMap))
            } else {
                Style.Builder().fromUri(if (isDarkMap) OPENFREEMAP_DARK_STYLE_URL else OPENFREEMAP_LIGHT_STYLE_URL)
            }
            readyMap.setStyle(styleBuilder) {
                if (pmtilesUri == null) applyOnlineBuildingStyle(it, isDarkMap)
                RouteLineLayers.install(it, routePalette, routeLineTokens)
                styleReady = true
                readyMap.uiSettings.isCompassEnabled = false
                positioned = true
            }
        }
    }

    LaunchedEffect(positioned, uiState.fitSearchResults, uiState.viewportPois) {
        if (positioned && uiState.fitSearchResults && uiState.viewportPois.isNotEmpty()) {
            val currentMap = map ?: return@LaunchedEffect
            val height = mapView?.height?.takeIf { it > 0 } ?: return@LaunchedEffect
            isFollowingUser = false
            val points = uiState.viewportPois.map { LatLng(it.point.lat, it.point.lon) }.distinct()
            val inset = with(density) { spacing.iconButtonSize.roundToPx() }
            val camera = if (points.size == 1) {
                CameraUpdateFactory.newLatLngZoom(points.first(), MapCameraDefaults.NAVIGATION_ZOOM)
            } else {
                CameraUpdateFactory.newLatLngBounds(
                    LatLngBounds.Builder().includes(points).build(),
                    inset,
                    minOf(inset * SEARCH_TOP_ROWS, height / SEARCH_TOP_ROWS),
                    inset,
                    height / 2
                )
            }
            currentMap.animateCamera(camera, motion.mapCameraMillis)
            latestOnSearchResultsFitted()
        }
    }

    LaunchedEffect(styleReady, renderedRouteLines) {
        if (!styleReady) return@LaunchedEffect
        map?.style?.let { RouteLineLayers.update(it, renderedRouteLines) }
    }

    var lastFittedRouteRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(positioned, uiState.routePreviewActive, uiState.routeFitRequest, routeGeometry) {
        if (!positioned || !uiState.routePreviewActive || uiState.routeFitRequest == 0) return@LaunchedEffect
        if (uiState.routeFitRequest <= lastFittedRouteRequest) return@LaunchedEffect
        val points = routeGeometry.flatten().map { LatLng(it.lat, it.lon) }.distinct()
        if (points.size >= MIN_ROUTE_LINE_POINTS) {
            lastFittedRouteRequest = uiState.routeFitRequest
            val bounds = LatLngBounds.Builder().includes(points).build()
            val edgePadding = with(density) { spacing.lg.roundToPx() }
            val bottomPadding = with(density) { routeLineTokens.previewBottomInset.roundToPx() }
            map?.animateCamera(
                CameraUpdateFactory.newLatLngBounds(bounds, edgePadding, edgePadding, edgePadding, bottomPadding),
                motion.mapCameraMillis
            )
        }
    }

    LaunchedEffect(uiState.routePreviewActive) {
        if (uiState.routePreviewActive) isFollowingUser = false
    }

    LaunchedEffect(styleReady, uiState.replay, uiState.line, uiState.destinationPin, uiState.puck) {
        if (!styleReady || !uiState.replay) return@LaunchedEffect
        val currentMap = map ?: return@LaunchedEffect
        val width = mapView?.width ?: 0
        val height = mapView?.height ?: 0
        val desiredPad = with(density) { spacing.xl.roundToPx() }
        val target = resolveMiniMapCameraTarget(
            linePoints = uiState.line,
            primaryPoint = uiState.destinationPin,
            secondaryPoint = uiState.puck,
            viewportWidthPx = width,
            viewportHeightPx = height,
            desiredPaddingPx = desiredPad
        ) ?: return@LaunchedEffect
        when (target) {
            is MiniMapCameraTarget.CenterZoom -> currentMap.moveCamera(
                CameraUpdateFactory.newLatLngZoom(
                    LatLng(target.center.lat, target.center.lon),
                    target.zoom
                )
            )
            is MiniMapCameraTarget.FitBounds -> {
                val bounds = LatLngBounds.Builder()
                    .includes(target.points.map { LatLng(it.lat, it.lon) })
                    .build()
                val pad = target.paddingPx
                val fit = currentMap.getCameraForLatLngBounds(bounds, intArrayOf(pad, pad, pad, pad))
                if (fit != null) {
                    currentMap.moveCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder(fit).zoom(clampMiniMapZoom(fit.zoom, target.maxZoom)).build()
                        )
                    )
                } else {
                    currentMap.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad))
                }
            }
        }
    }

    LaunchedEffect(uiState.isNavigating) {
        isHeadingUp = uiState.isNavigating
        if (uiState.isNavigating) isFollowingUser = true
    }

    val recenterOnLocation: () -> Unit = {
        onLocationReady()
        locationRecenterPending = true
    }
    val requestLocation = rememberLocationButtonAction(recenterOnLocation)
    LaunchedEffect(locationRecenterPending, styleReady, map, uiState.location) {
        if (!locationRecenterPending || !styleReady) return@LaunchedEffect
        val fix = uiState.location ?: return@LaunchedEffect
        val currentMap = map ?: return@LaunchedEffect
        locationRecenterPending = false
        isFollowingUser = true
        manualPanSequence = 0
        MapCameraController(currentMap, motion.mapCameraMillis).recenter(
            fix,
            uiState.headingDegrees,
            uiState.isNavigating && isHeadingUp
        )
    }

    LaunchedEffect(uiState.recenterRequest) {
        if (uiState.recenterRequest > 0 && uiState.isNavigating) {
            isFollowingUser = true
            isHeadingUp = true
            val location = uiState.location ?: return@LaunchedEffect
            map?.let { currentMap ->
                MapCameraController(currentMap, motion.mapCameraMillis).recenter(location, uiState.headingDegrees, true)
            }
        }
    }

    LaunchedEffect(
        uiState.isNavigating,
        uiState.location,
        uiState.headingDegrees,
        isFollowingUser,
        positioned
    ) {
        val currentMap = map ?: return@LaunchedEffect
        val location = uiState.location ?: return@LaunchedEffect
        if (!uiState.isNavigating && uiState.savedCamera != null) return@LaunchedEffect
        if (!uiState.isNavigating && uiState.initialCenter != null) return@LaunchedEffect
        if (!uiState.isNavigating && drawing) return@LaunchedEffect
        if (!uiState.isNavigating && (uiState.focus != null || uiState.fitSearchResults)) return@LaunchedEffect
        if (!uiState.isNavigating && uiState.routePreviewActive) return@LaunchedEffect
        if (positioned && isFollowingUser) {
            cameraRestored = true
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

    val captureBackdrop = hazeState != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
    DisposableEffect(lifecycleOwner, captureBackdrop) {
        val options = MapLibreMapOptions.createFromAttributes(context).textureMode(captureBackdrop)
        val nativeMapView = if (uiState.replay) {
            NestedScrollMapView(context, options)
        } else {
            MapView(context, options)
        }.apply { onCreate(Bundle()) }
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
            .background(theme.surface)
            .pointerInput(uiState.isNavigating, panThresholdPx, tapGuard) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    tapGuard.onPointerDown()
                    var hasMoved = false
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.size > 1) tapGuard.onMultiTouchOrDrag()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val distance = (change.position - down.position).getDistance()
                        if (distance >= touchSlop) tapGuard.onMultiTouchOrDrag()
                        if (!hasMoved && distance >= panThresholdPx) {
                            hasMoved = true
                            isFollowingUser = false
                            latestOnMapInteraction()
                            if (uiState.isNavigating) {
                                manualPanSequence += 1
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    tapGuard.onPointerUp(SystemClock.elapsedRealtime())
                }
            }
    ) {
        val nativeView = mapView
        if ((pmtilesUri != null || uiState.replay) && nativeView != null) {
            AndroidView(
                factory = { nativeView },
                modifier = Modifier.fillMaxSize().then(
                    if (captureBackdrop && hazeState != null) Modifier.hazeSource(hazeState) else Modifier
                ),
                update = { }
            )
        }

        val showSketchMarkers = (drawing || uiState.replay) && uiState.sketch.isNotEmpty()
        val showDestinationPin = uiState.isNavigating || uiState.routePreviewActive || uiState.replay
        if (styleReady && showSketchMarkers) {
            val drawFrame = { cameraFrame }
            uiState.sketch.forEachIndexed { index, point ->
                Box(
                    Modifier.offset {
                        drawFrame()
                        val pixel = map?.projection?.toScreenLocation(LatLng(point.lat, point.lon))
                        val radius = spacing.md.roundToPx()
                        IntOffset((pixel?.x?.toInt() ?: 0) - radius, (pixel?.y?.toInt() ?: 0) - radius)
                    }.size(spacing.md * 2).background(colors.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(stringResource(R.string.map_point_index, index + 1), color = colors.surface)
                }
            }
        } else if (styleReady && uiState.viewportPois.isNotEmpty()) {
            ViewportPoiPins(map, uiState.viewportPois, onPoiSelected) { cameraFrame }
        } else if (styleReady && showDestinationPin) {
            if (uiState.stopPins.isNotEmpty()) {
                StopPins(map, uiState.stopPins) { cameraFrame }
            }
            val destination = uiState.destinationPin ?: uiState.sketch.lastOrNull()
            if (destination != null) {
                DestinationPin(map, destination) { cameraFrame }
            }
        }

        if (styleReady) {
            uiState.puck?.let { point ->
                Canvas(Modifier.fillMaxSize()) {
                    cameraFrame
                    val pixel = map?.projection?.toScreenLocation(LatLng(point.lat, point.lon)) ?: return@Canvas
                    val center = Offset(pixel.x, pixel.y)
                    drawCircle(ColorTokens.locationDot.copy(alpha = haloAlpha), spacing.xl.toPx(), center)
                    drawCircle(ColorTokens.light.rimHighlight, spacing.sm.toPx(), center)
                    drawCircle(ColorTokens.locationDot, spacing.xs.toPx(), center)
                }
            }
        }

        if (uiState.replay) return@Box
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = spacing.md, top = spacing.md, bottom = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LiquidGlassIconButton(
                onClick = if (simulatedLocation) recenterOnLocation else requestLocation,
                contentDescription = stringResource(R.string.map_recenter),
                icon = Icons.Default.MyLocation,
                hazeState = hazeState
            )
            LiquidGlassIconButton(
                onClick = {
                    if (!uiState.isNavigating) isFollowingUser = false
                    map?.animateCamera(CameraUpdateFactory.zoomIn(), motion.quickMillis)
                },
                contentDescription = stringResource(R.string.map_zoom_in),
                icon = Icons.Default.Add,
                hazeState = hazeState,
                enabled = styleReady
            )
            LiquidGlassIconButton(
                onClick = {
                    if (!uiState.isNavigating) isFollowingUser = false
                    map?.animateCamera(CameraUpdateFactory.zoomOut(), motion.quickMillis)
                },
                contentDescription = stringResource(R.string.map_zoom_out),
                icon = Icons.Default.Remove,
                hazeState = hazeState,
                enabled = styleReady
            )
            LiquidGlassIconButton(
                onClick = {
                    val next = !isDarkMap
                    isDarkMap = next
                    onDarkMapChanged(next)
                },
                contentDescription = stringResource(R.string.map_toggle_style),
                icon = Icons.Default.Layers,
                hazeState = hazeState,
                enabled = styleReady
            )
            LiquidGlassIconButton(
                onClick = {
                    val current = map ?: return@LiquidGlassIconButton
                    if (!uiState.isNavigating) isFollowingUser = false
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
                hazeState = hazeState,
                enabled = styleReady
            )
            LiquidGlassIconButton(
                onClick = {
                    val target = map?.cameraPosition?.target
                    val point = target?.let { GeoPoint(it.latitude, it.longitude) } ?: uiState.location
                    point?.let(onAddPlace)
                },
                contentDescription = stringResource(R.string.map_add_place),
                icon = Icons.Default.AddLocationAlt,
                hazeState = hazeState,
                enabled = (styleReady || uiState.location != null) && !drawing
            )
            if (uiState.isNavigating) {
                LiquidGlassIconButton(
                    onClick = onActiveNavSearch,
                    contentDescription = stringResource(R.string.map_add_stop_search),
                    icon = Icons.Default.Search,
                    hazeState = hazeState
                )
            }
        }
    }
}

@Composable
private fun ViewportPoiPins(
    map: MapLibreMap?,
    pois: List<PoiItem>,
    onPoiSelected: (PoiItem) -> Unit,
    frame: () -> Int
) {
    val currentMap = map ?: return
    val size = SMapTheme.spacing.xxl
    pois.forEach { poi ->
        Icon(
            imageVector = Icons.Default.LocationOn,
            contentDescription = poi.name.ifBlank { stringResource(R.string.map_selected_point) },
            tint = ColorTokens.poiPin,
            modifier = Modifier.offset {
                frame()
                val pixel = currentMap.projection.toScreenLocation(LatLng(poi.point.lat, poi.point.lon))
                IntOffset(pixel.x.toInt() - size.roundToPx() / 2, pixel.y.toInt() - size.roundToPx())
            }.size(size).clickable { onPoiSelected(poi) }
        )
    }
}

@Composable
private fun StopPins(
    map: MapLibreMap?,
    stops: List<GeoPoint>,
    frame: () -> Int
) {
    val currentMap = map ?: return
    val size = SMapTheme.spacing.lg
    val colors = SMapTheme.colors
    stops.forEachIndexed { index, point ->
        Box(
            modifier = Modifier
                .offset {
                    frame()
                    val pixel = currentMap.projection.toScreenLocation(LatLng(point.lat, point.lon))
                    val half = size.roundToPx() / 2
                    IntOffset(pixel.x.toInt() - half, pixel.y.toInt() - half)
                }
                .size(size)
                .background(colors.surface, CircleShape)
                .border(SMapTheme.glass.borderWidth * 2, colors.primary, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.map_point_index, index + 1),
                color = colors.primary,
                style = SMapTheme.typography.label
            )
        }
    }
}

@Composable
private fun DestinationPin(
    map: MapLibreMap?,
    point: GeoPoint,
    frame: () -> Int
) {
    val currentMap = map ?: return
    val size = SMapTheme.spacing.xxl
    Icon(
        imageVector = Icons.Default.LocationOn,
        contentDescription = stringResource(R.string.map_destination),
        tint = ColorTokens.poiPin,
        modifier = Modifier.offset {
            frame()
            val pixel = currentMap.projection.toScreenLocation(LatLng(point.lat, point.lon))
            IntOffset(pixel.x.toInt() - size.roundToPx() / 2, pixel.y.toInt() - size.roundToPx())
        }.size(size)
    )
}

private const val SEARCH_TOP_ROWS = 3

internal fun followZoom(current: Double): Double = maxOf(current, NavigationConfig.NAVIGATION_ZOOM)

internal fun browseZoom(current: Double): Double = if (current >= NavigationConfig.HOME_MIN_PRESERVE_ZOOM) {
    current
} else {
    NavigationConfig.HOME_DEFAULT_ZOOM
}

private class MapCameraController(
    private val map: MapLibreMap,
    private val animationDurationMillis: Int
) {
    fun recenter(point: GeoPoint, headingDegrees: Double?, headingUp: Boolean) {
        val bearing = if (headingUp) headingDegrees ?: 0.0 else 0.0
        val tilt = if (headingUp) NavigationConfig.NAVIGATION_TILT else 0.0
        val zoom = if (headingUp) followZoom(map.cameraPosition.zoom) else browseZoom(map.cameraPosition.zoom)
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
    const val NAVIGATION_ZOOM = NavigationConfig.NAVIGATION_ZOOM
    const val NAVIGATION_TILT = NavigationConfig.NAVIGATION_TILT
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
        val hasLocalGlyphs = root.optString("glyphs").startsWith(ASSET_SCHEME_PREFIX)
        if (!hasLocalGlyphs) root.remove("glyphs")
        root.remove("font-faces")

        val source = root.getJSONObject("sources").getJSONObject(OFFLINE_SOURCE_ID)
        if (pmtilesUri.startsWith(HTTP_SCHEME_PREFIX) || pmtilesUri.startsWith(HTTPS_SCHEME_PREFIX)) {
            source.put("url", pmtilesUri)
            source.remove("bounds")
        } else {
            source.put("url", PMTILES_PROTOCOL_PREFIX + pmtilesUri)
        }

        filterOfflineLayers(root, hasLocalGlyphs)

        val buildings = if (isDark) ColorTokens.buildingFootprintDark else ColorTokens.buildingFootprintLight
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
            "__BUILDING_FILL__" to buildings.fill,
            "__BUILDING_OUTLINE__" to buildings.outline,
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

    private fun filterOfflineLayers(root: JSONObject, hasLocalGlyphs: Boolean) {
        val layers = root.getJSONArray("layers")
        for (index in layers.length() - 1 downTo 0) {
            val layer = layers.getJSONObject(index)
            val isSymbol = layer.optString("type") == SYMBOL_LAYER_TYPE
            val isMissingSpriteLayer = layer.optString("id") == POI_SPRITE_LAYER_ID
            if ((!hasLocalGlyphs && isSymbol) || isMissingSpriteLayer) {
                layers.remove(index)
            }
        }
    }

    private fun Color.toStyleHex(): String = String.format(
        Locale.ROOT,
        HEX_COLOR_FORMAT,
        toArgb() and RGB_CHANNEL_MASK
    )

    private const val DARK_STYLE_ASSET = "map/dark-style.json"
    private const val LIGHT_STYLE_ASSET = "map/light-style.json"
    private const val OFFLINE_SOURCE_ID = "smap-vietnam"
    private const val ASSET_SCHEME_PREFIX = "asset://"
    private const val PMTILES_PROTOCOL_PREFIX = "pmtiles://"
    private const val HTTP_SCHEME_PREFIX = "http://"
    private const val HTTPS_SCHEME_PREFIX = "https://"
    private const val SYMBOL_LAYER_TYPE = "symbol"
    private const val POI_SPRITE_LAYER_ID = "smap-poi-markers"
    private const val DARK_STYLE_NAME = "S-Map Offline Dark"
    private const val LIGHT_STYLE_NAME = "S-Map Offline Light"
    private const val QUOTED_ROAD_CASING_OPACITY = "\"__ROAD_CASING_OPACITY__\""
    private const val QUOTED_ROAD_SURFACE_OPACITY = "\"__ROAD_SURFACE_OPACITY__\""
    private const val ROAD_CASING_OPACITY = "0.78"
    private const val ROAD_SURFACE_OPACITY = "0.92"
    private const val HEX_COLOR_FORMAT = "#%06X"
    private const val RGB_CHANNEL_MASK = 0xFFFFFF
}

private fun applyOnlineBuildingStyle(style: Style, isDark: Boolean) {
    val buildings = if (isDark) ColorTokens.buildingFootprintDark else ColorTokens.buildingFootprintLight
    style.getLayerAs<FillLayer>(OPENFREEMAP_BUILDING_LAYER)?.setProperties(
        PropertyFactory.fillColor(buildings.fill.toArgb()),
        PropertyFactory.fillOutlineColor(buildings.outline.toArgb())
    )
}

private const val OPENFREEMAP_BUILDING_LAYER = "building"
private const val MILLIS_PER_SECOND = 1_000L
private const val MIN_ROUTE_LINE_POINTS = 2
internal const val OPENFREEMAP_LIGHT_STYLE_URL = "https://tiles.openfreemap.org/styles/positron"
internal const val OPENFREEMAP_DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"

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
