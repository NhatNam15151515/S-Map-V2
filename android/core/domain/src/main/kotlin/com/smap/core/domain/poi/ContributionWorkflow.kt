package com.smap.core.domain.poi

import com.smap.core.domain.model.GeoPoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

enum class ContributionLifecycleStatus {
    DRAFT,
    REQUESTED,
    APPROVED,
    REJECTED;

    companion object {
        fun fromRaw(raw: String?): ContributionLifecycleStatus = when (raw?.trim()?.uppercase()) {
            "REQUESTED", "PENDING" -> REQUESTED
            "APPROVED" -> APPROVED
            "REJECTED" -> REJECTED
            else -> DRAFT
        }
    }
}

enum class ContributionTimelineEventType {
    CREATED,
    EDITED,
    REQUESTED,
    WITHDRAWN,
    APPROVED,
    REJECTED;

    companion object {
        fun fromRaw(raw: String?): ContributionTimelineEventType = entries.firstOrNull {
            it.name.equals(raw?.trim(), ignoreCase = true)
        } ?: CREATED
    }
}

data class ContributionTimelineEvent(
    val type: ContributionTimelineEventType,
    val timestampMs: Long,
    val note: String = ""
)

/**
 * Unified contribution lifecycle state machine:
 * DRAFT -> REQUESTED -> APPROVED | REJECTED, with WITHDRAW (REQUESTED -> DRAFT) and RE-EDIT (REJECTED -> DRAFT).
 */
object ContributionStateMachine {
    fun canEdit(status: ContributionLifecycleStatus): Boolean = status == ContributionLifecycleStatus.DRAFT ||
        status == ContributionLifecycleStatus.REJECTED

    fun canDelete(status: ContributionLifecycleStatus): Boolean = status == ContributionLifecycleStatus.DRAFT ||
        status == ContributionLifecycleStatus.REJECTED

    fun canSubmit(status: ContributionLifecycleStatus): Boolean = status == ContributionLifecycleStatus.DRAFT ||
        status == ContributionLifecycleStatus.REJECTED

    fun canWithdraw(status: ContributionLifecycleStatus): Boolean = status == ContributionLifecycleStatus.REQUESTED

    fun shouldPushToFirestore(status: ContributionLifecycleStatus): Boolean = canWithdraw(status)

    fun submit(
        current: ContributionLifecycleStatus,
        timestampMs: Long,
        note: String = ""
    ): Pair<ContributionLifecycleStatus, ContributionTimelineEvent>? {
        if (!canSubmit(current)) return null
        return ContributionLifecycleStatus.REQUESTED to ContributionTimelineEvent(
            type = ContributionTimelineEventType.REQUESTED,
            timestampMs = timestampMs,
            note = note
        )
    }

    fun withdraw(
        current: ContributionLifecycleStatus,
        timestampMs: Long,
        note: String = ""
    ): Pair<ContributionLifecycleStatus, ContributionTimelineEvent>? {
        if (!canWithdraw(current)) return null
        return ContributionLifecycleStatus.DRAFT to ContributionTimelineEvent(
            type = ContributionTimelineEventType.WITHDRAWN,
            timestampMs = timestampMs,
            note = note
        )
    }

    fun applyRemoteReview(
        remoteReviewStatus: String?,
        timestampMs: Long,
        rejectionReason: String = ""
    ): Pair<ContributionLifecycleStatus, ContributionTimelineEvent>? = when (remoteReviewStatus?.trim()?.uppercase()) {
        "APPROVED" -> ContributionLifecycleStatus.APPROVED to ContributionTimelineEvent(
            type = ContributionTimelineEventType.APPROVED,
            timestampMs = timestampMs
        )
        "REJECTED" -> ContributionLifecycleStatus.REJECTED to ContributionTimelineEvent(
            type = ContributionTimelineEventType.REJECTED,
            timestampMs = timestampMs,
            note = rejectionReason
        )
        else -> null
    }
}

/**
 * Lightweight dependency-free serializer for contribution timeline history stored in Room (`timelineJson`).
 * Format per line: `TYPE|TIMESTAMP_MS|ESCAPED_NOTE`.
 */
object ContributionTimelineCodec {
    private const val FIELD_SEP = '|'
    private const val LINE_SEP = '\n'

    fun encode(events: List<ContributionTimelineEvent>): String = events.joinToString(LINE_SEP.toString()) { event ->
        val safeNote = event.note.replace("\\", "\\\\").replace("|", "\\p").replace("\n", "\\n")
        "${event.type.name}$FIELD_SEP${event.timestampMs}$FIELD_SEP$safeNote"
    }

    fun decode(raw: String?): List<ContributionTimelineEvent> {
        if (raw.isNullOrBlank() || raw.trim() == "[]") return emptyList()
        return raw.lineSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .mapNotNull { line ->
                val parts = line.split(FIELD_SEP, limit = 3)
                if (parts.size < 2) return@mapNotNull null
                val ts = parts[1].toLongOrNull() ?: return@mapNotNull null
                val note = parts.getOrElse(2) { "" }
                    .replace("\\n", "\n")
                    .replace("\\p", "|")
                    .replace("\\\\", "\\")
                ContributionTimelineEvent(
                    type = ContributionTimelineEventType.fromRaw(parts[0]),
                    timestampMs = ts,
                    note = note
                )
            }
            .toList()
    }

    fun append(raw: String?, event: ContributionTimelineEvent): String = encode(decode(raw) + event)
}

/**
 * Computes forward bearing from point A to point B and handles 180-degree direction reversal
 * for Speed Limit (2-point segment A -> B) and Lane Hint (1-point anchor) editing.
 */
object SegmentBearingCalculator {
    private const val FULL_CIRCLE_DEG = 360.0
    private const val HALF_CIRCLE_DEG = 180.0

    fun computeBearingDeg(start: GeoPoint, end: GeoPoint): Double {
        val lat1 = Math.toRadians(start.lat)
        val lat2 = Math.toRadians(end.lat)
        val dLon = Math.toRadians(end.lon - start.lon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + FULL_CIRCLE_DEG) % FULL_CIRCLE_DEG
    }

    fun reverseHeadingDeg(headingDeg: Double): Double = (headingDeg + HALF_CIRCLE_DEG) % FULL_CIRCLE_DEG

    fun reverseSegment(start: GeoPoint, end: GeoPoint): Triple<GeoPoint, GeoPoint, Double> = Triple(
        end,
        start,
        computeBearingDeg(end, start)
    )

    /**
     * Projects an endpoint [distanceMeters] ahead from [start] along [headingDeg]
     * (used as backward-compatible fallback when legacy lane records lack `endLat`/`endLon`).
     */
    fun projectEndpoint(
        start: GeoPoint,
        headingDeg: Double?,
        distanceMeters: Double = DEFAULT_FALLBACK_SEGMENT_METERS
    ): GeoPoint {
        val bearingRad = Math.toRadians(headingDeg ?: 0.0)
        val angularDist = distanceMeters / EARTH_RADIUS_METERS
        val lat1 = Math.toRadians(start.lat)
        val lon1 = Math.toRadians(start.lon)
        val lat2 = kotlin.math.asin(
            sin(lat1) * cos(angularDist) + cos(lat1) * sin(angularDist) * cos(bearingRad)
        )
        val lon2 = lon1 + atan2(
            sin(bearingRad) * sin(angularDist) * cos(lat1),
            cos(angularDist) - sin(lat1) * sin(lat2)
        )
        return GeoPoint(lat = Math.toDegrees(lat2), lon = Math.toDegrees(lon2))
    }

    private const val EARTH_RADIUS_METERS = 6_371_000.0
    const val DEFAULT_FALLBACK_SEGMENT_METERS = 45.0
}
