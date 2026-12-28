package com.smap.core.domain.model

enum class RoadClassKind {
    MOTORWAY,
    TRUNK,
    PRIMARY,
    SECONDARY,
    TERTIARY,
    RESIDENTIAL,
    SERVICE,
    OTHER;

    val isMajorArterial: Boolean
        get() = this == MOTORWAY || this == TRUNK || this == PRIMARY
}

enum class LaneDirection {
    LEFT,
    SLIGHT_LEFT,
    THROUGH,
    SLIGHT_RIGHT,
    RIGHT,
    U_TURN_LEFT,
    U_TURN_RIGHT,
    NONE
}

data class LaneArrowItem(
    val directions: Set<LaneDirection>,
    val highlighted: Boolean,
    val highlightedDirections: Set<LaneDirection> = if (highlighted) directions else emptySet()
)

enum class LaneHintSource {
    OSM,
    USER_MANUAL
}

data class LaneHint(
    val id: String,
    val point: GeoPoint,
    val headingDeg: Double?,
    val isBridge: Boolean,
    val lanesSpec: String,
    val vehicleFilter: String = "",
    val roadClass: String = "",
    val source: LaneHintSource = LaneHintSource.OSM,
    val isLocal: Boolean = false
)

enum class LaneAdvisoryKind {
    NONE,
    KEEP_LEFT_FOR_BRIDGE,
    KEEP_RIGHT_FOR_BRIDGE,
    KEEP_LEFT_TURN,
    KEEP_RIGHT_TURN
}

data class ActiveLaneGuidance(
    val tier1Lanes: List<LaneArrowItem> = emptyList(),
    val aheadMeters: Double = 0.0,
    val advisory: LaneAdvisoryKind = LaneAdvisoryKind.NONE,
    val targetName: String = ""
) {
    val hasTier1Lanes: Boolean
        get() = tier1Lanes.isNotEmpty()
}
