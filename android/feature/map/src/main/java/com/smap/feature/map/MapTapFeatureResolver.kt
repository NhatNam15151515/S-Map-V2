package com.smap.feature.map

import android.graphics.PointF
import android.graphics.RectF
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.MapFeatureHint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.MapPlaceOverlay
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
private val HOUSE_NUMBER_KEYS = listOf("houseNumber", "housenumber", "addr:housenumber")
private val ID_KEYS = listOf("osm_id", "id", "@id")

private const val HIGH_CATEGORY_SCORE = 3
private const val LOW_CATEGORY_SCORE = 1
private const val GENERIC_PLACE_CATEGORY = "place"

internal fun resolveRenderedPin(features: List<Feature>, pois: List<PoiItem>): PoiItem? {
    val keyProps = listOf(POI_KEY_PROPERTY)
    return features.firstNotNullOfOrNull { feature ->
        val key = feature.firstStringProperty(keyProps)
        key.takeIf(String::isNotBlank)?.let { poiKey -> pois.firstOrNull { it.poiKey == poiKey } }
    }
}

internal fun MapLibreMap.queryPoiPin(screenPoint: PointF, layerId: String, pois: List<PoiItem>): PoiItem? {
    if (pois.isEmpty()) return null
    val features = runCatching { queryRenderedFeatures(screenPoint, layerId) }.getOrDefault(emptyList())
    return resolveRenderedPin(features, pois)
}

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
    return resolveMapFeatureHint(fallback) { layerId ->
        runCatching {
            if (layerId == null) map.queryRenderedFeatures(box) else map.queryRenderedFeatures(box, layerId)
        }.getOrDefault(emptyList())
    }
}

internal fun resolveMapFeatureHint(fallback: GeoPoint, query: (String?) -> List<Feature>): MapFeatureHint? {
    val overlay = MapPlaceLayer.entries.firstNotNullOfOrNull { layer ->
        query(layer.id)
            .mapNotNull { parseFeatureHint(it, fallback, isOverlay = true) }
            .minByOrNull { MapGeometryUtils.haversineMeters(fallback, it.point) }
    }
    return overlay ?: bestBaseHint(query(BASE_POI_MAJOR_LAYER_ID), fallback)
        ?: bestBaseHint(query(BASE_POI_LAYER_ID), fallback)
        ?: bestBaseHint(query(null).filterNot { it.hasProperty(POI_KEY_PROPERTY) }, fallback)
}

private fun bestBaseHint(features: List<Feature>, fallback: GeoPoint): MapFeatureHint? {
    val order = compareByDescending<MapFeatureHint> { scoreFeatureCategory(it.category) }
        .thenBy { MapGeometryUtils.haversineMeters(fallback, it.point) }
    return features.asSequence().mapNotNull { parseFeatureHint(it, fallback) }.minWithOrNull(order)
}

private fun parseFeatureHint(feature: Feature, fallback: GeoPoint, isOverlay: Boolean = false): MapFeatureHint? {
    val name = feature.firstStringProperty(NAME_KEYS)
    val category = feature.firstStringProperty(CATEGORY_KEYS)
    val address = feature.firstStringProperty(ADDRESS_KEYS)
    val street = feature.firstStringProperty(STREET_KEYS)
    val houseNumber = feature.firstStringProperty(HOUSE_NUMBER_KEYS)
    val point = pointFromFeature(feature, fallback)
    val poiKey = feature.getProperty(POI_KEY_PROPERTY)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
    val hasContext = category.isNotEmpty() || address.isNotEmpty() || street.isNotEmpty()
    val usable = if (isOverlay) poiKey.isNotBlank() else name.isNotEmpty() && hasContext
    if (!usable) return null

    val osmId = if (isOverlay) {
        poiKey
    } else {
        feature.id()?.takeIf(String::isNotBlank)
            ?: feature.firstStringProperty(ID_KEYS).takeIf(String::isNotBlank)
    }
    val poi = if (isOverlay) {
        PoiItem(
            poiKey = poiKey,
            name = name,
            nameAscii = name,
            point = point,
            category = category,
            address = address,
            street = street,
            houseNumber = houseNumber,
            isAddressPin = category == "address"
        )
    } else {
        null
    }
    return MapFeatureHint(
        name = name,
        point = point,
        category = category,
        address = address,
        street = street,
        houseNumber = houseNumber,
        osmId = osmId,
        mapPlace = poi
    )
}

internal fun MapFeatureHint.withPlaceDetails(places: MapPlaceOverlay): MapFeatureHint {
    val key = mapPlace?.poiKey ?: return this
    val poi = places.savedPlaces.firstOrNull { it.poi.poiKey == key }?.poi
        ?: places.recentPlaces.firstOrNull { it.poiKey == key }
        ?: places.explorePois.firstOrNull { it.poiKey == key }
    return if (poi == null) this else copy(mapPlace = poi)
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
