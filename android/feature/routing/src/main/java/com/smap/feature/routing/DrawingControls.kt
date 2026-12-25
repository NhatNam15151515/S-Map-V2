@file:Suppress("ktlint:standard:function-naming")
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.smap.feature.routing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import dev.chrisbanes.haze.HazeState

@Composable
fun BoxScope.DrawingControls(
    model: RouteDrawingViewModel,
    hasMap: Boolean,
    onSearch: () -> Unit,
    onMapRequired: (() -> Unit)? = null,
    hazeState: HazeState? = null
) {
    val state by model.ui.collectAsState()
    val leave = model::requestExit
    BackHandler(state.active, leave)
    if (state.active && !state.navigating && hasMap) {
        RouteToolbar(model, state, onSearch, leave, hazeState)
    }
    if (!state.navigating) {
        Column(
            Modifier.align(Alignment.BottomCenter).padding(SMapTheme.spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            if (state.panel == RoutePanel.MAP) state.message?.let { Message(it, hazeState) }
            if (state.calculating) Message(R.string.route_calculating, hazeState)
            if (state.isDraft) Message(R.string.route_draft, hazeState)
            LiquidGlassPill(hazeState = hazeState) {
                when {
                    !state.active -> {
                        DrawRouteAction(model, hasMap, onMapRequired)
                        Action(R.string.route_library) { model.panel(RoutePanel.LIBRARY) }
                    }
                    else -> {
                        Action(R.string.route_save, state.canSave) { model.panel(RoutePanel.SAVE) }
                        Action(R.string.route_start, state.routable) { model.startNavigation() }
                        if (!hasMap) Action(R.string.route_exit) { leave() }
                    }
                }
            }
        }
    }
    DrawingSheet(model, state, onSearch, hazeState)
}

@Composable
fun BoxScope.DrawingTarget(
    center: GeoPoint?,
    model: RouteDrawingViewModel,
    onPickCenter: () -> Unit,
    hazeState: HazeState? = null
) {
    val state by model.ui.collectAsState()
    if (!state.active || state.navigating) return
    MapCenterPickerTarget(
        center = center,
        enabled = center != null && center != state.points.lastOrNull(),
        action = MapCenterPickerAction(R.string.route_add, onPickCenter),
        hazeState = hazeState
    )
}

data class MapCenterPickerAction(val label: Int, val onClick: () -> Unit)

@Composable
fun BoxScope.MapCenterPickerTarget(
    center: GeoPoint?,
    enabled: Boolean,
    action: MapCenterPickerAction,
    cancelAction: MapCenterPickerAction? = null,
    hazeState: HazeState? = null
) {
    Icon(
        Icons.Default.GpsFixed,
        stringResource(R.string.route_target),
        Modifier.align(Alignment.Center),
        tint = SMapTheme.colors.primary
    )
    LiquidGlassPill(
        modifier = Modifier.align(Alignment.Center).padding(top = SMapTheme.spacing.iconButtonSize * 2),
        hazeState = hazeState
    ) {
        Action(action.label, enabled && center != null, action.onClick)
        cancelAction?.let { Action(it.label, onClick = it.onClick) }
    }
}

@Composable
private fun DrawRouteAction(
    model: RouteDrawingViewModel,
    hasMap: Boolean,
    onMapRequired: (() -> Unit)?
) {
    Action(R.string.route_draw, hasMap || onMapRequired != null) {
        if (hasMap) model.change(emptyList(), null) else onMapRequired?.invoke()
    }
}

@Composable
private fun BoxScope.RouteToolbar(
    model: RouteDrawingViewModel,
    state: DrawingState,
    onSearch: () -> Unit,
    leave: () -> Unit,
    hazeState: HazeState?
) {
    LiquidGlassPill(
        modifier = Modifier.align(Alignment.TopCenter).padding(SMapTheme.spacing.sm),
        hazeState = hazeState
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            LiquidGlassIconButton(
                onSearch,
                stringResource(R.string.route_search),
                Icons.Default.Search,
                hazeState = hazeState
            )
            LiquidGlassIconButton(
                { model.change(state.points.dropLast(1)) },
                stringResource(R.string.route_undo),
                Icons.Default.Undo,
                hazeState = hazeState,
                enabled = state.points.isNotEmpty()
            )
            TextButton(onClick = { model.panel(RoutePanel.POINTS) }) {
                Text(stringResource(R.string.route_points, state.points.size), color = SMapTheme.colors.content)
            }
            Action(R.string.route_exit, onClick = leave)
        }
    }
}

@Composable
private fun DrawingSheet(
    model: RouteDrawingViewModel,
    state: DrawingState,
    onSearch: () -> Unit,
    hazeState: HazeState?
) {
    if (state.panel == RoutePanel.MAP) return
    val dismiss = { model.panel(RoutePanel.MAP) }
    LiquidGlassBottomSheet(onDismissRequest = dismiss, hazeState = hazeState) {
        state.message?.let { Message(it, hazeState) }
        when (state.panel) {
            RoutePanel.LIBRARY -> Library(model, state, hazeState)
            RoutePanel.POINTS -> Waypoints(state, {
                dismiss()
                onSearch()
            }) {
                model.change(it, state.current)
                model.panel(RoutePanel.POINTS)
            }
            RoutePanel.SAVE -> {
                var name by rememberSaveable { mutableStateOf(state.current?.name.orEmpty()) }
                OutlinedTextField(
                    name,
                    { name = it },
                    label = { Text(stringResource(R.string.route_name)) },
                    singleLine = true,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth()
                )
                Action(R.string.route_save, name.isNotBlank() && !state.busy) { model.save(name) }
            }
            RoutePanel.EXIT -> {
                Message(R.string.route_discard, hazeState)
                Action(R.string.route_exit) { model.exit() }
            }
            RoutePanel.MAP -> Unit
        }
        Action(R.string.route_cancel, !state.busy, dismiss)
    }
}

@Composable
private fun Library(model: RouteDrawingViewModel, state: DrawingState, hazeState: HazeState?) {
    val rows by model.saved.collectAsState(initial = emptyList())
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    Text(stringResource(R.string.route_library), style = SMapTheme.typography.title, color = SMapTheme.colors.content)
    if (rows.isEmpty()) Message(R.string.route_empty, hazeState)
    LazyColumn {
        items(rows, key = SavedRoute::id) { row ->
            if (deleteId == row.id) {
                Text(stringResource(R.string.route_confirm, row.name), color = SMapTheme.colors.content)
                Row {
                    Action(R.string.route_cancel) { deleteId = null }
                    Action(R.string.route_delete, !state.busy) {
                        model.delete(row.id)
                        deleteId = null
                    }
                }
            } else {
                val valid = row.points.size >= 2
                TextButton(onClick = { model.change(row.points, row) }, enabled = valid && !state.busy) {
                    Text(row.name, color = SMapTheme.colors.content, style = SMapTheme.typography.title)
                }
                if (!valid) Message(R.string.route_invalid, hazeState)
                Row {
                    Action(R.string.route_start, valid && !state.busy) {
                        model.change(row.points, row, true)
                    }
                    Action(R.string.route_delete, !state.busy) { deleteId = row.id }
                }
            }
        }
    }
}

@Composable
internal fun Action(label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled) {
        Text(stringResource(label), color = if (enabled) SMapTheme.colors.primary else SMapTheme.colors.mutedContent)
    }
}

@Composable
private fun Message(label: Int, hazeState: HazeState? = null) {
    LiquidGlassPill(hazeState = hazeState) { Text(stringResource(label), color = SMapTheme.colors.content) }
}
