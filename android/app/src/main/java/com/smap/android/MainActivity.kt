@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.smap.core.data.province.ProvinceCoverage
import com.smap.core.data.province.ProvinceStorageLayout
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
import com.smap.feature.routing.DrawingControls
import com.smap.feature.routing.RouteDrawingViewModel
import com.smap.feature.routing.RoutePreviewViewModel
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
internal fun TripHistoryTab() {
    ActivityScreen(hiltViewModel()) { points ->
        val context = LocalContext.current
        val tiles = remember(context) { findInstalledTiles(context)?.uri }
        MapLibreScreen(uiState = MapUiState(tiles, line = points, replay = true), onAddPlace = {})
    }
}

@Composable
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
    val searchViewModel: SearchViewModel = hiltViewModel()
    val searchUiState by searchViewModel.uiState.collectAsState()
    var selectedCategory by remember { mutableStateOf(SearchCategoryId.ALL) }
    LaunchedEffect(placeState.saved) {
        if (placeState.saved != null) searchViewModel.searchThisArea(selectedCategory)
    }
    val pmtilesUri = home.tiles?.uri
    SideEffect { routes.provinceCode = home.tiles?.province }
    val poiInteraction = MapPoiInteraction(
        origin = simulatedPosition ?: location.location ?: drawing.position,
        preferredProvinceCode = home.tiles?.province,
        offlineMapAvailable = pmtilesUri != null,
        requestMap = home.requestMap
    )
    Box(modifier = Modifier.fillMaxSize()) {
        val focus = placeState.selected ?: placeState.saved
        MapRoute(
            pmtilesUri = pmtilesUri,
            onAddPlace = { if (pmtilesUri == null) home.requestMap() else places.create(it) },
            hazeState = home.backdrop,
            onPoiSelected = places::select,
            onViewportChanged = searchViewModel::onViewportChanged,
            viewportPois = (listOfNotNull(focus) + searchUiState.viewportResults).distinctBy(PoiItem::poiKey),
            focus = placeState.selected?.point ?: drawing.current?.points?.firstOrNull()
                ?: home.tiles?.initialFocus(location.location).takeUnless { drawing.active || routePreview.visible },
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
            onSketchPoint = routes::append,
            viewModel = mapModel
        )
        PoiContributionOverlay(places, location.location, routePreviewModel, routes, poiInteraction)
        Box(Modifier.fillMaxSize().padding(bottom = home.bottomPadding)) {
            DrawingControls(routes, center, pmtilesUri != null, onMapRequired = home.requestMap)
            NavigationOverlay(routes, mapModel, drawing.navigation)
        }
        RoutePreviewOverlay(routePreview, routePreviewModel, routes, places)
        if (!drawing.active) {
            MapSearchControls(home, searchViewModel, selectedCategory) { selectedCategory = it }
        }
    }
}

@Composable
private fun PoiContributionOverlay(
    places: PoiContributionViewModel,
    location: GeoPoint?,
    routePreviewModel: RoutePreviewViewModel,
    routes: RouteDrawingViewModel,
    interaction: MapPoiInteraction
) {
    PoiContributionRoute(
        viewModel = places,
        location = location,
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
                routes.change(listOf(poi.point), current = null)
                places.select(null)
            }
        }
    )
}

private data class MapPoiInteraction(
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
    val requestMap: () -> Unit
)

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
            hazeState = home.backdrop,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md)
        )
        SearchCategoryChips(
            selectedCategory = selectedCategory,
            onCategorySelected = {
                if (home.tiles == null) {
                    home.requestMap()
                } else {
                    selectCategory(it)
                    searchViewModel.searchThisArea(it)
                }
            }
        )
        SearchThisAreaButton(
            isVisible = home.tiles != null && searchUiState.shouldShowSearchThisArea,
            isLoading = searchUiState.isViewportSearchLoading,
            onClick = { searchViewModel.searchThisArea(selectedCategory) },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

internal data class InstalledTiles(val province: String, val uri: String, val coverage: ProvinceCoverage?) {
    fun initialFocus(location: GeoPoint?): GeoPoint? {
        if (coverage == null || (location != null && coverage.bounds.contains(location))) return null
        return coverage.center
    }
}

private fun findInstalledTiles(context: android.content.Context, preferred: String? = null): InstalledTiles? {
    val layout = ProvinceStorageLayout(context.filesDir)
    return layout.listInstalledProvinceCodes()
        .filter { layout.tilesFile(it).isFile }
        .maxWithOrNull(compareBy<String> { it == preferred }.thenBy { layout.tilesFile(it).lastModified() })
        ?.let {
            val file = layout.tilesFile(it)
            InstalledTiles(it, Uri.fromFile(file).toString(), ProvinceCoverage.read(file))
        }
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
