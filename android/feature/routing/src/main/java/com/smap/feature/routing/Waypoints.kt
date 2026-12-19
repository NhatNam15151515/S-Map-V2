@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.routing

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import kotlin.math.roundToInt

internal fun List<GeoPoint>.movePoint(index: Int, delta: Int): List<GeoPoint> = toMutableList().apply {
    val destination = (index + delta).coerceIn(indices)
    add(destination, removeAt(index))
}

@Composable
internal fun Waypoints(state: DrawingState, search: () -> Unit, change: (List<GeoPoint>) -> Unit) {
    val points = state.points
    Row {
        Action(R.string.route_search, onClick = search)
        Action(R.string.route_reverse, points.size >= 2) { change(points.reversed()) }
    }
    LazyColumn {
        itemsIndexed(points) { index, point ->
            Waypoint(points, index, point, state.labels[point], change)
        }
    }
}

@Composable
private fun Waypoint(
    points: List<GeoPoint>,
    index: Int,
    point: GeoPoint,
    label: String?,
    change: (List<GeoPoint>) -> Unit
) {
    val height = remember { androidx.compose.runtime.mutableIntStateOf(1) }
    val up = stringResource(R.string.route_up)
    val down = stringResource(R.string.route_down)
    var offset by remember(points, index) { mutableFloatStateOf(0f) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.onSizeChanged { height.intValue = it.height }.zIndex(if (offset == 0f) 0f else 1f)
            .graphicsLayer { translationY = offset }.semantics {
                customActions = buildList {
                    if (index > 0) {
                        add(
                            CustomAccessibilityAction(up) {
                                change(points.movePoint(index, -1))
                                true
                            }
                        )
                    }
                    if (index < points.lastIndex) {
                        add(
                            CustomAccessibilityAction(down) {
                                change(points.movePoint(index, 1))
                                true
                            }
                        )
                    }
                }
            }
    ) {
        Icon(
            Icons.Default.DragHandle,
            stringResource(R.string.route_drag),
            tint = SMapTheme.colors.content,
            modifier = Modifier.pointerInput(points, index) {
                detectDragGestures(
                    onDragStart = { offset = 0f },
                    onDragCancel = { offset = 0f },
                    onDragEnd = {
                        change(points.movePoint(index, (offset / height.intValue).roundToInt()))
                        offset = 0f
                    }
                ) { event, amount ->
                    event.consume()
                    offset += amount.y
                }
            }.padding(SMapTheme.spacing.sm)
        )
        Text(
            label?.let { stringResource(R.string.route_label, index + 1, it) }
                ?: stringResource(R.string.route_coords, index + 1, point.lat, point.lon),
            Modifier.weight(1f),
            color = SMapTheme.colors.content
        )
        IconButton(onClick = { change(points.filterIndexed { i, _ -> i != index }) }) {
            Icon(Icons.Default.Delete, stringResource(R.string.route_delete), tint = SMapTheme.colors.danger)
        }
    }
}
