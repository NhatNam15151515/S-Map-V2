@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.component.SMapEmptyState
import com.smap.core.designsystem.component.SMapSegmentedTabs
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.feature.routing.SavedRoute

private enum class BookmarkSubTab(val labelRes: Int) {
    PLACES(R.string.bookmark_tab_places),
    ROUTES(R.string.bookmark_tab_routes)
}

internal data class BookmarkActions(
    val onOpenPlace: (FavoritePlaceEntity) -> Unit,
    val onDirectionsToPlace: (FavoritePlaceEntity) -> Unit,
    val onOpenSavedRoute: (SavedRoute) -> Unit,
    val onDrawNewRoute: () -> Unit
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

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = SMapTheme.spacing.md),
        contentPadding = PaddingValues(
            top = SMapTheme.spacing.md,
            bottom = bottomContentPadding + SMapTheme.spacing.md
        ),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item { BookmarkHeader(state.isSyncing, model::syncNow) }
        item {
            SMapSegmentedTabs(
                items = BookmarkSubTab.entries,
                selected = subTab,
                onSelect = { subTab = it },
                label = { stringResource(it.labelRes) }
            )
        }
        when (subTab) {
            BookmarkSubTab.PLACES -> savedPlacesItems(
                favorites = state.favorites,
                actions = actions,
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
        }
    }

    val targetId = renameTarget
    if (targetId != null) {
        RenameRouteDialog(
            text = renameText,
            onTextChange = { renameText = it },
            onDismiss = { renameTarget = null },
            onConfirm = {
                model.renameRoute(targetId, renameText)
                renameTarget = null
            }
        )
    }
}

private fun LazyListScope.savedPlacesItems(
    favorites: List<FavoritePlaceEntity>,
    actions: BookmarkActions,
    onRemove: (String) -> Unit
) {
    if (favorites.isEmpty()) {
        item { SMapEmptyState(message = stringResource(R.string.bookmark_empty_places)) }
    } else {
        items(favorites, key = { it.poiKey }) { fav ->
            SavedPlaceCard(
                place = fav,
                onOpen = { actions.onOpenPlace(fav) },
                onDirections = { actions.onDirectionsToPlace(fav) },
                onRemove = { onRemove(fav.poiKey) }
            )
        }
    }
}

private fun LazyListScope.savedRoutesItems(
    state: BookmarkUiState,
    actions: BookmarkActions,
    onQueryChange: (String) -> Unit,
    onRequestRename: (SavedRoute) -> Unit,
    onDelete: (String) -> Unit
) {
    item {
        RouteSearchAndCreateBar(
            query = state.routeQuery,
            onQueryChange = onQueryChange,
            onDrawNewRoute = actions.onDrawNewRoute
        )
    }
    val filtered = state.filteredRoutes
    if (filtered.isEmpty()) {
        item { SMapEmptyState(message = stringResource(R.string.bookmark_empty_routes)) }
    } else {
        items(filtered, key = { it.id }) { route ->
            SavedRouteCard(
                route = route,
                onOpen = { actions.onOpenSavedRoute(route) },
                onRename = { onRequestRename(route) },
                onDelete = { onDelete(route.id) }
            )
        }
    }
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
private fun RouteSearchAndCreateBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onDrawNewRoute: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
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
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.bookmark_search_routes_hint),
                            style = SMapTheme.typography.body,
                            color = SMapTheme.colors.mutedContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = SMapTheme.typography.body.copy(color = SMapTheme.colors.content),
                        cursorBrush = SolidColor(SMapTheme.colors.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = SMapTheme.colors.mutedContent)
                    }
                }
            }
        }
        Button(onClick = onDrawNewRoute, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, contentDescription = null)
            Text(
                text = stringResource(R.string.bookmark_draw_new_route),
                modifier = Modifier.padding(start = SMapTheme.spacing.xs)
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun SavedPlaceCard(
    place: FavoritePlaceEntity,
    onOpen: () -> Unit,
    onDirections: () -> Unit,
    onRemove: () -> Unit
) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth().clip(SMapTheme.radius.card).clickable(onClick = onOpen),
        shape = SMapTheme.radius.card
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
        ) {
            Text(
                text = place.name,
                style = SMapTheme.typography.title,
                color = SMapTheme.colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (place.address.isNotBlank()) {
                Text(
                    text = place.address,
                    style = SMapTheme.typography.body,
                    color = SMapTheme.colors.mutedContent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SMapActionRow {
                SMapButton(
                    text = stringResource(R.string.bookmark_directions),
                    onClick = onDirections,
                    variant = SMapButtonVariant.Text,
                    compact = true
                )
                SMapButton(
                    text = stringResource(R.string.bookmark_remove_favorite),
                    onClick = onRemove,
                    variant = SMapButtonVariant.Destructive,
                    compact = true
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun SavedRouteCard(
    route: SavedRoute,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth().clip(SMapTheme.radius.card).clickable(onClick = onOpen),
        shape = SMapTheme.radius.card
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
        ) {
            Text(
                text = route.name,
                style = SMapTheme.typography.title,
                color = SMapTheme.colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (route.startLabel.isNotBlank() && route.endLabel.isNotBlank()) {
                Text(
                    text = stringResource(R.string.bookmark_route_endpoints, route.startLabel, route.endLabel),
                    style = SMapTheme.typography.body,
                    color = SMapTheme.colors.mutedContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SavedRouteMetadata(route)
            SMapActionRow {
                SMapButton(
                    text = stringResource(R.string.bookmark_rename_route),
                    onClick = onRename,
                    variant = SMapButtonVariant.Text,
                    compact = true
                )
                SMapButton(
                    text = stringResource(R.string.bookmark_delete_route),
                    onClick = onDelete,
                    variant = SMapButtonVariant.Destructive,
                    compact = true
                )
            }
        }
    }
}

@Composable
private fun SavedRouteMetadata(route: SavedRoute) {
    val km = route.distanceMeters / METERS_PER_KM
    val minutes = (route.durationSeconds / SECONDS_PER_MIN).coerceAtLeast(1L)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.bookmark_route_meta, km, minutes),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
        Text(
            text = stringResource(
                if (route.isSynced) R.string.bookmark_synced else R.string.bookmark_pending_sync
            ),
            style = SMapTheme.typography.label,
            color = if (route.isSynced) SMapTheme.colors.primary else SMapTheme.colors.mutedContent
        )
    }
}

@Composable
private fun RenameRouteDialog(
    text: String,
    onTextChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bookmark_rename_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            SMapButton(
                text = stringResource(R.string.bookmark_rename_save),
                onClick = onConfirm,
                enabled = text.isNotBlank()
            )
        },
        dismissButton = {
            SMapButton(
                text = stringResource(R.string.waypoint_skip_cancel),
                onClick = onDismiss,
                variant = SMapButtonVariant.Text
            )
        }
    )
}

private const val METERS_PER_KM = 1_000.0
private const val SECONDS_PER_MIN = 60L
