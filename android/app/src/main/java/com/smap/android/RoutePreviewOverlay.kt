@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.runtime.Composable
import com.smap.feature.contribution.PoiContributionViewModel
import com.smap.feature.map.MapRouteLine
import com.smap.feature.routing.RouteDrawingViewModel
import com.smap.feature.routing.RoutePreviewBottomSheet
import com.smap.feature.routing.RoutePreviewUiState
import com.smap.feature.routing.RoutePreviewViewModel
import dev.chrisbanes.haze.HazeState

@Composable
internal fun RoutePreviewOverlay(
    state: RoutePreviewUiState,
    previewModel: RoutePreviewViewModel,
    routes: RouteDrawingViewModel,
    places: PoiContributionViewModel,
    hazeState: HazeState? = null
) {
    RoutePreviewBottomSheet(
        state = state,
        hazeState = hazeState,
        onDismiss = previewModel::dismiss,
        onAlternativeSelected = previewModel::selectAlternative,
        onStartNavigation = { route ->
            val origin = state.origin
            val destination = state.destination
            if (origin != null && destination != null) {
                routes.startNavigation(route, listOf(origin, destination))
            }
            previewModel.dismiss()
            places.select(null)
        },
        onDrawRoute = { origin, destination, profile ->
            routes.change(
                listOf(origin, destination),
                current = null,
                profile = profile,
                labels = mapOf(destination to state.destinationName.orEmpty())
            )
            previewModel.dismiss()
            places.select(null)
        }
    )
}

internal fun RoutePreviewUiState.mapLines(): List<MapRouteLine> = if (visible) {
    alternatives.mapIndexed { index, route ->
        MapRouteLine(route.polyline, selected = index == selectedRouteIndex)
    }
} else {
    emptyList()
}
