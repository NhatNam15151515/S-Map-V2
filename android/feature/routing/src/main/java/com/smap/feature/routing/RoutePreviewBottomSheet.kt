@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.routing

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.VehicleProfile
import java.util.concurrent.TimeUnit

@Composable
fun RoutePreviewBottomSheet(
    state: RoutePreviewUiState,
    onDismiss: () -> Unit,
    onAlternativeSelected: (Int) -> Unit,
    onStartNavigation: (CalculatedRoute) -> Unit,
    onDrawRoute: (GeoPoint, GeoPoint, VehicleProfile) -> Unit
) {
    if (!state.visible) return
    LiquidGlassBottomSheet(onDismissRequest = onDismiss) {
        RoutePreviewContent(
            state = state,
            onAlternativeSelected = onAlternativeSelected,
            onStartNavigation = onStartNavigation,
            onDrawRoute = onDrawRoute
        )
    }
}

@Composable
private fun RoutePreviewContent(
    state: RoutePreviewUiState,
    onAlternativeSelected: (Int) -> Unit,
    onStartNavigation: (CalculatedRoute) -> Unit,
    onDrawRoute: (GeoPoint, GeoPoint, VehicleProfile) -> Unit
) {
    val originName = stringResource(R.string.route_origin_current_location)
    val destinationName = state.destinationName?.takeIf(String::isNotBlank)
        ?: stringResource(R.string.route_preview_destination)
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
        Text(stringResource(R.string.route_preview_title), style = SMapTheme.typography.title)
        Text(
            stringResource(R.string.route_preview_endpoints, originName, destinationName),
            color = SMapTheme.colors.mutedContent,
            style = SMapTheme.typography.body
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
        RoutePreviewActions(state, onStartNavigation, onDrawRoute)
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
                    )
                    .padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.sm),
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
    onDrawRoute: (GeoPoint, GeoPoint, VehicleProfile) -> Unit
) {
    val origin = state.origin
    val destination = state.destination
    val selectedRoute = state.selectedRoute
    Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
        Button(
            modifier = Modifier.weight(1f),
            enabled = selectedRoute != null,
            onClick = { selectedRoute?.let(onStartNavigation) }
        ) {
            Text(stringResource(R.string.route_preview_start))
        }
        TextButton(
            modifier = Modifier.weight(1f),
            enabled = origin != null && destination != null,
            onClick = { if (origin != null && destination != null) onDrawRoute(origin, destination, state.profile) }
        ) {
            Text(stringResource(R.string.route_preview_draw))
        }
    }
}

@Preview(name = "Route preview light")
@Composable
fun RoutePreviewLightPreview() {
    SMapTheme(darkTheme = false, mapOverlay = true) {
        RoutePreviewContent(
            state = previewState(),
            onAlternativeSelected = {},
            onStartNavigation = {},
            onDrawRoute = { _, _, _ -> }
        )
    }
}

@Preview(name = "Route preview dark", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RoutePreviewDarkPreview() {
    SMapTheme(darkTheme = true, mapOverlay = true) {
        RoutePreviewContent(
            state = previewState(),
            onAlternativeSelected = {},
            onStartNavigation = {},
            onDrawRoute = { _, _, _ -> }
        )
    }
}

private fun previewState() = RoutePreviewUiState(
    visible = true,
    status = RoutePreviewStatus.READY,
    origin = GeoPoint(PREVIEW_LATITUDE, PREVIEW_LONGITUDE),
    destination = GeoPoint(PREVIEW_DESTINATION_LATITUDE, PREVIEW_DESTINATION_LONGITUDE),
    destinationName = null,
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
