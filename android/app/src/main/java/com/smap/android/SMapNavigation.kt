@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smap.core.database.datastore.SpeedAlertPreferences
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.feature.activity.CompletedTripSheet
import com.smap.feature.contribution.PoiContributionViewModel
import com.smap.feature.routing.RouteDrawingViewModel
import com.smap.feature.search.SearchRoute
import com.smap.feature.search.SearchViewModel
import com.smap.feature.settings.OfflineMapDownloadScreen
import com.smap.feature.settings.ProvinceMapViewModel
import com.smap.feature.settings.SettingsScreen
import com.smap.feature.settings.SettingsViewModel
import com.smap.feature.settings.SpeedAlertSettingsScreen
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

private object AppRoute {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val SEARCH = "search"
    const val ACTIVITY = "activity"
    const val SETTINGS = "settings"
    const val SPEED_ALERT_SETTINGS = "speed_alert_settings"
    const val MAP_DOWNLOADS = "map_downloads"
}

private data class BottomTab(
    val route: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val contentDescriptionResource: Int
)

private val bottomBarRoutes = setOf(AppRoute.HOME, AppRoute.ACTIVITY, AppRoute.SETTINGS)

private const val BACKGROUND_LOGO_LIGHT_ALPHA = 0.12f
private const val BACKGROUND_LOGO_DARK_ALPHA = 0.06f

@Composable
@Suppress("LongMethod")
internal fun SMapNavigation(activity: Activity, settings: SettingsViewModel, alerts: SpeedAlertPreferences) {
    val navController = rememberNavController()
    val search: SearchViewModel = hiltViewModel()
    val searchUiState by search.uiState.collectAsState()
    val places: PoiContributionViewModel = hiltViewModel()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val navigating = isHomeNavigating(backStackEntry.takeIf { currentRoute == AppRoute.HOME })
    val provinceMap: ProvinceMapViewModel = hiltViewModel()
    val tiles = activeMap(activity, currentRoute, provinceMap, places, navController)
    val haze = remember { HazeState() }
    val backdrop = haze.takeIf { tiles != null }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var restoreSearchAfterPoiClose by rememberSaveable { mutableStateOf(false) }
    var restoreMapResultsAfterPoiClose by rememberSaveable { mutableStateOf(false) }
    var showMapNotice by rememberSaveable { mutableStateOf(false) }
    val requestMap = { showMapNotice = true }
    val openSearch = { if (tiles == null) requestMap() else showSearch = true }
    PromptForOfflineMap(currentRoute, tiles, requestMap)
    NavigationWindowEffect(activity, navigating && !showSearch && !(showMapNotice && tiles == null))

    if (showSearch) {
        HomeSearch(
            search = search,
            places = places,
            navController = navController,
            hazeState = backdrop,
            onResultSelectedFromSearch = { restoreSearchAfterPoiClose = true }
        ) { showSearch = false }
    }
    CompletedTripSheet(hiltViewModel())
    val homeMap = HomeMapUi(
        tiles = tiles,
        backdrop = backdrop,
        bottomPadding = 0.dp,
        openSearch = openSearch,
        search = search,
        requestMap = requestMap,
        speedAlerts = alerts,
        restoreSearchResults = {
            if (restoreSearchAfterPoiClose) {
                restoreSearchAfterPoiClose = false
                showSearch = true
            }
            if (restoreMapResultsAfterPoiClose) {
                restoreMapResultsAfterPoiClose = false
                search.restoreMapResultsAfterPoi()
            }
        },
        onMapResultSelected = { restoreMapResultsAfterPoiClose = true }
    )
    SMapNavigationContent(
        currentRoute,
        haze,
        homeMap,
        searchUiState.showingMapResults || navigating,
        navController,
        places,
        settings,
        provinceMap,
        activity
    )
    MapDownloadOverlay(showMapNotice && tiles == null, navController) { showMapNotice = false }
}

@Composable
@Suppress("LongParameterList")
private fun SMapNavigationContent(
    currentRoute: String?,
    haze: HazeState,
    homeMap: HomeMapUi,
    hideHomeBottomBar: Boolean,
    navController: NavHostController,
    places: PoiContributionViewModel,
    settings: SettingsViewModel,
    provinceMap: ProvinceMapViewModel,
    activity: Activity
) {
    SMapScaffold(
        currentRoute,
        haze,
        homeMap,
        hideHomeBottomBar,
        navController::selectTab
    ) { map, modifier, bottomBarContentPadding ->
        SMapNavHost(
            navController,
            places,
            settings,
            provinceMap,
            activity,
            map,
            modifier,
            bottomBarContentPadding
        )
    }
}

@Composable
private fun PromptForOfflineMap(currentRoute: String?, tiles: InstalledTiles?, requestMap: () -> Unit) {
    var promptedForMaps by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(currentRoute, tiles) {
        if (tiles != null) promptedForMaps = false
        if (tiles == null && currentRoute == AppRoute.HOME && !promptedForMaps) {
            promptedForMaps = true
            requestMap()
        }
    }
}

// The scaffold receives independent navigation, layout, and content inputs.
@Suppress("LongParameterList")
@Composable
private fun SMapScaffold(
    currentRoute: String?,
    haze: HazeState,
    homeMap: HomeMapUi,
    hideHomeBottomBar: Boolean,
    selectTab: (String) -> Unit,
    content: @Composable (HomeMapUi, Modifier, Dp) -> Unit
) {
    val backgroundLogoAlpha =
        if (SMapTheme.isDarkTheme) BACKGROUND_LOGO_DARK_ALPHA else BACKGROUND_LOGO_LIGHT_ALPHA
    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            if (currentRoute in bottomBarRoutes &&
                !(currentRoute == AppRoute.HOME && hideHomeBottomBar)
            ) {
                SMapBottomBar(currentRoute, haze, homeMap.openSearch, selectTab)
            }
        }
    ) { paddingValues ->
        val contentPadding = if (currentRoute in bottomBarRoutes) {
            Modifier.padding(top = paddingValues.calculateTopPadding())
        } else {
            Modifier.padding(paddingValues)
        }
        val bottomBarContentPadding = if (currentRoute in bottomBarRoutes) {
            paddingValues.calculateBottomPadding()
        } else {
            0.dp
        }
        val sourceModifier = if (currentRoute == AppRoute.HOME && homeMap.tiles != null) {
            Modifier
        } else {
            Modifier.hazeSource(haze)
        }
        Box(Modifier.fillMaxSize().then(sourceModifier)) {
            Image(
                painter = painterResource(R.drawable.smap_logo),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = backgroundLogoAlpha
                }
            )
            content(
                homeMap.copy(bottomPadding = paddingValues.calculateBottomPadding()),
                contentPadding,
                bottomBarContentPadding
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun HomeSearch(
    search: SearchViewModel,
    places: PoiContributionViewModel,
    navController: NavHostController,
    hazeState: HazeState?,
    onResultSelectedFromSearch: () -> Unit,
    close: () -> Unit
) {
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val entry = navController.currentBackStackEntry
    if (entry != null && entry.destination.route == AppRoute.HOME) {
        val routes: RouteDrawingViewModel = hiltViewModel(entry)
        val drawing by routes.ui.collectAsState()
        if (drawing.active && !drawing.navigating) {
            SearchRoute(
                viewModel = search,
                hazeState = hazeState,
                onResultSelected = {
                    routes.addPlace(it)
                    close()
                },
                onSubmit = {
                    keyboard?.hide()
                    search.search(it)
                },
                onBack = close
            )
            return
        }
    }
    SearchRoute(
        viewModel = search,
        hazeState = hazeState,
        onResultSelected = { poi ->
            onResultSelectedFromSearch()
            places.select(poi)
            navController.selectTab(AppRoute.HOME)
            close()
        },
        onSubmit = { query ->
            keyboard?.hide()
            places.select(null)
            search.submit(query)
            navController.selectTab(AppRoute.HOME)
            close()
        },
        onBack = { close() }
    )
}

@Composable
private fun activeMap(
    activity: Activity,
    currentRoute: String?,
    provinceMap: ProvinceMapViewModel,
    places: PoiContributionViewModel,
    navController: NavHostController
): InstalledTiles? {
    val gate by provinceMap.mapGate.collectAsState()
    var preferred by rememberSaveable { mutableStateOf<String?>(null) }
    val tiles = rememberInstalledTiles(activity, currentRoute, preferred, gate.installedProvinceCodes)
    LaunchedEffect(provinceMap) {
        provinceMap.openProvince.collect { code ->
            preferred = code
            places.select(null)
            navController.selectTab(AppRoute.HOME)
        }
    }
    return tiles
}

@Composable
private fun MapDownloadOverlay(visible: Boolean, navController: NavHostController, onDismiss: () -> Unit) {
    if (visible) {
        OfflineMapNotice(
            onDismiss = onDismiss,
            onDownload = {
                onDismiss()
                navController.navigate(AppRoute.MAP_DOWNLOADS) { launchSingleTop = true }
            }
        )
    }
}

@Composable
private fun SMapBottomBar(
    currentRoute: String?,
    hazeState: HazeState?,
    openSearch: () -> Unit,
    selectTab: (String) -> Unit
) {
    val tabs = listOf(
        BottomTab(AppRoute.HOME, Icons.Default.Home, DesignSystemR.string.home),
        BottomTab(AppRoute.SEARCH, Icons.Default.Search, R.string.tab_search_description),
        BottomTab(AppRoute.ACTIVITY, Icons.Default.History, R.string.tab_activity_description),
        BottomTab(AppRoute.SETTINGS, Icons.Default.Settings, R.string.tab_settings_description)
    )

    Box(Modifier.fillMaxWidth()) {
        LiquidGlassPill(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = SMapTheme.spacing.xs, vertical = SMapTheme.spacing.xs),
            hazeState = hazeState,
            horizontalPadding = SMapTheme.spacing.xxs,
            tone = LiquidGlassTone.Surface
        ) {
            val colors = SMapTheme.colors
            tabs.forEach { tab ->
                val selected = currentRoute == tab.route
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(SMapTheme.spacing.iconButtonSize)
                        .clip(CircleShape)
                        .selectable(
                            selected = selected,
                            onClick = {
                                if (tab.route == AppRoute.SEARCH) openSearch() else selectTab(tab.route)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    LiquidGlassSelectionSurface(
                        selected = selected,
                        modifier = Modifier.matchParentSize(),
                        shape = CircleShape
                    ) {}
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = stringResource(tab.contentDescriptionResource),
                        tint = if (selected) colors.content else colors.mutedContent
                    )
                }
            }
        }
    }
}

private fun NavHostController.selectTab(route: String) {
    if (currentDestination?.route == route) return
    navigate(route) {
        popUpTo(AppRoute.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
@Suppress("LongParameterList")
private fun SMapNavHost(
    navController: NavHostController,
    places: PoiContributionViewModel,
    settings: SettingsViewModel,
    provinceMap: ProvinceMapViewModel,
    activity: Activity,
    homeMap: HomeMapUi,
    modifier: Modifier,
    bottomBarContentPadding: Dp
) {
    NavHost(navController, startDestination = AppRoute.SPLASH, modifier = modifier) {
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
            SideEffect { routes.speedAlertsEnabled = homeMap.speedAlerts.voiceEnabled }
            LocationControls(routes) { point -> MapTabScreen(places, routes, point, homeMap) }
        }
        composable(AppRoute.ACTIVITY) { TripHistoryTab(bottomBarContentPadding) }
        composable(AppRoute.SETTINGS) {
            SettingsScreen(
                settings,
                activity,
                BuildConfig.API_BASE_URL,
                BuildConfig.GOOGLE_WEB_CLIENT_ID,
                provinceMap,
                bottomContentPadding = bottomBarContentPadding,
                onOpenSpeedAlerts = { navController.navigate(AppRoute.SPEED_ALERT_SETTINGS) }
            )
        }
        composable(AppRoute.SPEED_ALERT_SETTINGS) {
            SpeedAlertSettingsScreen(settings) { navController.popBackStack() }
        }
        composable(AppRoute.MAP_DOWNLOADS) {
            OfflineMapDownloadScreen(provinceMap) { navController.popBackStack() }
        }
    }
}
