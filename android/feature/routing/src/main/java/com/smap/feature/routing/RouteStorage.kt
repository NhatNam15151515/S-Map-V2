package com.smap.feature.routing

import com.smap.core.database.dao.CustomRouteDao
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.domain.geometry.CompactRouteCodec
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.routing.CalculatedRoute
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

data class SavedRoute(
    val id: String,
    val name: String,
    val points: List<GeoPoint>,
    val created: Long,
    val labels: Map<GeoPoint, String> = emptyMap(),
    val distanceMeters: Double = 0.0,
    val durationSeconds: Long = 0L,
    val searchKeywords: String = "",
    val syncStatus: String = DatabaseSchema.SYNC_STATUS_PENDING
) {
    val startLabel: String
        get() = points.firstOrNull()?.let { labels[it] }.orEmpty()

    val endLabel: String
        get() = points.lastOrNull()?.let { labels[it] }.orEmpty()

    val isSynced: Boolean
        get() = syncStatus == DatabaseSchema.SYNC_STATUS_SYNCED
}

class RouteStorage @Inject constructor(private val dao: CustomRouteDao) {
    val routes = dao.observeAll().map { rows ->
        rows.map { row ->
            val labels = mutableMapOf<GeoPoint, String>()
            val jsonPoints = runCatching { decodeLegacyJson(row.waypointsJson, labels) }.getOrDefault(emptyList())
            val points = if (row.geometryBlob.isNotEmpty()) {
                runCatching { CompactRouteCodec.decode(row.geometryBlob) }.getOrDefault(jsonPoints)
            } else {
                jsonPoints
            }
            SavedRoute(
                id = row.clientId,
                name = row.name,
                points = points,
                created = row.createdAtMs,
                labels = labels,
                distanceMeters = row.distanceMeters,
                durationSeconds = row.durationSeconds,
                searchKeywords = row.searchKeywords,
                syncStatus = row.syncStatus
            )
        }
    }

    suspend fun save(
        name: String,
        points: List<GeoPoint>,
        route: CalculatedRoute?,
        previous: SavedRoute?,
        labels: Map<GeoPoint, String> = emptyMap()
    ): SavedRoute {
        val now = System.currentTimeMillis()
        val id = previous?.id ?: UUID.randomUUID().toString()
        val compactBlob = CompactRouteCodec.encode(points)
        val keywords = buildSearchKeywords(name, points, labels)
        val data = JSONArray()
        points.forEach { data.put(JSONObject().put("lat", it.lat).put("lon", it.lon).put("label", labels[it])) }
        val dist = route?.distanceMeters ?: MapGeometryUtils.polylineLengthMeters(points)
        val dur = route?.durationSeconds?.toLong() ?: 0L
        val entity = CustomRouteEntity(
            clientId = id,
            name = name,
            waypointsJson = data.toString(),
            distanceMeters = dist,
            durationSeconds = dur,
            createdAtMs = previous?.created ?: now,
            updatedAtMs = now,
            isSynced = false,
            geometryBlob = compactBlob,
            searchKeywords = keywords,
            syncStatus = DatabaseSchema.SYNC_STATUS_PENDING
        )
        dao.upsert(entity)
        return SavedRoute(
            id = id,
            name = name,
            points = points,
            created = entity.createdAtMs,
            labels = labels,
            distanceMeters = dist,
            durationSeconds = dur,
            searchKeywords = keywords,
            syncStatus = DatabaseSchema.SYNC_STATUS_PENDING
        )
    }

    suspend fun rename(id: String, newName: String) {
        val cleaned = newName.trim()
        if (cleaned.isEmpty()) return
        dao.rename(id, cleaned, System.currentTimeMillis())
    }

    suspend fun delete(id: String) = dao.markDeletedPending(id, System.currentTimeMillis())

    private fun buildSearchKeywords(
        name: String,
        points: List<GeoPoint>,
        labels: Map<GeoPoint, String>
    ): String = (listOf(name) + points.mapNotNull(labels::get))
        .map(String::trim)
        .filter(String::isNotBlank)
        .distinct()
        .joinToString(" · ")

    private fun decodeLegacyJson(json: String, labels: MutableMap<GeoPoint, String>): List<GeoPoint> {
        if (json.isBlank()) return emptyList()
        val array = JSONArray(json)
        return List(array.length()) { index ->
            val obj = array.getJSONObject(index)
            GeoPoint(obj.getDouble("lat"), obj.getDouble("lon")).also {
                require(it.lat in -LAT_LIMIT..LAT_LIMIT && it.lon in -LON_LIMIT..LON_LIMIT)
                val label = obj.optString("label")
                if (label.isNotBlank()) labels[it] = label
            }
        }
    }
}

private const val LAT_LIMIT = 90.0
private const val LON_LIMIT = 180.0
