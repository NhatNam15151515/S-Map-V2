package com.smap.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.FavoritePlaceEntity
import kotlinx.coroutines.flow.Flow

@Dao
abstract class FavoriteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsert(place: FavoritePlaceEntity)

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_FAVORITES} " +
            "WHERE syncStatus != '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}' " +
            "ORDER BY savedAtMs DESC"
    )
    abstract fun observeAll(): Flow<List<FavoritePlaceEntity>>

    @Query("SELECT * FROM ${DatabaseSchema.TABLE_FAVORITES} WHERE poiKey = :poiKey LIMIT 1")
    abstract suspend fun findByKey(poiKey: String): FavoritePlaceEntity?

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_FAVORITES} " +
            "WHERE poiKey = :poiKey AND syncStatus != '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}'"
    )
    abstract fun observeByKey(poiKey: String): Flow<FavoritePlaceEntity?>

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_FAVORITES} WHERE labelType = :labelType AND poiKey != :poiKey " +
            "AND :labelType IN ('${DatabaseSchema.SAVED_LABEL_HOME}', '${DatabaseSchema.SAVED_LABEL_WORK}') " +
            "AND syncStatus != '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}' " +
            "ORDER BY updatedAtMs DESC, poiKey DESC LIMIT 1"
    )
    protected abstract suspend fun findOtherOwner(labelType: String, poiKey: String): FavoritePlaceEntity?

    @Query(
        "DELETE FROM ${DatabaseSchema.TABLE_FAVORITES} WHERE poiKey = :poiKey " +
            "AND (:updatedAtMs IS NULL OR (updatedAtMs = :updatedAtMs " +
            "AND syncStatus = '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}'))"
    )
    abstract suspend fun deleteByKey(poiKey: String, updatedAtMs: Long? = null)

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_FAVORITES} " +
            "SET syncStatus = '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}', " +
            "isSynced = 0, updatedAtMs = MAX(updatedAtMs + 1, :updatedAtMs) WHERE poiKey = :poiKey"
    )
    abstract suspend fun markDeletedPending(poiKey: String, updatedAtMs: Long)

    @Query(
        "SELECT * FROM ${DatabaseSchema.TABLE_FAVORITES} " +
            "WHERE isSynced = 0 OR syncStatus != '${DatabaseSchema.SYNC_STATUS_SYNCED}'"
    )
    abstract suspend fun getUnsynced(): List<FavoritePlaceEntity>

    @Query(
        "UPDATE ${DatabaseSchema.TABLE_FAVORITES} " +
            "SET isSynced = 1, syncStatus = '${DatabaseSchema.SYNC_STATUS_SYNCED}' " +
            "WHERE poiKey IN (:poiKeys) AND (:updatedAtMs IS NULL OR (updatedAtMs = :updatedAtMs " +
            "AND syncStatus != '${DatabaseSchema.SYNC_STATUS_DELETED_PENDING}'))"
    )
    abstract suspend fun markSynced(poiKeys: List<String>, updatedAtMs: Long? = null)

    /** Saves a local edit or imports a synced Firestore row. Returns true when an import needs a label repair. */
    @Transaction
    open suspend fun save(place: FavoritePlaceEntity): Boolean {
        val previous = findByKey(place.poiKey)
        val incomingFromCloud = place.isSynced
        if (incomingFromCloud && previous != null && previous.updatedAtMs >= place.updatedAtMs) return false

        val owner = findOtherOwner(place.labelType, place.poiKey)
        val candidate = if (incomingFromCloud) place else place.withLocalSaveTimes(previous, owner)
        if (owner == null) {
            upsert(candidate)
        } else if (candidate.winsAgainst(owner)) {
            upsert(owner.demote(candidate.updatedAtMs + 1))
            upsert(candidate)
        } else {
            upsert(candidate.demote(owner.updatedAtMs + 1))
        }
        return incomingFromCloud && owner != null
    }
}

/** Only acknowledge the version that was sent. A newer local save or deletion stays pending. */
suspend fun FavoriteDao.completeSync(place: FavoritePlaceEntity) {
    if (place.syncStatus == DatabaseSchema.SYNC_STATUS_DELETED_PENDING) {
        deleteByKey(place.poiKey, place.updatedAtMs)
    } else {
        markSynced(listOf(place.poiKey), place.updatedAtMs)
    }
}

private fun FavoritePlaceEntity.winsAgainst(other: FavoritePlaceEntity): Boolean = updatedAtMs > other.updatedAtMs ||
    (updatedAtMs == other.updatedAtMs && poiKey > other.poiKey)

private fun FavoritePlaceEntity.withLocalSaveTimes(
    previous: FavoritePlaceEntity?,
    owner: FavoritePlaceEntity?
): FavoritePlaceEntity {
    val updatedAt = maxOf(updatedAtMs, (previous?.updatedAtMs ?: 0L) + 1, (owner?.updatedAtMs ?: 0L) + 1)
    val originalSave = previous?.takeUnless { it.syncStatus == DatabaseSchema.SYNC_STATUS_DELETED_PENDING }
    return copy(savedAtMs = originalSave?.savedAtMs ?: savedAtMs, updatedAtMs = updatedAt)
}

private fun FavoritePlaceEntity.demote(updatedAt: Long): FavoritePlaceEntity = copy(
    labelType = DatabaseSchema.SAVED_LABEL_WANT_TO_GO,
    isSynced = false,
    syncStatus = DatabaseSchema.SYNC_STATUS_PENDING,
    updatedAtMs = updatedAt
)
