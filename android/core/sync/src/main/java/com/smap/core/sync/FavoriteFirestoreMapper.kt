package com.smap.core.sync

import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.domain.poi.SavedPlaceLabel

internal fun FavoritePlaceEntity.toFavoritePayload(): Map<String, Any> = mapOf(
    "poiKey" to poiKey,
    "name" to name,
    "address" to address,
    "category" to category,
    "lat" to lat,
    "lon" to lon,
    "savedAtMs" to savedAtMs,
    "updatedAtMs" to updatedAtMs,
    "labelType" to labelType,
    "note" to note
)

internal fun favoriteFromPayload(payload: Map<String, Any?>): FavoritePlaceEntity? {
    val poiKey = payload["poiKey"] as? String ?: return null
    val savedAtMs = (payload["savedAtMs"] as? Number)?.toLong()
    val updatedAtMs = (payload["updatedAtMs"] as? Number)?.toLong() ?: savedAtMs ?: 0L
    return FavoritePlaceEntity(
        poiKey = poiKey,
        name = (payload["name"] as? String).orEmpty(),
        address = (payload["address"] as? String).orEmpty(),
        category = (payload["category"] as? String).orEmpty(),
        lat = (payload["lat"] as? Number)?.toDouble() ?: 0.0,
        lon = (payload["lon"] as? Number)?.toDouble() ?: 0.0,
        savedAtMs = savedAtMs ?: updatedAtMs,
        isSynced = true,
        updatedAtMs = updatedAtMs,
        syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED,
        labelType = SavedPlaceLabel.fromStorageKey(payload["labelType"] as? String).storageKey,
        note = (payload["note"] as? String).orEmpty()
    )
}
