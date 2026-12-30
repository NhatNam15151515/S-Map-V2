package com.smap.core.domain.poi

import com.smap.core.domain.model.PoiItem

object ExplorePoiZoomPolicy {
    private const val LANDMARK_ZOOM = 14.5
    private const val NEIGHBORHOOD_ZOOM = 16.0
    private const val DETAILED_ZOOM = 17.5
    private const val STREET_ZOOM = 19.0
    const val PROMINENCE_THRESHOLD = 70

    val landmarkCategories: Set<String> = setOf(
        "hospital", "clinic", "pharmacy", "school", "university", "park", "fuel", "gas",
        "hotel", "supermarket", "mall", "shopping_mall", "bank", "bus_station", "bus_stop",
        "station", "train_station", "airport", "transit"
    )

    val neighborhoodCategories: Set<String> = setOf(
        "restaurant", "cafe", "coffee", "fast_food", "food", "atm", "convenience",
        "convenience_store", "bakery", "office", "place_of_worship"
    )

    fun forZoom(zoom: Double): ExplorePoiZoomTier = when {
        zoom >= STREET_ZOOM -> ExplorePoiZoomTier.STREET
        zoom >= DETAILED_ZOOM -> ExplorePoiZoomTier.DETAILED
        zoom >= NEIGHBORHOOD_ZOOM -> ExplorePoiZoomTier.NEIGHBORHOOD
        zoom >= LANDMARK_ZOOM -> ExplorePoiZoomTier.LANDMARKS
        else -> ExplorePoiZoomTier.HIDDEN
    }

    fun categoryPriority(category: String): Int = when (category.trim().lowercase()) {
        in landmarkCategories -> 0
        in neighborhoodCategories -> 1
        else -> 2
    }
}

private const val LANDMARK_LIMIT = 30
private const val NEIGHBORHOOD_LIMIT = 75
private const val DETAILED_LIMIT = 140
private const val STREET_LIMIT = 240

enum class ExplorePoiZoomTier(val limit: Int, val maxCategoryPriority: Int) {
    HIDDEN(0, -1),
    LANDMARKS(LANDMARK_LIMIT, 0),
    NEIGHBORHOOD(NEIGHBORHOOD_LIMIT, 1),
    DETAILED(DETAILED_LIMIT, 2),
    STREET(STREET_LIMIT, 2);

    fun allows(poi: PoiItem): Boolean {
        val isPlaceCategory = poi.category.trim().lowercase() !in NON_POI_CATEGORIES
        val isNamedPlace = poi.name.isNotBlank() && !poi.isAddressPin && isPlaceCategory
        val priority = ExplorePoiZoomPolicy.categoryPriority(poi.category)
        val prominent = poi.prominence >= ExplorePoiZoomPolicy.PROMINENCE_THRESHOLD
        return this != HIDDEN && isNamedPlace && (priority <= maxCategoryPriority || prominent)
    }

    fun select(pois: Iterable<PoiItem>): List<PoiItem> = pois.asSequence()
        .filter(::allows)
        .sortedWith(EXPLORE_POI_ORDER)
        .take(limit)
        .toList()

    companion object {
        val NON_POI_CATEGORIES: Set<String> = setOf("address", "street")
        private val EXPLORE_POI_ORDER = compareBy<PoiItem> { ExplorePoiZoomPolicy.categoryPriority(it.category) }
            .thenByDescending { it.prominence }
            .thenBy { it.poiKey }
    }
}
