package com.smap.feature.map

import android.graphics.PointF
import android.os.SystemClock
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap

internal fun MapLibreComposition.installTapListeners(readyMap: MapLibreMap) {
    readyMap.addOnMapClickListener { point ->
        updated.latestOnMapInteraction()
        val tapped = GeoPoint(point.latitude, point.longitude)
        when {
            updated.drawing && !updated.drawingInputPaused -> {
                updated.append(tapped)
                true
            }
            !tapGuard.shouldAcceptTap(SystemClock.elapsedRealtime()) -> false
            updated.latestSearchResultsActive -> {
                handleSearchMapTap(readyMap, point)
                true
            }
            updated.latestCanTapMap -> {
                handlePlaceMapTap(readyMap, point, tapped)
                true
            }
            else -> false
        }
    }
    readyMap.addOnMapLongClickListener { point ->
        val allowLongPress = !updated.drawingInputPaused &&
            updated.latestCanTapMap &&
            tapGuard.shouldAcceptTap(SystemClock.elapsedRealtime())
        if (allowLongPress) updated.addPlace(GeoPoint(point.latitude, point.longitude))
        allowLongPress
    }
}

private fun MapLibreComposition.handleSearchMapTap(map: MapLibreMap, point: LatLng) {
    val screenPoint = map.projection.toScreenLocation(point)
    val results = updated.latestViewportPois
    val hit = map.queryPoiPin(screenPoint, SEARCH_RESULTS_LAYER_ID, results)
        ?: map.queryPoiPin(screenPoint, SELECTED_PLACE_LAYER_ID, listOfNotNull(updated.latestUiState.selectedPin))
        ?: closestProjectedResult(map, screenPoint, results)
    if (hit != null) updated.latestOnPoiSelected(hit) else updated.latestOnEmptySearchMapTap()
}

private fun MapLibreComposition.closestProjectedResult(
    map: MapLibreMap,
    tap: PointF,
    results: List<PoiItem>
): PoiItem? {
    val pins = results.map { poi ->
        val pixel = map.projection.toScreenLocation(LatLng(poi.point.lat, poi.point.lon))
        ProjectedPoiPin(poi, pixel.x, pixel.y - pinCenterOffsetPx)
    }
    return findNearestResultPoi(tap.x, tap.y, pins, searchPinHitRadiusPx)
}

private fun MapLibreComposition.handlePlaceMapTap(map: MapLibreMap, point: LatLng, tapped: GeoPoint) {
    val screenPoint = map.projection.toScreenLocation(point)
    val hit = map.queryPoiPin(screenPoint, SELECTED_PLACE_LAYER_ID, listOfNotNull(updated.latestUiState.selectedPin))
        ?: map.queryPoiPin(screenPoint, SEARCH_RESULTS_LAYER_ID, updated.latestViewportPois)
    if (hit != null) {
        updated.latestOnPoiSelected(hit)
    } else {
        val hint = queryMapFeatureHint(map, screenPoint, panThresholdPx, tapped)
        updated.latestOnMapTap(tapped, hint?.withPlaceDetails(updated.latestUiState.placeOverlays))
    }
}
