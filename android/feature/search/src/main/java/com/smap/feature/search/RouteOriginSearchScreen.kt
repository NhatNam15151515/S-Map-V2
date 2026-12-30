@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.search

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme

@Composable
fun RouteSlotSearchRoute(
    mode: SearchTargetMode,
    actions: RouteSlotSearchActions,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    DisposableEffect(viewModel) {
        onDispose { viewModel.cancelVoiceSearch() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.cancelVoiceSearch() }
    val voicePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) viewModel.startVoiceSearch() else viewModel.onVoicePermissionDenied()
    }
    val requestVoiceSearch = {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (viewModel.uiState.value.voiceSearch.isListening) {
            viewModel.cancelVoiceSearch()
        } else if (hasPermission) {
            viewModel.startVoiceSearch()
        } else {
            voicePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    RouteSlotSearchScreen(
        uiState = uiState,
        mode = mode,
        actions = actions,
        onQueryChanged = viewModel::onQueryChanged,
        onSearchQuery = viewModel::search,
        onQuickCategorySelected = viewModel::searchQuickCategory,
        onRecentSelected = viewModel::selectRecentSearch,
        onClearRecent = viewModel::clearRecentSearches,
        onToggleVoiceSearch = requestVoiceSearch,
        modifier = modifier
    )
}

@Composable
@Suppress("LongParameterList")
fun RouteSlotSearchScreen(
    uiState: SearchUiState,
    mode: SearchTargetMode,
    actions: RouteSlotSearchActions,
    onQueryChanged: (String) -> Unit,
    onSearchQuery: (String) -> Unit,
    onRecentSelected: (String) -> Unit,
    onClearRecent: () -> Unit,
    onToggleVoiceSearch: () -> Unit,
    modifier: Modifier = Modifier,
    onQuickCategorySelected: (String) -> Unit = {}
) {
    DebouncedSearch(uiState.query, onSearchQuery)
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun dismissAnd(action: () -> Unit) {
        focus.clearFocus()
        keyboard?.hide()
        action()
    }
    val placeholder = stringResource(slotPlaceholderRes(mode))

    Column(Modifier.fillMaxSize().then(modifier).imePadding().padding(SMapTheme.spacing.md)) {
        SearchInputBar(
            query = uiState.query,
            onQueryChanged = onQueryChanged,
            onSearch = { dismissAnd { actions.onSubmitFullSearch(uiState.query) } },
            voiceSearch = uiState.voiceSearch,
            onVoiceSearch = { dismissAnd(onToggleVoiceSearch) },
            onBack = { dismissAnd(actions.onBack) },
            placeholder = placeholder,
            modifier = Modifier.fillMaxWidth()
        )
        RouteSlotQuickControls(
            uiState = uiState,
            onQuickCategorySelected = { category -> dismissAnd { onQuickCategorySelected(category) } },
            onUseCurrentLocation = { dismissAnd(actions.onUseCurrentLocation) },
            onPickOnMap = { dismissAnd(actions.onPickOnMap) }
        )
        SearchContent(
            uiState = uiState,
            onResultSelected = { poi -> dismissAnd { actions.onResultSelected(poi) } },
            onRecentSelected = onRecentSelected,
            onClearRecent = onClearRecent
        )
    }
}

@Composable
private fun RouteSlotQuickControls(
    uiState: SearchUiState,
    onQuickCategorySelected: (String) -> Unit,
    onUseCurrentLocation: () -> Unit,
    onPickOnMap: () -> Unit
) {
    SearchCategoryChips(
        selectedCategory = uiState.activeQuickCategory,
        onCategorySelected = onQuickCategorySelected,
        includeAll = false,
        horizontalContentPadding = 0.dp,
        modifier = Modifier.padding(top = SMapTheme.spacing.xs)
    )
    if (uiState.query.isBlank() && uiState.activeQuickCategory == null) {
        RouteQuickPickActions(
            onUseCurrentLocation = onUseCurrentLocation,
            onPickOnMap = onPickOnMap
        )
    }
}

private fun slotPlaceholderRes(mode: SearchTargetMode): Int = when (mode) {
    is SearchTargetMode.PickOrigin -> R.string.search_route_origin_hint
    is SearchTargetMode.PickStop -> R.string.search_route_stop_hint
    is SearchTargetMode.PickDestination -> R.string.search_route_destination_hint
    SearchTargetMode.Normal -> R.string.search_route_origin_hint
}

@Composable
private fun RouteQuickPickActions(
    onUseCurrentLocation: () -> Unit,
    onPickOnMap: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = SMapTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        RouteQuickActionRow(
            icon = Icons.Default.MyLocation,
            iconTint = SMapTheme.colors.primary,
            label = stringResource(R.string.search_use_current_location),
            onClick = onUseCurrentLocation
        )
        RouteQuickActionRow(
            icon = Icons.Default.Map,
            iconTint = SMapTheme.colors.primary,
            label = stringResource(R.string.search_pick_on_map),
            onClick = onPickOnMap
        )
    }
}

@Composable
private fun RouteQuickActionRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    onClick: () -> Unit
) {
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick),
        shape = SMapTheme.radius.input
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(SMapTheme.spacing.md)
            )
            Text(
                text = label,
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
