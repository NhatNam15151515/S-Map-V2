@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.app.Activity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassPill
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
import dev.chrisbanes.haze.HazeState

private object AppRoute {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val SEARCH = "search"
    const val ACTIVITY = "activity"
    const val SETTINGS = "settings"
    const val MAP_DOWNLOADS = "map_downloads"
}

private data class BottomTab(
    val route: String,
    val titleResource: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val contentDescriptionResource: Int
)

private val bottomBarRoutes = setOf(AppRoute.HOME, AppRoute.ACTIVITY, AppRoute.SETTINGS)

@Composable
internal fun SMapNavigation(activity: Activity, settings: SettingsViewModel, alerts: Boolean) {
    val navController = rememberNavController()
    val search: SearchViewModel = hiltViewModel()
    val searchUiState by search.uiState.collectAsState()
    val places: PoiContributionViewModel = hiltViewModel()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val provinceMap: ProvinceMapViewModel = hiltViewModel()
    val tiles = activeMap(activity, currentRoute, provinceMap, places, navController)
    val haze = remember { HazeState() }
    val backdrop = haze.takeIf { currentRoute == AppRoute.HOME && tiles != null }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var showMapNotice by rememberSaveable { mutableStateOf(false) }
    var promptedForMaps by rememberSaveable { mutableStateOf(false) }
    val requestMap = { showMapNotice = true }
    val openSearch = { if (tiles == null) requestMap() else showSearch = true }
    LaunchedEffect(currentRoute, tiles) {
        if (tiles != null) promptedForMaps = false
        if (tiles == null && currentRoute == AppRoute.HOME && !promptedForMaps) {
            promptedForMaps = true
            requestMap()
        }
    }

    if (showSearch) HomeSearch(search, places, navController) { showSearch = false }
    CompletedTripSheet(hiltViewModel())
    Scaffold(
        containerColor = SMapTheme.colors.surface,
        bottomBar = {
            if (currentRoute in bottomBarRoutes &&
                !(currentRoute == AppRoute.HOME && searchUiState.showingMapResults)
            ) {
                SMapBottomBar(currentRoute, backdrop, openSearch, navController::selectTab)
            }
        }
    ) { paddingValues ->
        val homeMap = HomeMapUi(
            tiles,
            haze.takeIf { tiles != null },
            paddingValues.calculateBottomPadding(),
            openSearch,
            search,
            requestMap
        )
        val contentPadding = if (currentRoute == AppRoute.HOME) {
            Modifier.padding(top = paddingValues.calculateTopPadding())
        } else {
            Modifier.padding(paddingValues)
        }
        SMapNavHost(navController, places, settings, provinceMap, activity, alerts, homeMap, contentPadding)
    }
    MapDownloadOverlay(showMapNotice && tiles == null, navController) { showMapNotice = false }
}

@Composable
private fun HomeSearch(
    search: SearchViewModel,
    places: PoiContributionViewModel,
    navController: NavHostController,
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
        onResultSelected = { poi ->
            search.dismissMapResults()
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
            .navigationBarsPadding()
            .fillMaxWidth()
            .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.xs),
        hazeState = hazeState,
        horizontalPadding = SMapTheme.spacing.xxs
    ) {
        val colors = SMapTheme.colors
        NavigationBar(containerColor = androidx.compose.ui.graphics.Color.Transparent, windowInsets = WindowInsets(0)) {
            tabs.forEach { tab ->
                NavigationBarItem(
                    selected = currentRoute == tab.route,
                    onClick = { if (tab.route == AppRoute.SEARCH) openSearch() else selectTab(tab.route) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.primary,
                        selectedTextColor = colors.primary,
                        indicatorColor = colors.primary.copy(alpha = SMapTheme.glass.highlightAlpha),
                        unselectedIconColor = colors.content,
                        unselectedTextColor = colors.content
                    ),
                    icon = {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = stringResource(tab.contentDescriptionResource)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(tab.titleResource),
                            style = SMapTheme.typography.navigationLabel,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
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
    alerts: Boolean,
    homeMap: HomeMapUi,
    modifier: Modifier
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
            SideEffect { routes.speedAlertsEnabled = alerts }
            LocationControls(routes) { point -> MapTabScreen(places, routes, point, homeMap) }
        }
        composable(AppRoute.ACTIVITY) { TripHistoryTab() }
        composable(AppRoute.SETTINGS) {
            SettingsScreen(
                settings,
                activity,
                BuildConfig.API_BASE_URL,
                BuildConfig.GOOGLE_WEB_CLIENT_ID,
                provinceMap
            )
        }
        composable(AppRoute.MAP_DOWNLOADS) {
            OfflineMapDownloadScreen(provinceMap) { navController.popBackStack() }
        }
    }
}
