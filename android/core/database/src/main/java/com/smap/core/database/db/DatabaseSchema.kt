package com.smap.core.database.db

/**
 * Centralized Room database & DataStore schema constants (zero scattered table/column literals).
 */
object DatabaseSchema {
    const val DATABASE_NAME: String = "smap_local.db"
    const val DATABASE_VERSION: Int = 9

    const val TABLE_TRIPS: String = "trips"
    const val TABLE_FAVORITES: String = "favorite_places"
    const val TABLE_RECENT_SEARCHES: String = "recent_searches"
    const val TABLE_RECENTLY_VIEWED_PLACES: String = "recently_viewed_places"
    const val RECENTLY_VIEWED_PLACES_LIMIT: Int = 150
    const val RECENT_PLACE_SOURCE_MAP_TAP: String = "map_tap"
    const val TABLE_CUSTOM_ROUTES: String = "custom_routes"
    const val TABLE_SPEED_LIMIT_CONTRIBUTIONS: String = "speed_limit_contributions"
    const val TABLE_POI_CONTRIBUTIONS: String = "poi_contributions"
    const val TABLE_LANE_CONTRIBUTIONS: String = "lane_contributions"

    const val SAVED_LABEL_WANT_TO_GO: String = "WANT_TO_GO"
    const val SAVED_LABEL_FAVORITE: String = "FAVORITE"
    const val SAVED_LABEL_HOME: String = "HOME"
    const val SAVED_LABEL_WORK: String = "WORK"

    const val SYNC_STATUS_PENDING: String = "PENDING"
    const val SYNC_STATUS_SYNCED: String = "SYNCED"
    const val SYNC_STATUS_FAILED: String = "FAILED"
    const val SYNC_STATUS_DELETED_PENDING: String = "DELETED_PENDING"

    const val LIFECYCLE_DRAFT: String = "DRAFT"
    const val LIFECYCLE_REQUESTED: String = "REQUESTED"
    const val LIFECYCLE_APPROVED: String = "APPROVED"
    const val LIFECYCLE_REJECTED: String = "REJECTED"

    const val REVIEW_STATUS_PENDING: String = "PENDING"
    const val REVIEW_STATUS_APPROVED: String = "APPROVED"
    const val REVIEW_STATUS_REJECTED: String = "REJECTED"

    const val ACTION_ADD: String = "ADD"
    const val ACTION_EDIT: String = "EDIT"
    const val ACTION_DELETE: String = "DELETE"

    const val VEHICLE_ALL: String = "ALL"
    const val VEHICLE_MOTORCYCLE: String = "MOTORCYCLE"
    const val VEHICLE_CAR: String = "CAR"

    const val SOURCE_TIER_INTERPOLATED: Int = 0
    const val SOURCE_TIER_OSM_ORIGINAL: Int = 1
    const val SOURCE_TIER_USER_VERIFIED: Int = 2

    const val PREFERENCES_FILE_NAME: String = "smap_user_prefs"
    const val SPEED_DEDUP_RADIUS_METERS: Double = 25.0
    const val SPEED_DEDUP_HEADING_TOLERANCE_DEG: Double = 45.0
}
