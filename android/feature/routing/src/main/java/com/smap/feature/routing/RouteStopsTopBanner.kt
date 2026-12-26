@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.routing

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TripOrigin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState

@Composable
fun RouteStopsTopBanner(
    state: RoutePreviewUiState,
    expanded: Boolean,
    actions: RouteStopsBannerActions,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    if (!state.visible) return
    val originLabel = state.originPlace?.takeUnless { it.isCurrentLocation && it.name.isBlank() }
        ?.name?.takeIf(String::isNotBlank)
        ?: stringResource(R.string.route_origin_current_location)
    val destinationLabel = state.destinationName
        ?: stringResource(R.string.route_preview_destination)

    AnimatedContent(
        targetState = expanded,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm)
            .animateContentSize(),
        label = "RouteStopsTopBanner"
    ) { isExpanded ->
        if (isExpanded) {
            ExpandedRouteStopsBanner(
                originLabel = originLabel,
                stops = state.stops,
                destinationLabel = destinationLabel,
                actions = actions,
                hazeState = hazeState
            )
        } else {
            CollapsedRouteStopsBanner(
                originLabel = originLabel,
                stopCount = state.stops.size,
                destinationLabel = destinationLabel,
                onExpand = actions.onToggleExpanded,
                hazeState = hazeState
            )
        }
    }
}

@Composable
private fun CollapsedRouteStopsBanner(
    originLabel: String,
    stopCount: Int,
    destinationLabel: String,
    onExpand: () -> Unit,
    hazeState: HazeState?
) {
    val summary = if (stopCount > 0) {
        stringResource(R.string.route_preview_endpoints_with_stops, originLabel, stopCount, destinationLabel)
    } else {
        stringResource(R.string.route_preview_endpoints, originLabel, destinationLabel)
    }
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onExpand),
        shape = SMapTheme.radius.pill,
        tone = LiquidGlassTone.MapOverlay,
        hazeState = hazeState
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            Text(
                text = summary,
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(R.string.route_banner_expand),
                tint = SMapTheme.colors.mutedContent
            )
        }
    }
}

@Composable
private fun ExpandedRouteStopsBanner(
    originLabel: String,
    stops: List<RoutePlace>,
    destinationLabel: String,
    actions: RouteStopsBannerActions,
    hazeState: HazeState?
) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = SMapTheme.radius.card,
        tone = LiquidGlassTone.MapOverlay,
        hazeState = hazeState
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            ExpandedStopsColumn(
                originLabel = originLabel,
                stops = stops,
                destinationLabel = destinationLabel,
                actions = actions,
                modifier = Modifier.weight(1f)
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = actions.onReverse) {
                    Icon(
                        imageVector = Icons.Default.SwapVert,
                        contentDescription = stringResource(R.string.route_banner_swap),
                        tint = SMapTheme.colors.content
                    )
                }
                IconButton(onClick = actions.onToggleExpanded) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.route_banner_collapse),
                        tint = SMapTheme.colors.mutedContent
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandedStopsColumn(
    originLabel: String,
    stops: List<RoutePlace>,
    destinationLabel: String,
    actions: RouteStopsBannerActions,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        RouteStopRow(
            icon = Icons.Default.TripOrigin,
            iconTint = SMapTheme.colors.primary,
            label = originLabel,
            onClick = actions.onEditOrigin
        )
        if (stops.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = SMapTheme.spacing.iconButtonSize * MAX_VISIBLE_STOPS)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
            ) {
                stops.forEachIndexed { index, stop ->
                    RouteStopRow(
                        icon = Icons.Default.FiberManualRecord,
                        iconTint = SMapTheme.colors.mutedContent,
                        label = stop.name.ifBlank {
                            stringResource(R.string.route_preview_destination)
                        },
                        onClick = { actions.onEditStop(index) },
                        onRemove = { actions.onRemoveStop(index) }
                    )
                }
            }
        }
        RouteStopRow(
            icon = Icons.Default.LocationOn,
            iconTint = SMapTheme.colors.danger,
            label = destinationLabel,
            onClick = actions.onEditDestination
        )
    }
}

@Composable
private fun RouteStopRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null
) {
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick),
        shape = SMapTheme.radius.input
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(SMapTheme.spacing.md)
            )
            Text(
                text = label,
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (onRemove != null) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(SMapTheme.spacing.xl)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.route_banner_remove_stop),
                        tint = SMapTheme.colors.mutedContent,
                        modifier = Modifier.size(SMapTheme.spacing.md)
                    )
                }
            }
        }
    }
}

private const val MAX_VISIBLE_STOPS = 3
