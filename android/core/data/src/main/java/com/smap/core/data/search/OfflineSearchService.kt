package com.smap.core.data.search

import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.database.sqlite.OfflineSqliteSchema
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.PoiSearchRanker
import com.smap.core.domain.poi.RankedPoiResult
import com.smap.core.domain.poi.VietnameseAddressParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * High-level offline search facade combining [VietnameseAddressParser],
 * [MultiProvincePoiRepository] (FTS5 + R*Tree across installed provinces), and [PoiSearchRanker].
 */
class OfflineSearchService(
    private val poiRepository: MultiProvincePoiRepository
) {
    suspend fun search(
        rawQuery: String,
        userLocation: GeoPoint? = null,
        limit: Int = OfflineSqliteSchema.DEFAULT_SEARCH_LIMIT
    ): List<RankedPoiResult> = withContext(Dispatchers.IO) {
        val parsed = VietnameseAddressParser.parse(rawQuery)
        if (parsed.normalizedAscii.isEmpty()) {
            return@withContext emptyList()
        }
        val candidates = poiRepository.searchByFts(parsed.normalizedAscii, limit)
        PoiSearchRanker.rank(candidates, parsed, userLocation)
    }

    suspend fun searchInViewport(
        bounds: GeoBounds,
        category: String? = null,
        limit: Int = OfflineSqliteSchema.DEFAULT_BOUNDS_LIMIT
    ): List<PoiItem> = withContext(Dispatchers.IO) {
        poiRepository.queryInBounds(bounds, category, limit)
    }
}
