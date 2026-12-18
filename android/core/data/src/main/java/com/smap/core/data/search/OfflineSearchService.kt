package com.smap.core.data.search

import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.database.sqlite.OfflineSqliteSchema
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.domain.poi.PoiSearchRanker
import com.smap.core.domain.poi.RankedPoiResult
import com.smap.core.domain.poi.VietnameseAddressParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * High-level offline search facade combining [VietnameseAddressParser],
 * [MultiProvincePoiRepository] (FTS5 + R*Tree across installed provinces),
 * local Room [PoiContributionRepository] overlay, and [PoiSearchRanker].
 */
class OfflineSearchService(
    private val poiRepository: MultiProvincePoiRepository,
    private val contributionRepository: PoiContributionRepository? = null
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
        val baseCandidates = poiRepository.searchByFts(parsed.normalizedAscii, limit)
        val merged = mergeLocalContributions(baseCandidates, query = parsed.normalizedAscii, bounds = null)
        PoiSearchRanker.rank(merged, parsed, userLocation).take(limit)
    }

    suspend fun searchInViewport(
        bounds: GeoBounds,
        category: String? = null,
        limit: Int = OfflineSqliteSchema.DEFAULT_BOUNDS_LIMIT
    ): List<PoiItem> = withContext(Dispatchers.IO) {
        val basePois = poiRepository.queryInBounds(bounds, category, limit)
        val merged = mergeLocalContributions(basePois, query = "", bounds = bounds)
        val filtered = if (category.isNullOrBlank()) {
            merged
        } else {
            merged.filter { it.category.equals(category, ignoreCase = true) }
        }
        filtered.take(limit)
    }

    private suspend fun mergeLocalContributions(
        basePois: List<PoiItem>,
        query: String,
        bounds: GeoBounds?
    ): List<PoiItem> {
        val localContribs = contributionRepository?.getAllContributions().orEmpty()
        if (localContribs.isEmpty()) return basePois
        val overlaid = PoiContributionOverlayHelper.applyOverlay(basePois, localContribs)
        return PoiContributionOverlayHelper.filterPois(overlaid, query = query, bounds = bounds)
    }
}
