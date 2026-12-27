package com.smap.core.database.sqlite

/**
 * Schema constants for offline read-only SQLite databases (`vietnam_poi.db` & `community_overlay.db`).
 */
object OfflineSqliteSchema {
    // Base POI DB (vietnam_poi.db)
    const val TABLE_POIS: String = "pois"
    const val TABLE_POI_FTS: String = "poi_fts"
    const val TABLE_POI_RTREE: String = "poi_rtree"

    // Community Overlay DB (community_overlay.db)
    const val TABLE_OVERLAY_META: String = "overlay_meta"
    const val TABLE_TRAFFIC_HAZARDS: String = "traffic_hazards"
    const val TABLE_TRAFFIC_HAZARDS_RTREE: String = "traffic_hazards_rtree"
    const val TABLE_SPEED_LIMIT_SIGNS: String = "speed_limit_signs"
    const val TABLE_SPEED_LIMIT_SIGNS_RTREE: String = "speed_limit_signs_rtree"
    const val TABLE_OVERLAY_POIS: String = "overlay_pois"
    const val TABLE_OVERLAY_POIS_RTREE: String = "overlay_pois_rtree"
    const val TABLE_LANE_HINTS: String = "lane_hints"
    const val TABLE_LANE_HINTS_RTREE: String = "lane_hints_rtree"

    const val META_KEY_VERSION: String = "version"
    const val DEFAULT_SEARCH_LIMIT: Int = 30
    const val DEFAULT_BOUNDS_LIMIT: Int = 100
    const val DEFAULT_STREET_LIMIT: Int = 20
}
