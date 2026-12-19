package com.smap.feature.routing

import com.smap.core.database.dao.CustomRouteDao
import com.smap.core.database.entity.CustomRouteEntity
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
    val labels: Map<GeoPoint, String> = emptyMap()
)

class RouteStorage @Inject constructor(private val dao: CustomRouteDao) {
    val routes = dao.observeAll().map { rows ->
        rows.map { row ->
            val labels = mutableMapOf<GeoPoint, String>()
            val points = runCatching { decode(row.waypointsJson, labels) }.getOrDefault(emptyList())
            SavedRoute(row.clientId, row.name, points, row.createdAtMs, labels)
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
        val data = JSONArray()
        points.forEach { data.put(JSONObject().put("lat", it.lat).put("lon", it.lon).put("label", labels[it])) }
        val entity = CustomRouteEntity(
            clientId = id,
            name = name,
            waypointsJson = data.toString(),
            distanceMeters = route?.distanceMeters ?: MapGeometryUtils.polylineLengthMeters(points),
            durationSeconds = route?.durationSeconds?.toLong() ?: 0L,
            createdAtMs = previous?.created ?: now,
            updatedAtMs = now
        )
        dao.upsert(entity)
        return SavedRoute(id, name, points, entity.createdAtMs, labels)
    }

    suspend fun delete(id: String) = dao.deleteById(id)

    private fun decode(json: String, labels: MutableMap<GeoPoint, String>): List<GeoPoint> {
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
