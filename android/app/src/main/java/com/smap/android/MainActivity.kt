@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.data.province.MultiProvinceTileSource
import com.smap.core.data.province.ProvinceCoverage
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.database.datastore.SpeedAlertPreferences
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LocalMapCameraMoving
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.BridgeSegment
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.navigation.GpsTick
import com.smap.feature.activity.ActivityScreen
import com.smap.feature.contribution.PoiContributionDraft
import com.smap.feature.contribution.PoiContributionRoute
import com.smap.feature.contribution.PoiContributionViewModel
import com.smap.feature.contribution.resolvePointLabel
import com.smap.feature.map.MapRoute
import com.smap.feature.map.MapRouteLine
import com.smap.feature.map.MapViewModel
import com.smap.feature.map.SMapMiniMapCard
import com.smap.feature.map.SMapMiniMapMode
import com.smap.feature.map.SavedCameraState
import com.smap.feature.map.stablePuckBearing
import com.smap.feature.navigation.NavigationSpeedometerViewModel
import com.smap.feature.routing.DrawingControls
import com.smap.feature.routing.DrawingTarget
import com.smap.feature.routing.MapCenterPickerAction
import com.smap.feature.routing.MapCenterPickerTarget
import com.smap.feature.routing.MultiStopRouteRequest
import com.smap.feature.routing.RouteDrawingViewModel
import com.smap.feature.routing.RoutePlace
import com.smap.feature.routing.RoutePreviewViewModel
import com.smap.feature.routing.RouteStopsBannerActions
import com.smap.feature.routing.RouteStopsTopBanner
import com.smap.feature.routing.SavedRoute
import com.smap.feature.routing.append
import com.smap.feature.search.MapResultsSheet
import com.smap.feature.search.SearchCategoryChips
import com.smap.feature.search.SearchCategoryId
import com.smap.feature.search.SearchLauncherBar
import com.smap.feature.search.SearchTargetMode
import com.smap.feature.search.SearchThisAreaButton
import com.smap.feature.search.SearchViewModel
import dagger.hilt.android.AndroidEntryPoint
import dev.chrisbanes.haze.HazeState
import javax.inject.Inject
import kotlinx.coroutines.launch

private const val NLU_PREWARM_DELAY_MS = 1_000L

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var multiProvinceTileSource: MultiProvinceTileSource

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ConfiguredApp(this, multiProvinceTileSource)
        }
    }
}

@Composable
internal fun SplashScreen(onContinue: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(SMapTheme.spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(R.drawable.smap_logo),
            contentDescription = stringResource(R.string.app_name),
            modifier = Modifier.size(SMapTheme.spacing.splashLogoSize).padding(bottom = SMapTheme.spacing.md)
        )
        Text(
            text = stringResource(R.string.app_name),
            style = SMapTheme.typography.display,
            color = SMapTheme.colors.content
        )
        Text(
            text = stringResource(DesignSystemR.string.app_tagline),
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.mutedContent
        )
        SMapButton(
            text = stringResource(R.string.splash_continue),
            onClick = onContinue,
            modifier = Modifier.padding(top = SMapTheme.spacing.xl)
        )
    }
}

@Composable
internal fun OnboardingScreen(onContinue: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(SMapTheme.spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.onboarding_title),
            style = SMapTheme.typography.title,
            color = SMapTheme.colors.content
        )
        Text(
            text = stringResource(R.string.onboarding_body),
            modifier = Modifier.padding(top = SMapTheme.spacing.md),
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.mutedContent
        )
        SMapButton(
            text = stringResource(R.string.onboarding_continue),
            onClick = onContinue,
            modifier = Modifier.padding(top = SMapTheme.spacing.xl)
        )
    }
}

@Composable
internal fun TripHistoryTab(bottomContentPadding: Dp, tileSource: MultiProvinceTileSource? = null) {
    ActivityScreen(hiltViewModel(), bottomContentPadding) { points ->
        val context = LocalContext.current
        val tiles = remember(context, tileSource, points.firstOrNull()) {
            findInstalledTilesForPoint(context, tileSource, points.firstOrNull())?.uri
        }
        SMapMiniMapCard(
            pmtilesUri = tiles,
            primaryPoint = points.firstOrNull(),
            secondaryPoint = points.lastOrNull().takeIf { points.size > 1 },
            linePoints = points,
            mode = SMapMiniMapMode.POLYLINE
        )
    }
}

@Composable
@Suppress("CyclomaticComplexMethod", "LongMethod")
internal fun MapTabScreen(
    places: PoiContributionViewModel,
    routes: RouteDrawingViewModel,
    simulatedPosition: GeoPoint?,
    home: HomeMapUi
) {
    val mapModel: MapViewModel = hiltViewModel()
    val mapExploreModel: MapExploreOverlayViewModel = hiltViewModel()
    val mapPlaces by mapExploreModel.uiState.collectAsStateWithLifecycle()
    val speedometerModel: NavigationSpeedometerViewModel = hiltViewModel()
    val location by mapModel.uiState.collectAsState()
    val placeState by places.uiState.collectAsState()
    val drawing by routes.ui.collectAsState()
    val navigationBearing = stablePuckBearing(
        drawing.bearing,
        drawing.navigation.currentSpeedKmh / GpsTick.MPS_TO_KMH,
        location.headingDegrees
    )
    // MapRoute pauses fused updates during guidance. Keep the last fix for the handoff to preview.
    LaunchedEffect(drawing.position, navigationBearing, drawing.navigating) {
        if (drawing.navigating) {
            drawing.position?.let { mapModel.updateNavigationFix(it, navigationBearing) }
        }
    }
    var wasNavigating by remember { mutableStateOf(false) }
    LaunchedEffect(drawing.navigating) {
        if (wasNavigating && !drawing.navigating && !home.searchTargetMode.fromActiveNavigation) {
            speedometerModel.clearSessionLimit()
        }
        wasNavigating = drawing.navigating
    }
    LaunchedEffect(home.search) {
        kotlinx.coroutines.delay(NLU_PREWARM_DELAY_MS)
        home.search.warmUp()
    }
    val routePreviewModel: RoutePreviewViewModel = hiltViewModel()
    val routePreview by routePreviewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var center by remember { mutableStateOf<GeoPoint?>(null) }
    var centerRequest by remember { mutableIntStateOf(0) }
    var isPickingPoiLocation by remember { mutableStateOf(false) }
    var pendingCreateAtCenter by remember { mutableStateOf(false) }
    var resultsSheetCollapseRequest by remember { mutableIntStateOf(0) }
    var routeBannerExpanded by rememberSaveable(routePreview.visible) { mutableStateOf(true) }
    val searchUiState by home.search.uiState.collectAsState()
    var selectedCategory by remember { mutableStateOf(SearchCategoryId.ALL) }
    val isPickingCenterPoint = isPickingPoiLocation || home.isPickingRoutePointOnMap
    LaunchedEffect(placeState.saved) {
        if (placeState.saved != null) {
            Toast.makeText(context, R.string.contribution_draft_saved_toast, Toast.LENGTH_SHORT).show()
            places.consumeSavedNotice()
            if (home.contributionEditSession is ContributionMapEditSession.Poi) {
                home.contributionEditCallbacks?.onCancel?.invoke()
            }
        }
    }
    LaunchedEffect(home.pendingBookmarkAction) {
        val action = home.pendingBookmarkAction ?: return@LaunchedEffect
        home.onConsumePendingBookmarkAction()
        if (home.tiles == null) {
            home.requestMap()
            return@LaunchedEffect
        }
        when (action) {
            PendingBookmarkAction.DrawNewRoute -> {
                places.select(null)
                routePreviewModel.dismiss()
                routes.change(emptyList(), current = null)
            }
            is PendingBookmarkAction.OpenSavedRoute -> {
                places.select(null)
                routePreviewModel.dismiss()
                routes.change(
                    points = action.route.points,
                    current = action.route,
                    labels = action.route.labels
                )
            }
            is PendingBookmarkAction.DirectionsToPlace -> {
                places.select(null)
                val origin = simulatedPosition ?: location.location ?: drawing.position
                val destProvince = home.tiles.provinceFor(action.place.point, home.preferredProvince)
                if (origin == null) {
                    routePreviewModel.requestMultiStopRoute(
                        MultiStopRouteRequest(
                            origin = null,
                            stops = emptyList(),
                            destination = RoutePlace(
                                point = action.place.point,
                                name = action.place.name.ifBlank { action.place.address }
                            ),
                            preferredProvinceCode = destProvince,
                            showPreview = false
                        )
                    )
                    home.openRouteSlotSearch(SearchTargetMode.PickOrigin())
                } else {
                    routePreviewModel.requestRoute(
                        origin = origin,
                        destination = action.place.point,
                        destinationName = action.place.name,
                        preferredProvinceCode = destProvince
                    )
                }
            }
        }
    }
    LaunchedEffect(searchUiState.mapResultsSessionId) {
        resultsSheetCollapseRequest = 0
        if (searchUiState.mapQuery != null) {
            selectedCategory = SearchCategoryId.ALL
        }
    }
    val dismissMapResults: (Boolean) -> Unit = { restorePreviousMode ->
        val wasFromActiveNav = restorePreviousMode && home.searchTargetMode.fromActiveNavigation
        val wasPickingRouteSlot =
            restorePreviousMode && home.searchTargetMode != SearchTargetMode.Normal && !wasFromActiveNav
        selectedCategory = SearchCategoryId.ALL
        resultsSheetCollapseRequest = 0
        home.onResetSearchTargetMode()
        home.onDismissMapResults()
        if (wasFromActiveNav) {
            routes.resumeNavigation()
        } else if (wasPickingRouteSlot && routePreviewModel.uiState.value.hasActivePlan && !drawing.navigating) {
            routePreviewModel.reopenPreview()
        }
    }
    val pmtilesUri = home.tiles?.uri
    val editSession = home.contributionEditSession
    val canSearch = !drawing.active && !drawing.navigating && !routePreview.visible && editSession == null
    val poiOverlayOpen = placeState.selected != null || placeState.draft != null
    val restoreSearchResults by rememberUpdatedState(home.restoreSearchResults)
    LaunchedEffect(canSearch, poiOverlayOpen) {
        if (canSearch && !poiOverlayOpen) restoreSearchResults()
    }
    val showResults = searchUiState.showingMapResults &&
        !poiOverlayOpen &&
        editSession == null &&
        (canSearch || home.searchTargetMode.fromActiveNavigation)
    val exploreTiles = home.tiles.takeIf { canSearch && !showResults && !isPickingCenterPoint }
    LaunchedEffect(exploreTiles) { mapExploreModel.setExploreTiles(exploreTiles) }
    val activePoint = simulatedPosition ?: location.location ?: center
    val activeProvince = home.tiles?.provinceFor(activePoint, home.preferredProvince)
    val selectPoi: (PoiItem) -> Unit = { home.selectResult(places, it) }
    val applyRouteSlotPlace: (RoutePlace) -> Unit = { chosenPlace ->
        if (home.onApplyContributionMapPick != null && editSession != null) {
            home.onApplyContributionMapPick.invoke(chosenPlace.point, chosenPlace.name)
            home.onResetSearchTargetMode()
        } else {
            val mode = home.searchTargetMode
            val province = home.tiles?.provinceFor(chosenPlace.point, activeProvince)
            applySearchTargetPlace(
                mode = mode,
                chosenPlace = chosenPlace,
                context = RouteSlotApplyContext(
                    currentOrigin = simulatedPosition ?: location.location ?: drawing.position,
                    province = province,
                    routePreviewModel = routePreviewModel,
                    routes = routes
                )
            )
            home.onResetSearchTargetMode()
        }
    }
    SideEffect {
        val provinceLower = activeProvince.orEmpty().lowercase(java.util.Locale.US)
        val dataVersion = home.resolveBaseDataVersion(activeProvince)
        routes.provinceCode = activeProvince
        places.activeProvinceId = provinceLower
        places.activeBaseDataVersion = dataVersion
        speedometerModel.activeProvinceId = provinceLower
        speedometerModel.activeBaseDataVersion = dataVersion
        home.search.updateUserLocation(activePoint)
    }
    val poiInteraction = home.interaction(
        origin = simulatedPosition ?: location.location ?: drawing.position,
        activeProvince = activeProvince
    )
    var editFitRequest by remember { mutableIntStateOf(0) }
    ContributionEditEffects(
        session = editSession,
        tiles = home.tiles,
        activeProvince = activeProvince,
        places = places,
        routes = routes,
        onTransformSession = home.contributionEditCallbacks?.onTransformSession,
        onRequestFit = { editFitRequest++ }
    )
    var isMapCameraMoving by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalMapCameraMoving provides (isMapCameraMoving || drawing.navigating)) {
        Box(modifier = Modifier.fillMaxSize()) {
            MapRoute(
                pmtilesUri = pmtilesUri,
                onCameraMovingChanged = { isMapCameraMoving = it },
                onAddPlace = {
                    if (pmtilesUri == null) {
                        home.requestMap()
                    } else {
                        places.select(null)
                        pendingCreateAtCenter = true
                        isPickingPoiLocation = true
                    }
                },
                onMapTap = { point, hint ->
                    if (!isPickingCenterPoint && editSession == null) {
                        home.onProvinceFocusConsumed()
                        val province = home.tiles?.provinceFor(hint?.point ?: point, activeProvince)
                        places.selectMapPoint(point, hint, province)
                    }
                },
                hazeState = home.backdrop,
                onPoiSelected = selectPoi,
                searchResultsActive = showResults,
                onEmptySearchMapTap = { resultsSheetCollapseRequest++ },
                fitSearchResults = showResults && searchUiState.fitResults,
                selectedPin = placeState.selected.takeUnless {
                    drawing.navigating || routePreview.visible || editSession != null
                },
                scaleBarBottomPadding = home.bottomPadding,
                showScaleBar = !showResults && !poiOverlayOpen && !isPickingCenterPoint,
                onViewportChanged = home.search::onViewportChanged,
                onExploreViewportChanged = mapExploreModel::onViewportChanged,
                placeOverlays = mapPlaces,
                onSearchResultsFitted = home.search::consumeFitResults,
                viewportPois = if (drawing.navigating || routePreview.visible || editSession != null) {
                    emptyList()
                } else {
                    searchUiState.viewportResults.distinctBy(PoiItem::poiKey)
                },
                focus = when {
                    isPickingPoiLocation && !pendingCreateAtCenter -> placeState.draft?.point
                    editSession != null -> editSession.primaryPoint
                    else -> placeState.selected?.point ?: drawing.focus ?: home.provinceFocusPoint
                },
                initialCenter = home.tiles?.initialFocus(location.location, home.preferredProvince),
                destinationPin = when {
                    editSession != null -> editSession.destinationPinPoint()
                    routePreview.visible -> routePreview.destination
                    else -> drawing.markers.lastOrNull()
                },
                stopPins = when {
                    editSession != null -> editSession.secondaryPinPoints()
                    routePreview.visible || drawing.navigating -> routePreview.stops.map(RoutePlace::point)
                    else -> emptyList()
                },
                initialCachedCamera = home.initialCachedCamera,
                initialDarkMap = home.initialDarkMap,
                tintMapWithTheme = home.tintMapWithTheme,
                onCameraPersisted = home.onCameraPersisted,
                onDarkMapPersisted = home.onDarkMapPersisted,
                onActiveNavSearch = {
                    routes.pauseNavigation()
                    home.openRouteSlotSearch(SearchTargetMode.PickStop(fromActiveNavigation = true))
                },
                onMapInteraction = {
                    if (routePreview.visible && routeBannerExpanded) {
                        routeBannerExpanded = false
                    }
                },
                sketch = drawing.markers,
                navigationPosition = simulatedPosition ?: drawing.position,
                simulated = simulatedPosition != null,
                navigationBearing = navigationBearing,
                line = if (routePreview.visible || editSession != null) emptyList() else drawing.line,
                routeLines = when {
                    editSession != null -> editSession.toOverlayRouteLines()
                    routePreview.visible -> routePreview.mapLines()
                    drawing.line.isNotEmpty() -> listOf(
                        MapRouteLine(
                            points = drawing.line,
                            selected = true,
                            bridgeHighlights = drawing.navigation.activeRoute?.bridgeSegments
                                .orEmpty()
                                .map(BridgeSegment::approachAndBridgePoints)
                        )
                    )
                    else -> emptyList()
                },
                routePreviewActive = routePreview.visible && editSession == null,
                contributionEditActive = editSession != null,
                routeFitRequest = routePreview.requestId,
                fitBoundsPoints = editSession?.fitTargetPoints().orEmpty(),
                fitBoundsRequest = editFitRequest,
                drawing = drawing.active,
                drawingInputPaused = isPickingCenterPoint,
                navigating = drawing.navigating,
                onCenter = { center = it },
                centerRequest = centerRequest,
                onCenterPicked = { point ->
                    when {
                        isPickingPoiLocation -> {
                            val province = home.tiles?.provinceFor(point, activeProvince)
                            if (pendingCreateAtCenter) {
                                places.create(point, province)
                                pendingCreateAtCenter = false
                            } else {
                                places.updateDraftPoint(point, province)
                            }
                            isPickingPoiLocation = false
                        }
                        home.isPickingRoutePointOnMap -> {
                            val province = home.tiles?.provinceFor(point, activeProvince)
                            home.onCancelRouteMapPick()
                            if (editSession != null) {
                                applyRouteSlotPlace(RoutePlace(point = point, name = ""))
                            } else {
                                scope.launch {
                                    val resolved = places.resolvePointLabel(point, province)
                                    val label = resolved?.takeIf(String::isNotBlank) ?: formatCoordLabel(point)
                                    applyRouteSlotPlace(RoutePlace(point = point, name = label))
                                }
                            }
                        }
                        else -> routes.append(point)
                    }
                },
                onSketchPoint = routes::append,
                viewModel = mapModel
            )
            PoiContributionOverlay(
                places,
                location.location,
                routePreviewModel,
                routes,
                poiInteraction,
                home.searchTargetMode,
                applyRouteSlotPlace,
                home.backdrop,
                { dismissMapResults(false) },
                isPickingCenterPoint,
                onChangeLocation = { draft ->
                    places.updateDraft(draft)
                    pendingCreateAtCenter = false
                    isPickingPoiLocation = true
                }
            )
            val cancelCenterPicker: () -> Unit = {
                pendingCreateAtCenter = false
                isPickingPoiLocation = false
                if (home.isPickingRoutePointOnMap) {
                    home.onCancelRouteMapPick()
                    val wasFromActiveNav = home.searchTargetMode.fromActiveNavigation
                    val reopen = !wasFromActiveNav &&
                        routePreviewModel.uiState.value.hasActivePlan &&
                        !drawing.navigating
                    home.onResetSearchTargetMode()
                    if (wasFromActiveNav) {
                        routes.resumeNavigation()
                    } else if (reopen) {
                        routePreviewModel.reopenPreview()
                    }
                }
            }
            val editCallbacks = home.contributionEditCallbacks
            val showEditOverlay = editSession != null && editCallbacks != null
            BackHandler(enabled = showEditOverlay && !isPickingCenterPoint && !poiOverlayOpen) {
                editCallbacks?.onCancel?.invoke()
            }
            BackHandler(enabled = isPickingCenterPoint) {
                cancelCenterPicker()
            }
            if (!isPickingCenterPoint) {
                DrawingTarget(
                    center = center,
                    model = routes,
                    onPickCenter = { centerRequest++ },
                    hazeState = home.backdrop
                )
            } else {
                MapCenterPickerTarget(
                    center = center,
                    enabled = center != null,
                    action = MapCenterPickerAction(
                        com.smap.feature.contribution.R.string.poi_form_confirm_location
                    ) { centerRequest++ },
                    cancelAction = MapCenterPickerAction(DesignSystemR.string.common_cancel, cancelCenterPicker),
                    hazeState = home.backdrop
                )
            }
            MapBottomControls(
                home,
                routes,
                onStopNavigation = {
                    val latest = simulatedPosition ?: location.location ?: routes.ui.value.position
                    routes.exit()
                    routePreviewModel.reopenPreview(latestLocation = latest)
                },
                showResults,
                selectPoi,
                { dismissMapResults(true) },
                location.location != null,
                activeProvince,
                resultsSheetCollapseRequest
            )
            if (!showResults && !poiOverlayOpen && editSession == null) {
                RoutePreviewOverlay(
                    state = routePreview,
                    previewModel = routePreviewModel,
                    routes = routes,
                    places = places,
                    onAddStop = { home.openRouteSlotSearch(SearchTargetMode.PickStop()) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = home.bottomPadding),
                    hazeState = home.backdrop
                )
            }
            if (routePreview.visible && !showResults && editSession == null) {
                RouteStopsTopBanner(
                    state = routePreview,
                    expanded = routeBannerExpanded,
                    actions = RouteStopsBannerActions(
                        onToggleExpanded = { routeBannerExpanded = !routeBannerExpanded },
                        onEditOrigin = { home.openRouteSlotSearch(SearchTargetMode.PickOrigin()) },
                        onEditStop = { index -> home.openRouteSlotSearch(SearchTargetMode.PickStop(index)) },
                        onRemoveStop = routePreviewModel::removeStop,
                        onEditDestination = { home.openRouteSlotSearch(SearchTargetMode.PickDestination()) },
                        onReverse = routePreviewModel::reverseRoute
                    ),
                    modifier = Modifier.align(Alignment.TopCenter),
                    hazeState = home.backdrop
                )
            }
            if (canSearch) {
                MapSearchControls(home, home.search, selectedCategory) { selectedCategory = it }
            }
            if (showEditOverlay && !isPickingCenterPoint && !poiOverlayOpen) {
                ContributionEditTopBanner(
                    session = editSession,
                    callbacks = editCallbacks,
                    modifier = Modifier.align(Alignment.TopCenter),
                    hazeState = home.backdrop
                )
                ContributionEditDockedSheet(
                    session = editSession,
                    callbacks = editCallbacks,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = home.bottomPadding),
                    hazeState = home.backdrop
                )
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun MapBottomControls(
    home: HomeMapUi,
    routes: RouteDrawingViewModel,
    onStopNavigation: () -> Unit,
    showResults: Boolean,
    selectPoi: (PoiItem) -> Unit,
    onDismissMapResults: () -> Unit,
    hasLocation: Boolean,
    activeProvince: String?,
    resultsSheetCollapseRequest: Int
) {
    val drawing by routes.ui.collectAsState()
    Box(
        (if (showResults) Modifier.zIndex(1f) else Modifier)
            .fillMaxSize()
            .padding(bottom = home.bottomPadding)
    ) {
        if (showResults) {
            val state by home.search.uiState.collectAsState()
            BackHandler(onBack = onDismissMapResults)
            MapResultsSheet(
                state,
                onSelected = selectPoi,
                onDismiss = onDismissMapResults,
                modifier = Modifier.align(Alignment.BottomCenter),
                collapseRequest = resultsSheetCollapseRequest,
                hazeState = home.backdrop
            )
        } else {
            DrawingControls(
                routes,
                home.tiles != null,
                home.openWaypointSearch,
                hazeState = home.backdrop
            )
        }
        val province = activeProvince
        val freeDrive = if (home.tiles != null && hasLocation && !drawing.navigating) {
            val fixes = remember(routes, province) { routes.observeFreeDrive(province) }
            fixes.collectAsStateWithLifecycle(initialValue = null).value
        } else {
            null
        }
        NavigationOverlay(
            routes = routes,
            mapModel = hiltViewModel(),
            state = drawing.navigation,
            freeDrive = freeDrive,
            speedAlerts = home.speedAlerts,
            onStopNavigation = onStopNavigation,
            hazeState = home.backdrop
        )
        drawing.navigation.waypointSkipProposal?.let { proposal ->
            WaypointSkipBanner(
                proposal = proposal,
                labels = drawing.points.map { drawing.labels[it].orEmpty().lineSequence().first() },
                onDismiss = routes::dismissWaypointSkip,
                onConfirm = routes::confirmWaypointSkip,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = SMapTheme.spacing.lg),
                hazeState = home.backdrop
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun PoiContributionOverlay(
    places: PoiContributionViewModel,
    location: GeoPoint?,
    routePreviewModel: RoutePreviewViewModel,
    routes: RouteDrawingViewModel,
    interaction: MapPoiInteraction,
    searchTargetMode: SearchTargetMode,
    onApplyRouteSlot: (RoutePlace) -> Unit,
    hazeState: HazeState?,
    onDismissMapResults: () -> Unit,
    isPickingLocation: Boolean,
    onChangeLocation: (PoiContributionDraft) -> Unit
) {
    val directionsLabelRes = when (searchTargetMode) {
        is SearchTargetMode.Normal -> com.smap.feature.contribution.R.string.poi_quick_directions
        is SearchTargetMode.PickOrigin -> com.smap.feature.contribution.R.string.poi_quick_pick_origin
        is SearchTargetMode.PickStop -> com.smap.feature.contribution.R.string.poi_quick_pick_stop
        is SearchTargetMode.PickDestination -> com.smap.feature.contribution.R.string.poi_quick_pick_destination
    }
    PoiContributionRoute(
        viewModel = places,
        location = location,
        mapShareUrl = BuildConfig.PLACE_SHARE_MAP_URL,
        directionsLabelRes = directionsLabelRes,
        isPickingLocation = isPickingLocation,
        onChangeLocation = onChangeLocation,
        hazeState = hazeState,
        onDirections = { poi ->
            if (searchTargetMode != SearchTargetMode.Normal) {
                val label = poi.name.ifBlank { poi.address }
                places.select(null)
                onApplyRouteSlot(RoutePlace(point = poi.point, name = label))
                onDismissMapResults()
            } else if (!interaction.offlineMapAvailable) {
                interaction.requestMap()
            } else if (interaction.origin == null) {
                routePreviewModel.requestMultiStopRoute(
                    MultiStopRouteRequest(
                        origin = null,
                        stops = emptyList(),
                        destination = RoutePlace(point = poi.point, name = poi.name.ifBlank { poi.address }),
                        preferredProvinceCode = interaction.resolveProvince(poi.point),
                        showPreview = false
                    )
                )
                places.select(null)
                onDismissMapResults()
                interaction.openRouteSlotSearch(SearchTargetMode.PickOrigin())
            } else {
                routePreviewModel.requestRoute(
                    origin = interaction.origin,
                    destination = poi.point,
                    destinationName = poi.name,
                    preferredProvinceCode = interaction.resolveProvince(poi.point)
                )
                places.select(null)
                onDismissMapResults()
            }
        },
        onDrawRoute = { poi ->
            if (!interaction.offlineMapAvailable) {
                interaction.requestMap()
            } else {
                routes.addPlace(poi, newRoute = true)
                places.select(null)
                onDismissMapResults()
            }
        }
    )
}

internal data class MapPoiInteraction(
    val origin: GeoPoint?,
    val preferredProvinceCode: String?,
    val offlineMapAvailable: Boolean,
    val requestMap: () -> Unit,
    val resolveProvince: (GeoPoint) -> String? = { preferredProvinceCode },
    val openRouteSlotSearch: (SearchTargetMode) -> Unit = {}
)

internal sealed interface PendingBookmarkAction {
    data object DrawNewRoute : PendingBookmarkAction
    data class OpenSavedRoute(val route: SavedRoute) : PendingBookmarkAction
    data class DirectionsToPlace(val place: PoiItem) : PendingBookmarkAction
}

internal data class HomeMapUi(
    val tiles: InstalledTiles?,
    val backdrop: HazeState?,
    val bottomPadding: Dp,
    val openSearch: () -> Unit,
    val openWaypointSearch: () -> Unit,
    val openRouteSlotSearch: (SearchTargetMode) -> Unit = {},
    val searchTargetMode: SearchTargetMode = SearchTargetMode.Normal,
    val onResetSearchTargetMode: () -> Unit = {},
    val isPickingRoutePointOnMap: Boolean = false,
    val onCancelRouteMapPick: () -> Unit = {},
    val pendingBookmarkAction: PendingBookmarkAction? = null,
    val onConsumePendingBookmarkAction: () -> Unit = {},
    val search: SearchViewModel,
    val requestMap: () -> Unit,
    val speedAlerts: SpeedAlertPreferences,
    val restoreSearchResults: () -> Unit,
    val onMapResultSelected: () -> Unit,
    val onDismissMapResults: () -> Unit = { search.dismissMapResults() },
    val onNewMapSearchStarted: () -> Unit = {},
    val initialCachedCamera: SavedCameraState? = null,
    val initialDarkMap: Boolean? = null,
    val tintMapWithTheme: Boolean = true,
    val onCameraPersisted: (SavedCameraState) -> Unit = {},
    val onDarkMapPersisted: (Boolean) -> Unit = {},
    val preferredProvince: String? = null,
    val provinceFocusPoint: GeoPoint? = null,
    val onProvinceFocusConsumed: () -> Unit = {},
    val resolveBaseDataVersion: (String?) -> String = { "1.2.2" },
    val contributionEditSession: ContributionMapEditSession? = null,
    val contributionEditCallbacks: ContributionMapEditCallbacks? = null,
    val onApplyContributionMapPick: ((GeoPoint, String) -> Unit)? = null
) {
    fun interaction(origin: GeoPoint?, activeProvince: String?) = MapPoiInteraction(
        origin = origin,
        preferredProvinceCode = activeProvince,
        offlineMapAvailable = tiles != null,
        requestMap = requestMap,
        resolveProvince = { point -> tiles?.provinceFor(point, activeProvince) },
        openRouteSlotSearch = openRouteSlotSearch
    )

    fun selectResult(places: PoiContributionViewModel, poi: PoiItem) {
        onProvinceFocusConsumed()
        if (search.suspendMapResultsForPoi()) {
            onMapResultSelected()
        }
        places.select(poi)
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.MapSearchControls(
    home: HomeMapUi,
    searchViewModel: SearchViewModel,
    selectedCategory: String,
    selectCategory: (String) -> Unit
) {
    val searchUiState by searchViewModel.uiState.collectAsState()
    Column(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .padding(top = SMapTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        SearchLauncherBar(
            onClick = home.openSearch,
            query = searchUiState.mapQuery,
            hazeState = home.backdrop,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md)
        )
        SearchCategoryChips(
            selectedCategory = selectedCategory.takeIf {
                searchUiState.showingMapResults && searchUiState.mapQuery == null
            } ?: SearchCategoryId.ALL,
            onCategorySelected = {
                if (home.tiles == null) {
                    home.requestMap()
                } else {
                    home.onNewMapSearchStarted()
                    selectCategory(it)
                    searchViewModel.searchThisArea(it)
                }
            },
            hazeState = home.backdrop
        )
        SearchThisAreaButton(
            isVisible = home.tiles != null && searchUiState.shouldShowSearchThisArea,
            isLoading = searchUiState.isViewportSearchLoading,
            onClick = { searchViewModel.searchThisArea(selectedCategory, repeatQuery = true) },
            modifier = Modifier.align(Alignment.CenterHorizontally),
            hazeState = home.backdrop
        )
    }
}

internal data class InstalledProvincePack(
    val code: String,
    val uri: String,
    val coverage: ProvinceCoverage?
)

internal data class InstalledTiles(
    val province: String,
    val uri: String,
    val coverage: ProvinceCoverage?,
    val provinces: List<InstalledProvincePack> = emptyList()
) {
    fun provinceFor(point: GeoPoint?, preferred: String? = null): String {
        val candidates = if (point != null) {
            provinces.filter { it.coverage?.bounds?.contains(point) == true }
        } else {
            emptyList()
        }
        val match = when {
            point != null && candidates.isNotEmpty() -> {
                candidates.firstOrNull { it.code == preferred }
                    ?: candidates.minByOrNull { pack ->
                        val center = pack.coverage?.center ?: return@minByOrNull Double.MAX_VALUE
                        MapGeometryUtils.haversineMeters(point, center)
                    }
            }
            preferred != null && provinces.any { it.code == preferred } -> provinces.first { it.code == preferred }
            else -> null
        }
        return match?.code ?: province
    }

    fun initialFocus(location: GeoPoint?, explicitProvince: String? = null): GeoPoint? {
        if (explicitProvince != null) {
            val match = provinces.firstOrNull { it.code == explicitProvince }?.coverage?.center
            if (match != null) return match
        }
        val coveredByAny = location != null && provinces.any { it.coverage?.bounds?.contains(location) == true }
        val coveredByPrimary = location != null && coverage?.bounds?.contains(location) == true
        return if (coverage == null || coveredByAny || coveredByPrimary) null else coverage.center
    }
}

private data class InstalledTilesCacheKey(val path: String, val lastModified: Long)

private val installedTilesCache = mutableMapOf<InstalledTilesCacheKey, InstalledProvincePack>()

private fun findInstalledTiles(
    context: android.content.Context,
    tileSource: MultiProvinceTileSource? = null,
    preferred: String? = null
): InstalledTiles? {
    val layout = ProvinceStorageLayout(context.filesDir)
    val entries = layout.listInstalledProvinceCodes()
        .sorted()
        .mapNotNull { code ->
            val file = layout.tilesFile(code)
            if (!file.isFile) return@mapNotNull null
            val lastModified = file.lastModified()
            val key = InstalledTilesCacheKey(file.absolutePath, lastModified)
            val pack = installedTilesCache.getOrPut(key) {
                InstalledProvincePack(code, Uri.fromFile(file).toString(), ProvinceCoverage.read(file))
            }
            pack to lastModified
        }
    val meta = tileSource?.syncInstalledArchives()
    val selected = entries.maxWithOrNull(
        compareBy<Pair<InstalledProvincePack, Long>> { it.first.code == preferred }.thenBy { it.second }
    )?.first ?: return null
    val packs = entries.map { it.first }
    val resolvedUri = if (packs.size >= 2 && meta != null) {
        tileSource.tileJsonUrl(meta.fingerprint)
    } else {
        selected.uri
    }
    return InstalledTiles(selected.code, resolvedUri, selected.coverage, packs)
}

internal fun findInstalledTilesForPoint(
    context: android.content.Context,
    tileSource: MultiProvinceTileSource? = null,
    point: GeoPoint?
): InstalledTiles? = findInstalledTiles(context, tileSource)?.let { base ->
    val match = if (point != null && base.provinces.size < 2) {
        base.provinces.firstOrNull { it.coverage?.bounds?.contains(point) == true }
    } else {
        null
    }
    match?.let { base.copy(province = it.code, uri = it.uri, coverage = it.coverage) } ?: base
}

@Composable
internal fun rememberInstalledTiles(
    context: android.content.Context,
    currentRoute: String?,
    preferred: String?,
    installed: Set<String>,
    tileSource: MultiProvinceTileSource? = null
): InstalledTiles? {
    val lifecycleOwner = LocalLifecycleOwner.current
    var tiles by remember(context.filesDir, currentRoute, preferred, installed, tileSource) {
        mutableStateOf(findInstalledTiles(context, tileSource, preferred))
    }
    DisposableEffect(lifecycleOwner, context.filesDir, currentRoute, preferred, installed, tileSource) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tiles = findInstalledTiles(context, tileSource, preferred)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return tiles
}
