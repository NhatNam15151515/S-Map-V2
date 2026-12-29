@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.smap.core.domain.model.BridgeSegment
import com.smap.core.domain.model.GeoPoint
import com.smap.feature.contribution.PoiContributionViewModel
import com.smap.feature.map.MapRouteLine
import com.smap.feature.routing.MultiStopRouteRequest
import com.smap.feature.routing.RouteDrawingViewModel
import com.smap.feature.routing.RoutePlace
import com.smap.feature.routing.RoutePreviewBottomSheet
import com.smap.feature.routing.RoutePreviewUiState
import com.smap.feature.routing.RoutePreviewViewModel
import com.smap.feature.search.SearchTargetMode
import dev.chrisbanes.haze.HazeState
import java.util.Locale

@Composable
@Suppress("LongParameterList")
internal fun RoutePreviewOverlay(
    state: RoutePreviewUiState,
    previewModel: RoutePreviewViewModel,
    routes: RouteDrawingViewModel,
    places: PoiContributionViewModel,
    onAddStop: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    RoutePreviewBottomSheet(
        state = state,
        modifier = modifier,
        hazeState = hazeState,
        onDismiss = previewModel::dismiss,
        onAlternativeSelected = previewModel::selectAlternative,
        onStartNavigation = { route ->
            val waypoints = state.allWaypoints
            if (waypoints.size >= MIN_NAV_WAYPOINTS) {
                routes.startNavigation(route, waypoints)
            }
            previewModel.hideForNavigation()
            places.select(null)
        },
        onDrawRoute = { waypoints, profile ->
            val labels = buildMap {
                state.originPlace?.let { if (it.name.isNotBlank()) put(it.point, it.name) }
                state.stops.forEach { if (it.name.isNotBlank()) put(it.point, it.name) }
                state.destinationPlace?.let { if (it.name.isNotBlank()) put(it.point, it.name) }
            }
            routes.change(
                waypoints,
                current = null,
                profile = profile,
                labels = labels
            )
            previewModel.dismiss()
            places.select(null)
        },
        onAddStop = onAddStop
    )
}

internal fun RoutePreviewUiState.mapLines(): List<MapRouteLine> = if (visible) {
    alternatives.mapIndexed { index, route ->
        MapRouteLine(
            points = route.polyline,
            selected = index == selectedRouteIndex,
            bridgeHighlights = route.bridgeSegments.map(BridgeSegment::approachAndBridgePoints)
        )
    }
} else {
    emptyList()
}

internal data class RouteSlotApplyContext(
    val currentOrigin: GeoPoint?,
    val province: String?,
    val routePreviewModel: RoutePreviewViewModel,
    val routes: RouteDrawingViewModel
)

internal fun applySearchTargetPlace(
    mode: SearchTargetMode,
    chosenPlace: RoutePlace,
    context: RouteSlotApplyContext
) {
    when (mode) {
        is SearchTargetMode.PickOrigin -> context.routePreviewModel.updateOrigin(chosenPlace, context.province)
        is SearchTargetMode.PickDestination ->
            context.routePreviewModel.updateDestination(chosenPlace, context.province)
        is SearchTargetMode.PickStop -> applyStopSelection(mode, chosenPlace, context)
        SearchTargetMode.Normal -> Unit
    }
}

private fun applyStopSelection(
    mode: SearchTargetMode.PickStop,
    chosenPlace: RoutePlace,
    context: RouteSlotApplyContext
) {
    if (!mode.fromActiveNavigation) {
        context.routePreviewModel.addOrReplaceStop(chosenPlace, mode.replaceIndex, context.province)
        return
    }
    val preview = context.routePreviewModel.uiState.value
    val activeOrigin = context.currentOrigin?.let { RoutePlace(point = it, isCurrentLocation = true) }
        ?: preview.originPlace
    val currentDest = preview.destinationPlace
        ?: context.routes.ui.value.points.lastOrNull()?.let { RoutePlace(point = it) }
    val updatedStops = preview.stops.toMutableList()
    val idx = mode.replaceIndex
    if (idx != null && idx in updatedStops.indices) updatedStops[idx] = chosenPlace else updatedStops.add(chosenPlace)
    context.routePreviewModel.requestMultiStopRoute(
        MultiStopRouteRequest(
            origin = activeOrigin,
            stops = updatedStops,
            destination = currentDest,
            preferredProvinceCode = context.province,
            showPreview = false
        )
    ) { calculatedRoute, waypoints ->
        context.routes.startNavigation(calculatedRoute, waypoints, replaceActive = true)
    }
}

internal fun formatCoordLabel(point: GeoPoint): String = String.format(Locale.US, "%.5f, %.5f", point.lat, point.lon)

private const val MIN_NAV_WAYPOINTS = 2
