@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.search

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.domain.model.PoiItem

@Composable
@Suppress("LongParameterList")
fun SearchRoute(
    onResultSelected: (PoiItem) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel(),
    onSubmit: (String) -> Unit = viewModel::search,
    onRecentSelected: (String) -> Unit = viewModel::onQueryChanged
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
    SearchScreen(
        uiState = uiState,
        actions = SearchScreenActions(
            onQueryChanged = viewModel::onQueryChanged,
            onSearchQuery = viewModel::search,
            onResultSelected = onResultSelected,
            onRecentSelected = onRecentSelected,
            onSubmit = onSubmit,
            onClearRecent = viewModel::clearRecentSearches,
            onBack = onBack,
            onToggleVoiceSearch = requestVoiceSearch,
            onQuickCategorySelected = viewModel::searchQuickCategory
        ),
        modifier = modifier
    )
}
