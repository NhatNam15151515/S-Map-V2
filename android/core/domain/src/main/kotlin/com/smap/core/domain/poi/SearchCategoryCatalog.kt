package com.smap.core.domain.poi

/**
 * Maps quick-search chip IDs to the full set of OSM / Overture / SQLite POI category tags.
 */
object SearchCategoryCatalog {
    const val ALL = "all"
    const val FOOD = "food"
    const val COFFEE = "coffee"
    const val GAS = "gas"
    const val PHARMACY = "pharmacy"
    const val SUPERMARKET = "supermarket"
    const val PARKING = "parking"
    const val ATM = "atm"
    const val HOSPITAL = "hospital"
    const val HOTEL = "hotel"

    private val mapping: Map<String, Set<String>> = mapOf(
        FOOD to setOf("food", "restaurant", "fast_food", "food_court", "bakery"),
        COFFEE to setOf("coffee", "cafe"),
        GAS to setOf("gas", "fuel"),
        PHARMACY to setOf("pharmacy", "drugstore", "chemist"),
        SUPERMARKET to setOf("supermarket", "convenience", "convenience_store", "grocery", "mall", "shopping_mall"),
        PARKING to setOf("parking", "motorcycle_parking", "bicycle_parking"),
        ATM to setOf("atm", "bank"),
        HOSPITAL to setOf("hospital", "clinic", "doctors"),
        HOTEL to setOf("hotel", "motel", "lodging", "hostel", "guest_house")
    )

    fun categoriesFor(categoryId: String?): Set<String> {
        val key = categoryId?.trim()?.lowercase().orEmpty()
        if (key.isEmpty() || key == ALL) return emptySet()
        return mapping[key] ?: setOf(key)
    }
}
