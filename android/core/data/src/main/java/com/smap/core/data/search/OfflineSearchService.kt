package com.smap.core.data.search

import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.util.NANOS_PER_MILLISECOND
import com.smap.core.data.util.logSMapPerf
import com.smap.core.database.sqlite.OfflineSqliteSchema
import com.smap.core.database.sqlite.SqliteQueryCancellation
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.nlu.NoOpQueryNluEngine
import com.smap.core.domain.nlu.QueryIntent
import com.smap.core.domain.nlu.QueryNluEngine
import com.smap.core.domain.nlu.StructuredSearchPlan
import com.smap.core.domain.poi.ExplorePoiZoomTier
import com.smap.core.domain.poi.ParsedVietnameseQuery
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.domain.poi.PoiSearchRanker
import com.smap.core.domain.poi.RankedPoiResult
import com.smap.core.domain.poi.SearchCategoryCatalog
import com.smap.core.domain.poi.VietnameseAddressParser
import kotlin.math.cos
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * High-level offline search facade combining optional [QueryNluEngine] v4.1 slot extraction,
 * [VietnameseAddressParser], [MultiProvincePoiRepository] (FTS5 + R*Tree across installed provinces),
 * local Room [PoiContributionRepository] overlay, and DB-aware [PoiSearchRanker].
 */
class OfflineSearchService(
    private val poiRepository: MultiProvincePoiRepository,
    private val contributionRepository: PoiContributionRepository? = null,
    private val queryNluEngine: QueryNluEngine = NoOpQueryNluEngine
) {
    suspend fun warmUp() = withContext(Dispatchers.IO) {
        if (queryNluEngine === NoOpQueryNluEngine || queryNluEngine.isLoaded) return@withContext
        val startNs = System.nanoTime()
        queryNluEngine.warmUp()
        val elapsedMs = (System.nanoTime() - startNs) / NANOS_PER_MILLISECOND
        logSMapPerf { "nlu.prewarm loaded=${queryNluEngine.isLoaded} ms=$elapsedMs" }
    }

    suspend fun search(
        rawQuery: String,
        userLocation: GeoPoint? = null,
        limit: Int = OfflineSqliteSchema.DEFAULT_SEARCH_LIMIT
    ): List<RankedPoiResult> = SqliteQueryCancellation.withCancellableSqlite(Dispatchers.IO) {
        val parsed = VietnameseAddressParser.parse(rawQuery)
        if (parsed.normalizedAscii.isEmpty()) return@withCancellableSqlite emptyList()

        val startNs = System.nanoTime()
        val plan = parseWithEngine(queryNluEngine, rawQuery)
        currentCoroutineContext().ensureActive()
        val results = if (plan != null && !plan.fallbackRecommended) {
            searchWithPlan(rawQuery, parsed, plan, userLocation, limit)
        } else {
            val baseCandidates = poiRepository.searchByFts(parsed.normalizedAscii, limit)
            currentCoroutineContext().ensureActive()
            val filtered = filterSearchPois(baseCandidates, query = parsed.normalizedAscii, bounds = null)
            val addresses = poiRepository.addresses(parsed)
            rankWithAddresses(addresses, filtered, parsed, userLocation, plan = null).take(limit)
        }
        val elapsedMs = (System.nanoTime() - startNs) / NANOS_PER_MILLISECOND
        logSMapPerf {
            "search.total len=${rawQuery.length} intent=${plan?.intent?.wireName ?: "fallback"} " +
                "results=${results.size} ms=$elapsedMs"
        }
        results
    }

    suspend fun findStreets(prefix: String, limit: Int = 50): List<String> = withContext(Dispatchers.IO) {
        poiRepository.findStreets(prefix, limit)
    }

    suspend fun searchInViewport(
        bounds: GeoBounds,
        category: String? = null,
        limit: Int = OfflineSqliteSchema.DEFAULT_BOUNDS_LIMIT
    ): List<PoiItem> = withContext(Dispatchers.IO) {
        val categories = SearchCategoryCatalog.categoriesFor(category)
        val basePois = if (categories.isEmpty()) {
            poiRepository.queryInBounds(bounds, null, limit)
        } else {
            poiRepository.queryInBoundsByCategories(bounds, categories, limit)
        }
        val viewportPois = filterSearchPois(basePois, query = "", bounds = bounds, categories = categories)
        viewportPois.take(limit)
    }

    suspend fun searchNearbyByCategory(
        categoryId: String,
        center: GeoPoint?,
        fallbackBounds: GeoBounds? = null,
        limit: Int = OfflineSqliteSchema.DEFAULT_SEARCH_LIMIT
    ): List<RankedPoiResult> = SqliteQueryCancellation.withCancellableSqlite(Dispatchers.IO) {
        val categories = SearchCategoryCatalog.categoriesFor(categoryId)
        if (categories.isEmpty()) return@withCancellableSqlite emptyList()

        val primaryBounds = center?.let { nearbyBoundsAround(it, NEARBY_PRIMARY_RADIUS_METERS) }
            ?: fallbackBounds
            ?: return@withCancellableSqlite emptyList()
        val primary = filterSearchPois(
            poiRepository.queryInBoundsByCategories(primaryBounds, categories, limit),
            query = "",
            bounds = primaryBounds,
            categories = categories
        )
        val candidates = if (center == null || primary.size >= NEARBY_EXPAND_THRESHOLD) {
            primary
        } else {
            val expandedBounds = nearbyBoundsAround(center, NEARBY_EXPANDED_RADIUS_METERS)
            filterSearchPois(
                poiRepository.queryInBoundsByCategories(expandedBounds, categories, limit),
                query = "",
                bounds = expandedBounds,
                categories = categories
            )
        }
        val reference = center ?: fallbackBounds?.let { bounds ->
            GeoPoint((bounds.minLat + bounds.maxLat) / 2.0, (bounds.minLon + bounds.maxLon) / 2.0)
        }
        candidates
            .distinctBy(PoiItem::poiKey)
            .map { poi ->
                val dist = reference?.let { MapGeometryUtils.haversineMeters(it, poi.point) }
                val score = if (dist != null) NEARBY_BASE_SCORE - dist else poi.prominence.toDouble()
                RankedPoiResult(poi = poi, score = score, distanceMeters = dist)
            }
            .sortedWith(
                compareBy<RankedPoiResult> { it.distanceMeters ?: Double.MAX_VALUE }
                    .thenByDescending { it.poi.prominence }
            )
            .take(limit)
    }

    suspend fun searchInViewport(bounds: GeoBounds, tier: ExplorePoiZoomTier): List<PoiItem> {
        if (tier == ExplorePoiZoomTier.HIDDEN) return emptyList()
        return SqliteQueryCancellation.withCancellableSqlite(Dispatchers.IO) {
            val base = poiRepository.queryExploreInBounds(bounds, tier)
            val merged = mergeLocalContributions(contributionRepository, base, query = "", bounds = bounds)
            tier.select(merged)
        }
    }

    suspend fun searchInViewportByQuery(
        rawQuery: String,
        bounds: GeoBounds,
        limit: Int = OfflineSqliteSchema.DEFAULT_BOUNDS_LIMIT
    ): List<PoiItem> = SqliteQueryCancellation.withCancellableSqlite(Dispatchers.IO) {
        val parsed = VietnameseAddressParser.parse(rawQuery)
        if (parsed.normalizedAscii.isEmpty()) return@withCancellableSqlite emptyList()

        val viewportCenter = GeoPoint(
            lat = (bounds.minLat + bounds.maxLat) / 2.0,
            lon = (bounds.minLon + bounds.maxLon) / 2.0
        )
        val plan = parseWithEngine(queryNluEngine, rawQuery)
        currentCoroutineContext().ensureActive()
        val ranked = if (plan != null && !plan.fallbackRecommended) {
            searchViewportWithPlan(rawQuery, parsed, plan, bounds, viewportCenter)
        } else {
            searchViewportFallback(parsed, bounds, viewportCenter)
        }
        ranked.map { it.poi }.take(limit)
    }

    private suspend fun searchViewportFallback(
        parsed: ParsedVietnameseQuery,
        bounds: GeoBounds,
        viewportCenter: GeoPoint
    ): List<RankedPoiResult> {
        val combined = fetchViewportTextHits(poiRepository, parsed.normalizedAscii, bounds)
        val filtered = filterSearchPois(combined, query = parsed.normalizedAscii, bounds = bounds)
        val addresses = poiRepository.addresses(parsed).filter { bounds.contains(it.point) }
        return rankWithAddresses(addresses, filtered, parsed, viewportCenter, plan = null)
    }

    private suspend fun searchWithPlan(
        rawQuery: String,
        parsed: ParsedVietnameseQuery,
        plan: StructuredSearchPlan,
        userLocation: GeoPoint?,
        limit: Int
    ): List<RankedPoiResult> {
        val request = SearchPlanRequest(rawQuery, parsed, plan, userLocation, limit)
        return when (plan.intent) {
            QueryIntent.ADDRESS -> executeAddressSearch(poiRepository, request, ::filterSearchPois)
            QueryIntent.HYBRID -> executeHybridSearch(poiRepository, request, ::filterSearchPois)
            QueryIntent.POI -> executePoiSearch(poiRepository, request, ::filterSearchPois)
            QueryIntent.NEARBY_CATEGORY -> executeNearbyCategorySearch(
                poiRepository,
                request,
                ::filterSearchPois
            )
        }
    }

    private suspend fun searchViewportWithPlan(
        rawQuery: String,
        parsed: ParsedVietnameseQuery,
        plan: StructuredSearchPlan,
        bounds: GeoBounds,
        viewportCenter: GeoPoint
    ): List<RankedPoiResult> {
        val dbCategories = plan.category.toDbCategories()
        return if (plan.intent == QueryIntent.NEARBY_CATEGORY && dbCategories.isNotEmpty()) {
            val catHits = poiRepository.queryInBoundsByCategories(bounds, dbCategories, VIEWPORT_QUERY_SCAN_LIMIT)
            val ftsHits = if (plan.ftsKeywords.isNotBlank()) {
                poiRepository.searchByFts(plan.ftsKeywords, FTS_VIEWPORT_SCAN_LIMIT)
                    .filter { bounds.contains(it.point) }
            } else {
                emptyList()
            }
            val combined = (catHits + ftsHits).distinctBy(PoiItem::poiKey)
            val filtered = filterSearchPois(combined, query = "", bounds = bounds, categories = dbCategories)
            PoiSearchRanker.rankWithPlan(filtered, parsed, plan, viewportCenter)
        } else {
            val addrQuery = buildStructuredParsedQuery(rawQuery, parsed, plan)
            val filterQuery = plan.ftsKeywords.ifBlank { parsed.normalizedAscii }
            val combined = fetchViewportTextHits(poiRepository, filterQuery, bounds)
            val filtered = filterSearchPois(combined, query = filterQuery, bounds = bounds)
            val addresses = if (addrQuery.houseNumber != null) {
                poiRepository.addresses(addrQuery).filter { bounds.contains(it.point) }
            } else {
                emptyList()
            }
            rankWithAddresses(addresses, filtered, addrQuery, viewportCenter, plan)
        }
    }

    private companion object {
        const val NEARBY_PRIMARY_RADIUS_METERS = 5_000.0
        const val NEARBY_EXPANDED_RADIUS_METERS = 15_000.0
        const val NEARBY_EXPAND_THRESHOLD = 5
        const val NEARBY_BASE_SCORE = 100_000.0
    }
}

private suspend fun mergeLocalContributions(
    contributionRepository: PoiContributionRepository?,
    basePois: List<PoiItem>,
    query: String,
    bounds: GeoBounds
): List<PoiItem> {
    val contributions = contributionRepository?.getAllContributions().orEmpty()
    val merged = if (contributions.isEmpty()) {
        basePois
    } else {
        PoiContributionOverlayHelper.applyOverlay(basePois, contributions)
    }
    return PoiContributionOverlayHelper.filterPois(merged, query = query, bounds = bounds)
}

private fun nearbyBoundsAround(center: GeoPoint, radiusMeters: Double): GeoBounds {
    val latDelta = radiusMeters / METERS_PER_LAT_DEGREE
    val lonMeters = METERS_PER_LAT_DEGREE * max(MIN_COS_LAT, cos(Math.toRadians(center.lat)))
    val lonDelta = radiusMeters / lonMeters
    return GeoBounds(
        minLat = center.lat - latDelta,
        maxLat = center.lat + latDelta,
        minLon = center.lon - lonDelta,
        maxLon = center.lon + lonDelta
    )
}

private const val METERS_PER_LAT_DEGREE = 111_320.0
private const val MIN_COS_LAT = 0.1

private fun filterSearchPois(
    basePois: List<PoiItem>,
    query: String,
    bounds: GeoBounds?,
    categories: Set<String> = emptySet()
): List<PoiItem> {
    val filtered = PoiContributionOverlayHelper.filterPois(basePois, query = query, bounds = bounds)
    return if (categories.isEmpty()) {
        filtered
    } else {
        val lowerCats = categories.map { it.lowercase() }.toSet()
        filtered.filter { it.category.lowercase() in lowerCats }
    }
}
