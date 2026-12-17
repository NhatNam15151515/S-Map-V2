@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import com.smap.core.domain.model.PoiItem

@Composable
fun SearchRoute(
    onResultSelected: (PoiItem) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    SearchScreen(
        uiState = uiState,
        actions = SearchScreenActions(
            onQueryChanged = viewModel::onQueryChanged,
            onSearchQuery = viewModel::search,
            onResultSelected = onResultSelected,
            onRecentSelected = viewModel::selectRecentSearch,
            onClearRecent = viewModel::clearRecentSearches,
            onBack = onBack
        ),
        modifier = modifier
    )
}
