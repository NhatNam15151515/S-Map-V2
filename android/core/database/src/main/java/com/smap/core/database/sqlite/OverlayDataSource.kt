package com.smap.core.database.sqlite

import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.HazardType
import com.smap.core.domain.model.LaneHint
import com.smap.core.domain.model.LaneHintSource
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.SpeedSource
import com.smap.core.domain.model.TrafficHazard
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import java.io.Closeable
import java.io.File

interface OverlayDataSource : Closeable {
    fun isAvailable(): Boolean
    fun getVersion(): String?
    fun queryHazardsInBounds(bounds: GeoBounds): List<TrafficHazard>
    fun querySpeedSignsInBounds(bounds: GeoBounds): List<SpeedLimitContribution>
    fun queryLaneHintsInBounds(bounds: GeoBounds): List<LaneHint> = emptyList()
    fun queryOverlayPoisInBounds(bounds: GeoBounds): List<PoiItem>
    fun searchOverlayPois(query: String, limit: Int = OfflineSqliteSchema.DEFAULT_SEARCH_LIMIT): List<PoiItem>
}

/**
 * Reads `community_overlay.db` (traffic hazards, speed limit signs, community POIs)
 * with safe backward compatibility when the overlay file is absent on disk.
 */
class SqliteOverlayDataSource(
    private val executor: SqliteQueryExecutor
) : OverlayDataSource {
    constructor(overlayFile: File) : this(RequerySqliteQueryExecutor(overlayFile))

    override fun isAvailable(): Boolean = executor.isAvailable()

    override fun getVersion(): String? {
        if (!isAvailable() || !executor.tableExists(OfflineSqliteSchema.TABLE_OVERLAY_META)) return null
        val sql = "SELECT value FROM ${OfflineSqliteSchema.TABLE_OVERLAY_META} WHERE key = ? LIMIT 1"
        return executor.query(sql, arrayOf(OfflineSqliteSchema.META_KEY_VERSION)) { it.getString(0) }.firstOrNull()
    }

    override fun queryHazardsInBounds(bounds: GeoBounds): List<TrafficHazard> {
        if (!isAvailable() || !executor.tableExists(OfflineSqliteSchema.TABLE_TRAFFIC_HAZARDS)) return emptyList()
        val sql = """
            SELECT h.osm_id, h.hazard_type, h.lat, h.lon, h.max_speed_kmh, h.direction_deg, h.name
            FROM ${OfflineSqliteSchema.TABLE_TRAFFIC_HAZARDS} h
            JOIN ${OfflineSqliteSchema.TABLE_TRAFFIC_HAZARDS_RTREE} r ON r.id = h.id
            WHERE r.min_lat >= ? AND r.max_lat <= ?
              AND r.min_lon >= ? AND r.max_lon <= ?
        """.trimIndent()
        return executor.query(sql, boundsArgs(bounds)) { row ->
            val hazardType = when (row.getString(H_COL_TYPE).orEmpty().lowercase()) {
                "railway_crossing" -> HazardType.RAILWAY_CROSSING
                "sharp_curve" -> HazardType.SHARP_CURVE
                "roundabout" -> HazardType.ROUNDABOUT
                "tunnel" -> HazardType.TUNNEL
                "ferry" -> HazardType.FERRY
                "u_turn" -> HazardType.U_TURN
                else -> HazardType.SPEED_CAMERA
            }
            TrafficHazard(
                id = row.getString(H_COL_OSM_ID).orEmpty(),
                type = hazardType,
                point = GeoPoint(row.getDouble(H_COL_LAT), row.getDouble(H_COL_LON)),
                maxSpeedKmh = if (row.isNull(H_COL_MAX_SPEED)) null else row.getDouble(H_COL_MAX_SPEED).toInt(),
                directionDeg = if (row.isNull(H_COL_DIRECTION)) null else row.getDouble(H_COL_DIRECTION),
                name = row.getString(H_COL_NAME).orEmpty()
            )
        }
    }

    override fun querySpeedSignsInBounds(bounds: GeoBounds): List<SpeedLimitContribution> {
        if (!isAvailable() || !executor.tableExists(OfflineSqliteSchema.TABLE_SPEED_LIMIT_SIGNS)) return emptyList()
        val sql = """
            SELECT s.id, s.lat, s.lon, s.maxspeed_kmh, s.heading_deg, s.source, s.confidence
            FROM ${OfflineSqliteSchema.TABLE_SPEED_LIMIT_SIGNS} s
            JOIN ${OfflineSqliteSchema.TABLE_SPEED_LIMIT_SIGNS_RTREE} r ON r.id = s.id
            WHERE r.min_lat >= ? AND r.max_lat <= ?
              AND r.min_lon >= ? AND r.max_lon <= ?
        """.trimIndent()
        return executor.query(sql, boundsArgs(bounds)) { row ->
            val srcStr = row.getString(S_COL_SOURCE).orEmpty()
            val source = when {
                srcStr.contains("user_manual") -> SpeedSource.USER_MANUAL
                srcStr.contains("ai_offline") -> SpeedSource.AI_OFFLINE
                else -> SpeedSource.OSM
            }
            SpeedLimitContribution(
                id = "overlay:${row.getLong(S_COL_ID)}",
                point = GeoPoint(row.getDouble(S_COL_LAT), row.getDouble(S_COL_LON)),
                speedLimitKmh = row.getInt(S_COL_SPEED),
                headingDeg = if (row.isNull(S_COL_HEADING)) null else row.getDouble(S_COL_HEADING),
                source = source,
                confidence = row.getDouble(S_COL_CONFIDENCE)
            )
        }
    }

    override fun queryLaneHintsInBounds(bounds: GeoBounds): List<LaneHint> {
        if (!isAvailable() || !executor.tableExists(OfflineSqliteSchema.TABLE_LANE_HINTS)) return emptyList()
        val sql = """
            SELECT l.id, l.lat, l.lon, l.bearing_deg, l.is_bridge, l.lanes_spec, l.vehicle_filter, l.road_class
            FROM ${OfflineSqliteSchema.TABLE_LANE_HINTS} l
            JOIN ${OfflineSqliteSchema.TABLE_LANE_HINTS_RTREE} r ON r.id = l.id
            WHERE r.min_lat >= ? AND r.max_lat <= ?
              AND r.min_lon >= ? AND r.max_lon <= ?
        """.trimIndent()
        return executor.query(sql, boundsArgs(bounds)) { row ->
            LaneHint(
                id = "overlay_lane:${row.getLong(L_COL_ID)}",
                point = GeoPoint(row.getDouble(L_COL_LAT), row.getDouble(L_COL_LON)),
                headingDeg = if (row.isNull(L_COL_BEARING)) null else row.getDouble(L_COL_BEARING),
                isBridge = row.getInt(L_COL_IS_BRIDGE) != 0,
                lanesSpec = row.getString(L_COL_SPEC).orEmpty(),
                vehicleFilter = row.getString(L_COL_VEHICLE).orEmpty(),
                roadClass = row.getString(L_COL_ROAD_CLASS).orEmpty(),
                source = LaneHintSource.OSM,
                isLocal = false
            )
        }
    }

    override fun queryOverlayPoisInBounds(bounds: GeoBounds): List<PoiItem> {
        if (!isAvailable() || !executor.tableExists(OfflineSqliteSchema.TABLE_OVERLAY_POIS)) return emptyList()
        val sql = """
            SELECT p.osm_id, p.name, p.name_ascii, p.category, p.lat, p.lon,
                   p.address, p.street, p.housenumber
            FROM ${OfflineSqliteSchema.TABLE_OVERLAY_POIS} p
            JOIN ${OfflineSqliteSchema.TABLE_OVERLAY_POIS_RTREE} r ON r.id = p.id
            WHERE r.min_lat >= ? AND r.max_lat <= ?
              AND r.min_lon >= ? AND r.max_lon <= ?
        """.trimIndent()
        return executor.query(sql, boundsArgs(bounds), ::mapOverlayPoi)
    }

    override fun searchOverlayPois(query: String, limit: Int): List<PoiItem> {
        val ascii = PoiContributionOverlayHelper.stripVietnameseDiacritics(query)
        if (!isAvailable() || ascii.isEmpty() || !executor.tableExists(OfflineSqliteSchema.TABLE_OVERLAY_POIS)) {
            return emptyList()
        }
        val sql = """
            SELECT osm_id, name, name_ascii, category, lat, lon, address, street, housenumber
            FROM ${OfflineSqliteSchema.TABLE_OVERLAY_POIS}
            WHERE name_ascii LIKE ?
            ORDER BY prominence DESC
            LIMIT ?
        """.trimIndent()
        return executor.query(sql, arrayOf("%$ascii%", limit.toString()), ::mapOverlayPoi)
    }

    override fun close() {
        executor.close()
    }

    private companion object {
        const val H_COL_OSM_ID: Int = 0
        const val H_COL_TYPE: Int = 1
        const val H_COL_LAT: Int = 2
        const val H_COL_LON: Int = 3
        const val H_COL_MAX_SPEED: Int = 4
        const val H_COL_DIRECTION: Int = 5
        const val H_COL_NAME: Int = 6

        const val S_COL_ID: Int = 0
        const val S_COL_LAT: Int = 1
        const val S_COL_LON: Int = 2
        const val S_COL_SPEED: Int = 3
        const val S_COL_HEADING: Int = 4
        const val S_COL_SOURCE: Int = 5
        const val S_COL_CONFIDENCE: Int = 6

        const val L_COL_ID: Int = 0
        const val L_COL_LAT: Int = 1
        const val L_COL_LON: Int = 2
        const val L_COL_BEARING: Int = 3
        const val L_COL_IS_BRIDGE: Int = 4
        const val L_COL_SPEC: Int = 5
        const val L_COL_VEHICLE: Int = 6
        const val L_COL_ROAD_CLASS: Int = 7

        const val P_COL_OSM_ID: Int = 0
        const val P_COL_NAME: Int = 1
        const val P_COL_NAME_ASCII: Int = 2
        const val P_COL_CATEGORY: Int = 3
        const val P_COL_LAT: Int = 4
        const val P_COL_LON: Int = 5
        const val P_COL_ADDRESS: Int = 6
        const val P_COL_STREET: Int = 7
        const val P_COL_HOUSE_NUMBER: Int = 8

        fun mapOverlayPoi(row: SqliteRow): PoiItem = PoiItem(
            poiKey = row.getString(P_COL_OSM_ID).orEmpty(),
            name = row.getString(P_COL_NAME).orEmpty(),
            nameAscii = row.getString(P_COL_NAME_ASCII).orEmpty(),
            category = row.getString(P_COL_CATEGORY).orEmpty(),
            point = GeoPoint(row.getDouble(P_COL_LAT), row.getDouble(P_COL_LON)),
            address = row.getString(P_COL_ADDRESS).orEmpty(),
            street = row.getString(P_COL_STREET).orEmpty(),
            houseNumber = row.getString(P_COL_HOUSE_NUMBER).orEmpty(),
            isCommunityOverlay = true
        )
    }
}

private fun boundsArgs(bounds: GeoBounds): Array<String> = arrayOf(
    bounds.minLat.toString(),
    bounds.maxLat.toString(),
    bounds.minLon.toString(),
    bounds.maxLon.toString()
)
