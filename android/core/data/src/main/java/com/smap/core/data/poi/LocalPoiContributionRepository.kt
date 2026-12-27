package com.smap.core.data.poi

import com.smap.core.database.dao.FavoriteDao
import com.smap.core.database.dao.PoiContributionDao
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Local offline bridge between Room (`poi_contributions` & `favorite_places`) and
 * search/map overlays so user-added or edited POIs (including `note`) appear immediately offline.
 */
interface PoiContributionRepository {
    suspend fun saveContribution(contribution: PoiContribution)
    fun observeContributions(): Flow<List<PoiContribution>>
    suspend fun getAllContributions(): List<PoiContribution>

    suspend fun toggleFavorite(poi: PoiItem): Boolean
    fun observeFavorites(): Flow<List<FavoritePlaceEntity>>
    fun observeIsFavorite(poiKey: String): Flow<Boolean>
}

class RoomPoiContributionRepository(
    private val poiContributionDao: PoiContributionDao,
    private val favoriteDao: FavoriteDao,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : PoiContributionRepository {
    override suspend fun saveContribution(contribution: PoiContribution) {
        val entity = contribution.toEntity(clockMs())
        if (contribution.actionType == PoiActionType.UPDATE && !contribution.targetPoiKey.isNullOrBlank()) {
            poiContributionDao.upsertByTargetKey(entity)
        } else {
            poiContributionDao.upsert(entity)
        }
    }

    override fun observeContributions(): Flow<List<PoiContribution>> = poiContributionDao
        .observeAll()
        .map { list -> list.map(PoiContributionEntity::toDomain) }

    override suspend fun getAllContributions(): List<PoiContribution> = poiContributionDao
        .getAll()
        .map(PoiContributionEntity::toDomain)

    override suspend fun toggleFavorite(poi: PoiItem): Boolean {
        val exists = favoriteDao.existsByKey(poi.poiKey)
        val now = clockMs()
        return if (exists) {
            favoriteDao.markDeletedPending(poi.poiKey, now)
            false
        } else {
            favoriteDao.upsert(
                FavoritePlaceEntity(
                    poiKey = poi.poiKey,
                    name = poi.name,
                    address = poi.address,
                    category = poi.category,
                    lat = poi.point.lat,
                    lon = poi.point.lon,
                    savedAtMs = now,
                    updatedAtMs = now,
                    isSynced = false
                )
            )
            true
        }
    }

    override fun observeFavorites(): Flow<List<FavoritePlaceEntity>> = favoriteDao.observeAll()

    override fun observeIsFavorite(poiKey: String): Flow<Boolean> = favoriteDao.observeIsFavorite(poiKey)
}

fun PoiContribution.toEntity(updatedAtMs: Long): PoiContributionEntity = PoiContributionEntity(
    clientId = clientId,
    actionType = when (actionType) {
        PoiActionType.CREATE -> ACTION_ADD
        PoiActionType.UPDATE -> ACTION_EDIT
        PoiActionType.DELETE -> ACTION_DELETE
    },
    targetPoiKey = targetPoiKey,
    name = name,
    nameAscii = PoiContributionOverlayHelper.stripVietnameseDiacritics(name),
    lat = point.lat,
    lon = point.lon,
    category = category,
    address = address,
    street = street,
    houseNumber = houseNumber,
    phone = phone,
    openingHours = openingHours,
    note = note,
    updatedAtMs = if (this.updatedAtMs > 0L) this.updatedAtMs else updatedAtMs,
    isSynced = false,
    provinceId = provinceId,
    baseDataVersion = baseDataVersion,
    streetId = streetId,
    alleyName = alleyName,
    sourceTier = sourceTier,
    uid = uid,
    reviewStatus = reviewStatus
)

fun PoiContributionEntity.toDomain(): PoiContribution = PoiContribution(
    clientId = clientId,
    actionType = when {
        actionType.equals(ACTION_DELETE, ignoreCase = true) -> PoiActionType.DELETE
        actionType.equals(ACTION_UPDATE, ignoreCase = true) ||
            actionType.equals(ACTION_EDIT, ignoreCase = true) -> PoiActionType.UPDATE
        else -> PoiActionType.CREATE
    },
    targetPoiKey = targetPoiKey,
    name = name,
    point = GeoPoint(lat = lat, lon = lon),
    category = category,
    address = address,
    street = street,
    houseNumber = houseNumber,
    phone = phone,
    openingHours = openingHours,
    note = note,
    provinceId = provinceId,
    baseDataVersion = baseDataVersion,
    streetId = streetId,
    alleyName = alleyName,
    sourceTier = sourceTier,
    uid = uid,
    reviewStatus = reviewStatus,
    updatedAtMs = updatedAtMs
)

private const val ACTION_ADD: String = "ADD"
private const val ACTION_EDIT: String = "EDIT"
private const val ACTION_DELETE: String = "DELETE"
private const val ACTION_UPDATE: String = "update"
