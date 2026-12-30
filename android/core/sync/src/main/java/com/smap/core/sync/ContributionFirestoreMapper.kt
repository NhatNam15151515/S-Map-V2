@file:Suppress("TooManyFunctions", "ReturnCount")

package com.smap.core.sync

import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.domain.poi.ContributionLifecycleStatus
import com.smap.core.domain.poi.ContributionTimelineCodec
import com.smap.core.domain.poi.ContributionTimelineEvent
import com.smap.core.domain.poi.ContributionTimelineEventType
import java.util.Locale

internal object ContributionFirestoreMapper {
    const val KIND_POI = "POI"
    const val KIND_SPEED = "SPEED"
    const val KIND_LANE = "LANE"

    fun draftDocId(kind: String, clientId: String): String = "${kind}_$clientId"

    fun poiToDraftPayload(poi: PoiContributionEntity, uid: String): Map<String, Any?> = mapOf(
        "kind" to KIND_POI,
        "clientId" to poi.clientId,
        "uid" to uid,
        "actionType" to poi.actionType,
        "targetPoiKey" to poi.targetPoiKey,
        "name" to poi.name,
        "nameAscii" to poi.nameAscii,
        "lat" to poi.lat,
        "lon" to poi.lon,
        "category" to poi.category,
        "address" to poi.address,
        "street" to poi.street,
        "houseNumber" to poi.houseNumber,
        "phone" to poi.phone,
        "openingHours" to poi.openingHours,
        "note" to poi.note,
        "provinceId" to poi.provinceId,
        "baseDataVersion" to poi.baseDataVersion,
        "streetId" to poi.streetId,
        "alleyName" to poi.alleyName,
        "sourceTier" to poi.sourceTier,
        "updatedAtMs" to poi.updatedAtMs,
        "timelineJson" to poi.timelineJson,
        "originalLat" to poi.originalLat,
        "originalLon" to poi.originalLon,
        "originalName" to poi.originalName,
        "originalAddress" to poi.originalAddress
    )

    fun speedToDraftPayload(speed: SpeedLimitContributionEntity, uid: String): Map<String, Any?> = mapOf(
        "kind" to KIND_SPEED,
        "clientId" to speed.clientId,
        "uid" to uid,
        "actionType" to speed.actionType,
        "targetId" to speed.targetId,
        "lat" to speed.lat,
        "lon" to speed.lon,
        "endLat" to speed.endLat,
        "endLon" to speed.endLon,
        "speedLimitKmh" to speed.speedLimitKmh,
        "headingDeg" to speed.headingDeg,
        "source" to speed.source,
        "confidence" to speed.confidence,
        "vehicleType" to speed.vehicleType,
        "isBridge" to speed.isBridge,
        "provinceId" to speed.provinceId,
        "baseDataVersion" to speed.baseDataVersion,
        "createdAtMs" to speed.createdAtMs,
        "updatedAtMs" to speed.updatedAtMs,
        "timelineJson" to speed.timelineJson
    )

    fun laneToDraftPayload(lane: LaneContributionEntity, uid: String): Map<String, Any?> = mapOf(
        "kind" to KIND_LANE,
        "clientId" to lane.clientId,
        "uid" to uid,
        "actionType" to lane.actionType,
        "targetId" to lane.targetId,
        "lat" to lane.lat,
        "lon" to lane.lon,
        "endLat" to lane.endLat,
        "endLon" to lane.endLon,
        "headingDeg" to lane.headingDeg,
        "isBridge" to lane.isBridge,
        "lanesSpec" to lane.lanesSpec,
        "vehicleFilter" to lane.vehicleFilter,
        "source" to lane.source,
        "provinceId" to lane.provinceId,
        "baseDataVersion" to lane.baseDataVersion,
        "createdAtMs" to lane.createdAtMs,
        "updatedAtMs" to lane.updatedAtMs,
        "timelineJson" to lane.timelineJson
    )

    fun poiFromDraftMap(data: Map<String, Any?>, uid: String): PoiContributionEntity? {
        val id = data.str("clientId").ifBlank { return null }
        val lat = data.dbl("lat") ?: return null
        val lon = data.dbl("lon") ?: return null
        val updated = data.lng("updatedAtMs") ?: 0L
        return PoiContributionEntity(
            clientId = id,
            actionType = data.str("actionType", DatabaseSchema.ACTION_ADD),
            targetPoiKey = data.optStr("targetPoiKey"),
            name = data.str("name"),
            nameAscii = data.str("nameAscii"),
            lat = lat,
            lon = lon,
            category = data.str("category"),
            address = data.str("address"),
            street = data.str("street"),
            houseNumber = data.str("houseNumber"),
            phone = data.str("phone"),
            openingHours = data.str("openingHours"),
            updatedAtMs = updated,
            isSynced = true,
            note = data.str("note"),
            syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED,
            provinceId = data.str("provinceId"),
            baseDataVersion = data.str("baseDataVersion"),
            streetId = data.str("streetId"),
            alleyName = data.str("alleyName"),
            sourceTier = data.int("sourceTier", DatabaseSchema.SOURCE_TIER_USER_VERIFIED),
            uid = uid,
            reviewStatus = DatabaseSchema.REVIEW_STATUS_PENDING,
            lifecycleStatus = DatabaseSchema.LIFECYCLE_DRAFT,
            timelineJson = data.str("timelineJson"),
            originalLat = data.dbl("originalLat"),
            originalLon = data.dbl("originalLon"),
            originalName = data.str("originalName"),
            originalAddress = data.str("originalAddress")
        )
    }

    fun speedFromDraftMap(data: Map<String, Any?>, uid: String): SpeedLimitContributionEntity? {
        val id = data.str("clientId").ifBlank { return null }
        val lat = data.dbl("lat") ?: return null
        val lon = data.dbl("lon") ?: return null
        val limit = data.int("speedLimitKmh", 0).takeIf { it > 0 } ?: return null
        val updated = data.lng("updatedAtMs") ?: 0L
        val created = data.lng("createdAtMs") ?: updated
        return SpeedLimitContributionEntity(
            clientId = id,
            lat = lat,
            lon = lon,
            endLat = data.dbl("endLat"),
            endLon = data.dbl("endLon"),
            speedLimitKmh = limit,
            headingDeg = data.dbl("headingDeg"),
            source = data.str("source", "user_manual"),
            confidence = data.dbl("confidence") ?: 1.0,
            createdAtMs = created,
            updatedAtMs = updated,
            isSynced = true,
            syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED,
            actionType = data.str("actionType", DatabaseSchema.ACTION_ADD),
            targetId = data.optStr("targetId"),
            provinceId = data.str("provinceId"),
            baseDataVersion = data.str("baseDataVersion"),
            vehicleType = data.str("vehicleType", DatabaseSchema.VEHICLE_ALL),
            isBridge = data.bool("isBridge"),
            uid = uid,
            reviewStatus = DatabaseSchema.REVIEW_STATUS_PENDING,
            lifecycleStatus = DatabaseSchema.LIFECYCLE_DRAFT,
            timelineJson = data.str("timelineJson")
        )
    }

    fun laneFromDraftMap(data: Map<String, Any?>, uid: String): LaneContributionEntity? {
        val id = data.str("clientId").ifBlank { return null }
        val lat = data.dbl("lat") ?: return null
        val lon = data.dbl("lon") ?: return null
        val lanesSpec = data.str("lanesSpec").ifBlank { return null }
        val updated = data.lng("updatedAtMs") ?: 0L
        val created = data.lng("createdAtMs") ?: updated
        return LaneContributionEntity(
            clientId = id,
            lat = lat,
            lon = lon,
            endLat = data.dbl("endLat"),
            endLon = data.dbl("endLon"),
            headingDeg = data.dbl("headingDeg"),
            isBridge = data.bool("isBridge"),
            lanesSpec = lanesSpec,
            vehicleFilter = data.str("vehicleFilter", "all"),
            source = data.str("source", "USER_MANUAL"),
            createdAtMs = created,
            updatedAtMs = updated,
            isSynced = true,
            syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED,
            actionType = data.str("actionType", DatabaseSchema.ACTION_ADD),
            targetId = data.optStr("targetId"),
            provinceId = data.str("provinceId"),
            baseDataVersion = data.str("baseDataVersion"),
            uid = uid,
            reviewStatus = DatabaseSchema.REVIEW_STATUS_PENDING,
            lifecycleStatus = DatabaseSchema.LIFECYCLE_DRAFT,
            timelineJson = data.str("timelineJson")
        )
    }

    fun poiFromRemoteSubmission(docId: String, data: Map<String, Any?>, uid: String): PoiContributionEntity? {
        val lat = data.dbl("lat") ?: return null
        val lon = data.dbl("lon") ?: return null
        val updated = data.lng("updatedAt") ?: 0L
        val lifecycle = ContributionLifecycleStatus.fromRaw(data.str("reviewStatus"))
        val reason = data.str("rejectionReason")
        val name = data.str("name")
        return PoiContributionEntity(
            clientId = data.str("id", docId),
            actionType = data.str("actionType", DatabaseSchema.ACTION_ADD),
            targetPoiKey = data.optStr("targetId"),
            name = name,
            nameAscii = name.lowercase(Locale.ROOT),
            lat = lat,
            lon = lon,
            category = data.str("category"),
            address = data.str("address"),
            street = data.str("streetName"),
            houseNumber = data.str("houseNumber"),
            phone = data.str("phone"),
            openingHours = data.str("openingHours"),
            updatedAtMs = updated,
            isSynced = true,
            note = data.str("note"),
            syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED,
            provinceId = data.str("provinceId"),
            baseDataVersion = data.str("baseDataVersion"),
            streetId = data.str("streetId"),
            alleyName = data.str("alleyName"),
            sourceTier = data.int("sourceTier", DatabaseSchema.SOURCE_TIER_USER_VERIFIED),
            uid = uid,
            reviewStatus = lifecycle.name,
            lifecycleStatus = lifecycle.name,
            rejectionReason = reason,
            timelineJson = buildRemoteTimeline(lifecycle, updated, reason)
        )
    }

    fun speedFromRemoteSubmission(docId: String, data: Map<String, Any?>, uid: String): SpeedLimitContributionEntity? {
        val lat = data.dbl("lat") ?: return null
        val lon = data.dbl("lon") ?: return null
        val maxSpeed = data.int("maxSpeed", 0).takeIf { it > 0 } ?: return null
        val updated = data.lng("updatedAt") ?: 0L
        val lifecycle = ContributionLifecycleStatus.fromRaw(data.str("reviewStatus"))
        val reason = data.str("rejectionReason")
        return SpeedLimitContributionEntity(
            clientId = data.str("id", docId),
            lat = lat,
            lon = lon,
            endLat = data.dbl("endLat"),
            endLon = data.dbl("endLon"),
            speedLimitKmh = maxSpeed,
            headingDeg = data.dbl("headingDeg"),
            source = data.str("source", "user_manual"),
            confidence = 1.0,
            createdAtMs = updated,
            updatedAtMs = updated,
            isSynced = true,
            syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED,
            actionType = data.str("actionType", DatabaseSchema.ACTION_ADD),
            targetId = data.optStr("targetId"),
            provinceId = data.str("provinceId"),
            baseDataVersion = data.str("baseDataVersion"),
            vehicleType = data.str("vehicleType", DatabaseSchema.VEHICLE_ALL),
            isBridge = data.bool("isBridge"),
            uid = uid,
            reviewStatus = lifecycle.name,
            lifecycleStatus = lifecycle.name,
            rejectionReason = reason,
            timelineJson = buildRemoteTimeline(lifecycle, updated, reason)
        )
    }

    fun laneFromRemoteSubmission(docId: String, data: Map<String, Any?>, uid: String): LaneContributionEntity? {
        val lat = data.dbl("lat") ?: return null
        val lon = data.dbl("lon") ?: return null
        val lanesSpec = data.str("lanesSpec").ifBlank { return null }
        val updated = data.lng("updatedAt") ?: 0L
        val lifecycle = ContributionLifecycleStatus.fromRaw(data.str("reviewStatus"))
        val reason = data.str("rejectionReason")
        return LaneContributionEntity(
            clientId = data.str("id", docId),
            lat = lat,
            lon = lon,
            endLat = data.dbl("endLat"),
            endLon = data.dbl("endLon"),
            headingDeg = data.dbl("headingDeg"),
            isBridge = data.bool("isBridge"),
            lanesSpec = lanesSpec,
            vehicleFilter = data.str("vehicleType", "all"),
            source = "USER_MANUAL",
            createdAtMs = updated,
            updatedAtMs = updated,
            isSynced = true,
            syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED,
            actionType = data.str("actionType", DatabaseSchema.ACTION_ADD),
            targetId = data.optStr("targetId"),
            provinceId = data.str("provinceId"),
            baseDataVersion = data.str("baseDataVersion"),
            uid = uid,
            reviewStatus = lifecycle.name,
            lifecycleStatus = lifecycle.name,
            rejectionReason = reason,
            timelineJson = buildRemoteTimeline(lifecycle, updated, reason)
        )
    }

    fun shouldSkipDraftPull(existingLifecycleStatus: String?, existingSyncStatus: String?): Boolean {
        if (existingSyncStatus.equals(DatabaseSchema.SYNC_STATUS_DELETED_PENDING, ignoreCase = true)) return true
        val status = ContributionLifecycleStatus.fromRaw(existingLifecycleStatus)
        return existingLifecycleStatus != null && status != ContributionLifecycleStatus.DRAFT
    }

    private fun buildRemoteTimeline(
        lifecycle: ContributionLifecycleStatus,
        timestampMs: Long,
        reason: String
    ): String {
        val events = mutableListOf(
            ContributionTimelineEvent(ContributionTimelineEventType.REQUESTED, timestampMs)
        )
        when (lifecycle) {
            ContributionLifecycleStatus.APPROVED ->
                events.add(ContributionTimelineEvent(ContributionTimelineEventType.APPROVED, timestampMs))
            ContributionLifecycleStatus.REJECTED ->
                events.add(ContributionTimelineEvent(ContributionTimelineEventType.REJECTED, timestampMs, reason))
            else -> Unit
        }
        return ContributionTimelineCodec.encode(events)
    }

    private fun Map<String, Any?>.str(key: String, default: String = ""): String = (this[key] as? String)
        ?.takeIf(String::isNotBlank)
        ?: default

    private fun Map<String, Any?>.optStr(key: String): String? = (this[key] as? String)?.takeIf(String::isNotBlank)

    private fun Map<String, Any?>.dbl(key: String): Double? = (this[key] as? Number)?.toDouble()

    private fun Map<String, Any?>.lng(key: String): Long? = (this[key] as? Number)?.toLong()

    private fun Map<String, Any?>.int(key: String, default: Int): Int = (this[key] as? Number)?.toInt() ?: default

    private fun Map<String, Any?>.bool(key: String): Boolean = this[key] as? Boolean ?: false
}
