package com.smap.core.data.poi

import com.smap.core.database.dao.FavoriteDao
import com.smap.core.database.dao.PoiContributionDao
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.ContributionTimelineCodec
import com.smap.core.domain.poi.ContributionTimelineEvent
import com.smap.core.domain.poi.ContributionTimelineEventType
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.domain.poi.SavedMapPlace
import com.smap.core.domain.poi.SavedPlaceLabel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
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

    suspend fun savePlace(poi: PoiItem, label: SavedPlaceLabel, note: String)
    suspend fun removeSavedPlace(poi: PoiItem)
    fun observeSavedPlaces(): Flow<List<SavedMapPlace>>
    fun observeSavedPlace(poiKey: String): Flow<SavedMapPlace?>
}

class RoomPoiContributionRepository(
    private val poiContributionDao: PoiContributionDao,
    private val favoriteDao: FavoriteDao,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : PoiContributionRepository {
    override suspend fun saveContribution(contribution: PoiContribution) {
        val now = clockMs()
        val existing = poiContributionDao.findById(contribution.clientId)
            ?: contribution.targetPoiKey?.takeIf(String::isNotBlank)?.let {
                poiContributionDao.findByTargetPoiKey(it)
            }
        val eventType = if (existing == null) {
            ContributionTimelineEventType.CREATED
        } else {
            ContributionTimelineEventType.EDITED
        }
        val updatedTimeline = ContributionTimelineCodec.append(
            existing?.timelineJson ?: contribution.timelineJson,
            ContributionTimelineEvent(type = eventType, timestampMs = now, note = contribution.address)
        )
        val baseEntity = contribution.toEntity(now).copy(
            clientId = existing?.clientId ?: contribution.clientId,
            lifecycleStatus = "DRAFT",
            rejectionReason = "",
            timelineJson = updatedTimeline,
            originalLat = existing?.originalLat ?: contribution.originalPoint?.lat,
            originalLon = existing?.originalLon ?: contribution.originalPoint?.lon,
            originalName = existing?.originalName?.ifBlank { contribution.originalName } ?: contribution.originalName,
            originalAddress = existing?.originalAddress?.ifBlank { contribution.originalAddress }
                ?: contribution.originalAddress
        )
        poiContributionDao.upsert(baseEntity)
    }

    override fun observeContributions(): Flow<List<PoiContribution>> = poiContributionDao
        .observeAll()
        .map { list -> list.map(PoiContributionEntity::toDomain) }

    override suspend fun getAllContributions(): List<PoiContribution> = poiContributionDao
        .getAll()
        .map(PoiContributionEntity::toDomain)

    override suspend fun toggleFavorite(poi: PoiItem): Boolean {
        val previous = favoriteDao.findByKey(poi.poiKey)
        val exists = previous != null && previous.syncStatus != DatabaseSchema.SYNC_STATUS_DELETED_PENDING
        return if (exists) {
            removeSavedPlace(poi)
            false
        } else {
            savePlace(poi, SavedPlaceLabel.WANT_TO_GO, "")
            true
        }
    }

    override fun observeFavorites(): Flow<List<FavoritePlaceEntity>> = favoriteDao.observeAll()

    override fun observeIsFavorite(poiKey: String): Flow<Boolean> = favoriteDao.observeByKey(poiKey)
        .map { it != null }
        .distinctUntilChanged()

    override suspend fun savePlace(poi: PoiItem, label: SavedPlaceLabel, note: String) {
        favoriteDao.save(
            FavoritePlaceEntity(
                poiKey = poi.poiKey,
                name = poi.name,
                address = poi.address,
                category = poi.category,
                lat = poi.point.lat,
                lon = poi.point.lon,
                savedAtMs = clockMs(),
                labelType = label.storageKey,
                note = note
            )
        )
    }

    override suspend fun removeSavedPlace(poi: PoiItem) {
        favoriteDao.markDeletedPending(poi.poiKey, clockMs())
    }

    override fun observeSavedPlaces(): Flow<List<SavedMapPlace>> = favoriteDao.observeAll()
        .map { places -> places.map(FavoritePlaceEntity::toSavedMapPlace) }
        .distinctUntilChanged()

    override fun observeSavedPlace(poiKey: String): Flow<SavedMapPlace?> = favoriteDao.observeByKey(poiKey)
        .map { it?.toSavedMapPlace() }
        .distinctUntilChanged()
}

private fun FavoritePlaceEntity.toSavedMapPlace() = SavedMapPlace(
    poi = PoiItem(
        poiKey = poiKey,
        name = name,
        nameAscii = PoiContributionOverlayHelper.stripVietnameseDiacritics(name),
        point = GeoPoint(lat, lon),
        category = category,
        address = address
    ),
    isRecentlyViewed = false,
    label = SavedPlaceLabel.fromStorageKey(labelType),
    note = note
)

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
    reviewStatus = reviewStatus,
    lifecycleStatus = lifecycleStatus,
    rejectionReason = rejectionReason,
    timelineJson = timelineJson,
    originalLat = originalPoint?.lat,
    originalLon = originalPoint?.lon,
    originalName = originalName,
    originalAddress = originalAddress
)

fun PoiContributionEntity.toDomain(): PoiContribution {
    val origLat = originalLat
    val origLon = originalLon
    return PoiContribution(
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
        updatedAtMs = updatedAtMs,
        lifecycleStatus = lifecycleStatus,
        rejectionReason = rejectionReason,
        timelineJson = timelineJson,
        originalPoint = if (origLat != null && origLon != null) GeoPoint(origLat, origLon) else null,
        originalName = originalName,
        originalAddress = originalAddress
    )
}

private const val ACTION_ADD: String = "ADD"
private const val ACTION_EDIT: String = "EDIT"
private const val ACTION_DELETE: String = "DELETE"
private const val ACTION_UPDATE: String = "update"
