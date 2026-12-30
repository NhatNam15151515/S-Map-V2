@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.component.SMapEmptyState
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.feature.routing.SavedRoute

internal fun LazyListScope.savedRoutesItems(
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
private fun RouteSearchAndCreateBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onDrawNewRoute: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
        BookmarkSearchField(
            query = query,
            onQueryChange = onQueryChange,
            hint = stringResource(R.string.bookmark_search_routes_hint)
        )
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
internal fun RenameRouteDialog(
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
