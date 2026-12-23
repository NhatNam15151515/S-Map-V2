package com.smap.core.data.search

import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.database.sqlite.OfflineSqliteSchema
import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.ParsedVietnameseQuery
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
        rankWithAddresses(poiRepository.addresses(parsed), merged, parsed, userLocation).take(limit)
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

    suspend fun searchInViewportByQuery(
        rawQuery: String,
        bounds: GeoBounds,
        limit: Int = OfflineSqliteSchema.DEFAULT_BOUNDS_LIMIT
    ): List<PoiItem> = withContext(Dispatchers.IO) {
        val parsed = VietnameseAddressParser.parse(rawQuery)
        if (parsed.normalizedAscii.isEmpty()) {
            return@withContext emptyList()
        }
        val spatialHits = PoiContributionOverlayHelper.filterPois(
            pois = poiRepository.queryInBounds(bounds, category = null, limit = VIEWPORT_QUERY_SCAN_LIMIT),
            query = parsed.normalizedAscii,
            bounds = bounds
        )
        val ftsHits = poiRepository.searchByFts(parsed.normalizedAscii, limit = FTS_VIEWPORT_SCAN_LIMIT)
            .filter { bounds.contains(it.point) }
        val combined = (spatialHits + ftsHits).distinctBy(PoiItem::poiKey)
        val merged = mergeLocalContributions(combined, query = parsed.normalizedAscii, bounds = bounds)
        val viewportCenter = GeoPoint(
            lat = (bounds.minLat + bounds.maxLat) / 2.0,
            lon = (bounds.minLon + bounds.maxLon) / 2.0
        )
        val addresses = poiRepository.addresses(parsed).filter { bounds.contains(it.point) }
        rankWithAddresses(addresses, merged, parsed, viewportCenter).map { it.poi }.take(limit)
    }

    private fun rankWithAddresses(
        addresses: List<PoiItem>,
        hits: List<PoiItem>,
        query: ParsedVietnameseQuery,
        location: GeoPoint?
    ): List<RankedPoiResult> {
        val ranked = PoiSearchRanker.rank(hits, query, location)
        if (addresses.isEmpty()) return ranked
        val overlays = hits.filter { it.isCommunityOverlay }.associateBy { it.poiKey }
        val resolved = addresses.map { address ->
            overlays[address.poiKey]?.copy(
                confidence = address.confidence,
                nearestHouseNumber = address.nearestHouseNumber
            ) ?: address
        }
        val pins = PoiSearchRanker.rank(resolved, query, location).sortedBy {
            if (it.poi.confidence == AddressConfidence.NEARBY_ADDRESS) resolved.indexOf(it.poi) else 0
        }
        val exact = ranked.filter { it.poi.houseNumber.equals(query.houseNumber, ignoreCase = true) }
        val ordered = if (pins.first().poi.confidence == AddressConfidence.EXACT) pins else exact + pins
        return (ordered + ranked).distinctBy { it.poi.poiKey }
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

    private companion object {
        const val VIEWPORT_QUERY_SCAN_LIMIT = 500
        const val FTS_VIEWPORT_SCAN_LIMIT = 200
    }
}
