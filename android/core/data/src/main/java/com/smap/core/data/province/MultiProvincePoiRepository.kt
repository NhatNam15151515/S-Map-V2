package com.smap.core.data.province

import com.smap.core.database.sqlite.OfflinePoiDataSource
import com.smap.core.database.sqlite.OfflineSqliteSchema
import com.smap.core.database.sqlite.OverlayDataSource
import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.LaneHint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.TrafficHazard
import com.smap.core.domain.poi.ExplorePoiZoomTier
import com.smap.core.domain.poi.HouseLocator
import com.smap.core.domain.poi.ParsedVietnameseQuery
import java.io.Closeable
import kotlin.math.abs

/**
 * Aggregates FTS5 search, R*Tree viewport POIs, speed limit signs, and traffic hazards
 * across all installed province databases, deduplicating records in 4 km border buffers.
 */
@Suppress("TooManyFunctions")
class MultiProvincePoiRepository(
    private val poiSourcesProvider: () -> List<OfflinePoiDataSource>,
    private val overlaySourcesProvider: () -> List<OverlayDataSource>
) : Closeable {
    fun findStreets(prefix: String, limit: Int = 50): List<String> {
        if (limit <= 0) return emptyList()
        return poiSourcesProvider().asSequence()
            .flatMap { it.findStreets(prefix, limit).asSequence() }
            .distinctBy { it.lowercase() }
            .sorted()
            .take(limit)
            .toList()
    }

    fun addresses(query: ParsedVietnameseQuery): List<PoiItem> {
        if (query.houseNumber == null) return emptyList()
        val matches = poiSourcesProvider().flatMap { it.addresses(query) }.sortedBy { it.confidence }
        return selectMatches(matches, query.houseNumber.orEmpty())
    }

    private fun selectMatches(matches: List<PoiItem>, number: String): List<PoiItem> {
        val best = matches.firstOrNull()?.confidence ?: return emptyList()
        val selected = matches.filter { it.confidence == best }.distinctBy { it.poiKey }
        if (best < AddressConfidence.NEARBY_ADDRESS) return selected
        val root = number.substringBefore('/').toIntOrNull() ?: 0
        return selected.sortedBy {
            val delta = abs((it.houseNumber.toIntOrNull() ?: root) - root)
            delta + delta % 2
        }.take(HouseLocator.MAX_SUGGESTIONS)
    }

    fun searchByFts(
        query: String,
        limit: Int = OfflineSqliteSchema.DEFAULT_SEARCH_LIMIT
    ): List<PoiItem> {
        val dedup = LinkedHashMap<String, PoiItem>()
        for (overlay in overlaySourcesProvider()) {
            for (item in overlay.searchOverlayPois(query, limit)) {
                dedup.putIfAbsent(item.poiKey, item)
            }
        }
        for (source in poiSourcesProvider()) {
            for (item in source.searchByFts(query, limit)) {
                dedup.putIfAbsent(item.poiKey, item)
            }
        }
        return dedup.values.take(limit)
    }

    fun searchByCategoryAndArea(
        categories: Set<String>,
        areaQuery: String,
        limit: Int = OfflineSqliteSchema.DEFAULT_SEARCH_LIMIT
    ): List<PoiItem> {
        val lowerCats = categories.map { it.lowercase() }.toSet()
        val dedup = LinkedHashMap<String, PoiItem>()
        for (overlay in overlaySourcesProvider()) {
            for (item in overlay.searchOverlayPois(areaQuery, limit)) {
                if (lowerCats.isEmpty() || item.category.lowercase() in lowerCats) {
                    dedup.putIfAbsent(item.poiKey, item)
                }
            }
        }
        for (source in poiSourcesProvider()) {
            for (item in source.searchByCategoryAndArea(lowerCats, areaQuery, limit)) {
                dedup.putIfAbsent(item.poiKey, item)
            }
        }
        return dedup.values.take(limit)
    }

    fun queryInBounds(
        bounds: GeoBounds,
        category: String? = null,
        limit: Int = OfflineSqliteSchema.DEFAULT_BOUNDS_LIMIT
    ): List<PoiItem> {
        val categories = if (category.isNullOrBlank()) emptySet() else setOf(category)
        return queryInBoundsByCategories(bounds, categories, limit)
    }

    fun queryInBoundsByCategories(
        bounds: GeoBounds,
        categories: Set<String>,
        limit: Int = OfflineSqliteSchema.DEFAULT_BOUNDS_LIMIT
    ): List<PoiItem> {
        val lowerCats = categories.map { it.lowercase() }.filter { it.isNotBlank() }.toSet()
        val dedup = LinkedHashMap<String, PoiItem>()
        for (overlay in overlaySourcesProvider()) {
            for (item in overlay.queryOverlayPoisInBounds(bounds)) {
                if (lowerCats.isEmpty() || item.category.lowercase() in lowerCats) {
                    dedup.putIfAbsent(item.poiKey, item)
                }
            }
        }
        for (source in poiSourcesProvider()) {
            for (item in source.queryInBoundsByCategories(bounds, lowerCats, limit)) {
                dedup.putIfAbsent(item.poiKey, item)
            }
        }
        return dedup.values.take(limit)
    }

    fun queryExploreInBounds(bounds: GeoBounds, tier: ExplorePoiZoomTier): List<PoiItem> {
        val overlays = overlaySourcesProvider().asSequence().flatMap { it.queryOverlayPoisInBounds(bounds) }
        val base = poiSourcesProvider().asSequence().flatMap { it.queryExploreInBounds(bounds, tier) }
        return tier.select((overlays + base).distinctBy(PoiItem::poiKey).asIterable())
    }

    fun queryHazardsInBounds(bounds: GeoBounds): List<TrafficHazard> {
        val dedup = LinkedHashMap<String, TrafficHazard>()
        for (overlay in overlaySourcesProvider()) {
            for (hazard in overlay.queryHazardsInBounds(bounds)) {
                dedup.putIfAbsent(hazard.id, hazard)
            }
        }
        return dedup.values.toList()
    }

    fun querySpeedSignsInBounds(bounds: GeoBounds): List<SpeedLimitContribution> {
        val dedup = LinkedHashMap<String, SpeedLimitContribution>()
        for (overlay in overlaySourcesProvider()) {
            for (sign in overlay.querySpeedSignsInBounds(bounds)) {
                dedup.putIfAbsent(sign.id, sign)
            }
        }
        return dedup.values.toList()
    }

    fun queryLaneHintsInBounds(bounds: GeoBounds): List<LaneHint> {
        val dedup = LinkedHashMap<String, LaneHint>()
        for (overlay in overlaySourcesProvider()) {
            for (hint in overlay.queryLaneHintsInBounds(bounds)) {
                dedup.putIfAbsent(hint.id, hint)
            }
        }
        return dedup.values.toList()
    }

    override fun close() {
        poiSourcesProvider().forEach { it.close() }
        overlaySourcesProvider().forEach { it.close() }
    }
}
