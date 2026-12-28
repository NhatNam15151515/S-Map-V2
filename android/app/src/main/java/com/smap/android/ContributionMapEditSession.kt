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
        val headingDeg: Double?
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
        val isBridge: Boolean
    ) : ContributionMapEditSession {
        override val clientId: String get() = entity.clientId
        override val primaryPoint: GeoPoint get() = startPoint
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
    is ContributionEditRequest.PoiEdit -> {
        val pt = GeoPoint(entity.lat, entity.lon)
        ContributionMapEditSession.Poi(
            entity = entity,
            point = pt,
            label = entity.address.ifBlank { entity.name.ifBlank { formatEditCoord(pt) } }
        )
    }
    is ContributionEditRequest.SpeedEdit -> {
        val start = GeoPoint(entity.lat, entity.lon)
        val endLat = entity.endLat
        val endLon = entity.endLon
        val end = if (endLat != null && endLon != null) {
            GeoPoint(endLat, endLon)
        } else {
            null
        }
        val heading = entity.headingDeg ?: end?.let { SegmentBearingCalculator.computeBearingDeg(start, it) }
        ContributionMapEditSession.Speed(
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
    is ContributionEditRequest.LaneEdit -> {
        val start = GeoPoint(entity.lat, entity.lon)
        val endLat = entity.endLat
        val endLon = entity.endLon
        val end = if (endLat != null && endLon != null) {
            GeoPoint(endLat, endLon)
        } else {
            SegmentBearingCalculator.projectEndpoint(start, entity.headingDeg)
        }
        val heading = entity.headingDeg ?: SegmentBearingCalculator.computeBearingDeg(start, end)
        ContributionMapEditSession.Lane(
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
}

internal fun ContributionMapEditSession.applyPickedPoint(
    slot: ContributionEditSlot,
    point: GeoPoint,
    label: String
): ContributionMapEditSession = when (this) {
    is ContributionMapEditSession.Poi -> copy(point = point, label = label)
    is ContributionMapEditSession.Lane -> {
        if (slot == ContributionEditSlot.PRIMARY) {
            val nextHeading = SegmentBearingCalculator.computeBearingDeg(point, endPoint)
            copy(startPoint = point, startLabel = label, headingDeg = nextHeading)
        } else {
            val nextHeading = SegmentBearingCalculator.computeBearingDeg(startPoint, point)
            copy(endPoint = point, endLabel = label, headingDeg = nextHeading)
        }
    }
    is ContributionMapEditSession.Speed -> {
        if (slot == ContributionEditSlot.PRIMARY) {
            val nextHeading = endPoint?.let { SegmentBearingCalculator.computeBearingDeg(point, it) } ?: headingDeg
            copy(startPoint = point, startLabel = label, headingDeg = nextHeading)
        } else {
            val nextHeading = SegmentBearingCalculator.computeBearingDeg(startPoint, point)
            copy(endPoint = point, endLabel = label, headingDeg = nextHeading)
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
            val pts = listOf(startPoint, end)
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
        val pts = listOf(startPoint, endPoint)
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
        headingDeg = newHeading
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
            headingDeg = newHeading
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
