@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.component.SMapSegmentedTabs
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.SavedPlaceLabel
import com.smap.feature.routing.SavedRoute

private enum class BookmarkSubTab(val labelRes: Int) {
    PLACES(R.string.bookmark_tab_places),
    ROUTES(R.string.bookmark_tab_routes),
    RECENT(R.string.bookmark_tab_recent)
}

internal data class BookmarkActions(
    val onOpenPlace: (PoiItem) -> Unit,
    val onDirectionsToPlace: (PoiItem) -> Unit,
    val onOpenSavedRoute: (SavedRoute) -> Unit,
    val onDrawNewRoute: () -> Unit,
    val onChooseShortcut: (SavedPlaceLabel) -> Unit
)

@Composable
internal fun BookmarkScreen(
    model: BookmarkViewModel,
    actions: BookmarkActions,
    bottomContentPadding: Dp = SMapTheme.spacing.md
) {
    val state by model.uiState.collectAsStateWithLifecycle()
    var subTab by rememberSaveable { mutableStateOf(BookmarkSubTab.PLACES) }
    var renameTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    var confirmClearRecent by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = SMapTheme.spacing.md),
        contentPadding = PaddingValues(
            top = SMapTheme.spacing.md,
            bottom = bottomContentPadding + SMapTheme.spacing.md
        ),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item { BookmarkHeader(state.isSyncing, model::syncNow) }
        item { BookmarkTabs(subTab) { subTab = it } }
        when (subTab) {
            BookmarkSubTab.PLACES -> savedPlacesItems(
                state = state,
                actions = actions,
                onQueryChange = model::updatePlaceQuery,
                onFilterChange = model::updatePlaceFilter,
                onRemove = model::removeFavorite
            )
            BookmarkSubTab.ROUTES -> savedRoutesItems(
                state = state,
                actions = actions,
                onQueryChange = model::updateRouteQuery,
                onRequestRename = { route ->
                    renameTarget = route.id
                    renameText = route.name
                },
                onDelete = model::deleteRoute
            )
            BookmarkSubTab.RECENT -> recentPlacesItems(
                places = state.recentPlaces,
                actions = actions,
                onRemove = model::removeRecentPlace,
                onRequestClear = { confirmClearRecent = true }
            )
        }
    }

    val targetId = renameTarget
    if (targetId != null) {
        RenameRouteDialog(renameText, { renameText = it }, { renameTarget = null }) {
            model.renameRoute(targetId, renameText)
            renameTarget = null
        }
    }
    if (confirmClearRecent) {
        ClearRecentPlacesDialog(onDismiss = { confirmClearRecent = false }) {
            model.clearRecentPlaces()
            confirmClearRecent = false
        }
    }
}

@Composable
private fun BookmarkTabs(selected: BookmarkSubTab, onSelect: (BookmarkSubTab) -> Unit) {
    SMapSegmentedTabs(
        items = BookmarkSubTab.entries,
        selected = selected,
        onSelect = onSelect,
        label = { stringResource(it.labelRes) }
    )
}

@Composable
private fun BookmarkHeader(isSyncing: Boolean, onSync: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = SMapTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stringResource(R.string.bookmark_title),
            style = SMapTheme.typography.title,
            color = SMapTheme.colors.content
        )
        LiquidGlassIconButton(
            onClick = onSync,
            contentDescription = stringResource(R.string.bookmark_sync_now),
            icon = Icons.Default.Sync,
            enabled = !isSyncing
        )
    }
}

@Composable
internal fun BookmarkSearchField(query: String, onQueryChange: (String) -> Unit, hint: String) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = SMapTheme.radius.input,
        tone = LiquidGlassTone.Surface
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = SMapTheme.colors.mutedContent)
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = SMapTheme.typography.body.copy(color = SMapTheme.colors.content),
                cursorBrush = SolidColor(SMapTheme.colors.primary),
                modifier = Modifier.weight(1f).semantics { contentDescription = hint },
                decorationBox = { field ->
                    Box {
                        if (query.isEmpty()) {
                            Text(
                                text = hint,
                                style = SMapTheme.typography.body,
                                color = SMapTheme.colors.mutedContent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        field()
                    }
                }
            )
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.bookmark_clear_search),
                        tint = SMapTheme.colors.mutedContent
                    )
                }
            }
        }
    }
}
