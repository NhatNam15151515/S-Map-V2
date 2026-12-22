@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.net.Uri
import android.os.Bundle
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
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.smap.core.data.province.ProvinceCoverage
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.database.datastore.SpeedAlertPreferences
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.feature.activity.ActivityScreen
import com.smap.feature.contribution.PoiContributionRoute
import com.smap.feature.contribution.PoiContributionViewModel
import com.smap.feature.map.MapLibreScreen
import com.smap.feature.map.MapRoute
import com.smap.feature.map.MapUiState
import com.smap.feature.map.MapViewModel
import com.smap.feature.map.SavedCameraState
import com.smap.feature.routing.DrawingControls
import com.smap.feature.routing.DrawingTarget
import com.smap.feature.routing.RouteDrawingViewModel
import com.smap.feature.routing.RoutePreviewViewModel
import com.smap.feature.routing.append
import com.smap.feature.search.MapResultsSheet
import com.smap.feature.search.SearchCategoryChips
import com.smap.feature.search.SearchCategoryId
import com.smap.feature.search.SearchLauncherBar
import com.smap.feature.search.SearchThisAreaButton
import com.smap.feature.search.SearchViewModel
import dagger.hilt.android.AndroidEntryPoint
import dev.chrisbanes.haze.HazeState

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ConfiguredApp(this)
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
        Button(onClick = onContinue, modifier = Modifier.padding(top = SMapTheme.spacing.xl)) {
            Text(text = stringResource(R.string.splash_continue))
        }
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
        Button(onClick = onContinue, modifier = Modifier.padding(top = SMapTheme.spacing.xl)) {
            Text(text = stringResource(R.string.onboarding_continue))
        }
    }
}

@Composable
internal fun TripHistoryTab(bottomContentPadding: Dp) {
    ActivityScreen(hiltViewModel(), bottomContentPadding) { points ->
        val context = LocalContext.current
        val tiles = remember(context, points.firstOrNull()) {
            findInstalledTilesForPoint(context, points.firstOrNull())?.uri
        }
        MapLibreScreen(
            uiState = MapUiState(
                pmtilesUri = tiles,
                puck = points.firstOrNull(),
                destinationPin = points.lastOrNull().takeIf { points.size > 1 },
                line = points,
                replay = true
            ),
            onAddPlace = {},
            modifier = Modifier.clip(SMapTheme.radius.card)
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
    val location by mapModel.uiState.collectAsState()
    val placeState by places.uiState.collectAsState()
    val drawing by routes.ui.collectAsState()
    val routePreviewModel: RoutePreviewViewModel = hiltViewModel()
    val routePreview by routePreviewModel.uiState.collectAsState()
    var center by remember { mutableStateOf<GeoPoint?>(null) }
    var centerRequest by remember { mutableIntStateOf(0) }
    val searchUiState by home.search.uiState.collectAsState()
    var selectedCategory by remember { mutableStateOf(SearchCategoryId.ALL) }
    LaunchedEffect(placeState.saved) {
        if (placeState.saved != null) home.search.searchThisArea(selectedCategory)
    }
    val pmtilesUri = home.tiles?.uri
    val canSearch = !drawing.active && !drawing.navigating && !routePreview.visible
    val poiOverlayOpen = placeState.selected != null || placeState.draft != null
    val restoreSearchResults by rememberUpdatedState(home.restoreSearchResults)
    LaunchedEffect(canSearch, poiOverlayOpen) {
        if (canSearch && !poiOverlayOpen) restoreSearchResults()
    }
    val showResults = searchUiState.showingMapResults && canSearch
    val selectPoi: (PoiItem) -> Unit = { home.selectResult(places, it) }
    SideEffect { routes.provinceCode = home.tiles?.province }
    val poiInteraction = home.interaction(simulatedPosition ?: location.location ?: drawing.position)
    Box(modifier = Modifier.fillMaxSize()) {
        val focus = placeState.selected
        MapRoute(
            pmtilesUri = pmtilesUri,
            onAddPlace = { if (pmtilesUri == null) home.requestMap() else places.create(it) },
            onMapTap = { point, hint -> places.selectMapPoint(point, hint, home.tiles?.province) },
            hazeState = home.backdrop,
            onPoiSelected = selectPoi,
            fitSearchResults = showResults && searchUiState.fitResults,
            onViewportChanged = home.search::onViewportChanged,
            viewportPois = if (drawing.navigating || routePreview.visible) {
                emptyList()
            } else {
                (listOfNotNull(focus) + searchUiState.viewportResults).distinctBy(PoiItem::poiKey)
            },
            focus = placeState.selected?.point ?: drawing.focus,
            initialCenter = home.tiles?.initialFocus(location.location),
            destinationPin = if (routePreview.visible) routePreview.destination else drawing.markers.lastOrNull(),
            initialCachedCamera = home.initialCachedCamera,
            initialDarkMap = home.initialDarkMap,
            onCameraPersisted = home.onCameraPersisted,
            onDarkMapPersisted = home.onDarkMapPersisted,
            sketch = drawing.markers,
            navigationPosition = simulatedPosition ?: drawing.position,
            simulated = simulatedPosition != null,
            navigationBearing = drawing.bearing,
            line = if (routePreview.visible) emptyList() else drawing.line,
            routeLines = routePreview.mapLines(),
            routePreviewActive = routePreview.visible,
            routeFitRequest = routePreview.requestId,
            drawing = drawing.active,
            navigating = drawing.navigating,
            onCenter = { center = it },
            centerRequest = centerRequest,
            onCenterPicked = routes::append,
            onSketchPoint = routes::append,
            viewModel = mapModel
        )
        PoiContributionOverlay(
            places,
            location.location,
            routePreviewModel,
            routes,
            poiInteraction,
            home.backdrop
        )
        DrawingTarget(
            center = center,
            model = routes,
            onPickCenter = { centerRequest++ },
            hazeState = home.backdrop
        )
        MapBottomControls(home, routes, showResults, selectPoi, location.location != null)
        RoutePreviewOverlay(routePreview, routePreviewModel, routes, places, home.backdrop)
        if (canSearch && !showResults) {
            MapSearchControls(home, home.search, selectedCategory) { selectedCategory = it }
        }
    }
}

@Composable
private fun MapBottomControls(
    home: HomeMapUi,
    routes: RouteDrawingViewModel,
    showResults: Boolean,
    selectPoi: (PoiItem) -> Unit,
    hasLocation: Boolean
) {
    val drawing by routes.ui.collectAsState()
    Box(
        (if (showResults) Modifier.zIndex(1f) else Modifier)
            .fillMaxSize()
            .padding(bottom = home.bottomPadding)
    ) {
        if (showResults) {
            val state by home.search.uiState.collectAsState()
            BackHandler { home.search.dismissMapResults() }
            MapResultsSheet(
                state,
                onSelected = selectPoi,
                onDismiss = home.search::dismissMapResults,
                modifier = Modifier.align(Alignment.BottomCenter),
                hazeState = home.backdrop
            )
        } else {
            DrawingControls(
                routes,
                home.tiles != null,
                home.openWaypointSearch,
                onMapRequired = home.requestMap,
                hazeState = home.backdrop
            )
        }
        val province = home.tiles?.province
        val freeDrive = if (home.tiles != null && hasLocation && !drawing.navigating) {
            val fixes = remember(routes, province) { routes.observeFreeDrive(province) }
            fixes.collectAsStateWithLifecycle(initialValue = null).value
        } else {
            null
        }
        NavigationOverlay(
            routes,
            hiltViewModel(),
            drawing.navigation,
            freeDrive,
            home.speedAlerts,
            home.backdrop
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
    hazeState: HazeState?
) {
    PoiContributionRoute(
        viewModel = places,
        location = location,
        hazeState = hazeState,
        onDirections = { poi ->
            if (interaction.offlineMapAvailable) {
                routePreviewModel.requestRoute(
                    origin = interaction.origin,
                    destination = poi.point,
                    destinationName = poi.name,
                    preferredProvinceCode = interaction.preferredProvinceCode
                )
                places.select(null)
            } else {
                interaction.requestMap()
            }
        },
        onDrawRoute = { poi ->
            if (!interaction.offlineMapAvailable) {
                interaction.requestMap()
            } else {
                routes.addPlace(poi, newRoute = true)
                places.select(null)
            }
        }
    )
}

internal data class MapPoiInteraction(
    val origin: GeoPoint?,
    val preferredProvinceCode: String?,
    val offlineMapAvailable: Boolean,
    val requestMap: () -> Unit
)

internal data class HomeMapUi(
    val tiles: InstalledTiles?,
    val backdrop: HazeState?,
    val bottomPadding: Dp,
    val openSearch: () -> Unit,
    val openWaypointSearch: () -> Unit,
    val search: SearchViewModel,
    val requestMap: () -> Unit,
    val speedAlerts: SpeedAlertPreferences,
    val restoreSearchResults: () -> Unit,
    val onMapResultSelected: () -> Unit,
    val initialCachedCamera: SavedCameraState? = null,
    val initialDarkMap: Boolean? = null,
    val onCameraPersisted: (SavedCameraState) -> Unit = {},
    val onDarkMapPersisted: (Boolean) -> Unit = {}
) {
    fun interaction(origin: GeoPoint?) = MapPoiInteraction(origin, tiles?.province, tiles != null, requestMap)

    fun selectResult(places: PoiContributionViewModel, poi: PoiItem) {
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

internal data class InstalledTiles(val province: String, val uri: String, val coverage: ProvinceCoverage?) {
    fun initialFocus(location: GeoPoint?): GeoPoint? {
        if (coverage == null || (location != null && coverage.bounds.contains(location))) return null
        return coverage.center
    }
}

private data class InstalledTilesCacheKey(val path: String, val lastModified: Long)

private val installedTilesCache = mutableMapOf<InstalledTilesCacheKey, InstalledTiles>()

private fun findInstalledTiles(context: android.content.Context, preferred: String? = null): InstalledTiles? {
    val layout = ProvinceStorageLayout(context.filesDir)
    return layout.listInstalledProvinceCodes()
        .filter { layout.tilesFile(it).isFile }
        .maxWithOrNull(compareBy<String> { it == preferred }.thenBy { layout.tilesFile(it).lastModified() })
        ?.let {
            val file = layout.tilesFile(it)
            val key = InstalledTilesCacheKey(file.absolutePath, file.lastModified())
            installedTilesCache.getOrPut(key) {
                InstalledTiles(it, Uri.fromFile(file).toString(), ProvinceCoverage.read(file))
            }
        }
}

private fun findInstalledTilesForPoint(context: android.content.Context, point: GeoPoint?): InstalledTiles? {
    if (point == null) return findInstalledTiles(context)
    val layout = ProvinceStorageLayout(context.filesDir)
    val installed = layout.listInstalledProvinceCodes()
        .filter { layout.tilesFile(it).isFile }
        .map { code ->
            val file = layout.tilesFile(code)
            val key = InstalledTilesCacheKey(file.absolutePath, file.lastModified())
            installedTilesCache.getOrPut(key) {
                InstalledTiles(code, Uri.fromFile(file).toString(), ProvinceCoverage.read(file))
            }
        }
    return installed.firstOrNull { it.coverage?.bounds?.contains(point) == true } ?: findInstalledTiles(context)
}

@Composable
internal fun rememberInstalledTiles(
    context: android.content.Context,
    currentRoute: String?,
    preferred: String?,
    installed: Set<String>
): InstalledTiles? {
    val lifecycleOwner = LocalLifecycleOwner.current
    var tiles by remember(context.filesDir, currentRoute, preferred, installed) {
        mutableStateOf(findInstalledTiles(context, preferred))
    }
    DisposableEffect(lifecycleOwner, context.filesDir, currentRoute, preferred, installed) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tiles = findInstalledTiles(context, preferred)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return tiles
}
