@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.MapPlaceOverlay
import com.smap.core.location.AndroidFusedLocationSource
import dev.chrisbanes.haze.HazeState

@Composable
@Suppress("LongParameterList", "LongMethod")
fun MapRoute(
    pmtilesUri: String?,
    onAddPlace: (GeoPoint) -> Unit,
    onMapTap: (GeoPoint, MapFeatureHint?) -> Unit = { _, _ -> },
    onPoiSelected: (PoiItem) -> Unit = {},
    searchResultsActive: Boolean = false,
    onEmptySearchMapTap: () -> Unit = {},
    focus: GeoPoint?,
    sketch: List<GeoPoint>,
    line: List<GeoPoint>,
    routeLines: List<MapRouteLine> = emptyList(),
    routePreviewActive: Boolean = false,
    contributionEditActive: Boolean = false,
    routeFitRequest: Int = 0,
    fitBoundsPoints: List<GeoPoint> = emptyList(),
    fitBoundsRequest: Int = 0,
    drawing: Boolean,
    drawingInputPaused: Boolean = false,
    navigating: Boolean,
    simulated: Boolean,
    navigationPosition: GeoPoint?,
    navigationBearing: Double?,
    onCenter: (GeoPoint?) -> Unit,
    centerRequest: Int = 0,
    onCenterPicked: (GeoPoint) -> Unit = {},
    onSketchPoint: (GeoPoint) -> Unit,
    onViewportChanged: (GeoBounds) -> Unit = {},
    onSearchResultsFitted: () -> Unit = {},
    viewportPois: List<PoiItem> = emptyList(),
    fitSearchResults: Boolean = false,
    initialCenter: GeoPoint? = null,
    destinationPin: GeoPoint? = null,
    stopPins: List<GeoPoint> = emptyList(),
    initialCachedCamera: SavedCameraState? = null,
    initialDarkMap: Boolean? = null,
    onCameraPersisted: (SavedCameraState) -> Unit = {},
    onDarkMapPersisted: (Boolean) -> Unit = {},
    onActiveNavSearch: () -> Unit = {},
    onMapInteraction: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: MapViewModel = hiltViewModel(),
    hazeState: HazeState? = null,
    onCameraMovingChanged: (Boolean) -> Unit = {},
    placeOverlays: MapPlaceOverlay = MapPlaceOverlay(),
    onExploreViewportChanged: (MapViewport?) -> Unit = {},
    selectedPin: PoiItem? = null,
    scaleBarBottomPadding: Dp = 0.dp,
    showScaleBar: Boolean = true,
    tintMapWithTheme: Boolean = false
) {
    LaunchedEffect(initialCachedCamera) {
        viewModel.seedCachedState(initialCachedCamera, initialDarkMap)
    }
    LaunchedEffect(initialDarkMap) {
        if (initialDarkMap != null) viewModel.saveDarkMap(initialDarkMap)
    }
    val locationState by viewModel.uiState.collectAsState()
    LocationUpdates(viewModel, navigating, simulated)
    MapLibreScreen(
        uiState = MapUiState(
            pmtilesUri = pmtilesUri,
            location = navigationPosition ?: locationState.location,
            headingDegrees = navigationBearing ?: locationState.headingDegrees,
            puck = navigationPosition ?: locationState.location,
            viewportPois = viewportPois,
            selectedPin = selectedPin,
            placeOverlays = placeOverlays,
            tintMapWithTheme = tintMapWithTheme,
            fitSearchResults = fitSearchResults,
            focus = focus,
            initialCenter = initialCenter,
            destinationPin = destinationPin,
            stopPins = stopPins,
            savedCamera = locationState.savedCamera ?: initialCachedCamera,
            initialDarkMap = locationState.isDarkMapOverride ?: initialDarkMap,
            searchResultsActive = searchResultsActive,
            sketch = sketch,
            line = line,
            routeLines = routeLines,
            routePreviewActive = routePreviewActive,
            contributionEditActive = contributionEditActive,
            routeFitRequest = routeFitRequest,
            fitBoundsPoints = fitBoundsPoints,
            fitBoundsRequest = fitBoundsRequest,
            drawing = drawing,
            drawingInputPaused = drawingInputPaused,
            isNavigating = navigating,
            recenterRequest = locationState.recenterRequest
        ),
        onAddPlace = onAddPlace,
        onMapTap = onMapTap,
        onPoiSelected = onPoiSelected,
        onEmptySearchMapTap = onEmptySearchMapTap,
        onSketchPoint = onSketchPoint,
        onCenter = onCenter,
        centerRequest = centerRequest,
        onCenterPicked = onCenterPicked,
        onViewportChanged = onViewportChanged,
        onExploreViewportChanged = onExploreViewportChanged,
        scaleBarBottomPadding = scaleBarBottomPadding,
        showScaleBar = showScaleBar,
        onSearchResultsFitted = onSearchResultsFitted,
        onCameraSaved = { camera ->
            viewModel.saveCamera(camera)
            onCameraPersisted(camera)
        },
        onDarkMapChanged = { isDark ->
            viewModel.saveDarkMap(isDark)
            onDarkMapPersisted(isDark)
        },
        onActiveNavSearch = onActiveNavSearch,
        onMapInteraction = onMapInteraction,
        onCameraMovingChanged = onCameraMovingChanged,
        modifier = modifier,
        hazeState = hazeState,
        simulatedLocation = simulated,
        onLocationReady = { if (!navigating && !simulated) viewModel.startLocationUpdates() }
    )
}

@Composable
private fun LocationUpdates(viewModel: MapViewModel, navigating: Boolean, simulated: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestNavigating by rememberUpdatedState(navigating)
    val latestSimulated by rememberUpdatedState(simulated)
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val canResumeUpdates = !latestNavigating && !latestSimulated
                    val hasPermission = AndroidFusedLocationSource.hasLocationPermission(context)
                    if (canResumeUpdates && hasPermission) {
                        viewModel.startLocationUpdates()
                    }
                }
                Lifecycle.Event.ON_STOP -> viewModel.stopLocationUpdates()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(navigating, simulated) {
        if (navigating || simulated) {
            viewModel.stopLocationUpdates()
            return@LaunchedEffect
        }
        if (AndroidFusedLocationSource.hasLocationPermission(context)) {
            viewModel.startLocationUpdates()
        }
    }
}
