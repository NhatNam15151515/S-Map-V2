package com.smap.core.data.poi

import com.smap.core.database.dao.RecentSearchDao
import com.smap.core.database.entity.RecentSearchEntity
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight local LRU cache of places the user clicked (from Search or Map),
 * backed by Room [RecentSearchDao] for instant reuse and persistence without re-querying FTS5.
 */
@Singleton
class ClickedPlaceCache @Inject constructor(
    private val recentSearchDao: RecentSearchDao
) {
    private val lru = LinkedHashMap<String, PoiItem>(MAX_CACHED_PLACES, LOAD_FACTOR, true)

    suspend fun recordClick(poi: PoiItem) {
        val displayTitle = poi.name.trim().ifBlank { poi.address.trim() }
        if (displayTitle.isBlank()) return

        val normalizedName = PoiContributionOverlayHelper.stripVietnameseDiacritics(displayTitle)
            .lowercase(Locale.ROOT)
        synchronized(lru) {
            val duplicateKey = lru.entries.firstOrNull { (key, existing) ->
                key == poi.poiKey || isSamePlace(normalizedName, poi, existing)
            }?.key
            if (duplicateKey != null) lru.remove(duplicateKey)
            lru[poi.poiKey] = poi
            while (lru.size > MAX_CACHED_PLACES) {
                val eldestKey = lru.entries.firstOrNull()?.key ?: break
                lru.remove(eldestKey)
            }
        }

        runCatching {
            recentSearchDao.upsert(
                RecentSearchEntity(
                    queryKey = displayTitle.lowercase(Locale.ROOT),
                    queryText = displayTitle,
                    poiKey = poi.poiKey,
                    lat = poi.point.lat,
                    lon = poi.point.lon,
                    searchedAtMs = System.currentTimeMillis()
                )
            )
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
        const val MAX_CACHED_PLACES = 50
        const val DEFAULT_RECENT_LIMIT = 20
        const val LOAD_FACTOR = 0.75f
        const val DEDUP_DISTANCE_METERS = 25.0
    }
}
