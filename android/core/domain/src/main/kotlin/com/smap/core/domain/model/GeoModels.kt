package com.smap.core.domain.model

import com.smap.core.domain.config.NavigationConfig

data class GeoPoint(
    val lat: Double,
    val lon: Double
)

data class GeoBounds(
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double
) {
    fun contains(point: GeoPoint): Boolean = point.lat in minLat..maxLat && point.lon in minLon..maxLon
}

data class PolylineProjection(
    val snappedPoint: GeoPoint,
    val segmentIndex: Int,
    val crossTrackMeters: Double,
    val alongTrackMeters: Double
)

enum class TurnManeuver {
    STRAIGHT,
    SLIGHT_LEFT,
    TURN_LEFT,
    SHARP_LEFT,
    SLIGHT_RIGHT,
    TURN_RIGHT,
    SHARP_RIGHT,
    U_TURN_LEFT,
    U_TURN_RIGHT,
    ROUNDABOUT,
    KEEP_LEFT,
    KEEP_RIGHT,
    ARRIVE
}

data class RouteStep(
    val streetName: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val startIndex: Int,
    val endIndex: Int,
    val maxSpeedKmh: Int? = null,
    val maneuver: TurnManeuver = TurnManeuver.STRAIGHT,
    val startedAtMs: Long = 0L,
    val endedAtMs: Long = 0L,
    val pausedDurationSeconds: Double = 0.0
)

data class BridgeSegment(
    val bridgeStartIndex: Int,
    val bridgeEndIndex: Int,
    val approachStartIndex: Int,
    val bridgeStartMeters: Double,
    val bridgeEndMeters: Double,
    val approachStartMeters: Double,
    val bridgeLengthMeters: Double,
    val name: String = "",
    val approachAndBridgePoints: List<GeoPoint> = emptyList()
)

enum class BridgeGuidancePhase {
    APPROACHING,
    ON_BRIDGE
}

data class ActiveBridgeGuidance(
    val phase: BridgeGuidancePhase,
    val distanceToBridgeMeters: Double,
    val bridgeName: String = ""
)

enum class SpeedSource(val priority: Int) {
    USER_MANUAL(priority = 3),
    OSM(priority = 2),
    AI_OFFLINE(priority = 1)
}

enum class SourceTier(val level: Int) {
    INTERPOLATED(level = 0),
    OSM_ORIGINAL(level = 1),
    USER_VERIFIED(level = 2)
}

data class SpeedLimitContribution(
    val id: String,
    val point: GeoPoint,
    val speedLimitKmh: Int,
    val headingDeg: Double?,
    val source: SpeedSource,
    val confidence: Double = 1.0,
    val isLocal: Boolean = false,
    val actionType: String = "ADD",
    val targetId: String? = null,
    val provinceId: String = "",
    val baseDataVersion: String = "",
    val vehicleType: String = "ALL",
    val isBridge: Boolean = false,
    val endPoint: GeoPoint? = null,
    val reviewStatus: String = "PENDING"
)

enum class HazardType {
    SPEED_CAMERA,
    RAILWAY_CROSSING,
    SHARP_CURVE,
    ROUNDABOUT,
    TUNNEL,
    FERRY,
    U_TURN
}

data class TrafficHazard(
    val id: String,
    val type: HazardType,
    val point: GeoPoint,
    val maxSpeedKmh: Int? = null,
    val directionDeg: Double? = null,
    val name: String = ""
)

enum class AddressConfidence { EXACT, INTERPOLATED, NEAREST_ANCHOR, NEARBY_ADDRESS, STREET_ONLY }

data class PoiItem(
    val poiKey: String,
    val name: String,
    val nameAscii: String,
    val point: GeoPoint,
    val category: String = "",
    val address: String = "",
    val street: String = "",
    val houseNumber: String = "",
    val phone: String = "",
    val openingHours: String = "",
    val note: String = "",
    val isCommunityOverlay: Boolean = false,
    val ward: String = "",
    val district: String = "",
    val province: String = "",
    val confidence: AddressConfidence = AddressConfidence.EXACT,
    val isAddressPin: Boolean = false,
    val nearestHouseNumber: String? = null,
    val prominence: Int = 0,
    val sourceTier: Int = SourceTier.OSM_ORIGINAL.level
)

enum class PoiActionType {
    CREATE,
    UPDATE,
    DELETE
}

data class PoiContribution(
    val clientId: String,
    val actionType: PoiActionType,
    val targetPoiKey: String? = null,
    val name: String,
    val point: GeoPoint,
    val category: String = "",
    val address: String = "",
    val street: String = "",
    val houseNumber: String = "",
    val phone: String = "",
    val openingHours: String = "",
    val note: String = "",
    val provinceId: String = "",
    val baseDataVersion: String = "",
    val streetId: String = "",
    val alleyName: String = "",
    val sourceTier: Int = SourceTier.USER_VERIFIED.level,
    val uid: String? = null,
    val reviewStatus: String = "PENDING",
    val updatedAtMs: Long = 0L,
    val lifecycleStatus: String = "DRAFT",
    val rejectionReason: String = "",
    val timelineJson: String = "",
    val originalPoint: GeoPoint? = null,
    val originalName: String = "",
    val originalAddress: String = ""
)

data class TripLeg(
    val streetName: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val averageSpeedKmh: Double,
    val maxSpeedKmh: Double,
    val startedAtMs: Long = 0L,
    val endedAtMs: Long = 0L,
    val pausedDurationSeconds: Double = 0.0
) {
    val hasPause: Boolean
        get() = pausedDurationSeconds >= NavigationConfig.LEG_PAUSE_THRESHOLD_SECONDS
}

data class MapFeatureHint(
    val name: String,
    val point: GeoPoint,
    val category: String = "",
    val address: String = "",
    val street: String = "",
    val houseNumber: String = "",
    val osmId: String? = null,
    val mapPlace: PoiItem? = null
)
