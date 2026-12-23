@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.map

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiItem
import dev.chrisbanes.haze.HazeState

@Composable
@Suppress("LongParameterList")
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
    routeFitRequest: Int = 0,
    drawing: Boolean,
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
    initialCachedCamera: SavedCameraState? = null,
    initialDarkMap: Boolean? = null,
    onCameraPersisted: (SavedCameraState) -> Unit = {},
    onDarkMapPersisted: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: MapViewModel = hiltViewModel(),
    hazeState: HazeState? = null
) {
    LaunchedEffect(initialCachedCamera, initialDarkMap) {
        viewModel.seedCachedState(initialCachedCamera, initialDarkMap)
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
            fitSearchResults = fitSearchResults,
            focus = focus,
            initialCenter = initialCenter,
            destinationPin = destinationPin,
            savedCamera = locationState.savedCamera ?: initialCachedCamera,
            initialDarkMap = locationState.isDarkMapOverride ?: initialDarkMap,
            searchResultsActive = searchResultsActive,
            sketch = sketch,
            line = line,
            routeLines = routeLines,
            routePreviewActive = routePreviewActive,
            routeFitRequest = routeFitRequest,
            drawing = drawing,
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
        onSearchResultsFitted = onSearchResultsFitted,
        onCameraSaved = { camera ->
            viewModel.saveCamera(camera)
            onCameraPersisted(camera)
        },
        onDarkMapChanged = { isDark ->
            viewModel.saveDarkMap(isDark)
            onDarkMapPersisted(isDark)
        },
        modifier = modifier,
        hazeState = hazeState
    )
}

@Composable
private fun LocationUpdates(viewModel: MapViewModel, navigating: Boolean, simulated: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) viewModel.startLocationUpdates()
    }

    fun hasLocationPermission(): Boolean {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fineGranted || coarseGranted
    }

    DisposableEffect(lifecycleOwner, navigating, simulated) {
        val observer = LifecycleEventObserver { _, event ->
            val canResumeUpdates = !navigating && !simulated && hasLocationPermission()
            if (event == Lifecycle.Event.ON_RESUME && canResumeUpdates) {
                viewModel.startLocationUpdates()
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
        if (hasLocationPermission()) {
            viewModel.startLocationUpdates()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }
}
