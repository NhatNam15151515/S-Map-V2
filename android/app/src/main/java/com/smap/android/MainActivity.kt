@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.feature.activity.ActivityScreen
import com.smap.feature.activity.CompletedTripSheet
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
import com.smap.feature.search.SearchRoute
import com.smap.feature.search.SearchThisAreaButton
import com.smap.feature.search.SearchViewModel
import com.smap.feature.settings.SettingsScreen
import com.smap.feature.settings.SettingsViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ConfiguredApp(this)
        }
    }
}

private object AppRoute {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val SEARCH = "search"
    const val ACTIVITY = "activity"
    const val SETTINGS = "settings"
}

private data class BottomTab(
    val route: String,
    val titleResource: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val contentDescriptionResource: Int
)

@Composable
internal fun SMapNavigation(activity: Activity, settings: SettingsViewModel, alerts: Boolean) {
    val navController = rememberNavController()
    val places: PoiContributionViewModel = hiltViewModel()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in setOf(AppRoute.HOME, AppRoute.SEARCH, AppRoute.ACTIVITY, AppRoute.SETTINGS)

    CompletedTripSheet(hiltViewModel())
    Scaffold(
        containerColor = SMapTheme.colors.surface,
        bottomBar = { if (showBottomBar) SMapBottomBar(navController) }
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = AppRoute.SPLASH,
            modifier = Modifier.padding(paddingValues)
        ) {
            composable(AppRoute.SPLASH) {
                SplashScreen(onContinue = { navController.navigate(AppRoute.ONBOARDING) })
            }
            composable(AppRoute.ONBOARDING) {
                OnboardingScreen(
                    onContinue = {
                        navController.navigate(AppRoute.HOME) {
                            popUpTo(AppRoute.SPLASH) { inclusive = true }
                        }
                    }
                )
            }
            composable(AppRoute.HOME) {
                val routes: RouteDrawingViewModel = hiltViewModel()
                SideEffect { routes.speedAlertsEnabled = alerts }
                LocationControls(routes) { point ->
                    MapTabScreen(places, routes, point) { navController.navigate(AppRoute.SEARCH) }
                }
            }
            composable(AppRoute.SEARCH) {
                SearchRoute(
                    onResultSelected = { poi ->
                        places.select(poi)
                        navController.popBackStack(AppRoute.HOME, inclusive = false)
                    },
                    onBack = { navController.popBackStack(AppRoute.HOME, inclusive = false) }
                )
            }
            composable(AppRoute.ACTIVITY) { TripHistoryTab() }
            composable(AppRoute.SETTINGS) {
                SettingsScreen(settings, activity, BuildConfig.API_BASE_URL, BuildConfig.GOOGLE_WEB_CLIENT_ID)
            }
        }
    }
}

@Composable
private fun SMapBottomBar(navController: NavHostController) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val tabs = listOf(
        BottomTab(AppRoute.HOME, DesignSystemR.string.home, Icons.Default.Home, DesignSystemR.string.home),
        BottomTab(AppRoute.SEARCH, DesignSystemR.string.search, Icons.Default.Search, R.string.tab_search_description),
        BottomTab(
            AppRoute.ACTIVITY,
            DesignSystemR.string.activity,
            Icons.Default.History,
            R.string.tab_activity_description
        ),
        BottomTab(
            AppRoute.SETTINGS,
            DesignSystemR.string.settings,
            Icons.Default.Settings,
            R.string.tab_settings_description
        )
    )

    LiquidGlassPill(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.xs)
    ) {
        NavigationBar(containerColor = androidx.compose.ui.graphics.Color.Transparent) {
            tabs.forEach { tab ->
                val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                NavigationBarItem(
                    selected = selected,
                    onClick = {
                        navController.navigate(tab.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = stringResource(tab.contentDescriptionResource)
                        )
                    },
                    label = {
                        Text(text = stringResource(tab.titleResource), style = SMapTheme.typography.label)
                    }
                )
            }
        }
    }
}

@Composable
private fun SplashScreen(onContinue: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(SMapTheme.spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.smap_logo),
            contentDescription = stringResource(R.string.app_name),
            modifier = Modifier
                .size(SPLASH_LOGO_SIZE_DP.dp)
                .padding(bottom = SMapTheme.spacing.md)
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
private fun OnboardingScreen(onContinue: () -> Unit) {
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
private fun TripHistoryTab() {
    ActivityScreen(hiltViewModel()) { points ->
        val context = LocalContext.current
        val tiles = remember(context) { findInstalledTiles(context)?.uri }
        MapLibreScreen(uiState = MapUiState(tiles, line = points, replay = true), onAddPlace = {})
    }
}

@Composable
private fun MapTabScreen(
    places: PoiContributionViewModel,
    routes: RouteDrawingViewModel,
    simulatedPosition: GeoPoint?,
    onOpenSearch: () -> Unit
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
    val context = LocalContext.current
    val pmtilesUri = rememberInstalledTiles(context, routes)
    val poiInteraction = MapPoiInteraction(
        origin = simulatedPosition ?: location.location ?: drawing.position,
        preferredProvinceCode = routes.provinceCode,
        offlineMapAvailable = pmtilesUri != null
    )
    Box(modifier = Modifier.fillMaxSize()) {
        val focus = placeState.selected ?: placeState.saved
        MapRoute(
            pmtilesUri = pmtilesUri,
            onAddPlace = places::create,
            onPoiSelected = places::select,
            onViewportChanged = searchViewModel::onViewportChanged,
            viewportPois = (listOfNotNull(focus) + searchUiState.viewportResults).distinctBy(PoiItem::poiKey),
            focus = placeState.selected?.point ?: drawing.current?.points?.firstOrNull(),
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
        DrawingControls(routes, center, pmtilesUri != null)
        NavigationOverlay(routes, mapModel, drawing.navigation)
        RoutePreviewOverlay(routePreview, routePreviewModel, routes, places)
        if (!drawing.active) {
            MapSearchControls(onOpenSearch, searchViewModel, selectedCategory) { selectedCategory = it }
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
    val context = LocalContext.current
    PoiContributionRoute(
        viewModel = places,
        location = location,
        onDirections = { poi ->
            routePreviewModel.requestRoute(
                origin = interaction.origin,
                destination = poi.point,
                destinationName = poi.name,
                preferredProvinceCode = interaction.preferredProvinceCode
            )
            places.select(null)
        },
        onDrawRoute = { poi ->
            if (!interaction.offlineMapAvailable) {
                Toast.makeText(context, com.smap.feature.map.R.string.map_download_required, Toast.LENGTH_SHORT).show()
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
    val offlineMapAvailable: Boolean
)

@Composable
private fun androidx.compose.foundation.layout.BoxScope.MapSearchControls(
    onOpenSearch: () -> Unit,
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
            onClick = onOpenSearch,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md)
        )
        SearchCategoryChips(
            selectedCategory = selectedCategory,
            onCategorySelected = {
                selectCategory(it)
                searchViewModel.searchThisArea(it)
            }
        )
        SearchThisAreaButton(
            isVisible = searchUiState.shouldShowSearchThisArea,
            isLoading = searchUiState.isViewportSearchLoading,
            onClick = { searchViewModel.searchThisArea(selectedCategory) },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

private data class InstalledTiles(val province: String, val uri: String)

private fun findInstalledTiles(context: android.content.Context): InstalledTiles? {
    val layout = ProvinceStorageLayout(context.filesDir)
    return layout.listInstalledProvinceCodes()
        .sorted()
        .firstOrNull { layout.tilesFile(it).isFile }
        ?.let { InstalledTiles(it, Uri.fromFile(layout.tilesFile(it)).toString()) }
}

@Composable
private fun rememberInstalledTiles(context: android.content.Context, routes: RouteDrawingViewModel): String? {
    val lifecycleOwner = LocalLifecycleOwner.current
    var tiles by remember(context.filesDir) { mutableStateOf(findInstalledTiles(context)) }
    LaunchedEffect(tiles, routes) { routes.provinceCode = tiles?.province }
    DisposableEffect(lifecycleOwner, context.filesDir) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tiles = findInstalledTiles(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return tiles?.uri
}

private const val SPLASH_LOGO_SIZE_DP = 112
