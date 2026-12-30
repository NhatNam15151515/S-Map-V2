@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smap.core.data.province.MultiProvinceTileSource
import com.smap.core.data.province.ProvinceCoverage
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.data.wallpaper.FileAppWallpaperRepository
import com.smap.core.database.datastore.CachedMapState
import com.smap.core.database.datastore.MapColorSchemeMode
import com.smap.core.database.datastore.SpeedAlertPreferences
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LocalLiquidGlassBackdrop
import com.smap.core.designsystem.component.SMapSeasonalOverlay
import com.smap.core.designsystem.component.SeasonalEffect
import com.smap.core.designsystem.component.rememberDecodedWallpaper
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.map.MapDayNightPolicy
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.poi.SavedPlaceLabel
import com.smap.feature.activity.CompletedTripSheet
import com.smap.feature.contribution.PoiContributionViewModel
import com.smap.feature.map.MapViewModel
import com.smap.feature.map.SavedCameraState
import com.smap.feature.map.rememberLocationButtonAction
import com.smap.feature.routing.RouteDrawingViewModel
import com.smap.feature.routing.RoutePlace
import com.smap.feature.routing.RoutePreviewViewModel
import com.smap.feature.search.RouteSlotSearchActions
import com.smap.feature.search.RouteSlotSearchRoute
import com.smap.feature.search.SearchRoute
import com.smap.feature.search.SearchTargetMode
import com.smap.feature.search.SearchViewModel
import com.smap.feature.settings.AppearanceSettingsScreen
import com.smap.feature.settings.ContributionEditRequest
import com.smap.feature.settings.LaneContributionUpdate
import com.smap.feature.settings.MapContributionsScreen
import com.smap.feature.settings.MapContributionsViewModel
import com.smap.feature.settings.OfflineMapDownloadScreen
import com.smap.feature.settings.ProvinceMapViewModel
import com.smap.feature.settings.SettingsScreen
import com.smap.feature.settings.SettingsViewModel
import com.smap.feature.settings.SpeedAlertSettingsScreen
import com.smap.feature.settings.SpeedContributionUpdate
import com.smap.feature.settings.WallpaperSettingsScreen
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.io.File
import java.util.Calendar

private object AppRoute {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val BOOKMARK = "bookmark"
    const val BOOKMARK_SHORTCUT = "bookmark_shortcut"
    const val SEARCH = "search"
    const val WAYPOINT_SEARCH = "waypoint_search"
    const val ROUTE_ORIGIN_SEARCH = "route_origin_search"
    const val ACTIVITY = "activity"
    const val SETTINGS = "settings"
    const val APPEARANCE_SETTINGS = "appearance_settings"
    const val SPEED_ALERT_SETTINGS = "speed_alert_settings"
    const val MAP_CONTRIBUTIONS = "map_contributions"
    const val MAP_DOWNLOADS = "map_downloads"
    const val APP_WALLPAPER = "app_wallpaper"
}

internal data class BottomTab(
    val route: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val contentDescriptionResource: Int
)

private val bottomBarRoutes = setOf(AppRoute.HOME, AppRoute.BOOKMARK, AppRoute.ACTIVITY, AppRoute.SETTINGS)

private const val BACKGROUND_LOGO_LIGHT_ALPHA = 0.12f
private const val BACKGROUND_LOGO_DARK_ALPHA = 0.06f
private const val HOME_MAP_SEASONAL_PARTICLES = 24
private const val HOME_MAP_SEASONAL_ALPHA = 0.55f

@Composable
@Suppress("LongMethod", "LongParameterList", "CyclomaticComplexMethod")
internal fun SMapNavigation(
    activity: Activity,
    settings: SettingsViewModel,
    alerts: SpeedAlertPreferences,
    onboardingCompleted: Boolean = false,
    cachedMapState: CachedMapState = CachedMapState(),
    mapColorSchemeMode: MapColorSchemeMode = MapColorSchemeMode.AUTO,
    tintMapWithTheme: Boolean = true,
    selectedWallpaperFileName: String? = null,
    seasonalEffect: SeasonalEffect = SeasonalEffect.NONE,
    tileSource: MultiProvinceTileSource? = null
) {
    val navController = rememberNavController()
    val search: SearchViewModel = hiltViewModel()
    val searchUiState by search.uiState.collectAsState()
    val places: PoiContributionViewModel = hiltViewModel()
    val contributionsModel: MapContributionsViewModel = hiltViewModel()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val homeEntry = backStackEntry.takeIf { currentRoute == AppRoute.HOME }
    val navigating = isHomeNavigating(homeEntry)
    val routePreviewVisible = isHomeRoutePreviewVisible(homeEntry)
    val provinceMap: ProvinceMapViewModel = hiltViewModel()
    val provinceState by provinceMap.uiState.collectAsState()
    val activeMapState = activeMap(activity, currentRoute, provinceMap, places, navController, tileSource)
    val tiles = activeMapState.tiles
    val haze = remember { HazeState() }
    val backdropHaze = remember { HazeState() }
    val backdrop = haze.takeIf { tiles != null }
    var restoreMapResultsAfterPoiClose by rememberSaveable { mutableStateOf(false) }
    var showMapNotice by rememberSaveable { mutableStateOf(false) }
    var pendingCameraCache by remember { mutableStateOf<SavedCameraState?>(null) }
    var searchTargetMode by remember { mutableStateOf<SearchTargetMode>(SearchTargetMode.Normal) }
    var isPickingRoutePointOnMap by rememberSaveable { mutableStateOf(false) }
    var pendingBookmarkAction by remember { mutableStateOf<PendingBookmarkAction?>(null) }
    var contributionEditSession by remember { mutableStateOf<ContributionMapEditSession?>(null) }
    var contributionEditSlot by remember { mutableStateOf<ContributionEditSlot?>(null) }
    LaunchedEffect(pendingCameraCache) {
        val pending = pendingCameraCache ?: return@LaunchedEffect
        kotlinx.coroutines.delay(NavigationConfig.CAMERA_CACHE_DEBOUNCE_MS)
        settings.cacheMapState(
            CachedMapState(
                lat = pending.target.lat,
                lon = pending.target.lon,
                zoom = pending.zoom,
                bearing = pending.bearing,
                activeProvinceCode = tiles?.province
            )
        )
    }
    val initialCamera = remember(cachedMapState) {
        if (cachedMapState.hasCamera) {
            SavedCameraState(
                target = GeoPoint(cachedMapState.lat ?: 0.0, cachedMapState.lon ?: 0.0),
                zoom = cachedMapState.zoom ?: NavigationConfig.HOME_DEFAULT_ZOOM,
                bearing = cachedMapState.bearing ?: 0.0,
                tilt = 0.0,
                isFollowingUser = false
            )
        } else {
            null
        }
    }
    val requestMap = { showMapNotice = true }
    val openSearch = { navController.navigate(AppRoute.SEARCH) { launchSingleTop = true } }
    PromptForOfflineMap(currentRoute, tiles, requestMap)
    NavigationWindowEffect(activity, navigating && !(showMapNotice && tiles == null))
    SideEffect {
        val activeProv = (activeMapState.preferredProvince ?: tiles?.province).orEmpty().lowercase(java.util.Locale.US)
        val ver = activeProv.uppercase(java.util.Locale.US)
            .let { provinceState.manifest[it]?.basePack?.version }
            ?.takeIf(String::isNotBlank) ?: "1.2.2"
        contributionsModel.activeProvinceId = activeProv
        contributionsModel.activeBaseDataVersion = ver
    }
    val returnToContributions: () -> Unit = {
        if (!navController.popBackStack(AppRoute.MAP_CONTRIBUTIONS, inclusive = false)) {
            navController.selectTab(AppRoute.SETTINGS)
            if (navController.currentDestination?.route != AppRoute.MAP_CONTRIBUTIONS) {
                navController.navigate(AppRoute.MAP_CONTRIBUTIONS) { launchSingleTop = true }
            }
        }
    }
    val homeMap = HomeMapUi(
        tiles = tiles,
        backdrop = backdrop,
        bottomPadding = 0.dp,
        openSearch = {
            searchTargetMode = SearchTargetMode.Normal
            isPickingRoutePointOnMap = false
            openSearch()
        },
        openWaypointSearch = { navController.navigate(AppRoute.WAYPOINT_SEARCH) { launchSingleTop = true } },
        openRouteSlotSearch = { mode ->
            searchTargetMode = mode
            isPickingRoutePointOnMap = false
            search.clearSearchInput()
            navController.navigate(AppRoute.ROUTE_ORIGIN_SEARCH) { launchSingleTop = true }
        },
        searchTargetMode = searchTargetMode,
        onResetSearchTargetMode = { searchTargetMode = SearchTargetMode.Normal },
        isPickingRoutePointOnMap = isPickingRoutePointOnMap,
        onCancelRouteMapPick = { isPickingRoutePointOnMap = false },
        pendingBookmarkAction = pendingBookmarkAction,
        onConsumePendingBookmarkAction = { pendingBookmarkAction = null },
        search = search,
        requestMap = requestMap,
        speedAlerts = alerts,
        restoreSearchResults = {
            if (restoreMapResultsAfterPoiClose) {
                restoreMapResultsAfterPoiClose = false
                search.restoreMapResultsAfterPoi()
            }
        },
        onMapResultSelected = { restoreMapResultsAfterPoiClose = true },
        onDismissMapResults = {
            restoreMapResultsAfterPoiClose = false
            search.dismissMapResults()
        },
        onNewMapSearchStarted = { restoreMapResultsAfterPoiClose = false },
        initialCachedCamera = initialCamera,
        initialDarkMap = when (mapColorSchemeMode) {
            MapColorSchemeMode.LIGHT -> false
            MapColorSchemeMode.DARK -> true
            MapColorSchemeMode.AUTO -> MapDayNightPolicy.isNightHour(
                Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            )
        },
        tintMapWithTheme = tintMapWithTheme,
        onCameraPersisted = {
            if (activeMapState.provinceFocusPoint != null) activeMapState.clearProvinceFocus()
            pendingCameraCache = it
        },
        onDarkMapPersisted = { isDark ->
            settings.cacheMapState(CachedMapState(isDarkMap = isDark))
            settings.mapColorSchemeMode(if (isDark) MapColorSchemeMode.DARK else MapColorSchemeMode.LIGHT)
        },
        preferredProvince = activeMapState.preferredProvince,
        provinceFocusPoint = activeMapState.provinceFocusPoint,
        onProvinceFocusConsumed = activeMapState.clearProvinceFocus,
        resolveBaseDataVersion = { provinceCode ->
            val key = provinceCode?.uppercase(java.util.Locale.US)
            key?.let { provinceState.manifest[it]?.basePack?.version }?.takeIf(String::isNotBlank) ?: "1.2.2"
        },
        contributionEditSession = contributionEditSession,
        contributionEditCallbacks = ContributionMapEditCallbacks(
            onUpdateSession = { contributionEditSession = it },
            onTransformSession = { transform -> contributionEditSession = contributionEditSession?.let(transform) },
            onPickSlot = { slot ->
                contributionEditSlot = slot
                searchTargetMode = if (slot == ContributionEditSlot.PRIMARY) {
                    SearchTargetMode.PickOrigin()
                } else {
                    SearchTargetMode.PickDestination()
                }
                isPickingRoutePointOnMap = false
                search.clearSearchInput()
                navController.navigate(AppRoute.ROUTE_ORIGIN_SEARCH) { launchSingleTop = true }
            },
            onEditPlaceDetails = { poiSession ->
                val prov = tiles?.provinceFor(poiSession.point, activeMapState.preferredProvince)
                places.editExistingDraft(poiSession.toContributionDraft(), prov)
            },
            onSave = { session ->
                when (session) {
                    is ContributionMapEditSession.Poi -> contributionsModel.updatePoiPoint(
                        clientId = session.clientId,
                        point = session.point,
                        address = session.label
                    )
                    is ContributionMapEditSession.Speed -> contributionsModel.updateSpeedContribution(
                        SpeedContributionUpdate(
                            clientId = session.clientId,
                            start = session.startPoint,
                            end = session.endPoint,
                            headingDeg = session.headingDeg,
                            speedLimitKmh = session.speedLimitKmh,
                            vehicleType = session.vehicleType,
                            isBridge = session.isBridge
                        )
                    )
                    is ContributionMapEditSession.Lane -> contributionsModel.updateLaneContribution(
                        LaneContributionUpdate(
                            clientId = session.clientId,
                            start = session.startPoint,
                            end = session.endPoint,
                            headingDeg = session.headingDeg,
                            lanesSpec = session.lanesSpec,
                            vehicleFilter = session.vehicleFilter,
                            isBridge = session.isBridge
                        )
                    )
                }
                contributionEditSession = null
                contributionEditSlot = null
                returnToContributions()
            },
            onCancel = {
                contributionEditSession = null
                contributionEditSlot = null
                returnToContributions()
            }
        ),
        onApplyContributionMapPick = { point, label ->
            val session = contributionEditSession
            val slot = contributionEditSlot
            if (session != null && slot != null) {
                contributionEditSession = session.applyPickedPoint(slot, point, label)
                contributionEditSlot = null
            }
        }
    )
    SMapNavigationContent(
        currentRoute,
        haze,
        backdropHaze,
        homeMap,
        searchUiState.showingMapResults || navigating || routePreviewVisible || contributionEditSession != null,
        navController,
        places,
        contributionsModel,
        settings,
        provinceMap,
        activity,
        onboardingCompleted = onboardingCompleted,
        wallpaperFile = remember(activity, selectedWallpaperFileName) {
            FileAppWallpaperRepository(
                File(activity.filesDir, FileAppWallpaperRepository.WALLPAPERS_DIR_NAME)
            ).resolveWallpaperFile(selectedWallpaperFileName)
        },
        seasonalEffect = seasonalEffect,
        navigating = navigating,
        tileSource = tileSource,
        onPickRoutePointOnMap = { isPickingRoutePointOnMap = true },
        onSearchResultSelected = {
            restoreMapResultsAfterPoiClose = false
            search.clearMapResults()
            search.clearSearchInput()
        },
        onBookmarkAction = { action ->
            pendingBookmarkAction = action
            navController.selectTab(AppRoute.HOME)
        },
        onStartContributionEdit = { request ->
            contributionEditSession = request.toMapEditSession()
            contributionEditSlot = null
            places.select(null)
            restoreMapResultsAfterPoiClose = false
            search.dismissMapResults()
            if (!navController.popBackStack(AppRoute.HOME, inclusive = false)) {
                navController.navigate(AppRoute.HOME) { launchSingleTop = true }
            }
        }
    )
    MapDownloadOverlay(showMapNotice && tiles == null, navController) { showMapNotice = false }
}

@Composable
@Suppress("LongParameterList")
private fun SMapNavigationContent(
    currentRoute: String?,
    haze: HazeState,
    backdropHaze: HazeState,
    homeMap: HomeMapUi,
    hideHomeBottomBar: Boolean,
    navController: NavHostController,
    places: PoiContributionViewModel,
    contributionsModel: MapContributionsViewModel,
    settings: SettingsViewModel,
    provinceMap: ProvinceMapViewModel,
    activity: Activity,
    onboardingCompleted: Boolean,
    wallpaperFile: File?,
    seasonalEffect: SeasonalEffect,
    navigating: Boolean,
    tileSource: MultiProvinceTileSource?,
    onPickRoutePointOnMap: () -> Unit,
    onSearchResultSelected: () -> Unit,
    onBookmarkAction: (PendingBookmarkAction) -> Unit,
    onStartContributionEdit: (ContributionEditRequest) -> Unit
) {
    val glassBackdrop = if (currentRoute == AppRoute.HOME) homeMap.backdrop ?: backdropHaze else backdropHaze
    val activeWallpaper = wallpaperFile.takeIf {
        currentRoute != AppRoute.SPLASH && currentRoute != AppRoute.ONBOARDING
    }
    // The completed-trip modal uses its own Window and needs the sheet tint fallback.
    CompletedTripSheet(hiltViewModel())
    CompositionLocalProvider(LocalLiquidGlassBackdrop provides glassBackdrop) {
        SMapScaffold(
            currentRoute,
            haze,
            backdropHaze,
            homeMap,
            hideHomeBottomBar,
            activeWallpaper,
            seasonalEffect,
            navigating,
            navController::selectTab
        ) { map, modifier, bottomBarContentPadding ->
            SMapNavHost(
                navController,
                places,
                contributionsModel,
                settings,
                provinceMap,
                activity,
                map,
                backdropHaze,
                modifier,
                bottomBarContentPadding,
                onboardingCompleted,
                tileSource,
                onPickRoutePointOnMap,
                onSearchResultSelected,
                onBookmarkAction,
                onStartContributionEdit
            )
        }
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
    backdropHaze: HazeState,
    homeMap: HomeMapUi,
    hideHomeBottomBar: Boolean,
    wallpaperFile: File?,
    seasonalEffect: SeasonalEffect,
    navigating: Boolean,
    selectTab: (String) -> Unit,
    content: @Composable (HomeMapUi, Modifier, Dp) -> Unit
) {
    val backgroundLogoAlpha =
        if (SMapTheme.isDarkTheme) BACKGROUND_LOGO_DARK_ALPHA else BACKGROUND_LOGO_LIGHT_ALPHA
    Scaffold(
        containerColor = SMapTheme.colors.surface,
        bottomBar = {
            if (currentRoute in bottomBarRoutes &&
                !(currentRoute == AppRoute.HOME && hideHomeBottomBar)
            ) {
                SMapBottomBar(
                    selectedRoute = currentRoute,
                    hazeState = haze,
                    onTabSelected = { tab -> selectTab(tab.route) },
                    tabs = listOf(
                        BottomTab(AppRoute.HOME, Icons.Default.Home, DesignSystemR.string.home),
                        BottomTab(AppRoute.BOOKMARK, Icons.Default.Bookmark, R.string.tab_bookmark_description),
                        BottomTab(AppRoute.ACTIVITY, Icons.Default.History, R.string.tab_activity_description),
                        BottomTab(AppRoute.SETTINGS, Icons.Default.Settings, R.string.tab_settings_description)
                    )
                )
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
        val showBottomBar = currentRoute in bottomBarRoutes &&
            !(currentRoute == AppRoute.HOME && hideHomeBottomBar)
        val sourceModifier = if (!showBottomBar || (currentRoute == AppRoute.HOME && homeMap.tiles != null)) {
            Modifier
        } else {
            Modifier.hazeSource(haze)
        }
        Box(Modifier.fillMaxSize().then(sourceModifier)) {
            ScaffoldBackdrop(backdropHaze, backgroundLogoAlpha, wallpaperFile, seasonalEffect, !navigating)
            content(
                homeMap.copy(bottomPadding = paddingValues.calculateBottomPadding()),
                contentPadding,
                bottomBarContentPadding
            )
            SMapSeasonalOverlay(
                effect = seasonalEffect,
                active = currentRoute == AppRoute.HOME && !navigating,
                particleCount = HOME_MAP_SEASONAL_PARTICLES,
                maxAlpha = HOME_MAP_SEASONAL_ALPHA
            )
        }
    }
}

@Composable
private fun ScaffoldBackdrop(
    backdropHaze: HazeState,
    logoAlpha: Float,
    wallpaperFile: File?,
    seasonalEffect: SeasonalEffect,
    seasonalActive: Boolean
) {
    val containerSize = LocalWindowInfo.current.containerSize
    val wallpaperBitmap = rememberDecodedWallpaper(wallpaperFile, containerSize.width, containerSize.height)
    val backdrop = SMapTheme.backdrop
    Box(
        Modifier
            .fillMaxSize()
            .hazeSource(backdropHaze)
            .background(
                Brush.linearGradient(
                    colors = listOf(backdrop.topStart, backdrop.center, backdrop.bottomEnd)
                )
            )
    ) {
        if (wallpaperBitmap != null) {
            Image(
                bitmap = wallpaperBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(SMapTheme.colors.surface.copy(alpha = SMapTheme.glass.wallpaperScrimAlpha))
            )
        } else {
            Image(
                painter = painterResource(R.drawable.smap_logo),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = logoAlpha
                }
            )
        }
        SMapSeasonalOverlay(effect = seasonalEffect, active = seasonalActive)
    }
}

private data class ActiveMapState(
    val tiles: InstalledTiles?,
    val preferredProvince: String?,
    val provinceFocusPoint: GeoPoint?,
    val clearProvinceFocus: () -> Unit
)

@Composable
@Suppress("LongParameterList")
private fun activeMap(
    activity: Activity,
    currentRoute: String?,
    provinceMap: ProvinceMapViewModel,
    places: PoiContributionViewModel,
    navController: NavHostController,
    tileSource: MultiProvinceTileSource?
): ActiveMapState {
    val gate by provinceMap.mapGate.collectAsState()
    var preferred by rememberSaveable { mutableStateOf<String?>(null) }
    var provinceFocusPoint by remember { mutableStateOf<GeoPoint?>(null) }
    val tiles = rememberInstalledTiles(activity, currentRoute, preferred, gate.installedProvinceCodes, tileSource)
    LaunchedEffect(provinceMap, activity) {
        provinceMap.openProvince.collect { code ->
            preferred = code
            val file = ProvinceStorageLayout(activity.filesDir).tilesFile(code)
            provinceFocusPoint = if (file.isFile) ProvinceCoverage.read(file)?.center else null
            places.select(null)
            navController.selectTab(AppRoute.HOME)
        }
    }
    return ActiveMapState(tiles, preferred, provinceFocusPoint) { provinceFocusPoint = null }
}

@Composable
private fun MapDownloadOverlay(visible: Boolean, navController: NavHostController, onDismiss: () -> Unit) {
    if (visible) {
        OfflineMapNotice(
            onDismiss = onDismiss,
            onDownload = {
                onDismiss()
                navController.selectTab(AppRoute.SETTINGS)
            }
        )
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
@Suppress("LongParameterList", "LongMethod")
private fun SMapNavHost(
    navController: NavHostController,
    places: PoiContributionViewModel,
    contributionsModel: MapContributionsViewModel,
    settings: SettingsViewModel,
    provinceMap: ProvinceMapViewModel,
    activity: Activity,
    homeMap: HomeMapUi,
    backdropHaze: HazeState,
    modifier: Modifier,
    bottomBarContentPadding: Dp,
    onboardingCompleted: Boolean,
    tileSource: MultiProvinceTileSource?,
    onPickRoutePointOnMap: () -> Unit,
    onSearchResultSelected: () -> Unit,
    onBookmarkAction: (PendingBookmarkAction) -> Unit,
    onStartContributionEdit: (ContributionEditRequest) -> Unit
) {
    val startRoute = if (onboardingCompleted) AppRoute.HOME else AppRoute.SPLASH
    NavHost(navController, startDestination = startRoute, modifier = modifier) {
        composable(AppRoute.SPLASH) {
            SplashScreen(onContinue = { navController.navigate(AppRoute.ONBOARDING) })
        }
        composable(AppRoute.ONBOARDING) {
            OnboardingScreen(
                onContinue = {
                    settings.completeOnboarding()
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
        composable(AppRoute.BOOKMARK) {
            BookmarkScreen(
                model = hiltViewModel(),
                actions = BookmarkActions(
                    onOpenPlace = { poi ->
                        onSearchResultSelected()
                        homeMap.onResetSearchTargetMode()
                        places.select(poi)
                        navController.selectTab(AppRoute.HOME)
                    },
                    onDirectionsToPlace = { poi ->
                        onSearchResultSelected()
                        homeMap.onResetSearchTargetMode()
                        onBookmarkAction(PendingBookmarkAction.DirectionsToPlace(poi))
                    },
                    onChooseShortcut = { label ->
                        homeMap.search.clearSearchInput()
                        navController.navigate("${AppRoute.BOOKMARK_SHORTCUT}/${label.storageKey}")
                    },
                    onOpenSavedRoute = { route ->
                        onBookmarkAction(PendingBookmarkAction.OpenSavedRoute(route))
                    },
                    onDrawNewRoute = {
                        onBookmarkAction(PendingBookmarkAction.DrawNewRoute)
                    }
                ),
                bottomContentPadding = bottomBarContentPadding
            )
        }
        composable("${AppRoute.BOOKMARK_SHORTCUT}/{label}") { entry ->
            val label = SavedPlaceLabel.entries.firstOrNull {
                it.storageKey == entry.arguments?.getString("label")
            } ?: return@composable
            SearchRoute(
                viewModel = homeMap.search,
                onResultSelected = { poi ->
                    onSearchResultSelected()
                    homeMap.onResetSearchTargetMode()
                    places.select(poi, preferredSaveLabel = label)
                    navController.popBackStack(AppRoute.HOME, inclusive = false)
                },
                onBack = { navController.popBackStack() }
            )
        }
        composable(AppRoute.SEARCH) {
            val submitOnMap: (String) -> Unit = { query ->
                if (homeMap.search.submitOnMap(query)) {
                    homeMap.onNewMapSearchStarted()
                    places.select(null)
                    navController.popBackStack(AppRoute.HOME, inclusive = false)
                }
            }
            SearchRoute(
                viewModel = homeMap.search,
                onSubmit = submitOnMap,
                onRecentSelected = submitOnMap,
                onResultSelected = { poi ->
                    onSearchResultSelected()
                    places.select(poi)
                    navController.popBackStack(AppRoute.HOME, inclusive = false)
                },
                onBack = { navController.popBackStack() },
                modifier = Modifier.padding(bottom = bottomBarContentPadding)
            )
        }
        composable(AppRoute.WAYPOINT_SEARCH) { entry ->
            val homeEntry = remember(entry) { navController.getBackStackEntry(AppRoute.HOME) }
            val routes: RouteDrawingViewModel = hiltViewModel(homeEntry)
            SearchRoute(
                viewModel = homeMap.search,
                onResultSelected = { poi ->
                    homeMap.search.clearSearchInput()
                    routes.addPlace(poi)
                    navController.popBackStack()
                },
                onBack = { navController.popBackStack() }
            )
        }
        composable(AppRoute.ROUTE_ORIGIN_SEARCH) { entry ->
            val mode = homeMap.searchTargetMode
            if (mode == SearchTargetMode.Normal) {
                LaunchedEffect(Unit) { navController.popBackStack() }
            } else {
                val homeEntry = remember(entry) { navController.getBackStackEntry(AppRoute.HOME) }
                val routePreviewModel: RoutePreviewViewModel = hiltViewModel(homeEntry)
                val routes: RouteDrawingViewModel = hiltViewModel(homeEntry)
                val mapModel: MapViewModel = hiltViewModel(homeEntry)
                val mapState by mapModel.uiState.collectAsState()
                val currentLocation = mapState.location
                var awaitingLocationPick by rememberSaveable { mutableStateOf(false) }
                val requestCurrentLocation = rememberLocationButtonAction {
                    mapModel.startLocationUpdates()
                    awaitingLocationPick = true
                }
                LaunchedEffect(awaitingLocationPick, currentLocation) {
                    val loc = currentLocation ?: return@LaunchedEffect
                    if (!awaitingLocationPick) return@LaunchedEffect
                    awaitingLocationPick = false
                    homeMap.search.clearSearchInput()
                    if (homeMap.contributionEditSession != null && homeMap.onApplyContributionMapPick != null) {
                        homeMap.onApplyContributionMapPick.invoke(loc, "")
                    } else {
                        val province = homeMap.tiles?.provinceFor(loc, homeMap.preferredProvince)
                        applySearchTargetPlace(
                            mode = mode,
                            chosenPlace = RoutePlace(point = loc, isCurrentLocation = true),
                            context = RouteSlotApplyContext(
                                currentOrigin = loc,
                                province = province,
                                routePreviewModel = routePreviewModel,
                                routes = routes
                            )
                        )
                    }
                    homeMap.onResetSearchTargetMode()
                    navController.popBackStack(AppRoute.HOME, inclusive = false)
                }
                RouteSlotSearchRoute(
                    mode = mode,
                    viewModel = homeMap.search,
                    actions = RouteSlotSearchActions(
                        onUseCurrentLocation = requestCurrentLocation,
                        onPickOnMap = {
                            awaitingLocationPick = false
                            homeMap.search.clearSearchInput()
                            routePreviewModel.hideForNavigation()
                            onPickRoutePointOnMap()
                            navController.popBackStack(AppRoute.HOME, inclusive = false)
                        },
                        onSubmitFullSearch = { query ->
                            awaitingLocationPick = false
                            if (homeMap.search.submitOnMap(query)) {
                                routePreviewModel.hideForNavigation()
                                homeMap.onNewMapSearchStarted()
                                places.select(null)
                                navController.popBackStack(AppRoute.HOME, inclusive = false)
                            }
                        },
                        onResultSelected = { poi ->
                            awaitingLocationPick = false
                            homeMap.search.clearSearchInput()
                            val label = poi.name.ifBlank { poi.address }
                            if (homeMap.contributionEditSession != null && homeMap.onApplyContributionMapPick != null) {
                                homeMap.onApplyContributionMapPick.invoke(poi.point, label)
                            } else {
                                val province = homeMap.tiles?.provinceFor(poi.point, homeMap.preferredProvince)
                                applySearchTargetPlace(
                                    mode = mode,
                                    chosenPlace = RoutePlace(point = poi.point, name = label),
                                    context = RouteSlotApplyContext(
                                        currentOrigin = currentLocation ?: routes.ui.value.position,
                                        province = province,
                                        routePreviewModel = routePreviewModel,
                                        routes = routes
                                    )
                                )
                            }
                            homeMap.onResetSearchTargetMode()
                            navController.popBackStack(AppRoute.HOME, inclusive = false)
                        },
                        onBack = {
                            awaitingLocationPick = false
                            homeMap.search.clearSearchInput()
                            homeMap.onResetSearchTargetMode()
                            if (mode.fromActiveNavigation) routes.resumeNavigation()
                            navController.popBackStack()
                        }
                    )
                )
            }
        }
        composable(AppRoute.ACTIVITY) { TripHistoryTab(bottomBarContentPadding, tileSource) }
        composable(AppRoute.SETTINGS) {
            SettingsScreen(
                settings,
                activity,
                BuildConfig.API_BASE_URL,
                BuildConfig.GOOGLE_WEB_CLIENT_ID,
                provinceMap,
                backdropHaze = backdropHaze,
                bottomContentPadding = bottomBarContentPadding,
                onOpenSpeedAlerts = { navController.navigate(AppRoute.SPEED_ALERT_SETTINGS) },
                onOpenMapContributions = { navController.navigate(AppRoute.MAP_CONTRIBUTIONS) },
                onOpenAppearance = { navController.navigate(AppRoute.APPEARANCE_SETTINGS) }
            )
        }
        composable(AppRoute.APPEARANCE_SETTINGS) {
            AppearanceSettingsScreen(
                model = settings,
                onBack = { navController.popBackStack() },
                onOpenWallpaper = { navController.navigate(AppRoute.APP_WALLPAPER) },
                backdropHaze = backdropHaze,
                bottomContentPadding = bottomBarContentPadding
            )
        }
        composable(AppRoute.SPEED_ALERT_SETTINGS) {
            SpeedAlertSettingsScreen(settings) { navController.popBackStack() }
        }
        composable(AppRoute.MAP_CONTRIBUTIONS) {
            MapContributionsScreen(
                model = contributionsModel,
                onBack = { navController.popBackStack() },
                bottomContentPadding = bottomBarContentPadding,
                onEditOnMap = onStartContributionEdit,
                miniMap = { spec -> ContributionMiniMapPreview(activity, tileSource, spec) }
            )
        }
        composable(AppRoute.APP_WALLPAPER) {
            WallpaperSettingsScreen(
                model = hiltViewModel(),
                onBack = { navController.popBackStack() },
                defaultLogoRes = R.drawable.smap_logo,
                bottomContentPadding = bottomBarContentPadding
            )
        }
        composable(AppRoute.MAP_DOWNLOADS) {
            OfflineMapDownloadScreen(provinceMap) { navController.popBackStack() }
        }
    }
}
