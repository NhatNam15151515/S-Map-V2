package com.smap.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.RecentSearchEntity
import com.smap.core.database.entity.RecentlyViewedPlaceEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.database.entity.TripEntity
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.poi.ContributionTimelineCodec
import com.smap.core.domain.poi.ContributionTimelineEvent
import com.smap.core.domain.poi.ContributionTimelineEventType
import kotlinx.coroutines.flow.Flow

@Dao
interface TripDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(trip: TripEntity)

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_TRIPS} ORDER BY startTimeMs DESC")
    fun observeAll(): Flow<List<TripEntity>>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_TRIPS} WHERE clientId = :clientId LIMIT 1")
    suspend fun findById(clientId: String): TripEntity?

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_TRIPS} WHERE clientId = :clientId LIMIT 1")
    fun observeById(clientId: String): Flow<TripEntity?>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_TRIPS} WHERE isSynced = 0 ORDER BY startTimeMs ASC")
    suspend fun getUnsynced(): List<TripEntity>

    @Query("UPDATE ${DatabaseSchema.TABLE_TRIPS} SET isSynced = 1 WHERE clientId IN (:clientIds)")
    suspend fun markSynced(clientIds: List<String>)
}

@Dao
interface FavoriteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(place: FavoritePlaceEntity)

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_FAVORITES} " +
            "WHERE syncStatus != '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}' " +
            "ORDER BY savedAtMs DESC"
    )
    fun observeAll(): Flow<List<FavoritePlaceEntity>>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_FAVORITES} WHERE poiKey = :poiKey LIMIT 1")
    suspend fun findByKey(poiKey: String): FavoritePlaceEntity?

    @Query(
        "SELECT EXISTS(SELECT 1 FROM ${DatabaseSchema.TABLE_FAVORITES} " +
            "WHERE poiKey = :poiKey AND syncStatus != '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}')"
    )
    fun observeIsFavorite(poiKey: String): Flow<Boolean>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM ${DatabaseSchema.TABLE_FAVORITES} " +
            "WHERE poiKey = :poiKey AND syncStatus != '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}')"
    )
    suspend fun existsByKey(poiKey: String): Boolean

    @Query("DELETE FROM ${DatabaseSchema.TABLE_FAVORITES} WHERE poiKey = :poiKey")
    suspend fun deleteByKey(poiKey: String)

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_FAVORITES} " +
            "SET syncStatus = '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}', " +
            "isSynced = 0, updatedAtMs = :updatedAtMs WHERE poiKey = :poiKey"
    )
    suspend fun markDeletedPending(poiKey: String, updatedAtMs: Long)

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_FAVORITES} " +
            "WHERE isSynced = 0 OR syncStatus != '${DatabaseSchema.SYNC_STATUS_SYNCED}'"
    )
    suspend fun getUnsynced(): List<FavoritePlaceEntity>

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_FAVORITES} " +
            "SET isSynced = 1, syncStatus = '${DatabaseSchema.SYNC_STATUS_SYNCED}' " +
            "WHERE poiKey IN (:poiKeys)"
    )
    suspend fun markSynced(poiKeys: List<String>)
}

@Dao
interface RecentSearchDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: RecentSearchEntity)

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_RECENT_SEARCHES} ORDER BY searchedAtMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<RecentSearchEntity>>

    @Query("DELETE FROM ${DatabaseSchema.TABLE_RECENT_SEARCHES}")
    suspend fun clearAll()

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_RECENT_SEARCHES} WHERE isSynced = 0")
    suspend fun getUnsynced(): List<RecentSearchEntity>

    @Query("UPDATE ${DatabaseSchema.TABLE_RECENT_SEARCHES} SET isSynced = 1 WHERE queryKey IN (:keys)")
    suspend fun markSynced(keys: List<String>)
}

@Dao
interface RecentlyViewedPlaceDao {
    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_RECENTLY_VIEWED_PLACES} " +
            "ORDER BY viewedAtMs DESC, rowid DESC LIMIT :limit"
    )
    fun observeRecent(limit: Int = DatabaseSchema.RECENTLY_VIEWED_PLACES_LIMIT): Flow<List<RecentlyViewedPlaceEntity>>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_RECENTLY_VIEWED_PLACES} WHERE poiKey = :poiKey")
    suspend fun findByKey(poiKey: String): RecentlyViewedPlaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecentlyViewedPlaceEntity)

    @Query(
        "DELETE FROM ${DatabaseSchema.TABLE_RECENTLY_VIEWED_PLACES} WHERE rowid IN (" +
            "SELECT rowid FROM ${DatabaseSchema.TABLE_RECENTLY_VIEWED_PLACES} " +
            "ORDER BY viewedAtMs DESC, rowid DESC LIMIT -1 OFFSET :maxCount)"
    )
    suspend fun pruneKeepingLatest(maxCount: Int = DatabaseSchema.RECENTLY_VIEWED_PLACES_LIMIT)

    @Transaction
    suspend fun recordView(entity: RecentlyViewedPlaceEntity) {
        val previous = findByKey(entity.poiKey)
        val latest = previous?.takeIf { it.viewedAtMs > entity.viewedAtMs } ?: entity
        upsert(latest.copy(viewCount = (previous?.viewCount ?: 0) + 1))
        pruneKeepingLatest()
    }

    @Query("DELETE FROM ${DatabaseSchema.TABLE_RECENTLY_VIEWED_PLACES} WHERE poiKey = :poiKey")
    suspend fun deleteByKey(poiKey: String)

    @Query("DELETE FROM ${DatabaseSchema.TABLE_RECENTLY_VIEWED_PLACES}")
    suspend fun clearAll()
}

@Dao
interface CustomRouteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(route: CustomRouteEntity)

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_CUSTOM_ROUTES} " +
            "WHERE syncStatus != '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}' " +
            "ORDER BY updatedAtMs DESC"
    )
    fun observeAll(): Flow<List<CustomRouteEntity>>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_CUSTOM_ROUTES} WHERE clientId = :clientId LIMIT 1")
    suspend fun findById(clientId: String): CustomRouteEntity?

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_CUSTOM_ROUTES} " +
            "SET name = :name, updatedAtMs = :updatedAtMs, isSynced = 0, " +
            "syncStatus = '${DatabaseSchema.SYNC_STATUS_PENDING}' WHERE clientId = :clientId"
    )
    suspend fun rename(clientId: String, name: String, updatedAtMs: Long)

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_CUSTOM_ROUTES} " +
            "SET syncStatus = '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}', " +
            "isSynced = 0, updatedAtMs = :updatedAtMs WHERE clientId = :clientId"
    )
    suspend fun markDeletedPending(clientId: String, updatedAtMs: Long)

    @Query("DELETE FROM ${DatabaseSchema.TABLE_CUSTOM_ROUTES} WHERE clientId = :clientId")
    suspend fun deleteById(clientId: String)

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_CUSTOM_ROUTES} " +
            "WHERE isSynced = 0 OR syncStatus != '${DatabaseSchema.SYNC_STATUS_SYNCED}'"
    )
    suspend fun getUnsynced(): List<CustomRouteEntity>

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_CUSTOM_ROUTES} " +
            "SET isSynced = 1, syncStatus = '${DatabaseSchema.SYNC_STATUS_SYNCED}' " +
            "WHERE clientId IN (:clientIds)"
    )
    suspend fun markSynced(clientIds: List<String>)
}

@Dao
@Suppress("TooManyFunctions")
interface SpeedLimitContributionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SpeedLimitContributionEntity)

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS} ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<SpeedLimitContributionEntity>>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS}")
    suspend fun getAll(): List<SpeedLimitContributionEntity>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS} WHERE clientId = :clientId LIMIT 1")
    suspend fun findById(clientId: String): SpeedLimitContributionEntity?

    @Query("DELETE FROM ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS} WHERE clientId = :clientId")
    suspend fun deleteById(clientId: String)

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS} WHERE isSynced = 0")
    suspend fun getUnsynced(): List<SpeedLimitContributionEntity>

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS} " +
            "WHERE lifecycleStatus = '${DatabaseSchema.LIFECYCLE_REQUESTED}' AND isSynced = 0"
    )
    suspend fun getRequestedUnsynced(): List<SpeedLimitContributionEntity>

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS} " +
            "WHERE lifecycleStatus = :status"
    )
    suspend fun getByLifecycle(status: String): List<SpeedLimitContributionEntity>

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS} " +
            "SET isSynced = 1, syncStatus = '${DatabaseSchema.SYNC_STATUS_SYNCED}' " +
            "WHERE clientId IN (:clientIds)"
    )
    suspend fun markSynced(clientIds: List<String>)

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS} " +
            "SET endLat = :endLat, endLon = :endLon, updatedAtMs = :updatedAtMs, isSynced = 0 " +
            "WHERE clientId = :clientId"
    )
    suspend fun updateEndPoint(clientId: String, endLat: Double, endLon: Double, updatedAtMs: Long)

    /**
     * Inserts or replaces an existing local contribution within 25m and +/-45 deg heading
     * to prevent duplicate local signs at the same road spot.
     */
    suspend fun upsertDeduplicated(item: SpeedLimitContributionEntity): String {
        val existing = getAll()
        val candidatePoint = GeoPoint(item.lat, item.lon)
        val duplicate = existing.firstOrNull { old ->
            val dist = MapGeometryUtils.haversineMeters(candidatePoint, GeoPoint(old.lat, old.lon))
            val headingClose = item.headingDeg == null ||
                old.headingDeg == null ||
                MapGeometryUtils.angularDiffDegrees(item.headingDeg, old.headingDeg) <=
                DatabaseSchema.SPEED_DEDUP_HEADING_TOLERANCE_DEG
            dist <= DatabaseSchema.SPEED_DEDUP_RADIUS_METERS && headingClose
        }
        val toSave = if (duplicate != null) {
            mergeSpeedLimitDuplicate(duplicate, item)
        } else {
            item
        }
        upsert(toSave)
        return toSave.clientId
    }
}

@Dao
@Suppress("TooManyFunctions")
interface PoiContributionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PoiContributionEntity)

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} WHERE targetPoiKey = :targetPoiKey LIMIT 1")
    suspend fun findByTargetPoiKey(targetPoiKey: String): PoiContributionEntity?

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<PoiContributionEntity>>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} ORDER BY updatedAtMs ASC")
    suspend fun getAll(): List<PoiContributionEntity>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} WHERE clientId = :clientId LIMIT 1")
    suspend fun findById(clientId: String): PoiContributionEntity?

    @Query("DELETE FROM ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} WHERE clientId = :clientId")
    suspend fun deleteById(clientId: String)

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} WHERE isSynced = 0")
    suspend fun getUnsynced(): List<PoiContributionEntity>

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} " +
            "WHERE lifecycleStatus = '${DatabaseSchema.LIFECYCLE_REQUESTED}' AND isSynced = 0"
    )
    suspend fun getRequestedUnsynced(): List<PoiContributionEntity>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} WHERE lifecycleStatus = :status")
    suspend fun getByLifecycle(status: String): List<PoiContributionEntity>

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} " +
            "SET isSynced = 1, syncStatus = '${DatabaseSchema.SYNC_STATUS_SYNCED}' " +
            "WHERE clientId IN (:clientIds)"
    )
    suspend fun markSynced(clientIds: List<String>)

    suspend fun upsertByTargetKey(item: PoiContributionEntity) {
        val targetKey = item.targetPoiKey
        val existing = if (!targetKey.isNullOrBlank()) findByTargetPoiKey(targetKey) else null
        val toSave = if (existing != null) {
            item.copy(clientId = existing.clientId, isSynced = false)
        } else {
            item
        }
        upsert(toSave)
    }
}

@Dao
interface LaneContributionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LaneContributionEntity)

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS} ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<LaneContributionEntity>>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}")
    suspend fun getAll(): List<LaneContributionEntity>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS} WHERE clientId = :clientId LIMIT 1")
    suspend fun findById(clientId: String): LaneContributionEntity?

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS} WHERE isSynced = 0")
    suspend fun getUnsynced(): List<LaneContributionEntity>

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS} " +
            "WHERE lifecycleStatus = '${DatabaseSchema.LIFECYCLE_REQUESTED}' AND isSynced = 0"
    )
    suspend fun getRequestedUnsynced(): List<LaneContributionEntity>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS} WHERE lifecycleStatus = :status")
    suspend fun getByLifecycle(status: String): List<LaneContributionEntity>

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS} " +
            "SET isSynced = 1, syncStatus = '${DatabaseSchema.SYNC_STATUS_SYNCED}' " +
            "WHERE clientId IN (:clientIds)"
    )
    suspend fun markSynced(clientIds: List<String>)

    @Query("DELETE FROM ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS} WHERE clientId = :clientId")
    suspend fun deleteById(clientId: String)

    suspend fun upsertDeduplicated(item: LaneContributionEntity) {
        val existing = getAll()
        val candidatePoint = GeoPoint(item.lat, item.lon)
        val duplicate = existing.firstOrNull { old ->
            val dist = MapGeometryUtils.haversineMeters(candidatePoint, GeoPoint(old.lat, old.lon))
            val headingClose = item.headingDeg == null ||
                old.headingDeg == null ||
                MapGeometryUtils.angularDiffDegrees(item.headingDeg, old.headingDeg) <=
                DatabaseSchema.SPEED_DEDUP_HEADING_TOLERANCE_DEG
            dist <= DatabaseSchema.SPEED_DEDUP_RADIUS_METERS && headingClose && old.isBridge == item.isBridge
        }
        val toSave = if (duplicate != null) {
            item.copy(clientId = duplicate.clientId, isSynced = false)
        } else {
            item
        }
        upsert(toSave)
    }
}

private fun mergeSpeedLimitDuplicate(
    duplicate: SpeedLimitContributionEntity,
    incoming: SpeedLimitContributionEntity
): SpeedLimitContributionEntity {
    val isSinglePointQuickSave = incoming.endLat == null && incoming.endLon == null
    val mergedVehicle = if (isSinglePointQuickSave && incoming.vehicleType == DatabaseSchema.VEHICLE_ALL) {
        duplicate.vehicleType
    } else {
        incoming.vehicleType
    }
    return incoming.copy(
        clientId = duplicate.clientId,
        createdAtMs = duplicate.createdAtMs,
        endLat = incoming.endLat ?: duplicate.endLat,
        endLon = incoming.endLon ?: duplicate.endLon,
        isBridge = if (isSinglePointQuickSave) duplicate.isBridge else incoming.isBridge,
        vehicleType = mergedVehicle,
        timelineJson = mergeTimelineJson(duplicate.timelineJson, incoming.timelineJson),
        isSynced = false
    )
}

private fun mergeTimelineJson(existingRaw: String, incomingRaw: String): String {
    val existing = ContributionTimelineCodec.decode(existingRaw)
    val incoming = ContributionTimelineCodec.decode(incomingRaw)
    if (existing.isEmpty()) return incomingRaw
    if (incoming.isEmpty()) return existingRaw
    val appended = incoming.map { event ->
        if (event.type == ContributionTimelineEventType.CREATED) {
            ContributionTimelineEvent(
                type = ContributionTimelineEventType.EDITED,
                timestampMs = event.timestampMs,
                note = event.note
            )
        } else {
            event
        }
    }
    return ContributionTimelineCodec.encode(existing + appended)
}
