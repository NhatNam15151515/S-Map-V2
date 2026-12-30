@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.component.SMapEmptyState
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.SavedPlaceLabel

internal fun LazyListScope.savedPlacesItems(
    state: BookmarkUiState,
    actions: BookmarkActions,
    onQueryChange: (String) -> Unit,
    onFilterChange: (BookmarkPlaceFilter) -> Unit,
    onRemove: (PoiItem) -> Unit
) {
    items(shortcutLabels, key = { "shortcut:${it.storageKey}" }) { label ->
        val saved = state.favorites.firstOrNull { it.label == label }
        BookmarkShortcutCard(label, saved?.poi, actions)
    }
    item {
        BookmarkSearchField(
            query = state.placeSearch.query,
            onQueryChange = onQueryChange,
            hint = stringResource(R.string.bookmark_search_places_hint)
        )
    }
    item { BookmarkFilterChips(state.placeSearch.filter, onFilterChange) }
    val filtered = state.filteredPlaces
    if (filtered.isEmpty()) {
        val message = if (state.favorites.isEmpty()) R.string.bookmark_empty_places else R.string.bookmark_empty_filter
        item { SMapEmptyState(message = stringResource(message)) }
    }
    items(filtered, key = { "saved:${it.poi.poiKey}" }) { saved ->
        BookmarkPlaceCard(saved.poi, actions, { onRemove(saved.poi) }, saved)
    }
}

internal fun LazyListScope.recentPlacesItems(
    places: List<PoiItem>,
    actions: BookmarkActions,
    onRemove: (String) -> Unit,
    onRequestClear: () -> Unit
) {
    if (places.isEmpty()) {
        item { SMapEmptyState(message = stringResource(R.string.bookmark_empty_recent)) }
    } else {
        item {
            SMapButton(
                text = stringResource(R.string.bookmark_clear_recent),
                onClick = onRequestClear,
                variant = SMapButtonVariant.Text,
                compact = true
            )
        }
        items(places, key = { "recent:${it.poiKey}" }) { poi ->
            BookmarkPlaceCard(poi, actions, { onRemove(poi.poiKey) })
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun BookmarkFilterChips(selected: BookmarkPlaceFilter, onSelect: (BookmarkPlaceFilter) -> Unit) {
    LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = SMapTheme.radius.input) {
        FlowRow(
            modifier = Modifier.selectableGroup().padding(horizontal = SMapTheme.spacing.xxs),
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
        ) {
            BookmarkPlaceFilter.entries.forEach { filter ->
                val isSelected = filter == selected
                LiquidGlassSelectionSurface(
                    selected = isSelected,
                    modifier = Modifier.heightIn(min = SMapTheme.spacing.iconButtonSize)
                        .selectable(isSelected, role = Role.RadioButton, onClick = { onSelect(filter) }),
                    horizontalPadding = SMapTheme.spacing.sm
                ) {
                    Text(
                        text = stringResource(filter.titleRes),
                        color = if (isSelected) SMapTheme.colors.selectionContent else SMapTheme.colors.mutedContent,
                        style = SMapTheme.typography.label
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ClearRecentPlacesDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        LiquidGlassSurface {
            Column(
                modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.lg),
                verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
            ) {
                Text(
                    text = stringResource(R.string.bookmark_clear_recent_title),
                    color = SMapTheme.colors.content,
                    style = SMapTheme.typography.title
                )
                SMapActionRow {
                    SMapButton(
                        text = stringResource(R.string.waypoint_skip_cancel),
                        onClick = onDismiss,
                        variant = SMapButtonVariant.Text
                    )
                    SMapButton(
                        text = stringResource(R.string.bookmark_clear_recent),
                        onClick = onConfirm,
                        variant = SMapButtonVariant.Destructive
                    )
                }
            }
        }
    }
}

private val shortcutLabels = listOf(SavedPlaceLabel.HOME, SavedPlaceLabel.WORK)

private val BookmarkPlaceFilter.titleRes: Int
    get() = when (this) {
        BookmarkPlaceFilter.ALL -> R.string.bookmark_filter_all
        BookmarkPlaceFilter.FAVORITE -> R.string.bookmark_filter_favorite
        BookmarkPlaceFilter.WANT_TO_GO -> R.string.bookmark_filter_want_to_go
        BookmarkPlaceFilter.HOME_AND_WORK -> R.string.bookmark_filter_home_and_work
    }
