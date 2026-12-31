@file:Suppress("ktlint:standard:function-naming", "MatchingDeclarationName")

package com.smap.feature.map

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.MapPlaceOverlay
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlin.math.abs
import kotlinx.coroutines.delay
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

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
    val contributionEditActive: Boolean = false,
    val routeFitRequest: Int = 0,
    val fitBoundsPoints: List<GeoPoint> = emptyList(),
    val fitBoundsRequest: Int = 0,
    val drawing: Boolean = false,
    val drawingInputPaused: Boolean = false,
    val sketch: List<GeoPoint> = emptyList(),
    val replay: Boolean = false,
    val destinationPin: GeoPoint? = null,
    val stopPins: List<GeoPoint> = emptyList(),
    val savedCamera: SavedCameraState? = null,
    val initialDarkMap: Boolean? = null,
    val searchResultsActive: Boolean = false,
    val placeOverlays: MapPlaceOverlay = MapPlaceOverlay(),
    val selectedPin: PoiItem? = null,
    val tintMapWithTheme: Boolean = false
)

@Composable
@Suppress("LongParameterList")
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
    onLocationReady: () -> Unit = {},
    onCameraMovingChanged: (Boolean) -> Unit = {},
    onExploreViewportChanged: (MapViewport?) -> Unit = {},
    scaleBarBottomPadding: Dp = 0.dp,
    showScaleBar: Boolean = true
) {
    val latestExploreViewport = rememberUpdatedState(onExploreViewportChanged)
    val callbacks = MapLibreCallbacks(
        onAddPlace,
        onMapTap,
        onPoiSelected,
        onEmptySearchMapTap,
        onCenter,
        onCenterPicked,
        onSketchPoint,
        onViewportChanged,
        onSearchResultsFitted,
        onCameraSaved,
        onDarkMapChanged,
        onActiveNavSearch,
        onMapInteraction,
        onLocationReady,
        { viewport -> latestExploreViewport.value(viewport) }
    )
    val composition = rememberMapLibreComposition(uiState, callbacks)
    val latestOnCameraMovingChanged = rememberUpdatedState(onCameraMovingChanged)
    LaunchedEffect(composition.camera.cameraMovingRaw, uiState.isNavigating) {
        val moving = composition.camera.cameraMovingRaw || uiState.isNavigating
        if (!moving) delay(CAMERA_IDLE_DEBOUNCE_MILLIS)
        latestOnCameraMovingChanged.value(moving)
    }
    DisposableEffect(Unit) {
        onDispose { latestOnCameraMovingChanged.value(false) }
    }
    composition.MapContent(
        centerRequest,
        modifier,
        hazeState,
        simulatedLocation,
        scaleBarBottomPadding.takeIf { showScaleBar }
    )
}

@Composable
private fun MapLibreComposition.MapContent(
    centerRequest: Int,
    modifier: Modifier,
    hazeState: HazeState?,
    simulatedLocation: Boolean,
    scaleBarBottomPadding: Dp?
) {
    RestoreCameraEffect()
    CenterPickedEffect(centerRequest)
    FocusCameraEffect()
    MapSetupEffect()
    MapPlaceOverlayEffect()
    MapSearchAndSelectionEffect()
    FitSearchResultsEffect()
    RouteLineEffect()
    PuckAndPinEffects()
    FitRouteEffect()
    FitBoundsEffect()
    RoutePreviewFollowEffect()
    ReplayCameraEffect()
    NavigationCameraEffect()
    val recenterOnLocation: () -> Unit = {
        callbacks.onLocationReady()
        camera.locationRecenterPending = true
    }
    val requestLocation = rememberLocationButtonAction(recenterOnLocation)
    LocationRecenterEffect()
    RecenterRequestEffect()
    FollowLocationEffect()
    AutoRecenterEffect()
    val captureBackdrop = hazeState != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
    MapViewLifecycle(captureBackdrop)
    Box(modifier.fillMaxSize().background(theme.surface).then(gestureModifier())) {
        NativeMapView(captureBackdrop, hazeState)
        MapPins()
        if (scaleBarBottomPadding != null) {
            MapScaleBar(
                Modifier.align(Alignment.BottomStart)
                    .padding(start = spacing.md, bottom = scaleBarBottomPadding + spacing.sm)
            )
        }
        if (uiState.replay) return@Box
        MapControls(
            modifier = if (uiState.contributionEditActive) {
                Modifier.align(Alignment.CenterEnd).padding(bottom = EDIT_CONTROLS_BOTTOM_OFFSET)
            } else {
                Modifier.align(Alignment.CenterEnd)
            },
            hazeState = hazeState,
            onLocationClick = if (simulatedLocation) recenterOnLocation else requestLocation,
            compact = uiState.contributionEditActive
        )
    }
}

@Composable
private fun MapLibreComposition.NativeMapView(captureBackdrop: Boolean, hazeState: HazeState?) {
    val nativeView = camera.mapView
    if ((pmtilesUri != null || uiState.replay) && nativeView != null) {
        AndroidView(
            factory = { nativeView },
            modifier = Modifier.fillMaxSize().then(
                if (captureBackdrop && hazeState != null) Modifier.hazeSource(hazeState) else Modifier
            ),
            update = { }
        )
    }
}

@Composable
private fun MapLibreComposition.MapSetupEffect() {
    val labels = placeLabels()
    val themePreset = com.smap.core.designsystem.theme.SMapTheme.preset
    LaunchedEffect(camera.mapView, pmtilesUri, labels, uiState.replay, themePreset, uiState.tintMapWithTheme) {
        val currentMapView = camera.mapView ?: return@LaunchedEffect
        if (pmtilesUri == null && !uiState.replay) {
            camera.styleReady = false
            return@LaunchedEffect
        }
        currentMapView.getMapAsync { readyMap ->
            if (camera.map !== readyMap) {
                installCameraListeners(readyMap)
                installTapListeners(readyMap)
            }
            camera.map = readyMap
            camera.styleReady = false
            val styleBuilder = if (pmtilesUri != null) {
                Style.Builder().fromJson(
                    OfflineMapStyle.load(
                        context = context,
                        pmtilesUri = pmtilesUri,
                        colors = colors,
                        isDark = camera.isDarkMap,
                        theme = MapStyleThemeConfig(themePreset, uiState.tintMapWithTheme)
                    )
                )
            } else {
                Style.Builder().fromUri(
                    if (camera.isDarkMap) OPENFREEMAP_DARK_STYLE_URL else OPENFREEMAP_LIGHT_STYLE_URL
                )
            }
            readyMap.setStyle(styleBuilder) {
                if (pmtilesUri == null) applyOnlineBuildingStyle(it, camera.isDarkMap)
                if (pmtilesUri != null) installBaseMapOnewayArrowIcon(it, camera.isDarkMap)
                MapPoiIconRegistry.install(it, camera.isDarkMap)
                MapPlaceOverlays.install(it, labels)
                RouteLineLayers.install(it, routePalette, routeLineTokens)
                MapSearchAndSelectionLayers.install(it, labels)
                MapPuckAndPinLayers.install(it, colors.primary.toArgb(), colors.surface.toArgb())
                val latest = updated.latestUiState
                MapPlaceOverlays.updateLayerVisibility(
                    style = it,
                    exploreVisible = latest.shouldShowExplorePlaces(),
                    hideAllPlacesForNavigation = latest.isNavigating
                )
                MapPuckAndPinLayers.updatePuck(it, latest.puck, latest.headingDegrees)
                updateNativePins(it, latest)
                camera.styleReady = true
                readyMap.uiSettings.isCompassEnabled = false
                camera.positioned = true
                if (!camera.cameraMovingRaw && !latest.isNavigating) {
                    callbacks.onExploreViewportChanged(readyMap.viewport())
                }
            }
        }
    }
}

private fun MapLibreComposition.installCameraListeners(readyMap: MapLibreMap) {
    readyMap.addOnCameraMoveListener {
        val nextBearing = readyMap.cameraPosition.bearing.toFloat()
        if (abs(nextBearing - camera.cameraBearing) >= BEARING_UPDATE_THRESHOLD_DEGREES) {
            camera.cameraBearing = nextBearing
        }
        if (camera.styleReady && updated.latestNeedsComposeProjection) camera.cameraFrame++
    }
    readyMap.addOnCameraMoveStartedListener { reason ->
        camera.cameraMovingRaw = true
        if (!updated.latestUiState.isNavigating) callbacks.onExploreViewportChanged(null)
        tapGuard.onCameraMoveStarted(
            reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE
        )
        callbacks.onCenter(null)
    }
    readyMap.addOnCameraIdleListener {
        camera.cameraMovingRaw = false
        tapGuard.onCameraIdle(SystemClock.elapsedRealtime())
        val cam = readyMap.cameraPosition
        val target = cam.target
        callbacks.onCenter(target?.let { GeoPoint(it.latitude, it.longitude) })
        if (updated.latestCameraRestored && target != null) {
            updated.latestOnCameraSaved(
                SavedCameraState(
                    target = GeoPoint(target.latitude, target.longitude),
                    zoom = cam.zoom,
                    bearing = cam.bearing,
                    tilt = cam.tilt,
                    isFollowingUser = updated.latestIsFollowing
                )
            )
        }
        if (!updated.latestUiState.isNavigating) {
            val viewport = readyMap.viewport()
            callbacks.onViewportChanged(viewport.bounds)
            callbacks.onExploreViewportChanged(viewport)
        }
    }
}

@Composable
private fun MapLibreComposition.MapViewLifecycle(captureBackdrop: Boolean) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, captureBackdrop) {
        val options = MapLibreMapOptions.createFromAttributes(context).textureMode(captureBackdrop)
        val nativeMapView = if (uiState.replay) {
            NestedScrollMapView(context, options)
        } else {
            MapView(context, options)
        }.apply {
            onCreate(Bundle())
            setMaximumFps(MAP_MAX_FPS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                renderView.setRequestedFrameRate(MAP_MAX_FPS.toFloat())
            }
        }
        camera.mapView = nativeMapView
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
            camera.cameraMovingRaw = false
            camera.mapView = null
            camera.map = null
            camera.styleReady = false
        }
    }
}

private fun MapLibreComposition.gestureModifier(): Modifier = Modifier.pointerInput(
    uiState.isNavigating,
    panThresholdPx,
    tapGuard
) {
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
                camera.isFollowingUser = false
                updated.latestOnMapInteraction()
                if (uiState.isNavigating) {
                    camera.manualPanSequence += 1
                }
            }
        } while (event.changes.any { it.pressed })
        tapGuard.onPointerUp(SystemClock.elapsedRealtime())
    }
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

@Composable
private fun MapLibreComposition.PuckAndPinEffects() {
    LaunchedEffect(camera.styleReady, uiState.puck, uiState.headingDegrees) {
        if (camera.styleReady) {
            camera.map?.style?.let { MapPuckAndPinLayers.updatePuck(it, uiState.puck, uiState.headingDegrees) }
        }
    }
    LaunchedEffect(
        camera.styleReady,
        uiState.isNavigating,
        uiState.routePreviewActive,
        uiState.contributionEditActive,
        uiState.replay,
        uiState.stopPins,
        uiState.destinationPin,
        uiState.sketch,
        uiState.drawing,
        uiState.viewportPois
    ) {
        if (camera.styleReady) camera.map?.style?.let { updateNativePins(it, uiState) }
    }
}

private fun MapLibreComposition.updateNativePins(style: Style, state: MapUiState) {
    val showSketchMarkers = (state.drawing || state.replay) && state.sketch.isNotEmpty()
    val showPins = (state.isNavigating || state.routePreviewActive || state.replay || state.contributionEditActive) &&
        !showSketchMarkers &&
        (state.contributionEditActive || state.viewportPois.isEmpty())
    MapPuckAndPinLayers.updatePins(
        style,
        showPins,
        state.stopPins,
        state.destinationPin ?: state.sketch.lastOrNull(),
        colors.primary.toArgb(),
        colors.surface.toArgb()
    )
}

private val EDIT_CONTROLS_BOTTOM_OFFSET = 220.dp
private const val CAMERA_IDLE_DEBOUNCE_MILLIS = 350L
private const val BEARING_UPDATE_THRESHOLD_DEGREES = 0.5f
private const val MAP_MAX_FPS = 120
