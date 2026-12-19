@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.RankedPoiResult
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SearchLauncherBar(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    LiquidGlassPill(
        modifier = modifier
            .heightIn(min = SMapTheme.spacing.iconButtonSize)
            .clip(SMapTheme.radius.pill)
            .clickable(role = Role.Button, onClick = onClick),
        hazeState = hazeState
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = SMapTheme.colors.mutedContent
        )
        Text(
            text = stringResource(DesignSystemR.string.search_bar_placeholder),
            modifier = Modifier
                .weight(1f)
                .padding(start = SMapTheme.spacing.sm),
            color = SMapTheme.colors.mutedContent,
            style = SMapTheme.typography.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun SearchScreen(
    uiState: SearchUiState,
    actions: SearchScreenActions,
    modifier: Modifier = Modifier
) {
    val currentSearchQuery = rememberUpdatedState(actions.onSearchQuery)
    val debounceMillis = SMapTheme.motion.searchDebounceMillis.toLong()
    LaunchedEffect(uiState.query) {
        val query = uiState.query.trim()
        if (query.isNotEmpty()) {
            delay(debounceMillis)
            currentSearchQuery.value(query)
        }
    }

    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var closing by remember { mutableStateOf(false) }
    val close: (() -> Unit) -> Unit = { onClosed ->
        if (!closing) {
            closing = true
            focus.clearFocus()
            keyboard?.hide()
            scope.launch {
                sheet.hide()
                if (!sheet.isVisible) onClosed()
            }.invokeOnCompletion { closing = false }
        }
    }
    LiquidGlassBottomSheet(
        onDismissRequest = actions.onBack,
        modifier = modifier,
        sheetState = sheet,
        heightFraction = SEARCH_SHEET_HEIGHT_FRACTION
    ) {
        SearchInputBar(
            query = uiState.query,
            onQueryChanged = actions.onQueryChanged,
            onSearch = { currentSearchQuery.value(uiState.query.trim()) },
            onVoiceSearch = actions.onStartVoiceSearch,
            onBack = { close(actions.onBack) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = SMapTheme.spacing.md)
        )

        SearchSheetContent(
            uiState = uiState,
            onResultSelected = { poi -> close { actions.onResultSelected(poi) } },
            onRecentSelected = actions.onRecentSelected,
            onClearRecent = actions.onClearRecent
        )
        if (!closing && uiState.voiceSearch.status != VoiceSearchStatus.IDLE) {
            VoiceSearchDialog(
                state = uiState.voiceSearch,
                onStop = actions.onStopVoiceSearch,
                onRetry = actions.onRetryVoiceSearch,
                onDismiss = actions.onDismissVoiceSearch
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun SearchInputBar(
    query: String,
    onQueryChanged: (String) -> Unit,
    onSearch: () -> Unit,
    onVoiceSearch: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(SMapTheme.colors.surface.copy(alpha = SMapTheme.glass.surfaceTintAlpha), SMapTheme.radius.pill)
            .padding(horizontal = SMapTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(DesignSystemR.string.common_back),
                tint = SMapTheme.colors.content
            )
        }
        BasicTextField(
            value = query,
            onValueChange = onQueryChanged,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = SMapTheme.spacing.xs),
            singleLine = true,
            textStyle = SMapTheme.typography.body.copy(color = SMapTheme.colors.content),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            decorationBox = { innerTextField ->
                Box {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(DesignSystemR.string.search_input_hint),
                            color = SMapTheme.colors.mutedContent,
                            style = SMapTheme.typography.body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            }
        )
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQueryChanged("") }) {
                Icon(
                    imageVector = Icons.Default.Clear,
                    contentDescription = stringResource(DesignSystemR.string.clear_search),
                    tint = SMapTheme.colors.mutedContent
                )
            }
        }
        VoiceSearchAction(onClick = onVoiceSearch)
    }
}

@Composable
private fun VoiceSearchAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Default.Mic,
            contentDescription = stringResource(R.string.voice_search_title),
            tint = SMapTheme.colors.primary
        )
    }
}

@Composable
private fun SearchSheetContent(
    uiState: SearchUiState,
    onResultSelected: (PoiItem) -> Unit,
    onRecentSelected: (String) -> Unit,
    onClearRecent: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxSize()
            .padding(top = SMapTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        when {
            uiState.isLoading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(SMapTheme.spacing.xl),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = SMapTheme.colors.primary)
            }
            uiState.query.isBlank() -> RecentSearchList(
                searches = uiState.recentSearches,
                onSelected = onRecentSelected,
                onClear = onClearRecent
            )
            uiState.suggestions.isNotEmpty() && uiState.results.isEmpty() -> SearchSuggestions(
                suggestions = uiState.suggestions,
                onSelected = onRecentSelected
            )
            uiState.results.isNotEmpty() -> SearchResultList(
                results = uiState.results,
                onSelected = onResultSelected
            )
            uiState.isError -> EmptySearchResults(message = stringResource(R.string.search_failed))
            else -> EmptySearchResults()
        }
    }
}

@Composable
private fun RecentSearchList(
    searches: List<String>,
    onSelected: (String) -> Unit,
    onClear: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(DesignSystemR.string.recent_searches),
                modifier = Modifier.weight(1f),
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.title
            )
            IconButton(onClick = onClear, enabled = searches.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Default.Clear,
                    contentDescription = stringResource(R.string.search_clear_recent_accessibility),
                    tint = SMapTheme.colors.mutedContent
                )
            }
        }
        if (searches.isEmpty()) {
            EmptySearchResults(message = stringResource(DesignSystemR.string.no_recent_searches))
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(searches, key = { it }) { query ->
                    SearchQueryRow(query = query, icon = Icons.Default.History) { onSelected(query) }
                }
            }
        }
    }
}

@Composable
private fun SearchSuggestions(
    suggestions: List<String>,
    onSelected: (String) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        itemsIndexed(suggestions) { _, suggestion ->
            SearchQueryRow(query = suggestion, icon = Icons.Default.Search) { onSelected(suggestion) }
        }
    }
}

@Composable
private fun SearchResultList(
    results: List<RankedPoiResult>,
    onSelected: (PoiItem) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = stringResource(DesignSystemR.string.poi_found_count, results.size.toString()),
            modifier = Modifier.padding(horizontal = SMapTheme.spacing.md),
            color = SMapTheme.colors.mutedContent,
            style = SMapTheme.typography.label
        )
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(results, key = { it.poi.poiKey }) { result ->
                val poi = result.poi
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onSelected(poi) }
                        .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.md)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = SMapTheme.colors.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = poi.name,
                            color = SMapTheme.colors.content,
                            style = SMapTheme.typography.body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (poi.address.isNotBlank()) {
                            Text(
                                text = poi.address,
                                color = SMapTheme.colors.mutedContent,
                                style = SMapTheme.typography.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchQueryRow(
    query: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.md)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = SMapTheme.colors.mutedContent)
        Text(
            text = query,
            modifier = Modifier.weight(1f),
            color = SMapTheme.colors.content,
            style = SMapTheme.typography.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EmptySearchResults(message: String = stringResource(DesignSystemR.string.no_search_results)) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(SMapTheme.spacing.xl),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = SMapTheme.colors.mutedContent
            )
            Text(
                text = message,
                modifier = Modifier.padding(top = SMapTheme.spacing.sm),
                color = SMapTheme.colors.mutedContent,
                style = SMapTheme.typography.body
            )
        }
    }
}

private const val SEARCH_SHEET_HEIGHT_FRACTION = 0.78f

@Preview(name = "Offline search light")
@Preview(name = "Offline search dark", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun SearchScreenPreview() {
    SMapTheme(mapOverlay = true) {
        SearchScreen(
            uiState = SearchUiState(),
            actions = SearchScreenActions(
                onQueryChanged = {},
                onSearchQuery = {},
                onResultSelected = {},
                onRecentSelected = {},
                onClearRecent = {},
                onBack = {},
                onStartVoiceSearch = {},
                onStopVoiceSearch = {},
                onRetryVoiceSearch = {},
                onDismissVoiceSearch = {}
            )
        )
    }
}
