package com.smap.feature.map

import android.graphics.PointF
import android.graphics.RectF
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

private val NAME_KEYS = listOf("name:vi", "name", "name_vi", "name:en")
private val CATEGORY_KEYS = listOf(
    "category",
    "amenity",
    "tourism",
    "shop",
    "leisure",
    "historic",
    "public_transport",
    "place",
    "class"
)
private val ADDRESS_KEYS = listOf("address", "addr:full")
private val STREET_KEYS = listOf("street", "addr:street")
private val HOUSE_NUMBER_KEYS = listOf("housenumber", "addr:housenumber")
private val ID_KEYS = listOf("osm_id", "id", "@id")

private const val HIGH_CATEGORY_SCORE = 3
private const val LOW_CATEGORY_SCORE = 1
private const val GENERIC_PLACE_CATEGORY = "place"

internal fun queryMapFeatureHint(
    map: MapLibreMap,
    screenPoint: PointF,
    hitRadiusPx: Float,
    fallback: GeoPoint
): MapFeatureHint? {
    val box = RectF(
        screenPoint.x - hitRadiusPx,
        screenPoint.y - hitRadiusPx,
        screenPoint.x + hitRadiusPx,
        screenPoint.y + hitRadiusPx
    )
    val features = runCatching { map.queryRenderedFeatures(box) }.getOrDefault(emptyList())
    val candidates = features.mapNotNull { parseFeatureHint(it, fallback) }
    if (candidates.isEmpty()) return null
    return candidates.sortedWith(
        compareByDescending<MapFeatureHint> { scoreFeatureCategory(it.category) }
            .thenBy { MapGeometryUtils.haversineMeters(fallback, it.point) }
    ).first()
}

private fun parseFeatureHint(feature: Feature, fallback: GeoPoint): MapFeatureHint? {
    val name = feature.firstStringProperty(NAME_KEYS)
    val category = feature.firstStringProperty(CATEGORY_KEYS)
    val address = feature.firstStringProperty(ADDRESS_KEYS)
    val street = feature.firstStringProperty(STREET_KEYS)
    val hasContext = category.isNotEmpty() || address.isNotEmpty() || street.isNotEmpty()
    if (name.isEmpty() || !hasContext) return null

    val osmId = feature.id()?.takeIf(String::isNotBlank)
        ?: feature.firstStringProperty(ID_KEYS).takeIf(String::isNotBlank)
    return MapFeatureHint(
        name = name,
        point = pointFromFeature(feature, fallback),
        category = category,
        address = address,
        street = street,
        houseNumber = feature.firstStringProperty(HOUSE_NUMBER_KEYS),
        osmId = osmId
    )
}

private fun Feature.firstStringProperty(keys: List<String>): String {
    for (key in keys) {
        val raw = getProperty(key)
        val text = raw?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.trim()
        if (!text.isNullOrEmpty()) return text
    }
    return ""
}

private fun pointFromFeature(feature: Feature, fallback: GeoPoint): GeoPoint {
    val geom = feature.geometry() as? Point ?: return fallback
    return GeoPoint(lat = geom.latitude(), lon = geom.longitude())
}

private fun scoreFeatureCategory(category: String): Int {
    val isGeneric = category.isBlank() || category.equals(GENERIC_PLACE_CATEGORY, ignoreCase = true)
    return if (isGeneric) LOW_CATEGORY_SCORE else HIGH_CATEGORY_SCORE
}
