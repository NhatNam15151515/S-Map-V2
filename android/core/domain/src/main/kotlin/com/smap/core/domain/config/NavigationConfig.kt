package com.smap.core.domain.config

/**
 * Centralized navigation, safety, GPS filtering, and AI stability thresholds.
 * Zero magic numbers are allowed in domain algorithms.
 */
object NavigationConfig {
    // Geometry & Earth constants
    const val EARTH_RADIUS_METERS: Double = 6_371_000.0
    const val FULL_CIRCLE_DEGREES: Double = 360.0
    const val HALF_CIRCLE_DEGREES: Double = 180.0
    const val LOOKAHEAD_BEARING_METERS: Double = 22.0

    // GPS noise & stationary clamp (OS Fused 1Hz + 3 rules)
    const val MAX_ACCEPTABLE_ACCURACY_METERS: Double = 35.0
    const val MAX_DEGRADED_ACCURACY_METERS: Double = 100.0
    const val DEGRADED_GPS_FALLBACK_MS: Long = 5_000L
    const val STATIONARY_SPEED_MPS: Double = 1.5
    const val STATIONARY_DRIFT_METERS: Double = 4.0
    const val DERIVED_SPEED_MIN_RAW_MPS: Double = 0.5
    const val DERIVED_SPEED_MIN_DISPLACEMENT_METERS: Double = 2.5
    const val DERIVED_SPEED_MIN_DT_SECONDS: Double = 0.3
    const val DERIVED_SPEED_MAX_DT_SECONDS: Double = 15.0
    const val DERIVED_SPEED_MAX_MPS: Double = 35.0
    const val DERIVED_BEARING_MIN_DISPLACEMENT_METERS: Double = 2.0
    const val GPS_FUSED_STALE_FALLBACK_MS: Long = 3_000L
    const val GPS_WATCHDOG_CHECK_INTERVAL_MS: Long = 5_000L
    const val GPS_WATCHDOG_STALE_RESTART_MS: Long = 8_000L
    const val GPS_LAST_KNOWN_MAX_AGE_MS: Long = 60_000L
    const val GPS_STREAM_STOP_TIMEOUT_MS: Long = 5_000L
    const val AUTO_RECENTER_SECONDS: Long = 8L

    // Off-route & unified incremental rerouting
    const val OFF_ROUTE_THRESHOLD_METERS: Double = 35.0
    const val REROUTE_ANCHOR_MIN_AHEAD_METERS: Double = 120.0
    const val REROUTE_ANCHOR_MAX_AHEAD_METERS: Double = 450.0
    const val WAYPOINT_VISIT_RADIUS_METERS: Double = 35.0
    const val FREE_DRIVE_MIN_SPEED_KMH: Double = 15.0
    const val FREE_DRIVE_FIX_TIMEOUT_MS: Long = 5_000L
    const val ROUTE_PROGRESS_FIX_GAP_MS: Long = 3_000L

    // Speed limit alerts & contribution matching
    const val SPEED_CONTRIBUTION_RADIUS_METERS: Double = 45.0
    const val SPEED_LIMIT_FIX_GRACE_MS: Long = 2_000L
    const val SPEED_CONTRIBUTION_HEADING_TOLERANCE_DEG: Double = 45.0
    const val OVERSPEED_TOLERANCE_KMH: Double = 4.5
    const val UPCOMING_SPEED_WARN_NEAR_METERS: Double = 5.0
    const val UPCOMING_SPEED_WARN_MID_METERS: Double = 10.0
    const val UPCOMING_SPEED_WARN_FAR_METERS: Double = 20.0
    const val ALERT_COOLDOWN_MS: Long = 15_000L

    // Traffic hazard matching (speed cameras, railway crossings)
    const val HAZARD_MIN_AHEAD_METERS: Double = 50.0
    const val HAZARD_MAX_AHEAD_METERS: Double = 100.0
    const val HAZARD_MAX_CROSS_TRACK_METERS: Double = 25.0
    const val HAZARD_HEADING_TOLERANCE_DEG: Double = 45.0

    // Bridge & overpass guidance (GraphHopper RoadEnvironment.BRIDGE)
    const val BRIDGE_MIN_LENGTH_METERS: Double = 30.0
    const val BRIDGE_APPROACH_METERS: Double = 180.0
    const val BRIDGE_BANNER_LEAD_METERS: Double = 300.0

    // 2-Tier Lane Guidance matching (overlay lane_hints + local Room contributions)
    const val LANE_HINT_MAX_AHEAD_METERS: Double = 300.0
    const val LANE_HINT_MAX_CROSS_TRACK_METERS: Double = 25.0
    const val LANE_HINT_HEADING_TOLERANCE_DEG: Double = 45.0

    // Offline AI speed-sign stability filter
    const val AI_SIGN_MIN_CONFIDENCE: Double = 0.80
    const val AI_SIGN_MIN_FRAMES: Int = 2
    const val AI_SIGN_WINDOW_MS: Long = 4_000L

    // Trip leg extraction
    const val MIN_LEG_DISTANCE_METERS: Double = 15.0
    const val LEG_PAUSE_THRESHOLD_SECONDS: Double = 600.0
    const val LEG_PAUSE_THRESHOLD_MS: Long = 600_000L
    const val PAUSE_DWELL_RADIUS_METERS: Double = 25.0

    // Map camera & cache defaults
    const val HOME_MIN_PRESERVE_ZOOM: Double = 8.0
    const val HOME_DEFAULT_ZOOM: Double = 14.0
    const val FOCUS_ZOOM: Double = 16.5
    const val NAVIGATION_ZOOM: Double = 18.0
    const val NAVIGATION_TILT: Double = 55.0
    const val CAMERA_CACHE_DEBOUNCE_MS: Long = 1_000L
    const val MAP_TAP_POI_RADIUS_METERS: Double = 18.0
    const val MAP_TAP_RENDERED_HINT_MAX_METERS: Double = 22.0
    const val MAP_TAP_ROAD_SNAP_MAX_METERS: Double = 45.0
    const val MAP_TAP_QUERY_LIMIT: Int = 12
    const val MAP_TAP_GESTURE_COOLDOWN_MS: Long = 280L
    const val SEARCH_RESULT_PIN_HIT_RADIUS_DP: Float = 28f

    // Offline Query NLU v4.1 & DB-aware ranking
    const val QUERY_NLU_CONFIDENCE_THRESHOLD: Double = 0.65
    const val QUERY_NLU_MAX_SEQ_LEN: Int = 48
    const val QUERY_NLU_MAX_WORDS: Int = 32
    const val QUERY_NLU_MAX_WORD_CHARS: Int = 64
    const val QUERY_NLU_INTRA_OP_THREADS: Int = 2
    const val QUERY_NLU_NEARBY_PROB_THRESHOLD: Double = 0.5
    const val QUERY_NLU_NEARBY_RADIUS_STEP_1_METERS: Double = 2_000.0
    const val QUERY_NLU_NEARBY_RADIUS_STEP_2_METERS: Double = 5_000.0
    const val QUERY_NLU_NEARBY_RADIUS_STEP_3_METERS: Double = 15_000.0
    const val QUERY_NLU_NEARBY_MIN_HITS_STOP: Int = 10
    const val QUERY_NLU_RELAXED_FTS_THRESHOLD: Int = 5
    const val QUERY_NLU_AREA_CATEGORY_OVERSAMPLE: Int = 3
    const val RANK_POI_EXACT_NAME: Double = 110.0
    const val RANK_POI_PREFIX_NAME: Double = 75.0
    const val RANK_POI_CONTAINS_NAME: Double = 45.0
    const val RANK_HOUSE_EXACT: Double = 40.0
    const val RANK_STREET_MATCH: Double = 30.0
    const val RANK_ADMIN_EXACT: Double = 45.0
    const val RANK_CATEGORY_MATCH: Double = 25.0
    const val RANK_PROMINENCE_MAX: Double = 35.0
    const val RANK_PROMINENCE_CAP: Double = 150.0
    const val RANK_PROXIMITY_DEFAULT: Double = 30.0
    const val RANK_PROXIMITY_NEARBY: Double = 70.0
    const val RANK_PROXIMITY_DECAY_METERS: Double = 2_000.0
    const val RANK_OVERLAY_BOOST: Double = 10.0
}
