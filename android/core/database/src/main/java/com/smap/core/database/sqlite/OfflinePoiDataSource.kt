package com.smap.core.database.sqlite

import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.nlu.QueryNluNormalizer
import com.smap.core.domain.poi.ExplorePoiZoomTier
import com.smap.core.domain.poi.ParsedVietnameseQuery
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import java.io.Closeable
import java.io.File

interface OfflinePoiDataSource : Closeable {
    fun isAvailable(): Boolean
    fun addresses(query: ParsedVietnameseQuery): List<PoiItem> = emptyList()
    fun searchByFts(query: String, limit: Int = OfflineSqliteSchema.DEFAULT_SEARCH_LIMIT): List<PoiItem>
    fun searchByCategoryAndArea(
        categories: Set<String>,
        areaQuery: String,
        limit: Int = OfflineSqliteSchema.DEFAULT_SEARCH_LIMIT
    ): List<PoiItem> = emptyList()
    fun queryInBounds(
        bounds: GeoBounds,
        category: String? = null,
        limit: Int = OfflineSqliteSchema.DEFAULT_BOUNDS_LIMIT
    ): List<PoiItem>
    fun queryInBoundsByCategories(
        bounds: GeoBounds,
        categories: Set<String>,
        limit: Int = OfflineSqliteSchema.DEFAULT_BOUNDS_LIMIT
    ): List<PoiItem> = queryInBounds(bounds, categories.firstOrNull(), limit)
    fun queryExploreInBounds(bounds: GeoBounds, tier: ExplorePoiZoomTier): List<PoiItem> {
        if (tier == ExplorePoiZoomTier.HIDDEN) return emptyList()
        return tier.select(queryInBounds(bounds, limit = tier.limit))
    }
    fun getPoiById(poiKey: String): PoiItem?
    fun findStreets(prefix: String, limit: Int = OfflineSqliteSchema.DEFAULT_STREET_LIMIT): List<String>
    fun findHouseNumbers(
        street: String,
        housePrefix: String,
        limit: Int = OfflineSqliteSchema.DEFAULT_STREET_LIMIT
    ): List<PoiItem>
}

class SqliteOfflinePoiDataSource(
    private val executor: SqliteQueryExecutor
) : OfflinePoiDataSource,
    Closeable by executor {
    constructor(dbFile: File) : this(RequerySqliteQueryExecutor(dbFile))

    override fun isAvailable(): Boolean = executor.isAvailable()

    private val columns by lazy {
        executor.query("PRAGMA table_info(pois)") { it.getString(1) }.toSet()
    }

    private val table by lazy {
        if ("ward_id" in columns) "poi_display" else OfflineSqliteSchema.TABLE_POIS
    }

    private val usesDisplayView by lazy {
        table != OfflineSqliteSchema.TABLE_POIS
    }

    private val prominenceExpr by lazy {
        if ("prominence" in columns) "p.prominence" else "0"
    }

    private val projection by lazy {
        val street = if ("street_id" in columns && executor.tableExists("street")) {
            "coalesce(nullif(p.street,''),(SELECT name FROM street WHERE id=p.street_id))"
        } else {
            "p.street"
        }
        val house = if ("house_no" in columns) "coalesce(nullif(p.housenumber,''),p.house_no)" else "p.housenumber"
        val admin = listOf("ward", "district", "province").joinToString {
            if ("ward_id" in columns || it in columns) "p.$it" else "NULL"
        }
        "p.osm_id,p.name,p.name_ascii,p.category,p.lat,p.lon,p.address,$street,$house,$admin,$prominenceExpr"
    }

    private val addressIndex by lazy { AddressIndex(executor) }

    override fun addresses(query: ParsedVietnameseQuery): List<PoiItem> {
        if (!isAvailable() || query.houseNumber == null || !executor.tableExists("address_anchor")) return emptyList()
        return addressIndex.lookup(query) { id ->
            executor.query("SELECT $projection FROM $table p WHERE p.id=?", arrayOf(id.toString()), ::mapPoiRow)
                .firstOrNull()
        }
    }

    override fun searchByFts(query: String, limit: Int): List<PoiItem> {
        val ftsMatch = buildFtsPrefixQuery(query)
        if (!isAvailable() || ftsMatch.isEmpty()) return emptyList()

        val sql = buildTwoTierSelect(
            usesDisplayView = usesDisplayView,
            table = table,
            projection = projection,
            prominenceExpr = prominenceExpr,
            innerFromAndWhere = """
                FROM ${OfflineSqliteSchema.TABLE_POI_FTS} f
                JOIN ${OfflineSqliteSchema.TABLE_POIS} p ON p.id = f.rowid
                WHERE ${OfflineSqliteSchema.TABLE_POI_FTS} MATCH ?
            """.trimIndent()
        )
        return executor.query(sql, arrayOf(ftsMatch, limit.toString()), ::mapPoiRow)
    }

    override fun searchByCategoryAndArea(
        categories: Set<String>,
        areaQuery: String,
        limit: Int
    ): List<PoiItem> {
        val ftsMatch = buildFtsAreaQuery(areaQuery)
        if (!isAvailable() || categories.isEmpty() || ftsMatch.isEmpty()) return emptyList()
        val lowerCats = categories.map { it.lowercase() }
        val placeholders = lowerCats.joinToString(",") { "?" }
        val args = buildList {
            add(ftsMatch)
            addAll(lowerCats)
            add(limit.toString())
        }
        val sql = buildTwoTierSelect(
            usesDisplayView = usesDisplayView,
            table = table,
            projection = projection,
            prominenceExpr = prominenceExpr,
            innerFromAndWhere = """
                FROM ${OfflineSqliteSchema.TABLE_POI_FTS} f
                JOIN ${OfflineSqliteSchema.TABLE_POIS} p ON p.id = f.rowid
                WHERE ${OfflineSqliteSchema.TABLE_POI_FTS} MATCH ?
                  AND LOWER(p.category) IN ($placeholders)
            """.trimIndent()
        )
        return executor.query(sql, args.toTypedArray(), ::mapPoiRow)
    }

    override fun queryInBounds(bounds: GeoBounds, category: String?, limit: Int): List<PoiItem> {
        val categories = if (category.isNullOrBlank()) emptySet() else setOf(category)
        return queryInBoundsByCategories(bounds, categories, limit)
    }

    override fun queryInBoundsByCategories(
        bounds: GeoBounds,
        categories: Set<String>,
        limit: Int
    ): List<PoiItem> {
        if (!isAvailable()) return emptyList()
        val args = mutableListOf(
            bounds.minLat.toString(),
            bounds.maxLat.toString(),
            bounds.minLon.toString(),
            bounds.maxLon.toString()
        )
        val lowerCats = categories.map { it.lowercase() }.filter { it.isNotBlank() }
        val categoryClause = if (lowerCats.isNotEmpty()) {
            args.addAll(lowerCats)
            val placeholders = lowerCats.joinToString(",") { "?" }
            "AND LOWER(p.category) IN ($placeholders)"
        } else {
            ""
        }
        args.add(limit.toString())

        val sql = buildTwoTierSelect(
            usesDisplayView = usesDisplayView,
            table = table,
            projection = projection,
            prominenceExpr = prominenceExpr,
            innerFromAndWhere = """
                $VIEWPORT_FROM_AND_WHERE
                  $categoryClause
            """.trimIndent()
        )
        return executor.query(sql, args.toTypedArray(), ::mapPoiRow)
    }

    override fun queryExploreInBounds(bounds: GeoBounds, tier: ExplorePoiZoomTier): List<PoiItem> {
        if (tier == ExplorePoiZoomTier.HIDDEN || !isAvailable()) return emptyList()
        val exploreTable = ExplorePoiTable(table, projection, prominenceExpr, "sub_category" in columns)
        val query = buildExplorePoiQuery(bounds, tier, exploreTable)
        return executor.query(query.sql, query.args) { row ->
            mapPoiRow(row).copy(category = row.getString(COL_EXPLORE_CATEGORY).orEmpty())
        }
    }

    override fun getPoiById(poiKey: String): PoiItem? {
        if (!isAvailable()) return null
        val sql = """
            SELECT $projection
            FROM $table p
            WHERE osm_id = ?
            LIMIT 1
        """.trimIndent()
        return executor.query(sql, arrayOf(poiKey), ::mapPoiRow).firstOrNull()
    }

    override fun findStreets(prefix: String, limit: Int): List<String> {
        val clean = prefix.trim()
        if (!isAvailable()) return emptyList()
        val sql = """
            SELECT DISTINCT street
            FROM ${OfflineSqliteSchema.TABLE_POIS}
            WHERE street IS NOT NULL AND street != '' AND street LIKE ?
            ORDER BY street ASC
            LIMIT ?
        """.trimIndent()
        return executor.query(sql, arrayOf("$clean%", limit.toString())) { it.getString(0).orEmpty() }
    }

    override fun findHouseNumbers(street: String, housePrefix: String, limit: Int): List<PoiItem> {
        if (!isAvailable()) return emptyList()
        val sql = """
            SELECT $projection
            FROM $table p
            WHERE street = ? AND housenumber LIKE ?
            ORDER BY housenumber ASC
            LIMIT ?
        """.trimIndent()
        return executor.query(sql, arrayOf(street, "$housePrefix%", limit.toString()), ::mapPoiRow)
    }

    companion object {
        private const val COL_OSM_ID: Int = 0
        private const val COL_NAME: Int = 1
        private const val COL_NAME_ASCII: Int = 2
        private const val COL_CATEGORY: Int = 3
        private const val COL_LAT: Int = 4
        private const val COL_LON: Int = 5
        private const val COL_ADDRESS: Int = 6
        private const val COL_STREET: Int = 7
        private const val COL_HOUSE_NUMBER: Int = 8

        private const val COL_WARD = 9
        private const val COL_DISTRICT = 10
        private const val COL_PROVINCE = 11
        private const val COL_PROMINENCE = 12
        private const val COL_EXPLORE_CATEGORY = 13

        private val TOKEN_CLEAN_REGEX = Regex("[^a-z0-9\\s]")

        fun buildFtsPrefixQuery(raw: String): String {
            val ascii = PoiContributionOverlayHelper.stripVietnameseDiacritics(raw)
            val cleaned = TOKEN_CLEAN_REGEX.replace(ascii, " ").trim()
            if (cleaned.isEmpty()) return ""
            return cleaned.split(" ")
                .filter { it.isNotBlank() }
                .joinToString(" ") { "$it*" }
        }

        /**
         * Keeps numeric tokens exact (no trailing `*`) so `"quan 1"` never falsely matches `"Quáº­n 10"`
         * or `"1*"` prefix tokens inside other administrative names.
         */
        fun buildFtsAreaQuery(raw: String): String {
            val canonical = QueryNluNormalizer.canonicalizeAdminText(raw)
            val cleaned = TOKEN_CLEAN_REGEX.replace(canonical, " ").trim()
            if (cleaned.isEmpty()) return ""
            return cleaned.split(" ")
                .filter { it.isNotBlank() }
                .joinToString(" ") { token -> if (token.any(Char::isDigit)) token else "$token*" }
        }

        private fun mapPoiRow(row: SqliteRow): PoiItem = PoiItem(
            poiKey = row.getString(COL_OSM_ID).orEmpty(),
            name = row.getString(COL_NAME).orEmpty(),
            nameAscii = row.getString(COL_NAME_ASCII).orEmpty(),
            category = row.getString(COL_CATEGORY).orEmpty(),
            point = GeoPoint(lat = row.getDouble(COL_LAT), lon = row.getDouble(COL_LON)),
            address = row.getString(COL_ADDRESS).orEmpty(),
            street = row.getString(COL_STREET).orEmpty(),
            houseNumber = row.getString(COL_HOUSE_NUMBER).orEmpty(),
            ward = row.getString(COL_WARD).orEmpty(),
            district = row.getString(COL_DISTRICT).orEmpty(),
            province = row.getString(COL_PROVINCE).orEmpty(),
            prominence = row.getInt(COL_PROMINENCE)
        ).let { item ->
            if (item.poiKey.startsWith("interpolated-address:")) {
                item.copy(confidence = AddressConfidence.INTERPOLATED, isAddressPin = true)
            } else {
                item
            }
        }
    }
}

internal const val VIEWPORT_FROM_AND_WHERE = """
    FROM ${OfflineSqliteSchema.TABLE_POIS} p
    JOIN ${OfflineSqliteSchema.TABLE_POI_RTREE} r ON r.id = p.id
    WHERE r.min_lat >= ? AND r.max_lat <= ?
      AND r.min_lon >= ? AND r.max_lon <= ?
"""

private fun buildTwoTierSelect(
    usesDisplayView: Boolean,
    table: String,
    projection: String,
    prominenceExpr: String,
    innerFromAndWhere: String
): String = if (usesDisplayView) {
    """
    WITH top_ids AS MATERIALIZED (
        SELECT p.id, $prominenceExpr AS prominence
        $innerFromAndWhere
        ORDER BY prominence DESC
        LIMIT ?
    )
    SELECT $projection
    FROM top_ids t
    JOIN $table p ON p.id = t.id
    ORDER BY t.prominence DESC
    """.trimIndent()
} else {
    """
    SELECT $projection
    $innerFromAndWhere
    ORDER BY $prominenceExpr DESC
    LIMIT ?
    """.trimIndent()
}
