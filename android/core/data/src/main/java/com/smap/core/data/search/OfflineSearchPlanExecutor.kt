package com.smap.core.data.search

import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.util.NANOS_PER_MILLISECOND
import com.smap.core.data.util.logSMapPerf
import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.nlu.NoOpQueryNluEngine
import com.smap.core.domain.nlu.QueryNluEngine
import com.smap.core.domain.nlu.QueryNluNormalizer
import com.smap.core.domain.nlu.StructuredSearchPlan
import com.smap.core.domain.poi.ParsedVietnameseQuery
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.domain.poi.PoiSearchRanker
import com.smap.core.domain.poi.RankedPoiResult
import com.smap.core.domain.poi.VietnameseAddressParser
import kotlin.math.cos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val VIEWPORT_QUERY_SCAN_LIMIT = 500
internal const val FTS_VIEWPORT_SCAN_LIMIT = 200
private const val METERS_PER_DEGREE_LAT = 111_320.0
private const val MIN_COS_LAT = 0.01

internal typealias OverlayMerger = suspend (
    basePois: List<PoiItem>,
    query: String,
    bounds: GeoBounds?,
    categories: Set<String>
) -> List<PoiItem>

internal data class SearchPlanRequest(
    val rawQuery: String,
    val parsed: ParsedVietnameseQuery,
    val plan: StructuredSearchPlan,
    val userLocation: GeoPoint?,
    val limit: Int
)

internal suspend fun executeAddressSearch(
    poiRepository: MultiProvincePoiRepository,
    req: SearchPlanRequest,
    mergeOverlay: OverlayMerger
): List<RankedPoiResult> {
    val addrQuery = buildStructuredParsedQuery(req.rawQuery, req.parsed, req.plan)
    val addresses = poiRepository.addresses(addrQuery)
    currentCoroutineContext().ensureActive()
    val primaryQuery = req.plan.ftsKeywords.ifBlank { req.parsed.normalizedAscii }
    val expandedQuery = listOfNotNull(
        addrQuery.houseNumber,
        addrQuery.streetQuery.ifBlank { null },
        addrQuery.adminFilter
    ).joinToString(" ")
    val streetMatches: (PoiItem) -> Boolean = { poi ->
        addrQuery.streetQuery.isBlank() || PoiSearchRanker.matchesStreet(poi, addrQuery.streetQuery)
    }
    var hits = listOf(primaryQuery, expandedQuery)
        .filter(String::isNotBlank)
        .distinct()
        .firstNotNullOfOrNull { q -> poiRepository.searchByFts(q, req.limit).ifEmpty { null } }
        .orEmpty()
    val canonicalAdmin = QueryNluNormalizer.canonicalizeAdminText(req.plan.adminArea)
    val enforceAdmin = canonicalAdmin.isNotBlank() &&
        (addresses.isEmpty() || addresses.any { PoiSearchRanker.matchesAdminBoundary(it, canonicalAdmin) })
    hits = hits.filter { poi ->
        streetMatches(poi) && (!enforceAdmin || PoiSearchRanker.matchesAdminBoundary(poi, canonicalAdmin))
    }
    if (addresses.isEmpty() && hits.size < NavigationConfig.QUERY_NLU_RELAXED_FTS_THRESHOLD) {
        val relaxed = listOf(
            listOf(addrQuery.streetQuery, req.plan.adminArea) to true,
            listOf(req.plan.houseNumber, addrQuery.streetQuery) to false
        ).map { (parts, keepArea) -> parts.filter(String::isNotBlank).joinToString(" ") to keepArea }
            .filter { (q, _) -> q.isNotBlank() && q != primaryQuery }
            .distinctBy { it.first }
        hits = relaxed.fold(hits) { acc, (q, keepArea) ->
            if (keepArea || acc.isEmpty()) {
                (acc + poiRepository.searchByFts(q, req.limit).filter(streetMatches)).distinctBy(PoiItem::poiKey)
            } else {
                acc
            }
        }
    }
    val merged = mergeOverlay(hits, primaryQuery, null, emptySet())
    return rankWithAddresses(addresses, merged, addrQuery, req.userLocation, req.plan).take(req.limit)
}

internal suspend fun executeHybridSearch(
    poiRepository: MultiProvincePoiRepository,
    req: SearchPlanRequest,
    mergeOverlay: OverlayMerger
): List<RankedPoiResult> {
    val addrQuery = buildStructuredParsedQuery(req.rawQuery, req.parsed, req.plan)
    val primaryQuery = req.plan.ftsKeywords.ifBlank { req.parsed.normalizedAscii }
    var hits = poiRepository.searchByFts(primaryQuery, req.limit)
    currentCoroutineContext().ensureActive()
    if (hits.size < NavigationConfig.QUERY_NLU_RELAXED_FTS_THRESHOLD) {
        val relaxed = listOf(req.plan.poiName, req.plan.street).filter(String::isNotBlank).joinToString(" ")
        if (relaxed.isNotBlank() && relaxed != primaryQuery) {
            hits = (hits + poiRepository.searchByFts(relaxed, req.limit)).distinctBy(PoiItem::poiKey)
        }
    }
    val merged = mergeOverlay(hits, req.plan.poiName.ifBlank { primaryQuery }, null, emptySet())
    val addresses = if (addrQuery.houseNumber != null) poiRepository.addresses(addrQuery) else emptyList()
    return rankWithAddresses(addresses, merged, addrQuery, req.userLocation, req.plan).take(req.limit)
}

internal suspend fun executePoiSearch(
    poiRepository: MultiProvincePoiRepository,
    req: SearchPlanRequest,
    mergeOverlay: OverlayMerger
): List<RankedPoiResult> {
    val primaryQuery = req.plan.ftsKeywords.ifBlank { req.parsed.normalizedAscii }
    var hits = poiRepository.searchByFts(primaryQuery, req.limit)
    currentCoroutineContext().ensureActive()
    if (hits.size < NavigationConfig.QUERY_NLU_RELAXED_FTS_THRESHOLD &&
        req.plan.poiName.isNotBlank() &&
        req.plan.poiName != primaryQuery
    ) {
        hits = (hits + poiRepository.searchByFts(req.plan.poiName, req.limit)).distinctBy(PoiItem::poiKey)
    }
    val merged = mergeOverlay(hits, req.plan.poiName.ifBlank { primaryQuery }, null, emptySet())
    return PoiSearchRanker.rankWithPlan(merged, req.parsed, req.plan, req.userLocation).take(req.limit)
}

internal suspend fun executeNearbyCategorySearch(
    poiRepository: MultiProvincePoiRepository,
    req: SearchPlanRequest,
    mergeOverlay: OverlayMerger
): List<RankedPoiResult> {
    val dbCategories = req.plan.category.toDbCategories()
    val hasAreaOrLandmark = req.plan.adminArea.isNotBlank() ||
        req.plan.street.isNotBlank() ||
        req.plan.poiName.isNotBlank()
    val (baseHits, overlayBounds, overlayQuery) = if (hasAreaOrLandmark) {
        val hits = fetchAreaAndLandmarkHits(poiRepository, req.parsed, req.plan, dbCategories, req.limit)
        Triple(hits, null, req.plan.poiName)
    } else {
        val (hits, bounds) = fetchProgressiveNearbyHits(
            poiRepository,
            req.parsed,
            dbCategories,
            req.userLocation,
            req.limit
        )
        Triple(hits, bounds, "")
    }
    val overlayCats = if (hasAreaOrLandmark) emptySet() else dbCategories
    val merged = mergeOverlay(baseHits, overlayQuery, overlayBounds, overlayCats)
    return PoiSearchRanker.rankWithPlan(merged, req.parsed, req.plan, req.userLocation).take(req.limit)
}

internal fun fetchViewportTextHits(
    poiRepository: MultiProvincePoiRepository,
    query: String,
    bounds: GeoBounds
): List<PoiItem> {
    val spatialHits = PoiContributionOverlayHelper.filterPois(
        pois = poiRepository.queryInBounds(bounds, category = null, limit = VIEWPORT_QUERY_SCAN_LIMIT),
        query = query,
        bounds = bounds
    )
    val ftsHits = poiRepository.searchByFts(query, limit = FTS_VIEWPORT_SCAN_LIMIT)
        .filter { bounds.contains(it.point) }
    return (spatialHits + ftsHits).distinctBy(PoiItem::poiKey)
}

private fun fetchAreaAndLandmarkHits(
    poiRepository: MultiProvincePoiRepository,
    parsed: ParsedVietnameseQuery,
    plan: StructuredSearchPlan,
    dbCategories: Set<String>,
    limit: Int
): List<PoiItem> {
    val oversampled = limit * NavigationConfig.QUERY_NLU_AREA_CATEGORY_OVERSAMPLE
    val directQuery = listOf(plan.poiName, plan.street, plan.adminArea)
        .filter(String::isNotBlank)
        .joinToString(" ")
        .ifBlank { parsed.normalizedAscii }
    val directHits = poiRepository.searchByFts(directQuery, oversampled)
    val areaOrStreet = plan.adminArea.ifBlank { plan.street }
    val catAreaHits = if (dbCategories.isNotEmpty() && areaOrStreet.isNotBlank()) {
        poiRepository.searchByCategoryAndArea(dbCategories, areaOrStreet, oversampled)
    } else {
        emptyList()
    }
    return (directHits + catAreaHits).distinctBy(PoiItem::poiKey)
}

private fun fetchProgressiveNearbyHits(
    poiRepository: MultiProvincePoiRepository,
    parsed: ParsedVietnameseQuery,
    dbCategories: Set<String>,
    userLocation: GeoPoint?,
    limit: Int
): Pair<List<PoiItem>, GeoBounds?> {
    if (userLocation != null && dbCategories.isNotEmpty()) {
        val stopCount = maxOf(limit, NavigationConfig.QUERY_NLU_NEARBY_MIN_HITS_STOP)
        val radii = listOf(
            NavigationConfig.QUERY_NLU_NEARBY_RADIUS_STEP_1_METERS,
            NavigationConfig.QUERY_NLU_NEARBY_RADIUS_STEP_2_METERS,
            NavigationConfig.QUERY_NLU_NEARBY_RADIUS_STEP_3_METERS
        )
        var lastBounds: GeoBounds? = null
        var collected: List<PoiItem> = emptyList()
        for (radius in radii) {
            val latDelta = radius / METERS_PER_DEGREE_LAT
            val lonScale = cos(Math.toRadians(userLocation.lat)).coerceAtLeast(MIN_COS_LAT)
            val lonDelta = radius / (METERS_PER_DEGREE_LAT * lonScale)
            val bounds = GeoBounds(
                minLat = userLocation.lat - latDelta,
                maxLat = userLocation.lat + latDelta,
                minLon = userLocation.lon - lonDelta,
                maxLon = userLocation.lon + lonDelta
            )
            lastBounds = bounds
            collected = poiRepository.queryInBoundsByCategories(bounds, dbCategories, stopCount)
            if (collected.size >= stopCount) return collected to bounds
        }
        if (collected.isNotEmpty()) return collected to lastBounds
    }
    val fallbackQuery = dbCategories.firstOrNull() ?: parsed.normalizedAscii
    return poiRepository.searchByFts(fallbackQuery, limit) to null
}

internal fun rankWithAddresses(
    addresses: List<PoiItem>,
    hits: List<PoiItem>,
    query: ParsedVietnameseQuery,
    location: GeoPoint?,
    plan: StructuredSearchPlan?
): List<RankedPoiResult> {
    val ranked = if (plan != null) {
        PoiSearchRanker.rankWithPlan(hits, query, plan, location)
    } else {
        PoiSearchRanker.rank(hits, query, location)
    }
    if (addresses.isEmpty()) return ranked
    val overlays = hits.filter { it.isCommunityOverlay }.associateBy { it.poiKey }
    val resolved = addresses.map { address ->
        overlays[address.poiKey]?.copy(
            confidence = address.confidence,
            nearestHouseNumber = address.nearestHouseNumber
        ) ?: address
    }
    val pins = if (plan != null) {
        PoiSearchRanker.rankWithPlan(resolved, query, plan, location)
    } else {
        PoiSearchRanker.rank(resolved, query, location)
    }.sortedBy {
        if (it.poi.confidence == AddressConfidence.NEARBY_ADDRESS) resolved.indexOf(it.poi) else 0
    }
    val exact = ranked.filter { it.poi.houseNumber.equals(query.houseNumber, ignoreCase = true) }
    val ordered = if (pins.first().poi.confidence == AddressConfidence.EXACT) pins else exact + pins
    return (ordered + ranked).distinctBy { it.poi.poiKey }
}

internal fun buildStructuredParsedQuery(
    rawQuery: String,
    fallback: ParsedVietnameseQuery,
    plan: StructuredSearchPlan
): ParsedVietnameseQuery {
    val house = plan.houseNumber.ifBlank { fallback.houseNumber.orEmpty() }.ifBlank { null }
    val rawStreet = plan.street.ifBlank { fallback.streetQuery }
    val street = VietnameseAddressParser.normalizeStreetKey(rawStreet).ifBlank { fallback.streetQuery }
    val admin = plan.adminArea.ifBlank { fallback.adminFilter.orEmpty() }.ifBlank { null }
    val normalized = listOfNotNull(house, rawStreet.ifBlank { null }, admin).joinToString(" ")
        .ifBlank { fallback.normalizedAscii }
    return ParsedVietnameseQuery(
        rawQuery = rawQuery,
        normalizedAscii = normalized,
        houseNumber = house,
        streetQuery = street,
        adminFilter = admin
    )
}

internal fun parseWithEngine(engine: QueryNluEngine, rawQuery: String): StructuredSearchPlan? {
    val coldStart = !engine.isLoaded
    val startNs = System.nanoTime()
    val plan = try {
        engine.parse(rawQuery)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
    val elapsedMs = (System.nanoTime() - startNs) / NANOS_PER_MILLISECOND
    if (engine !== NoOpQueryNluEngine) {
        logSMapPerf {
            "nlu.parse coldStart=$coldStart intent=${plan?.intent?.wireName ?: "null"} " +
                "fallback=${plan?.fallbackRecommended ?: true} len=${rawQuery.length} ms=$elapsedMs"
        }
    }
    return plan
}
