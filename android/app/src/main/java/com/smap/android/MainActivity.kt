@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import com.smap.feature.map.MapRoute
import com.smap.feature.search.SearchCategoryChips
import com.smap.feature.search.SearchCategoryId
import com.smap.feature.search.SearchLauncherBar
import com.smap.feature.search.SearchRoute
import com.smap.feature.search.SearchThisAreaButton
import com.smap.feature.search.SearchViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SMapTheme(mapOverlay = true) {
                SMapNavigation()
            }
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
    const val CONTRIBUTION = "contribution"
}

private data class BottomTab(
    val route: String,
    val titleResource: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val contentDescriptionResource: Int
)

@Composable
private fun SMapNavigation() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in setOf(AppRoute.HOME, AppRoute.SEARCH, AppRoute.ACTIVITY, AppRoute.SETTINGS)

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
                MapTabScreen(
                    onAddPlace = { navController.navigate(AppRoute.CONTRIBUTION) },
                    onOpenSearch = { navController.navigate(AppRoute.SEARCH) }
                )
            }
            composable(AppRoute.SEARCH) {
                SearchRoute(
                    onResultSelected = { navController.navigate(AppRoute.HOME) },
                    onBack = { navController.navigate(AppRoute.HOME) }
                )
            }
            composable(AppRoute.ACTIVITY) { MainTabScreen(DesignSystemR.string.activity) }
            composable(AppRoute.SETTINGS) { MainTabScreen(DesignSystemR.string.settings) }
            composable(AppRoute.CONTRIBUTION) { MainTabScreen(DesignSystemR.string.poi_add_title) }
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
        Icon(imageVector = Icons.Default.Explore, contentDescription = null, tint = SMapTheme.colors.primary)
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
private fun MainTabScreen(titleResource: Int) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(SMapTheme.spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = stringResource(titleResource), style = SMapTheme.typography.title, color = SMapTheme.colors.content)
    }
}

@Composable
private fun MapTabScreen(onAddPlace: () -> Unit, onOpenSearch: () -> Unit) {
    val searchViewModel: SearchViewModel = hiltViewModel()
    val searchUiState by searchViewModel.uiState.collectAsState()
    var selectedCategory by remember { mutableStateOf(SearchCategoryId.ALL) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var pmtilesUri by remember(context.filesDir) { mutableStateOf(findInstalledTilesUri(context)) }
    DisposableEffect(lifecycleOwner, context.filesDir) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) pmtilesUri = findInstalledTilesUri(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        MapRoute(
            pmtilesUri = pmtilesUri,
            onAddPlace = onAddPlace,
            onViewportChanged = searchViewModel::onViewportChanged,
            viewportPois = searchUiState.viewportResults
        )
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
                    selectedCategory = it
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
}

private fun findInstalledTilesUri(context: android.content.Context): String? {
    val layout = ProvinceStorageLayout(context.filesDir)
    return layout.listInstalledProvinceCodes()
        .sorted()
        .asSequence()
        .map(layout::tilesFile)
        .firstOrNull { it.isFile }
        ?.let(Uri::fromFile)
        ?.toString()
}
