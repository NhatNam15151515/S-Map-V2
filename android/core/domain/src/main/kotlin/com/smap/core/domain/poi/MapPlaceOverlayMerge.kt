package com.smap.core.domain.poi

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.PoiItem
import kotlin.math.PI
import kotlin.math.abs

data class SavedMapPlace(
    val poi: PoiItem,
    val isRecentlyViewed: Boolean,
    val label: SavedPlaceLabel = SavedPlaceLabel.WANT_TO_GO,
    val note: String = ""
)

data class MapPlaceOverlay(
    val savedPlaces: List<SavedMapPlace> = emptyList(),
    val recentPlaces: List<PoiItem> = emptyList(),
    val explorePois: List<PoiItem> = emptyList()
)

fun mergeMapPlaces(
    savedPlaces: List<SavedMapPlace>,
    recentPlaces: List<PoiItem>,
    explorePois: List<PoiItem>
): MapPlaceOverlay {
    val saved = PlaceMatcher(savedPlaces.map(SavedMapPlace::poi))
    val recent = PlaceMatcher(recentPlaces)
    return MapPlaceOverlay(
        savedPlaces = savedPlaces.map { it.copy(isRecentlyViewed = it.isRecentlyViewed || recent.matches(it.poi)) },
        recentPlaces = recentPlaces.filterNot(saved::matches),
        explorePois = explorePois.filterNot { saved.matches(it) || recent.matches(it) }
    )
}

private class PlaceMatcher(private val places: List<PoiItem>) {
    private val keys = places.mapTo(hashSetOf(), PoiItem::poiKey)

    fun matches(poi: PoiItem): Boolean {
        if (poi.poiKey.isNotBlank() && poi.poiKey in keys) return true
        return places.any {
            abs(poi.point.lat - it.point.lat) <= MAX_LATITUDE_DELTA &&
                MapGeometryUtils.haversineMeters(poi.point, it.point) <= DEDUP_RADIUS_METERS
        }
    }
}

private const val DEDUP_RADIUS_METERS = 15.0
private const val MAX_LATITUDE_DELTA =
    DEDUP_RADIUS_METERS / NavigationConfig.EARTH_RADIUS_METERS * NavigationConfig.HALF_CIRCLE_DEGREES / PI
