package com.smap.core.database.db

/**
 * Centralized Room database & DataStore schema constants (zero scattered table/column literals).
 */
object DatabaseSchema {
    const val DATABASE_NAME: String = "smap_local.db"
    const val DATABASE_VERSION: Int = 3

    const val TABLE_TRIPS: String = "trips"
    const val TABLE_FAVORITES: String = "favorite_places"
    const val TABLE_RECENT_SEARCHES: String = "recent_searches"
    const val TABLE_CUSTOM_ROUTES: String = "custom_routes"
    const val TABLE_SPEED_LIMIT_CONTRIBUTIONS: String = "speed_limit_contributions"
    const val TABLE_POI_CONTRIBUTIONS: String = "poi_contributions"
    const val TABLE_LANE_CONTRIBUTIONS: String = "lane_contributions"

    const val PREFERENCES_FILE_NAME: String = "smap_user_prefs"
    const val SPEED_DEDUP_RADIUS_METERS: Double = 25.0
    const val SPEED_DEDUP_HEADING_TOLERANCE_DEG: Double = 45.0
}
