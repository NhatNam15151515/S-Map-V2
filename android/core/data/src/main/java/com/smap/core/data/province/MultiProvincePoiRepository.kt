package com.smap.core.data.province

import com.smap.core.database.sqlite.OfflinePoiDataSource
import com.smap.core.database.sqlite.OfflineSqliteSchema
import com.smap.core.database.sqlite.OverlayDataSource
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.TrafficHazard
import java.io.Closeable

/**
 * Aggregates FTS5 search, R*Tree viewport POIs, speed limit signs, and traffic hazards
 * across all installed province databases, deduplicating records in 4 km border buffers.
 */
class MultiProvincePoiRepository(
    private val poiSourcesProvider: () -> List<OfflinePoiDataSource>,
    private val overlaySourcesProvider: () -> List<OverlayDataSource>
) : Closeable {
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

    fun queryInBounds(
        bounds: GeoBounds,
        category: String? = null,
        limit: Int = OfflineSqliteSchema.DEFAULT_BOUNDS_LIMIT
    ): List<PoiItem> {
        val dedup = LinkedHashMap<String, PoiItem>()
        for (overlay in overlaySourcesProvider()) {
            for (item in overlay.queryOverlayPoisInBounds(bounds)) {
                if (category.isNullOrBlank() || item.category == category) {
                    dedup.putIfAbsent(item.poiKey, item)
                }
            }
        }
        for (source in poiSourcesProvider()) {
            for (item in source.queryInBounds(bounds, category, limit)) {
                dedup.putIfAbsent(item.poiKey, item)
            }
        }
        return dedup.values.take(limit)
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

    override fun close() {
        poiSourcesProvider().forEach { it.close() }
        overlaySourcesProvider().forEach { it.close() }
    }
}
