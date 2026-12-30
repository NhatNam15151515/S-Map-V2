package com.smap.core.data.poi

import com.smap.core.database.dao.RecentSearchDao
import com.smap.core.database.dao.RecentlyViewedPlaceDao
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.RecentSearchEntity
import com.smap.core.database.entity.RecentlyViewedPlaceEntity
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-memory lookup for clicked places, with independent Room histories for the map and Search.
 */
@Singleton
class ClickedPlaceCache @Inject constructor(
    private val recentSearchDao: RecentSearchDao,
    private val recentlyViewedPlaceDao: RecentlyViewedPlaceDao
) {
    private val lru = LinkedHashMap<String, PoiItem>(MAX_CACHED_PLACES, LOAD_FACTOR, true)
    private val historyMutex = Mutex()

    suspend fun recordClick(poi: PoiItem, source: String = DatabaseSchema.RECENT_PLACE_SOURCE_MAP_TAP) {
        val displayTitle = poi.name.trim().ifBlank { poi.address.trim() }
        if (displayTitle.isBlank()) return

        val viewedAtMs = historyMutex.withLock {
            val now = System.currentTimeMillis()
            cacheInMemory(poi, displayTitle)
            runCatching { recentlyViewedPlaceDao.recordView(poi.toRecentPlace(now, source)) }
                .onFailure { if (it is CancellationException) throw it }
            now
        }
        runCatching {
            recentSearchDao.upsert(
                RecentSearchEntity(
                    queryKey = displayTitle.lowercase(Locale.ROOT),
                    queryText = displayTitle,
                    poiKey = poi.poiKey,
                    lat = poi.point.lat,
                    lon = poi.point.lon,
                    searchedAtMs = viewedAtMs
                )
            )
        }.onFailure { if (it is CancellationException) throw it }
    }

    fun observeRecentPlaces(
        limit: Int = DatabaseSchema.RECENTLY_VIEWED_PLACES_LIMIT
    ): Flow<List<PoiItem>> = recentlyViewedPlaceDao.observeRecent(limit).map { places ->
        places.map(RecentlyViewedPlaceEntity::toPoi)
    }

    suspend fun deleteRecentPlace(poiKey: String) {
        historyMutex.withLock {
            recentlyViewedPlaceDao.deleteByKey(poiKey)
            synchronized(lru) { lru.remove(poiKey) }
        }
    }

    suspend fun clearRecentPlaces() {
        historyMutex.withLock {
            recentlyViewedPlaceDao.clearAll()
            synchronized(lru) { lru.clear() }
        }
    }

    private fun cacheInMemory(poi: PoiItem, displayTitle: String) {
        val normalizedName = PoiContributionOverlayHelper.stripVietnameseDiacritics(displayTitle)
            .lowercase(Locale.ROOT)
        synchronized(lru) {
            val duplicateKey = lru.entries.firstOrNull { (key, existing) ->
                key == poi.poiKey || isSamePlace(normalizedName, poi, existing)
            }?.key
            if (duplicateKey != null) lru.remove(duplicateKey)
            lru[poi.poiKey] = poi
            if (lru.size > MAX_CACHED_PLACES) lru.remove(lru.keys.first())
        }
    }

    fun recentPlaces(limit: Int = DEFAULT_RECENT_LIMIT): List<PoiItem> = synchronized(lru) {
        lru.values.toList().asReversed().take(limit)
    }

    fun findByKeyOrName(query: String): PoiItem? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null
        val normalized = PoiContributionOverlayHelper.stripVietnameseDiacritics(trimmed).lowercase(Locale.ROOT)
        return synchronized(lru) {
            lru[trimmed] ?: lru.values.toList().asReversed().firstOrNull { existing ->
                val existingName = PoiContributionOverlayHelper.stripVietnameseDiacritics(
                    existing.name.ifBlank { existing.address }
                ).lowercase(Locale.ROOT)
                existingName == normalized
            }
        }
    }

    private fun isSamePlace(normalizedName: String, candidate: PoiItem, existing: PoiItem): Boolean {
        val existingName = PoiContributionOverlayHelper.stripVietnameseDiacritics(
            existing.name.ifBlank { existing.address }
        ).lowercase(Locale.ROOT)
        if (existingName != normalizedName) return false
        return MapGeometryUtils.haversineMeters(candidate.point, existing.point) <= DEDUP_DISTANCE_METERS
    }

    private companion object {
        const val MAX_CACHED_PLACES = DatabaseSchema.RECENTLY_VIEWED_PLACES_LIMIT
        const val DEFAULT_RECENT_LIMIT = 20
        const val LOAD_FACTOR = 0.75f
        const val DEDUP_DISTANCE_METERS = 25.0
    }
}

private fun PoiItem.toRecentPlace(viewedAtMs: Long, source: String) = RecentlyViewedPlaceEntity(
    poiKey = poiKey,
    name = name,
    address = address,
    category = category,
    street = street,
    houseNumber = houseNumber,
    lat = point.lat,
    lon = point.lon,
    viewedAtMs = viewedAtMs,
    source = source
)

private fun RecentlyViewedPlaceEntity.toPoi(): PoiItem = PoiItem(
    poiKey = poiKey,
    name = name,
    nameAscii = PoiContributionOverlayHelper.stripVietnameseDiacritics(name),
    point = GeoPoint(lat, lon),
    category = category,
    address = address,
    street = street,
    houseNumber = houseNumber
)
