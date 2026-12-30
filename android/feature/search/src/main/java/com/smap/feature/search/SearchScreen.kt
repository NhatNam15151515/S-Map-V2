@file:Suppress("ktlint:standard:function-naming", "TooManyFunctions")

package com.smap.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.SMapEmptyState
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.PoiItem
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay

@Composable
fun SearchLauncherBar(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    query: String? = null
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
            text = query ?: stringResource(DesignSystemR.string.search_bar_placeholder),
            modifier = Modifier
                .weight(1f)
                .padding(start = SMapTheme.spacing.sm),
            color = if (query == null) SMapTheme.colors.mutedContent else SMapTheme.colors.content,
            style = SMapTheme.typography.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun DebouncedSearch(text: String, onSearchQuery: (String) -> Unit) {
    val currentSearchQuery = rememberUpdatedState(onSearchQuery)
    val debounceMillis = SMapTheme.motion.searchDebounceMillis.toLong()
    LaunchedEffect(text) {
        if (text.isNotBlank()) {
            delay(debounceMillis)
            // Forward the user's text unchanged. Input normalization belongs to
            // the ViewModel search boundary, not to the Compose input layer.
            currentSearchQuery.value(text)
        }
    }
}

@Composable
fun SearchScreen(
    uiState: SearchUiState,
    actions: SearchScreenActions,
    modifier: Modifier = Modifier
) {
    DebouncedSearch(uiState.query, actions.onSearchQuery)
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val finishInput = {
        focus.clearFocus()
        keyboard?.hide()
    }
    Column(Modifier.fillMaxSize().then(modifier).imePadding().padding(SMapTheme.spacing.md)) {
        SearchInputBar(
            query = uiState.query,
            onQueryChanged = actions.onQueryChanged,
            onSearch = {
                finishInput()
                actions.onSubmit(uiState.query)
            },
            voiceSearch = uiState.voiceSearch,
            onVoiceSearch = {
                finishInput()
                actions.onToggleVoiceSearch()
            },
            onBack = {
                finishInput()
                actions.onBack()
            },
            modifier = Modifier.fillMaxWidth()
        )

        SearchCategoryChips(
            selectedCategory = uiState.activeQuickCategory,
            onCategorySelected = { category ->
                finishInput()
                actions.onQuickCategorySelected(category)
            },
            includeAll = false,
            horizontalContentPadding = 0.dp,
            modifier = Modifier.padding(top = SMapTheme.spacing.xs)
        )

        SearchContent(
            uiState = uiState,
            onResultSelected = { poi ->
                finishInput()
                actions.onResultSelected(poi)
            },
            onRecentSelected = actions.onRecentSelected,
            onClearRecent = actions.onClearRecent
        )
    }
}

@Composable
@Suppress("LongParameterList")
internal fun SearchInputBar(
    query: String,
    onQueryChanged: (String) -> Unit,
    onSearch: () -> Unit,
    voiceSearch: VoiceSearchUiState,
    onVoiceSearch: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = stringResource(DesignSystemR.string.search_input_hint)
) {
    LiquidGlassSurface(modifier = modifier, shape = SMapTheme.radius.input) {
        Row(
            modifier = Modifier.padding(horizontal = SMapTheme.spacing.xs),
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
                                text = placeholder,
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
            VoiceSearchAction(voiceSearch, onClick = onVoiceSearch)
        }
    }
}

@Composable
private fun VoiceSearchAction(state: VoiceSearchUiState, onClick: () -> Unit) {
    val status = stringResource(state.status.messageResource)
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics {
            if (state.status != VoiceSearchStatus.IDLE) stateDescription = status
        }
    ) {
        Icon(
            imageVector = if (state.isListening) Icons.Default.Stop else Icons.Default.Mic,
            contentDescription = stringResource(
                if (state.isListening) R.string.voice_search_stop else R.string.voice_search_title
            ),
            tint = if (state.isListening) SMapTheme.colors.primary else SMapTheme.colors.mutedContent
        )
    }
}

@Composable
internal fun SearchContent(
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
            uiState.query.isBlank() && uiState.activeQuickCategory == null -> RecentSearchList(
                homePlace = uiState.homePlace,
                workPlace = uiState.workPlace,
                recentPlaces = uiState.recentPlaces,
                searches = uiState.recentSearches,
                onPlaceSelected = onResultSelected,
                onSelected = onRecentSelected,
                onClear = onClearRecent
            )
            uiState.suggestions.isNotEmpty() && uiState.results.isEmpty() -> SearchSuggestions(
                suggestions = uiState.suggestions,
                onSelected = onRecentSelected
            )
            uiState.results.isNotEmpty() -> SearchResultList(
                results = uiState.results.map { it.poi },
                onSelected = onResultSelected
            )
            uiState.isError -> EmptySearchResults(message = stringResource(R.string.search_failed))
            else -> EmptySearchResults()
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun RecentSearchList(
    homePlace: PoiItem?,
    workPlace: PoiItem?,
    recentPlaces: List<PoiItem>,
    searches: List<String>,
    onPlaceSelected: (PoiItem) -> Unit,
    onSelected: (String) -> Unit,
    onClear: () -> Unit
) {
    val hasShortcuts = homePlace != null || workPlace != null || recentPlaces.isNotEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
    ) {
        searchShortcutsSection(
            homePlace = homePlace,
            workPlace = workPlace,
            recentPlaces = recentPlaces,
            onPlaceSelected = onPlaceSelected
        )
        item(key = "recent-searches-header") {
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
        }
        if (searches.isEmpty() && !hasShortcuts) {
            item(key = "recent-searches-empty") {
                EmptySearchResults(message = stringResource(DesignSystemR.string.no_recent_searches))
            }
        } else {
            items(searches, key = { "recent-query-$it" }) { query ->
                SearchQueryRow(query = query, icon = Icons.Default.History) { onSelected(query) }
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

/** A non-modal sheet leaves the pins and map gestures accessible. */
@Composable
@Suppress("LongMethod", "LongParameterList")
fun MapResultsSheet(
    state: SearchUiState,
    onSelected: (PoiItem) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    collapseRequest: Int = 0,
    hazeState: HazeState? = null
) {
    val spacing = SMapTheme.spacing
    var sheetFraction by remember(state.mapResultsSessionId) { mutableFloatStateOf(RESULT_SHEET_INITIAL) }
    var handledCollapseRequest by remember(state.mapResultsSessionId) { mutableIntStateOf(collapseRequest) }
    LaunchedEffect(state.mapResultsSessionId, collapseRequest) {
        if (collapseRequest > handledCollapseRequest) {
            handledCollapseRequest = collapseRequest
            sheetFraction = RESULT_SHEET_MIN
        }
    }
    val targetFraction = sheetFraction.coerceIn(RESULT_SHEET_MIN, RESULT_SHEET_MAX)
    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(targetFraction)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        sheetFraction = (sheetFraction - dragAmount / size.height).coerceIn(
                            RESULT_SHEET_MIN,
                            RESULT_SHEET_MAX
                        )
                    },
                    onDragEnd = {
                        sheetFraction = when {
                            sheetFraction < RESULT_SHEET_SNAP_MIN -> RESULT_SHEET_MIN
                            sheetFraction > RESULT_SHEET_SNAP_MAX -> RESULT_SHEET_MAX
                            else -> RESULT_SHEET_INITIAL
                        }
                    }
                )
            },
        shape = SMapTheme.radius.sheet,
        tone = com.smap.core.designsystem.component.LiquidGlassTone.Sheet,
        hazeState = hazeState
    ) {
        Column(Modifier.fillMaxSize().padding(bottom = spacing.sm)) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(vertical = spacing.xs)
                    .size(width = spacing.sheetHandleWidth, height = spacing.sheetHandleHeight)
                    .clip(SMapTheme.radius.pill)
                    .background(SMapTheme.colors.mutedContent)
            )
            Row(
                Modifier.fillMaxWidth().padding(start = spacing.md, end = spacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.mapQuery ?: stringResource(R.string.search_map_results),
                    modifier = Modifier.weight(1f),
                    style = SMapTheme.typography.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Clear, stringResource(R.string.search_close_results))
                }
            }
            when {
                state.isViewportSearchLoading -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                state.mapError -> EmptySearchResults(stringResource(R.string.search_failed))
                state.viewportResults.isEmpty() -> EmptySearchResults()
                else -> key(state.mapResultsSessionId) {
                    SearchResultList(state.viewportResults, onSelected)
                }
            }
        }
    }
}

private const val RESULT_SHEET_INITIAL = 0.52f
private const val RESULT_SHEET_MIN = 0.22f
private const val RESULT_SHEET_MAX = 1f
private const val RESULT_SHEET_SNAP_MIN = 0.36f
private const val RESULT_SHEET_SNAP_MAX = 0.76f

@Composable
private fun SearchResultList(
    results: List<PoiItem>,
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
            items(results, key = { it.poiKey }) { poi ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onSelected(poi) }
                        .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.md)
                ) {
                    Icon(Icons.Default.LocationOn, contentDescription = null, tint = ColorTokens.poiPin)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = poi.name,
                            color = SMapTheme.colors.content,
                            style = SMapTheme.typography.body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (poi.confidence != AddressConfidence.EXACT) {
                            val label = when (poi.confidence) {
                                AddressConfidence.STREET_ONLY -> stringResource(R.string.search_street_only)
                                AddressConfidence.NEARBY_ADDRESS -> stringResource(R.string.search_nearby_address)
                                AddressConfidence.INTERPOLATED -> stringResource(R.string.search_interpolated)
                                else -> stringResource(
                                    R.string.search_nearest_anchor,
                                    poi.nearestHouseNumber.orEmpty(),
                                    poi.street
                                )
                            }
                            Text(
                                label,
                                color = SMapTheme.colors.primary,
                                style = SMapTheme.typography.label
                            )
                        }
                        if (poi.address.isNotBlank()) {
                            Text(
                                text = poi.address,
                                color = SMapTheme.colors.mutedContent,
                                style = SMapTheme.typography.label,
                                maxLines = 3,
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
    SMapEmptyState(message = message, icon = Icons.Default.Search, inCard = false)
}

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
                onToggleVoiceSearch = {}
            )
        )
    }
}
