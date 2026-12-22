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

sealed interface ResolvedMapPoint {
    data class ExistingPlace(val poi: PoiItem) : ResolvedMapPoint
    data class DroppedPin(
        val point: GeoPoint,
        val nearbyStreet: String = ""
    ) : ResolvedMapPoint
}

interface MapPointResolver {
    suspend fun resolve(
        point: GeoPoint,
        renderedHint: MapFeatureHint? = null,
        preferredProvinceCode: String? = null
    ): ResolvedMapPoint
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
    override suspend fun resolve(
        point: GeoPoint,
        renderedHint: MapFeatureHint?,
        preferredProvinceCode: String?
    ): ResolvedMapPoint {
        val dbMatch = findClosestDatabasePoi(point, renderedHint)
        if (dbMatch != null) return ResolvedMapPoint.ExistingPlace(dbMatch)

        if (renderedHint != null && renderedHint.name.isNotBlank()) {
            return ResolvedMapPoint.ExistingPlace(buildPoiFromHint(renderedHint))
        }

        val snapped = runCatching {
            routingManager.snapToRoad(point, preferredProvinceCode)
        }.getOrNull()?.takeIf { it.distanceMeters <= NavigationConfig.MAP_TAP_ROAD_SNAP_MAX_METERS }

        return ResolvedMapPoint.DroppedPin(
            point = point,
            nearbyStreet = snapped?.streetName?.trim().orEmpty()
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
    }
}
