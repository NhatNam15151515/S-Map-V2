@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.feature.map

import android.content.Context
import android.graphics.PointF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.designsystem.tokens.MotionTokens
import com.smap.core.designsystem.tokens.RouteLineTokens
import com.smap.core.designsystem.tokens.SMapColors
import com.smap.core.designsystem.tokens.SpacingTokens
import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiItem
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

data class MapViewport(val bounds: GeoBounds, val zoom: Double)

internal fun MapLibreMap.viewport(): MapViewport {
    val bounds = projection.visibleRegion.latLngBounds
    return MapViewport(
        GeoBounds(bounds.latitudeSouth, bounds.latitudeNorth, bounds.longitudeWest, bounds.longitudeEast),
        cameraPosition.zoom
    )
}

@Suppress("LongParameterList")
internal class MapLibreCameraState(
    isDarkMapState: MutableState<Boolean>,
    isFollowingUserState: MutableState<Boolean>,
    locationRecenterPendingState: MutableState<Boolean>,
    manualPanSequenceState: MutableState<Int>,
    cameraBearingState: MutableState<Float>,
    isHeadingUpState: MutableState<Boolean>,
    mapViewState: MutableState<MapView?>,
    mapState: MutableState<MapLibreMap?>,
    styleReadyState: MutableState<Boolean>,
    positionedState: MutableState<Boolean>,
    cameraRestoredState: MutableState<Boolean>,
    cameraMovingRawState: MutableState<Boolean>,
    cameraFrameState: MutableState<Int>
) {
    var isDarkMap by isDarkMapState
    var isFollowingUser by isFollowingUserState
    var locationRecenterPending by locationRecenterPendingState
    var manualPanSequence by manualPanSequenceState
    var cameraBearing by cameraBearingState
    var isHeadingUp by isHeadingUpState
    var mapView by mapViewState
    var map by mapState
    var styleReady by styleReadyState
    var positioned by positionedState
    var cameraRestored by cameraRestoredState
    var cameraMovingRaw by cameraMovingRawState
    var cameraFrame by cameraFrameState
}

@Composable
internal fun rememberMapLibreCameraState(uiState: MapUiState): MapLibreCameraState {
    val theme = SMapTheme.colors
    val dark = theme == ColorTokens.mapOverlayDark || theme == ColorTokens.dark
    val pmtilesUri = uiState.pmtilesUri?.takeIf(String::isNotBlank)
    val isDarkMap = remember(dark, uiState.initialDarkMap) { mutableStateOf(uiState.initialDarkMap ?: dark) }
    val isFollowingUser = remember { mutableStateOf(uiState.savedCamera?.isFollowingUser ?: true) }
    val locationRecenterPending = remember { mutableStateOf(false) }
    val manualPanSequence = remember { mutableIntStateOf(0) }
    val cameraBearing = remember { mutableFloatStateOf(uiState.savedCamera?.bearing?.toFloat() ?: 0f) }
    val isHeadingUp = remember { mutableStateOf(uiState.isNavigating) }
    val mapView = remember { mutableStateOf<MapView?>(null) }
    val map = remember { mutableStateOf<MapLibreMap?>(null) }
    val styleReady = remember { mutableStateOf(false) }
    val positioned = remember(mapView.value, pmtilesUri) { mutableStateOf(false) }
    val cameraRestored = remember(mapView.value, pmtilesUri) { mutableStateOf(false) }
    val cameraFrame = remember { mutableIntStateOf(0) }
    val cameraMovingRaw = remember { mutableStateOf(false) }
    return MapLibreCameraState(
        isDarkMapState = isDarkMap,
        isFollowingUserState = isFollowingUser,
        locationRecenterPendingState = locationRecenterPending,
        manualPanSequenceState = manualPanSequence,
        cameraBearingState = cameraBearing,
        isHeadingUpState = isHeadingUp,
        mapViewState = mapView,
        mapState = map,
        styleReadyState = styleReady,
        positionedState = positioned,
        cameraRestoredState = cameraRestored,
        cameraMovingRawState = cameraMovingRaw,
        cameraFrameState = cameraFrame
    )
}

@Suppress("LongParameterList")
internal class MapLibreCallbacks(
    val onAddPlace: (GeoPoint) -> Unit,
    val onMapTap: (GeoPoint, MapFeatureHint?) -> Unit,
    val onPoiSelected: (PoiItem) -> Unit,
    val onEmptySearchMapTap: () -> Unit,
    val onCenter: (GeoPoint?) -> Unit,
    val onCenterPicked: (GeoPoint) -> Unit,
    val onSketchPoint: (GeoPoint) -> Unit,
    val onViewportChanged: (GeoBounds) -> Unit,
    val onSearchResultsFitted: () -> Unit,
    val onCameraSaved: (SavedCameraState) -> Unit,
    val onDarkMapChanged: (Boolean) -> Unit,
    val onActiveNavSearch: () -> Unit,
    val onMapInteraction: () -> Unit,
    val onLocationReady: () -> Unit,
    val onExploreViewportChanged: (MapViewport?) -> Unit
)

@Suppress("LongParameterList")
internal class MapLibreUpdatedValues(
    latestUiStateState: State<MapUiState>,
    drawingState: State<Boolean>,
    drawingInputPausedState: State<Boolean>,
    latestSearchResultsActiveState: State<Boolean>,
    latestViewportPoisState: State<List<PoiItem>>,
    latestOnPoiSelectedState: State<(PoiItem) -> Unit>,
    latestOnEmptySearchMapTapState: State<() -> Unit>,
    latestCanTapMapState: State<Boolean>,
    latestOnMapTapState: State<(GeoPoint, MapFeatureHint?) -> Unit>,
    appendState: State<(GeoPoint) -> Unit>,
    addPlaceState: State<(GeoPoint) -> Unit>,
    latestOnCameraSavedState: State<(SavedCameraState) -> Unit>,
    latestOnMapInteractionState: State<() -> Unit>,
    latestOnSearchResultsFittedState: State<() -> Unit>,
    latestIsFollowingState: State<Boolean>,
    latestCameraRestoredState: State<Boolean>
) {
    val drawing by drawingState
    val drawingInputPaused by drawingInputPausedState
    val latestSearchResultsActive by latestSearchResultsActiveState
    val latestViewportPois by latestViewportPoisState
    val latestOnPoiSelected by latestOnPoiSelectedState
    val latestOnEmptySearchMapTap by latestOnEmptySearchMapTapState
    val latestCanTapMap by latestCanTapMapState
    val latestOnMapTap by latestOnMapTapState
    val append by appendState
    val addPlace by addPlaceState
    val latestOnCameraSaved by latestOnCameraSavedState
    val latestOnMapInteraction by latestOnMapInteractionState
    val latestOnSearchResultsFitted by latestOnSearchResultsFittedState
    val latestIsFollowing by latestIsFollowingState
    val latestCameraRestored by latestCameraRestoredState
    val latestUiState by latestUiStateState
    val latestNeedsComposeProjection: Boolean
        get() = latestUiState.viewportPois.isNotEmpty() ||
            ((latestUiState.drawing || latestUiState.replay) && latestUiState.sketch.isNotEmpty())
}

@Composable
internal fun rememberMapLibreUpdatedValues(
    uiState: MapUiState,
    camera: MapLibreCameraState,
    callbacks: MapLibreCallbacks
): MapLibreUpdatedValues {
    val isMapBusy = uiState.drawing || uiState.isNavigating || uiState.routePreviewActive
    return MapLibreUpdatedValues(
        latestUiStateState = rememberUpdatedState(uiState),
        drawingState = rememberUpdatedState(uiState.drawing),
        drawingInputPausedState = rememberUpdatedState(uiState.drawingInputPaused),
        latestSearchResultsActiveState = rememberUpdatedState(uiState.searchResultsActive),
        latestViewportPoisState = rememberUpdatedState(uiState.viewportPois),
        latestOnPoiSelectedState = rememberUpdatedState(callbacks.onPoiSelected),
        latestOnEmptySearchMapTapState = rememberUpdatedState(callbacks.onEmptySearchMapTap),
        latestCanTapMapState = rememberUpdatedState(!isMapBusy && !uiState.replay && !uiState.searchResultsActive),
        latestOnMapTapState = rememberUpdatedState(callbacks.onMapTap),
        appendState = rememberUpdatedState(callbacks.onSketchPoint),
        addPlaceState = rememberUpdatedState(callbacks.onAddPlace),
        latestOnCameraSavedState = rememberUpdatedState(callbacks.onCameraSaved),
        latestOnMapInteractionState = rememberUpdatedState(callbacks.onMapInteraction),
        latestOnSearchResultsFittedState = rememberUpdatedState(callbacks.onSearchResultsFitted),
        latestIsFollowingState = rememberUpdatedState(camera.isFollowingUser),
        latestCameraRestoredState = rememberUpdatedState(camera.cameraRestored)
    )
}

@Suppress("LongParameterList")
internal class MapLibreComposition(
    val uiState: MapUiState,
    val camera: MapLibreCameraState,
    val callbacks: MapLibreCallbacks,
    val updated: MapLibreUpdatedValues,
    val context: Context,
    val density: Density,
    val theme: SMapColors,
    val spacing: SpacingTokens,
    val motion: MotionTokens,
    val routeLineTokens: RouteLineTokens,
    val haloAlpha: Float,
    val tapGuard: MapTapGestureGuard
) {
    val colors = if (camera.isDarkMap) ColorTokens.mapOverlayDark else ColorTokens.mapOverlayLight
    val pmtilesUri = uiState.pmtilesUri?.takeIf(String::isNotBlank)
    val panThresholdPx = with(density) { spacing.md.toPx() }
    val searchPinHitRadiusPx = with(density) { NavigationConfig.SEARCH_RESULT_PIN_HIT_RADIUS_DP.dp.toPx() }
    val pinCenterOffsetPx = with(density) { (spacing.xxl / 2f).toPx() }
    val routePalette = if (camera.isDarkMap) ColorTokens.routeLineDark else ColorTokens.routeLineLight
    val renderedRouteLines = when {
        uiState.routeLines.isNotEmpty() -> uiState.routeLines
        uiState.line.size >= MIN_ROUTE_LINE_POINTS && (uiState.drawing || uiState.isNavigating || uiState.replay) -> {
            listOf(MapRouteLine(uiState.line, selected = true))
        }
        else -> emptyList()
    }
    val routeGeometry = renderedRouteLines.map(MapRouteLine::points)
}

@Composable
internal fun rememberMapLibreComposition(uiState: MapUiState, callbacks: MapLibreCallbacks): MapLibreComposition {
    val camera = rememberMapLibreCameraState(uiState)
    val updated = rememberMapLibreUpdatedValues(uiState, camera, callbacks)
    return MapLibreComposition(
        uiState = uiState,
        camera = camera,
        callbacks = callbacks,
        updated = updated,
        context = LocalContext.current,
        density = LocalDensity.current,
        theme = SMapTheme.colors,
        spacing = SMapTheme.spacing,
        motion = SMapTheme.motion,
        routeLineTokens = SMapTheme.routeLines,
        haloAlpha = SMapTheme.glass.edgeDepthAlpha,
        tapGuard = remember(camera.mapView) { MapTapGestureGuard() }
    )
}

@Composable
internal fun MapLibreComposition.RestoreCameraEffect() {
    LaunchedEffect(camera.positioned, uiState.initialCenter, uiState.savedCamera) {
        if (!camera.positioned || camera.cameraRestored) return@LaunchedEffect
        val blockedByExplicitTarget = uiState.isNavigating ||
            uiState.fitSearchResults ||
            uiState.focus != null ||
            uiState.routePreviewActive ||
            uiState.fitBoundsPoints.isNotEmpty()
        if (blockedByExplicitTarget) {
            camera.cameraRestored = true
            return@LaunchedEffect
        }
        val saved = uiState.savedCamera
        val currentMap = camera.map ?: return@LaunchedEffect
        if (saved != null) {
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
            camera.cameraRestored = true
        } else if (uiState.initialCenter != null && camera.isFollowingUser) {
            val target = LatLng(uiState.initialCenter.lat, uiState.initialCenter.lon)
            currentMap.moveCamera(CameraUpdateFactory.newLatLngZoom(target, NavigationConfig.HOME_DEFAULT_ZOOM))
            camera.cameraRestored = true
        }
    }
}

@Composable
internal fun MapLibreComposition.CenterPickedEffect(centerRequest: Int) {
    LaunchedEffect(camera.positioned, centerRequest) {
        if (!camera.positioned || centerRequest == 0) return@LaunchedEffect
        val currentMap = camera.map ?: return@LaunchedEffect
        val currentMapView = camera.mapView ?: return@LaunchedEffect
        val target = currentMap.projection.fromScreenLocation(
            PointF(currentMapView.width / 2f, currentMapView.height / 2f)
        )
        callbacks.onCenterPicked(GeoPoint(target.latitude, target.longitude))
    }
}

@Composable
internal fun MapLibreComposition.FocusCameraEffect() {
    LaunchedEffect(camera.positioned, uiState.focus, uiState.fitBoundsPoints.isNotEmpty()) {
        if (uiState.fitBoundsPoints.isNotEmpty()) return@LaunchedEffect
        val point = uiState.focus ?: return@LaunchedEffect
        val currentMap = camera.map ?: return@LaunchedEffect
        if (camera.positioned) {
            camera.isFollowingUser = false
            camera.cameraRestored = true
            val targetZoom = maxOf(currentMap.cameraPosition.zoom, NavigationConfig.NAVIGATION_ZOOM)
            currentMap.animateCamera(
                CameraUpdateFactory.newLatLngZoom(LatLng(point.lat, point.lon), targetZoom),
                motion.mapCameraMillis
            )
        }
    }
}

@Composable
internal fun MapLibreComposition.FitSearchResultsEffect() {
    LaunchedEffect(camera.positioned, uiState.fitSearchResults, uiState.viewportPois) {
        if (camera.positioned && uiState.fitSearchResults && uiState.viewportPois.isNotEmpty()) {
            val currentMap = camera.map ?: return@LaunchedEffect
            val height = camera.mapView?.height?.takeIf { it > 0 } ?: return@LaunchedEffect
            camera.isFollowingUser = false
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
            updated.latestOnSearchResultsFitted()
        }
    }
}

@Composable
internal fun MapLibreComposition.FitRouteEffect() {
    var lastFittedRouteRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(camera.positioned, uiState.routePreviewActive, uiState.routeFitRequest, routeGeometry) {
        if (!camera.positioned || !uiState.routePreviewActive || uiState.routeFitRequest == 0) return@LaunchedEffect
        if (uiState.routeFitRequest <= lastFittedRouteRequest) return@LaunchedEffect
        val points = routeGeometry.flatten().map { LatLng(it.lat, it.lon) }.distinct()
        if (points.size >= MIN_ROUTE_LINE_POINTS) {
            lastFittedRouteRequest = uiState.routeFitRequest
            val bounds = LatLngBounds.Builder().includes(points).build()
            val edgePadding = with(density) { spacing.lg.roundToPx() }
            val bottomPadding = with(density) { routeLineTokens.previewBottomInset.roundToPx() }
            camera.map?.animateCamera(
                CameraUpdateFactory.newLatLngBounds(bounds, edgePadding, edgePadding, edgePadding, bottomPadding),
                motion.mapCameraMillis
            )
        }
    }
}

@Composable
internal fun MapLibreComposition.FitBoundsEffect() {
    var lastFittedBoundsRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(camera.styleReady, camera.positioned, uiState.fitBoundsRequest, uiState.fitBoundsPoints) {
        if (!camera.styleReady || !camera.positioned || uiState.fitBoundsRequest <= 0) return@LaunchedEffect
        if (uiState.fitBoundsRequest <= lastFittedBoundsRequest) return@LaunchedEffect
        val distinct = uiState.fitBoundsPoints.distinct()
        val first = distinct.firstOrNull() ?: return@LaunchedEffect
        val currentMap = camera.map ?: return@LaunchedEffect
        lastFittedBoundsRequest = uiState.fitBoundsRequest
        camera.isFollowingUser = false
        camera.cameraRestored = true
        val spanMeters = distinct.maxOf { MapGeometryUtils.haversineMeters(first, it) }
        val update = if (distinct.size >= MIN_ROUTE_LINE_POINTS && spanMeters >= MIN_FIT_BOUNDS_SPAN_METERS) {
            val bounds = LatLngBounds.Builder()
                .includes(distinct.map { LatLng(it.lat, it.lon) })
                .build()
            val sidePadding = with(density) { spacing.xl.roundToPx() }
            val topPadding = with(density) { EDIT_FIT_TOP_PADDING_DP.dp.roundToPx() }
            val bottomPadding = with(density) { EDIT_FIT_BOTTOM_PADDING_DP.dp.roundToPx() }
            CameraUpdateFactory.newLatLngBounds(bounds, sidePadding, topPadding, sidePadding, bottomPadding)
        } else {
            CameraUpdateFactory.newLatLngZoom(LatLng(first.lat, first.lon), EDIT_SINGLE_POINT_ZOOM)
        }
        currentMap.animateCamera(update, motion.mapCameraMillis)
    }
}

@Composable
internal fun MapLibreComposition.RoutePreviewFollowEffect() {
    LaunchedEffect(uiState.routePreviewActive) {
        if (uiState.routePreviewActive) camera.isFollowingUser = false
    }
}

@Composable
internal fun MapLibreComposition.ReplayCameraEffect() {
    LaunchedEffect(camera.styleReady, uiState.replay, uiState.line, uiState.destinationPin, uiState.puck) {
        if (!camera.styleReady || !uiState.replay) return@LaunchedEffect
        val currentMap = camera.map ?: return@LaunchedEffect
        val width = camera.mapView?.width ?: 0
        val height = camera.mapView?.height ?: 0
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
}

@Composable
internal fun MapLibreComposition.NavigationCameraEffect() {
    LaunchedEffect(uiState.isNavigating) {
        camera.isHeadingUp = uiState.isNavigating
        if (uiState.isNavigating) camera.isFollowingUser = true
    }
}

@Composable
internal fun MapLibreComposition.LocationRecenterEffect() {
    LaunchedEffect(camera.locationRecenterPending, camera.styleReady, camera.map, uiState.location) {
        if (!camera.locationRecenterPending || !camera.styleReady) return@LaunchedEffect
        val fix = uiState.location ?: return@LaunchedEffect
        val currentMap = camera.map ?: return@LaunchedEffect
        camera.locationRecenterPending = false
        camera.isFollowingUser = true
        camera.manualPanSequence = 0
        MapCameraController(currentMap, motion.mapCameraMillis).recenter(
            fix,
            uiState.headingDegrees,
            uiState.isNavigating && camera.isHeadingUp
        )
    }
}

@Composable
internal fun MapLibreComposition.RecenterRequestEffect() {
    LaunchedEffect(uiState.recenterRequest) {
        if (uiState.recenterRequest > 0 && uiState.isNavigating) {
            camera.isFollowingUser = true
            camera.isHeadingUp = true
            val location = uiState.location ?: return@LaunchedEffect
            camera.map?.let { currentMap ->
                MapCameraController(currentMap, motion.mapCameraMillis).recenter(location, uiState.headingDegrees, true)
            }
        }
    }
}

@Composable
@Suppress("CyclomaticComplexMethod")
internal fun MapLibreComposition.FollowLocationEffect() {
    LaunchedEffect(
        uiState.isNavigating,
        uiState.location,
        uiState.headingDegrees,
        camera.isFollowingUser,
        camera.positioned
    ) {
        val currentMap = camera.map ?: return@LaunchedEffect
        val location = uiState.location ?: return@LaunchedEffect
        if (!uiState.isNavigating && uiState.savedCamera != null) return@LaunchedEffect
        if (!uiState.isNavigating && uiState.initialCenter != null) return@LaunchedEffect
        if (!uiState.isNavigating && updated.drawing) return@LaunchedEffect
        if (!uiState.isNavigating && (uiState.focus != null || uiState.fitSearchResults)) return@LaunchedEffect
        if (!uiState.isNavigating && uiState.fitBoundsPoints.isNotEmpty()) return@LaunchedEffect
        if (!uiState.isNavigating && uiState.routePreviewActive) return@LaunchedEffect
        if (camera.positioned && camera.isFollowingUser) {
            camera.cameraRestored = true
            MapCameraController(currentMap, motion.mapCameraMillis).recenter(
                location,
                uiState.headingDegrees,
                uiState.isNavigating && camera.isHeadingUp
            )
        }
    }
}

@Composable
internal fun MapLibreComposition.AutoRecenterEffect() {
    LaunchedEffect(camera.manualPanSequence) {
        if (!uiState.isNavigating || camera.manualPanSequence == 0) return@LaunchedEffect
        delay(NavigationConfig.AUTO_RECENTER_SECONDS * MILLIS_PER_SECOND)
        camera.isFollowingUser = true
    }
}

private const val SEARCH_TOP_ROWS = 3

internal fun followZoom(current: Double): Double = maxOf(current, NavigationConfig.NAVIGATION_ZOOM)

internal fun browseZoom(current: Double): Double = if (current >= NavigationConfig.HOME_MIN_PRESERVE_ZOOM) {
    current
} else {
    NavigationConfig.HOME_DEFAULT_ZOOM
}

internal class MapCameraController(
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

internal object MapCameraDefaults {
    const val NAVIGATION_ZOOM = NavigationConfig.NAVIGATION_ZOOM
    const val NAVIGATION_TILT = NavigationConfig.NAVIGATION_TILT
}

private const val MILLIS_PER_SECOND = 1_000L
internal const val MIN_ROUTE_LINE_POINTS = 2
private const val MIN_FIT_BOUNDS_SPAN_METERS = 5.0
private const val EDIT_SINGLE_POINT_ZOOM = 17.5
private const val EDIT_FIT_TOP_PADDING_DP = 156
private const val EDIT_FIT_BOTTOM_PADDING_DP = 280
