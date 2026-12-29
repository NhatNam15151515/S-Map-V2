package com.smap.core.data.poi

import com.smap.core.data.province.MultiProvinceRoutingManager
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max

data class MapPointAddressParts(val alley: String, val street: String)

data class MapPointAddressSuggestions(
    val primaryAlley: String = "",
    val alleyOptions: List<String> = listOf(""),
    val primaryStreet: String = "",
    val streetOptions: List<String> = emptyList()
)

private const val STREET_WITH_ALLEY_PART_COUNT = 3
private const val STANDALONE_ALLEY_PART_COUNT = 2
private val ALLEY_PREFIXES = setOf("hẻm", "hem", "ngõ", "ngo", "ngách", "ngach")
private val SLASH_HOUSE_NUMBER = Regex("^(\\d+[a-zA-Z]?)/.+")

fun splitVietnameseStreet(value: String): MapPointAddressParts {
    val cleaned = value.trim()
    val parts = cleaned.split(Regex("\\s+"), limit = STREET_WITH_ALLEY_PART_COUNT)
    val alleyPrefix = parts.firstOrNull()?.lowercase(Locale.ROOT)
    val isAlley = alleyPrefix in ALLEY_PREFIXES
    return when {
        isAlley && parts.size == STREET_WITH_ALLEY_PART_COUNT ->
            MapPointAddressParts(alley = "${parts[0]} ${parts[1]}", street = parts[2])
        isAlley && parts.size == STANDALONE_ALLEY_PART_COUNT ->
            MapPointAddressParts(alley = "${parts[0]} ${parts[1]}", street = "")
        else -> MapPointAddressParts(alley = "", street = cleaned)
    }
}

private fun extractAlleyFromPoi(poi: PoiItem): String {
    val fromStreet = splitVietnameseStreet(poi.street).alley
    if (fromStreet.isNotBlank()) return fromStreet
    val fromAddress = poi.address.split(',')
        .map(String::trim)
        .firstNotNullOfOrNull { segment ->
            splitVietnameseStreet(segment).alley.takeIf(String::isNotBlank)
        }
    if (!fromAddress.isNullOrBlank()) return fromAddress
    val houseMatch = SLASH_HOUSE_NUMBER.matchEntire(poi.houseNumber.trim())
    return houseMatch?.groupValues?.getOrNull(1)?.let { "Hẻm $it" }.orEmpty()
}

sealed interface ResolvedMapPoint {
    data class ExistingPlace(val poi: PoiItem) : ResolvedMapPoint
    data class DroppedPin(
        val point: GeoPoint,
        val nearbyStreet: String = ""
    ) : ResolvedMapPoint
}

interface MapPointResolver {
    suspend fun suggestStreets(prefix: String, point: GeoPoint? = null, limit: Int = 50): List<String> = emptyList()

    suspend fun suggestAddress(
        point: GeoPoint,
        preferredProvinceCode: String? = null
    ): MapPointAddressSuggestions {
        val parts = suggestStreets(prefix = "", point = point, limit = 5).map(::splitVietnameseStreet)
        val streets = parts.map(MapPointAddressParts::street).filter(String::isNotBlank).distinct()
        val alleys = (listOf("") + parts.map(MapPointAddressParts::alley).filter(String::isNotBlank)).distinct()
        return MapPointAddressSuggestions(
            primaryAlley = parts.firstOrNull { it.alley.isNotBlank() }?.alley.orEmpty(),
            alleyOptions = alleys,
            primaryStreet = streets.firstOrNull().orEmpty(),
            streetOptions = streets
        )
    }

    suspend fun resolve(
        point: GeoPoint,
        renderedHint: MapFeatureHint? = null,
        preferredProvinceCode: String? = null
    ): ResolvedMapPoint

    suspend fun resolveDisplayLabel(
        point: GeoPoint,
        preferredProvinceCode: String? = null
    ): String? {
        val resolved = runCatching { resolve(point, null, preferredProvinceCode) }.getOrNull()
        val fromResolved = when (resolved) {
            is ResolvedMapPoint.ExistingPlace ->
                resolved.poi.name
                    .ifBlank { resolved.poi.address }
                    .ifBlank { resolved.poi.street }
            is ResolvedMapPoint.DroppedPin -> resolved.nearbyStreet
            null -> ""
        }.trim()
        if (fromResolved.isNotBlank()) return fromResolved
        val suggested = runCatching { suggestAddress(point, preferredProvinceCode) }.getOrNull()
        return listOfNotNull(
            suggested?.primaryAlley?.takeIf(String::isNotBlank),
            suggested?.primaryStreet?.takeIf(String::isNotBlank)
        ).joinToString(" ").takeIf(String::isNotBlank)
    }

    suspend fun resolveRoadAddressLabel(
        point: GeoPoint,
        preferredProvinceCode: String? = null
    ): String? {
        val resolved = runCatching { resolve(point, null, preferredProvinceCode) }.getOrNull()
        val fromResolved = when (resolved) {
            is ResolvedMapPoint.ExistingPlace -> formatRoadAddress(resolved.poi)
            is ResolvedMapPoint.DroppedPin -> resolved.nearbyStreet
            null -> ""
        }.trim()
        if (fromResolved.isNotBlank()) return fromResolved
        val suggested = runCatching { suggestAddress(point, preferredProvinceCode) }.getOrNull()
        return listOfNotNull(
            suggested?.primaryAlley?.takeIf(String::isNotBlank),
            suggested?.primaryStreet?.takeIf(String::isNotBlank)
        ).joinToString(" ").takeIf(String::isNotBlank)
    }
}

private fun formatRoadAddress(poi: PoiItem): String {
    val houseAndStreet = listOf(poi.houseNumber.trim(), poi.street.trim())
        .filter(String::isNotBlank)
        .joinToString(" ")
    return houseAndStreet
        .ifBlank { poi.address.trim() }
        .ifBlank { poi.name.trim() }
}

/**
 * Resolves any map tap offline across 3 tiers:
 * 1. Installed SQLite POIs + community overlay + local Room contributions within 55m.
 * 2. Vector tile feature metadata hint when the DB has no matching entry.
 * 3. Dropped pin enriched with nearest road name via GraphHopper `snapToRoad` within 45m.
 */
class OfflineMapPointResolver(
    private val searchService: OfflineSearchService,
    private val routingManager: MultiProvinceRoutingManager
) : MapPointResolver {
    override suspend fun suggestAddress(
        point: GeoPoint,
        preferredProvinceCode: String?
    ): MapPointAddressSuggestions {
        val snappedStreet = runCatching { routingManager.snapToRoadIfLoaded(point, preferredProvinceCode) }
            .getOrNull()
            ?.takeIf { it.distanceMeters <= NavigationConfig.MAP_TAP_ROAD_SNAP_MAX_METERS }
            ?.streetName
            ?.trim()
            ?.takeIf(String::isNotBlank)
        val nearbyPois = runCatching {
            searchService.searchInViewport(
                bounds = boundsAround(point, ADDRESS_SUGGESTION_RADIUS_METERS),
                limit = ADDRESS_SUGGESTION_POI_LIMIT
            )
        }.getOrDefault(emptyList())
        val sortedNearbyPois = nearbyPois
            .map { MapGeometryUtils.haversineMeters(point, it.point) to it }
            .sortedBy { it.first }
            .map { it.second }
        val nearbyStreets = sortedNearbyPois
            .mapNotNull { poi -> poi.street.trim().takeIf(String::isNotBlank) }
        val parts = (listOfNotNull(snappedStreet) + nearbyStreets)
            .map(::splitVietnameseStreet)
        val localStreetOptions = parts.map(MapPointAddressParts::street)
            .filter(String::isNotBlank)
            .distinctBy(String::lowercase)
            .take(NEARBY_STREET_SUGGESTION_LIMIT)
        val fallbackStreetOptions = if (localStreetOptions.isEmpty()) {
            searchService.findStreets("", NEARBY_STREET_SUGGESTION_LIMIT)
                .map(::splitVietnameseStreet)
                .map(MapPointAddressParts::street)
                .filter(String::isNotBlank)
                .distinctBy(String::lowercase)
        } else {
            emptyList()
        }
        val streets = (localStreetOptions + fallbackStreetOptions).take(NEARBY_STREET_SUGGESTION_LIMIT)
        val nearbyAlleys = (
            parts.map(MapPointAddressParts::alley) +
                sortedNearbyPois.map(::extractAlleyFromPoi)
            ).filter(String::isNotBlank)
            .distinctBy(String::lowercase)
            .take(NEARBY_ALLEY_SUGGESTION_LIMIT)
        val snappedParts = snappedStreet?.let(::splitVietnameseStreet)
        val primaryAlley = snappedParts?.alley.orEmpty()
        val closest = parts.firstOrNull { it.street.isNotBlank() }
        return MapPointAddressSuggestions(
            primaryAlley = primaryAlley,
            alleyOptions = listOf("") + nearbyAlleys,
            primaryStreet = closest?.street ?: streets.firstOrNull().orEmpty(),
            streetOptions = streets
        )
    }

    override suspend fun suggestStreets(prefix: String, point: GeoPoint?, limit: Int): List<String> {
        val localStreets = searchService.findStreets(prefix, limit).toMutableList()
        if (prefix.isBlank() && point != null) {
            val nearest = runCatching { routingManager.snapToRoadIfLoaded(point, null) }
                .getOrNull()
                ?.takeIf { it.distanceMeters <= NavigationConfig.MAP_TAP_ROAD_SNAP_MAX_METERS }
                ?.streetName
                ?.trim()
                .orEmpty()
            if (nearest.isNotBlank()) localStreets.add(0, nearest)
        }
        return localStreets.map(::splitVietnameseStreet)
            .map(MapPointAddressParts::street)
            .filter(String::isNotBlank)
            .distinctBy(String::lowercase)
            .take(limit)
    }

    override suspend fun resolve(
        point: GeoPoint,
        renderedHint: MapFeatureHint?,
        preferredProvinceCode: String?
    ): ResolvedMapPoint {
        val dbMatch = findClosestDatabasePoi(point, renderedHint)
        if (dbMatch != null) return ResolvedMapPoint.ExistingPlace(dbMatch)

        if (renderedHint != null &&
            renderedHint.name.isNotBlank() &&
            MapGeometryUtils.haversineMeters(point, renderedHint.point) <=
            NavigationConfig.MAP_TAP_RENDERED_HINT_MAX_METERS
        ) {
            return ResolvedMapPoint.ExistingPlace(buildPoiFromHint(renderedHint))
        }

        val snapped = runCatching {
            routingManager.snapToRoadIfLoaded(point, preferredProvinceCode)
        }.getOrNull()?.takeIf { it.distanceMeters <= NavigationConfig.MAP_TAP_ROAD_SNAP_MAX_METERS }

        val nearbyLabel = snapped?.streetName?.trim().orEmpty().ifBlank {
            val suggested = runCatching { suggestAddress(point, preferredProvinceCode) }.getOrNull()
            listOfNotNull(
                suggested?.primaryAlley?.takeIf(String::isNotBlank),
                suggested?.primaryStreet?.takeIf(String::isNotBlank)
            ).joinToString(" ")
        }

        return ResolvedMapPoint.DroppedPin(
            point = point,
            nearbyStreet = nearbyLabel
        )
    }

    private suspend fun findClosestDatabasePoi(
        point: GeoPoint,
        renderedHint: MapFeatureHint?
    ): PoiItem? {
        val radius = NavigationConfig.MAP_TAP_POI_RADIUS_METERS
        val bounds = boundsAround(point, radius)
        val candidates = runCatching {
            searchService.searchInViewport(
                bounds = bounds,
                category = null,
                limit = NavigationConfig.MAP_TAP_QUERY_LIMIT
            )
        }.getOrDefault(emptyList())
            .filter { MapGeometryUtils.haversineMeters(point, it.point) <= radius }
        if (candidates.isEmpty()) return null

        val hintAscii = renderedHint?.name?.takeIf(String::isNotBlank)
            ?.let(PoiContributionOverlayHelper::stripVietnameseDiacritics)
        if (!hintAscii.isNullOrBlank()) {
            val matchingName = candidates
                .filter { it.nameAscii.equals(hintAscii, ignoreCase = true) }
                .minByOrNull { MapGeometryUtils.haversineMeters(point, it.point) }
            if (matchingName != null) return matchingName
        }
        return candidates.minByOrNull { MapGeometryUtils.haversineMeters(point, it.point) }
    }

    private fun buildPoiFromHint(hint: MapFeatureHint): PoiItem {
        val cleanedName = hint.name.trim()
        val resolvedAddress = hint.address.ifBlank {
            listOf(hint.houseNumber, hint.street)
                .filter(String::isNotBlank)
                .joinToString(" ")
        }
        val key = hint.osmId?.takeIf(String::isNotBlank)?.let { "osm:$it" }
            ?: "map:${formatCoordKey(hint.point)}"
        return PoiItem(
            poiKey = key,
            name = cleanedName,
            nameAscii = PoiContributionOverlayHelper.stripVietnameseDiacritics(cleanedName),
            point = hint.point,
            category = hint.category,
            address = resolvedAddress,
            street = hint.street,
            houseNumber = hint.houseNumber
        )
    }

    private fun boundsAround(point: GeoPoint, radiusMeters: Double): GeoBounds {
        val latDelta = radiusMeters / METERS_PER_LAT_DEGREE
        val cosLat = max(cos(Math.toRadians(point.lat)), MIN_COS_LAT)
        val lonDelta = radiusMeters / (METERS_PER_LAT_DEGREE * cosLat)
        return GeoBounds(
            minLat = point.lat - latDelta,
            maxLat = point.lat + latDelta,
            minLon = point.lon - lonDelta,
            maxLon = point.lon + lonDelta
        )
    }

    private fun formatCoordKey(point: GeoPoint): String = String.format(Locale.US, COORD_FORMAT, point.lat, point.lon)

    private companion object {
        const val METERS_PER_LAT_DEGREE: Double = 111_320.0
        const val MIN_COS_LAT: Double = 1e-6
        const val COORD_FORMAT: String = "%.5f,%.5f"
        const val ADDRESS_SUGGESTION_RADIUS_METERS: Double = 250.0
        const val ADDRESS_SUGGESTION_POI_LIMIT: Int = 100
        const val NEARBY_STREET_SUGGESTION_LIMIT: Int = 10
        const val NEARBY_ALLEY_SUGGESTION_LIMIT: Int = 10
    }
}
