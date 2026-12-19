package com.smap.feature.settings

import android.content.Context
import com.smap.core.domain.model.GeoPoint
import java.text.Normalizer
import org.json.JSONObject

data class ProvinceBoundary(
    val code: String,
    val name: String,
    val downloadable: Boolean,
    val mergedFrom: List<String>,
    val colorSlot: Int,
    val center: GeoPoint,
    val bounds: List<Double>,
    val polygons: List<List<List<GeoPoint>>>
)

fun ProvinceBoundary.formerNames(): List<String> {
    val currentName = name.withoutAdminPrefix().normalizeProvinceName()
    return mergedFrom.filterNot { it.withoutAdminPrefix().normalizeProvinceName() == currentName }
}

internal fun String.normalizeProvinceName(): String = Normalizer.normalize(this, Normalizer.Form.NFD)
    .replace(ACCENT_MARKS, "")
    .lowercase()
    .replace(UNACCENTED_D, ACCENTED_D)
    .trim()

private fun String.withoutAdminPrefix(): String = removePrefix(PROVINCE_PREFIX)
    .removePrefix(CITY_PREFIX)
    .removePrefix(SHORT_CITY_PREFIX)
    .trim()

private val ACCENT_MARKS = Regex("\\p{Mn}+")
private const val PROVINCE_PREFIX = "Tỉnh "
private const val CITY_PREFIX = "Thành phố "
private const val SHORT_CITY_PREFIX = "TP. "
private const val ACCENTED_D = "đ"
private const val UNACCENTED_D = "d"

internal object ProvinceBoundaryParser {
    fun parse(source: String): List<ProvinceBoundary> {
        val features = JSONObject(source).getJSONArray(KEY_FEATURES)
        return buildList {
            for (index in 0 until features.length()) {
                val feature = features.getJSONObject(index)
                val properties = feature.getJSONObject(KEY_PROPERTIES)
                val type = properties.optString(KEY_FEATURE_TYPE)
                if (type != PROVINCE_TYPE && type != ARCHIPELAGO_TYPE) continue
                val geometry = feature.getJSONObject(KEY_GEOMETRY)
                add(
                    ProvinceBoundary(
                        code = properties.getString(KEY_CODE),
                        name = properties.getString(KEY_NAME),
                        downloadable = type == PROVINCE_TYPE,
                        mergedFrom = properties.getJSONArray(KEY_MERGED_FROM).toStrings(),
                        colorSlot = properties.optInt(KEY_COLOR_SLOT),
                        center = GeoPoint(
                            properties.getDouble(KEY_CENTER_LAT),
                            properties.getDouble(KEY_CENTER_LON)
                        ),
                        bounds = properties.getJSONArray(KEY_BBOX).toDoubles(),
                        polygons = geometry.readPolygons()
                    )
                )
            }
        }
    }

    private fun org.json.JSONArray.toStrings(): List<String> = List(length()) { getString(it) }

    private fun org.json.JSONArray.toDoubles(): List<Double> = List(length()) { getDouble(it) }

    private fun JSONObject.readPolygons(): List<List<List<GeoPoint>>> {
        val coordinates = getJSONArray(KEY_COORDINATES)
        return if (optString(KEY_TYPE) == POLYGON_TYPE) {
            listOf(coordinates.readRings())
        } else {
            List(coordinates.length()) { coordinates.getJSONArray(it).readRings() }
        }
    }

    private fun org.json.JSONArray.readRings(): List<List<GeoPoint>> = List(length()) { ringIndex ->
        val ring = getJSONArray(ringIndex)
        List(ring.length()) { pointIndex ->
            val point = ring.getJSONArray(pointIndex)
            GeoPoint(point.getDouble(LAT_INDEX), point.getDouble(LON_INDEX))
        }
    }

    private const val KEY_FEATURES = "features"
    private const val KEY_PROPERTIES = "properties"
    private const val KEY_FEATURE_TYPE = "feature_type"
    private const val KEY_GEOMETRY = "geometry"
    private const val KEY_CODE = "province_code"
    private const val KEY_NAME = "name"
    private const val KEY_MERGED_FROM = "merged_from"
    private const val KEY_COLOR_SLOT = "color_slot"
    private const val KEY_CENTER_LAT = "center_lat"
    private const val KEY_CENTER_LON = "center_lon"
    private const val KEY_BBOX = "bbox"
    private const val KEY_TYPE = "type"
    private const val KEY_COORDINATES = "coordinates"
    private const val PROVINCE_TYPE = "province"
    private const val ARCHIPELAGO_TYPE = "archipelago"
    private const val POLYGON_TYPE = "Polygon"
    private const val LON_INDEX = 0
    private const val LAT_INDEX = 1
}

fun loadProvinceBoundaries(
    context: Context
): List<ProvinceBoundary> = context.assets.open(ASSET_PROVINCES_2025)
    .bufferedReader().use { ProvinceBoundaryParser.parse(it.readText()) }

internal const val ASSET_PROVINCES_2025 = "boundaries/vietnam_provinces_2025_hdx.geojson"
