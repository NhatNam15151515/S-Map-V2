package com.smap.android

import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.poi.SegmentBearingCalculator
import com.smap.feature.contribution.PoiContributionDraft
import com.smap.feature.map.MapRouteLine
import com.smap.feature.settings.ContributionEditRequest
import java.util.Locale

private const val DEFAULT_SPEED_SEGMENT_METERS = 120.0

internal sealed interface ContributionMapEditSession {
    val clientId: String
    val primaryPoint: GeoPoint

    data class Poi(
        val entity: PoiContributionEntity,
        val point: GeoPoint,
        val label: String
    ) : ContributionMapEditSession {
        override val clientId: String get() = entity.clientId
        override val primaryPoint: GeoPoint get() = point
    }

    data class Speed(
        val entity: SpeedLimitContributionEntity,
        val startPoint: GeoPoint,
        val startLabel: String,
        val endPoint: GeoPoint?,
        val endLabel: String,
        val speedLimitKmh: Int,
        val vehicleType: String,
        val isBridge: Boolean,
        val headingDeg: Double?,
        val segmentPolyline: List<GeoPoint> = emptyList(),
        val isDirectFallback: Boolean = false
    ) : ContributionMapEditSession {
        override val clientId: String get() = entity.clientId
        override val primaryPoint: GeoPoint get() = startPoint
    }

    data class Lane(
        val entity: LaneContributionEntity,
        val startPoint: GeoPoint,
        val startLabel: String,
        val endPoint: GeoPoint,
        val endLabel: String,
        val headingDeg: Double,
        val lanesSpec: String,
        val vehicleFilter: String,
        val isBridge: Boolean,
        val segmentPolyline: List<GeoPoint> = emptyList(),
        val isDirectFallback: Boolean = false
    ) : ContributionMapEditSession {
        override val clientId: String get() = entity.clientId
        override val primaryPoint: GeoPoint get() = startPoint
    }

    companion object {
        fun fromPoi(entity: PoiContributionEntity): Poi {
            val pt = GeoPoint(entity.lat, entity.lon)
            return Poi(
                entity = entity,
                point = pt,
                label = entity.address.ifBlank { entity.name.ifBlank { formatEditCoord(pt) } }
            )
        }

        fun fromSpeed(entity: SpeedLimitContributionEntity): Speed {
            val start = GeoPoint(entity.lat, entity.lon)
            val end = resolveSpeedEndPoint(entity, start)
            val heading = entity.headingDeg ?: end?.let { SegmentBearingCalculator.computeBearingDeg(start, it) }
            return Speed(
                entity = entity,
                startPoint = start,
                startLabel = formatEditCoord(start),
                endPoint = end,
                endLabel = end?.let(::formatEditCoord).orEmpty(),
                speedLimitKmh = entity.speedLimitKmh,
                vehicleType = entity.vehicleType,
                isBridge = entity.isBridge,
                headingDeg = heading
            )
        }

        fun fromLane(entity: LaneContributionEntity): Lane {
            val start = GeoPoint(entity.lat, entity.lon)
            val endLat = entity.endLat
            val endLon = entity.endLon
            val end = if (endLat != null && endLon != null) {
                GeoPoint(endLat, endLon)
            } else {
                SegmentBearingCalculator.projectEndpoint(start, entity.headingDeg)
            }
            val heading = entity.headingDeg ?: SegmentBearingCalculator.computeBearingDeg(start, end)
            return Lane(
                entity = entity,
                startPoint = start,
                startLabel = formatEditCoord(start),
                endPoint = end,
                endLabel = formatEditCoord(end),
                headingDeg = heading,
                lanesSpec = entity.lanesSpec,
                vehicleFilter = entity.vehicleFilter,
                isBridge = entity.isBridge
            )
        }

        private fun resolveSpeedEndPoint(entity: SpeedLimitContributionEntity, start: GeoPoint): GeoPoint? {
            val endLat = entity.endLat
            val endLon = entity.endLon
            val rawHeading = entity.headingDeg
            val hasValidBearing = rawHeading != null && rawHeading.isFinite() && rawHeading != 0.0
            return when {
                endLat != null && endLon != null -> GeoPoint(endLat, endLon)
                hasValidBearing -> SegmentBearingCalculator.projectEndpoint(
                    start = start,
                    headingDeg = rawHeading,
                    distanceMeters = DEFAULT_SPEED_SEGMENT_METERS
                )
                else -> null
            }
        }
    }
}

internal enum class ContributionEditSlot {
    PRIMARY,
    SECONDARY
}

internal data class ContributionMapEditCallbacks(
    val onUpdateSession: (ContributionMapEditSession) -> Unit,
    val onPickSlot: (ContributionEditSlot) -> Unit,
    val onEditPlaceDetails: (ContributionMapEditSession.Poi) -> Unit,
    val onSave: (ContributionMapEditSession) -> Unit,
    val onCancel: () -> Unit
)

internal fun ContributionEditRequest.toMapEditSession(): ContributionMapEditSession = when (this) {
    is ContributionEditRequest.PoiEdit -> ContributionMapEditSession.fromPoi(entity)
    is ContributionEditRequest.SpeedEdit -> ContributionMapEditSession.fromSpeed(entity)
    is ContributionEditRequest.LaneEdit -> ContributionMapEditSession.fromLane(entity)
}

internal fun ContributionMapEditSession.applyPickedPoint(
    slot: ContributionEditSlot,
    point: GeoPoint,
    label: String
): ContributionMapEditSession {
    val resolvedLabel = label.trim().ifBlank { formatEditCoord(point) }
    return when (this) {
        is ContributionMapEditSession.Poi -> copy(point = point, label = resolvedLabel)
        is ContributionMapEditSession.Lane -> {
            if (slot == ContributionEditSlot.PRIMARY) {
                val nextHeading = SegmentBearingCalculator.computeBearingDeg(point, endPoint)
                copy(
                    startPoint = point,
                    startLabel = resolvedLabel,
                    headingDeg = nextHeading,
                    segmentPolyline = emptyList(),
                    isDirectFallback = false
                )
            } else {
                val nextHeading = SegmentBearingCalculator.computeBearingDeg(startPoint, point)
                copy(
                    endPoint = point,
                    endLabel = resolvedLabel,
                    headingDeg = nextHeading,
                    segmentPolyline = emptyList(),
                    isDirectFallback = false
                )
            }
        }
        is ContributionMapEditSession.Speed -> {
            if (slot == ContributionEditSlot.PRIMARY) {
                val nextHeading = endPoint?.let { SegmentBearingCalculator.computeBearingDeg(point, it) } ?: headingDeg
                copy(
                    startPoint = point,
                    startLabel = resolvedLabel,
                    headingDeg = nextHeading,
                    segmentPolyline = emptyList(),
                    isDirectFallback = false
                )
            } else {
                val nextHeading = SegmentBearingCalculator.computeBearingDeg(startPoint, point)
                copy(
                    endPoint = point,
                    endLabel = resolvedLabel,
                    headingDeg = nextHeading,
                    segmentPolyline = emptyList(),
                    isDirectFallback = false
                )
            }
        }
    }
}

internal fun ContributionMapEditSession.Poi.toContributionDraft(): PoiContributionDraft = PoiContributionDraft(
    name = entity.name,
    category = entity.category,
    address = entity.address,
    houseNumber = entity.houseNumber,
    alley = entity.alleyName,
    street = entity.street,
    phone = entity.phone,
    openingHours = entity.openingHours,
    note = entity.note,
    point = point,
    editingClientId = entity.clientId,
    editingTargetPoiKey = entity.targetPoiKey
)

internal fun ContributionMapEditSession.toOverlayRouteLines(): List<MapRouteLine> = when (this) {
    is ContributionMapEditSession.Speed -> {
        val end = endPoint
        if (end != null) {
            val pts = if (segmentPolyline.size >= 2) segmentPolyline else listOf(startPoint, end)
            listOf(
                MapRouteLine(
                    points = pts,
                    selected = true,
                    bridgeHighlights = if (isBridge) listOf(pts) else emptyList()
                )
            )
        } else {
            emptyList()
        }
    }
    is ContributionMapEditSession.Lane -> {
        val pts = if (segmentPolyline.size >= 2) segmentPolyline else listOf(startPoint, endPoint)
        listOf(
            MapRouteLine(
                points = pts,
                selected = true,
                bridgeHighlights = if (isBridge) listOf(pts) else emptyList()
            )
        )
    }
    else -> emptyList()
}

internal fun ContributionMapEditSession.fitTargetPoints(): List<GeoPoint> = when (this) {
    is ContributionMapEditSession.Poi -> listOf(point)
    is ContributionMapEditSession.Speed ->
        if (segmentPolyline.size >= 2) segmentPolyline else listOfNotNull(startPoint, endPoint)
    is ContributionMapEditSession.Lane ->
        if (segmentPolyline.size >= 2) segmentPolyline else listOf(startPoint, endPoint)
}

internal fun ContributionMapEditSession.destinationPinPoint(): GeoPoint? = when (this) {
    is ContributionMapEditSession.Poi -> point
    is ContributionMapEditSession.Speed -> endPoint ?: startPoint
    is ContributionMapEditSession.Lane -> endPoint
}

internal fun ContributionMapEditSession.secondaryPinPoints(): List<GeoPoint> = when (this) {
    is ContributionMapEditSession.Speed -> if (endPoint != null) listOf(startPoint) else emptyList()
    is ContributionMapEditSession.Lane -> listOf(startPoint)
    else -> emptyList()
}

internal fun ContributionMapEditSession.Lane.reversed(): ContributionMapEditSession.Lane {
    val (newStart, newEnd, newHeading) = SegmentBearingCalculator.reverseSegment(startPoint, endPoint)
    return copy(
        startPoint = newStart,
        startLabel = endLabel.ifBlank { formatEditCoord(newStart) },
        endPoint = newEnd,
        endLabel = startLabel.ifBlank { formatEditCoord(newEnd) },
        headingDeg = newHeading,
        segmentPolyline = emptyList(),
        isDirectFallback = false
    )
}

internal fun ContributionMapEditSession.Speed.reversed(): ContributionMapEditSession.Speed {
    val end = endPoint
    return if (end != null) {
        val (newStart, newEnd, newHeading) = SegmentBearingCalculator.reverseSegment(startPoint, end)
        copy(
            startPoint = newStart,
            startLabel = endLabel.ifBlank { formatEditCoord(newStart) },
            endPoint = newEnd,
            endLabel = startLabel.ifBlank { formatEditCoord(newEnd) },
            headingDeg = newHeading,
            segmentPolyline = emptyList(),
            isDirectFallback = false
        )
    } else {
        copy(headingDeg = SegmentBearingCalculator.reverseHeadingDeg(headingDeg ?: 0.0))
    }
}

internal fun formatEditCoord(point: GeoPoint): String = String.format(
    Locale.US,
    "%.5f, %.5f",
    point.lat,
    point.lon
)
