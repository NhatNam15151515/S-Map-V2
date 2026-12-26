@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.routing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.VehicleProfile
import dev.chrisbanes.haze.HazeState
import java.util.concurrent.TimeUnit

@Composable
@Suppress("LongParameterList")
fun RoutePreviewBottomSheet(
    state: RoutePreviewUiState,
    onDismiss: () -> Unit,
    onAlternativeSelected: (Int) -> Unit,
    onStartNavigation: (CalculatedRoute) -> Unit,
    onDrawRoute: (List<GeoPoint>, VehicleProfile) -> Unit,
    modifier: Modifier = Modifier,
    onAddStop: () -> Unit = {},
    hazeState: HazeState? = null
) {
    if (!state.visible) return
    BackHandler(onBack = onDismiss)
    LiquidGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        shape = SMapTheme.radius.sheet,
        tone = LiquidGlassTone.Sheet,
        hazeState = hazeState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = SMapTheme.spacing.sheetHandleWidth, height = SMapTheme.spacing.sheetHandleHeight)
                    .clip(SMapTheme.radius.pill)
                    .background(SMapTheme.colors.mutedContent)
            )
            RoutePreviewContent(
                state = state,
                onDismiss = onDismiss,
                onAlternativeSelected = onAlternativeSelected,
                onStartNavigation = onStartNavigation,
                onDrawRoute = onDrawRoute,
                onAddStop = onAddStop
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun RoutePreviewContent(
    state: RoutePreviewUiState,
    onDismiss: () -> Unit,
    onAlternativeSelected: (Int) -> Unit,
    onStartNavigation: (CalculatedRoute) -> Unit,
    onDrawRoute: (List<GeoPoint>, VehicleProfile) -> Unit,
    onAddStop: () -> Unit
) {
    val originName = state.originPlace?.takeUnless { it.isCurrentLocation && it.name.isBlank() }
        ?.name?.takeIf(String::isNotBlank)
        ?: stringResource(R.string.route_origin_current_location)
    val destinationName = state.destinationName
        ?: stringResource(R.string.route_preview_destination)
    val endpointsSummary = if (state.stops.isNotEmpty()) {
        stringResource(R.string.route_preview_endpoints_with_stops, originName, state.stops.size, destinationName)
    } else {
        stringResource(R.string.route_preview_endpoints, originName, destinationName)
    }
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.route_preview_title),
                style = SMapTheme.typography.title,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.route_exit),
                    tint = SMapTheme.colors.mutedContent
                )
            }
        }
        Text(
            endpointsSummary,
            color = SMapTheme.colors.mutedContent,
            style = SMapTheme.typography.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            stringResource(R.string.route_profile_motorcycle),
            color = SMapTheme.colors.mutedContent,
            style = SMapTheme.typography.body
        )
        when (state.status) {
            RoutePreviewStatus.LOADING -> LinearProgressIndicator(Modifier.fillMaxWidth())
            RoutePreviewStatus.ERROR -> state.errorMessage?.let {
                Text(stringResource(it), color = SMapTheme.colors.danger, style = SMapTheme.typography.body)
            }
            RoutePreviewStatus.READY -> RouteAlternatives(state, onAlternativeSelected)
            RoutePreviewStatus.IDLE -> Unit
        }
        RoutePreviewActions(state, onStartNavigation, onDrawRoute, onAddStop)
    }
}

@Composable
private fun RouteAlternatives(state: RoutePreviewUiState, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        state.alternatives.forEachIndexed { index, route ->
            val selected = state.selectedRouteIndex == index
            LiquidGlassSelectionSurface(
                selected = selected,
                modifier = Modifier
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { onSelect(index) }
                    ),
                shape = SMapTheme.radius.card
            ) {
                Column {
                    Text(
                        stringResource(R.string.route_preview_option, index + ROUTE_INDEX_OFFSET),
                        color = if (selected) SMapTheme.colors.content else SMapTheme.colors.mutedContent
                    )
                    Text(
                        stringResource(
                            R.string.route_preview_summary,
                            route.distanceMeters / METERS_PER_KILOMETER,
                            route.durationSeconds.toLong().toMinutes().coerceAtLeast(MINIMUM_ROUTE_MINUTES)
                        ),
                        color = if (selected) SMapTheme.colors.content else SMapTheme.colors.mutedContent
                    )
                }
            }
        }
    }
}

@Composable
private fun RoutePreviewActions(
    state: RoutePreviewUiState,
    onStartNavigation: (CalculatedRoute) -> Unit,
    onDrawRoute: (List<GeoPoint>, VehicleProfile) -> Unit,
    onAddStop: () -> Unit
) {
    val waypoints = state.allWaypoints
    val selectedRoute = state.selectedRoute
    val compactPadding = PaddingValues(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xs)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            enabled = selectedRoute != null,
            contentPadding = compactPadding,
            onClick = { selectedRoute?.let(onStartNavigation) }
        ) {
            Text(stringResource(R.string.route_preview_start), maxLines = 1, softWrap = false)
        }
        TextButton(
            enabled = waypoints.size >= MIN_DRAW_WAYPOINTS,
            contentPadding = compactPadding,
            onClick = { if (waypoints.size >= MIN_DRAW_WAYPOINTS) onDrawRoute(waypoints, state.profile) }
        ) {
            Text(stringResource(R.string.route_preview_draw), maxLines = 1, softWrap = false)
        }
        TextButton(
            enabled = state.hasActivePlan,
            contentPadding = compactPadding,
            onClick = onAddStop
        ) {
            Text(stringResource(R.string.route_preview_add_stop), maxLines = 1, softWrap = false)
        }
    }
}

@Preview(name = "Route preview light")
@Composable
fun RoutePreviewLightPreview() {
    SMapTheme(darkTheme = false, mapOverlay = true) {
        RoutePreviewContent(
            state = previewState(),
            onDismiss = {},
            onAlternativeSelected = {},
            onStartNavigation = {},
            onDrawRoute = { _, _ -> },
            onAddStop = {}
        )
    }
}

@Preview(name = "Route preview dark", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RoutePreviewDarkPreview() {
    SMapTheme(darkTheme = true, mapOverlay = true) {
        RoutePreviewContent(
            state = previewState(),
            onDismiss = {},
            onAlternativeSelected = {},
            onStartNavigation = {},
            onDrawRoute = { _, _ -> },
            onAddStop = {}
        )
    }
}

private fun previewState() = RoutePreviewUiState(
    visible = true,
    status = RoutePreviewStatus.READY,
    originPlace = RoutePlace(GeoPoint(PREVIEW_LATITUDE, PREVIEW_LONGITUDE), isCurrentLocation = true),
    destinationPlace = RoutePlace(GeoPoint(PREVIEW_DESTINATION_LATITUDE, PREVIEW_DESTINATION_LONGITUDE)),
    alternatives = listOf(
        CalculatedRoute(emptyList(), emptyList(), PREVIEW_DISTANCE_METERS, PREVIEW_DURATION_SECONDS),
        CalculatedRoute(
            emptyList(),
            emptyList(),
            PREVIEW_ALTERNATIVE_DISTANCE_METERS,
            PREVIEW_ALTERNATIVE_DURATION_SECONDS
        )
    )
)

private fun Long.toMinutes(): Long = TimeUnit.SECONDS.toMinutes(this)

private const val MIN_DRAW_WAYPOINTS = 2
private const val METERS_PER_KILOMETER = 1_000.0
private const val MINIMUM_ROUTE_MINUTES = 1L
private const val ROUTE_INDEX_OFFSET = 1
private const val PREVIEW_LATITUDE = 10.0
private const val PREVIEW_LONGITUDE = 106.0
private const val PREVIEW_DESTINATION_LATITUDE = 10.05
private const val PREVIEW_DESTINATION_LONGITUDE = 106.1
private const val PREVIEW_DISTANCE_METERS = 6_200.0
private const val PREVIEW_DURATION_SECONDS = 900.0
private const val PREVIEW_ALTERNATIVE_DISTANCE_METERS = 7_400.0
private const val PREVIEW_ALTERNATIVE_DURATION_SECONDS = 1_080.0
