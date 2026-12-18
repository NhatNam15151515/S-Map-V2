package com.smap.core.sync

import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.database.entity.TripEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

interface SyncApiClient {
    suspend fun syncTrips(bearerToken: String, items: List<TripEntity>): Boolean
    suspend fun syncFavorites(bearerToken: String, items: List<FavoritePlaceEntity>): Boolean
    suspend fun syncCustomRoutes(bearerToken: String, items: List<CustomRouteEntity>): Boolean
    suspend fun syncSpeedLimits(bearerToken: String, items: List<SpeedLimitContributionEntity>): Boolean
    suspend fun syncPois(bearerToken: String, items: List<PoiContributionEntity>): Boolean
}

/**
 * OkHttp sync client matching Go Backend `/v1/sync/...` endpoints (strict zero-media JSON payloads).
 */
class OkHttpSyncApiClient(
    private val baseUrl: String,
    private val client: OkHttpClient = OkHttpClient()
) : SyncApiClient {
    override suspend fun syncTrips(bearerToken: String, items: List<TripEntity>): Boolean {
        val arr = JSONArray()
        for (t in items) {
            arr.put(
                JSONObject()
                    .put("client_id", t.clientId)
                    .put("start_time_ms", t.startTimeMs)
                    .put("end_time_ms", t.endTimeMs)
                    .put("distance_meters", t.distanceMeters)
                    .put("duration_seconds", t.durationSeconds)
                    .put("average_speed_kmh", t.averageSpeedKmh)
                    .put("max_speed_kmh", t.maxSpeedKmh)
                    .put("origin_name", t.originName)
                    .put("destination_name", t.destinationName)
            )
        }
        return postJson(ROUTE_SYNC_TRIPS, bearerToken, JSONObject().put("trips", arr))
    }

    override suspend fun syncFavorites(bearerToken: String, items: List<FavoritePlaceEntity>): Boolean {
        val arr = JSONArray()
        for (f in items) {
            arr.put(
                JSONObject()
                    .put("poi_key", f.poiKey)
                    .put("name", f.name)
                    .put("address", f.address)
                    .put("category", f.category)
                    .put("lat", f.lat)
                    .put("lon", f.lon)
            )
        }
        return postJson(ROUTE_SYNC_FAVORITES, bearerToken, JSONObject().put("favorites", arr))
    }

    override suspend fun syncCustomRoutes(bearerToken: String, items: List<CustomRouteEntity>): Boolean {
        val arr = JSONArray()
        for (r in items) {
            arr.put(
                JSONObject()
                    .put("client_id", r.clientId)
                    .put("name", r.name)
                    .put("waypoints_json", r.waypointsJson)
                    .put("distance_meters", r.distanceMeters)
                    .put("duration_seconds", r.durationSeconds)
            )
        }
        return postJson(ROUTE_SYNC_CUSTOM_ROUTES, bearerToken, JSONObject().put("routes", arr))
    }

    override suspend fun syncSpeedLimits(bearerToken: String, items: List<SpeedLimitContributionEntity>): Boolean {
        val arr = JSONArray()
        for (s in items) {
            val obj = JSONObject()
                .put("client_id", s.clientId)
                .put("lat", s.lat)
                .put("lon", s.lon)
                .put("speed_limit_kmh", s.speedLimitKmh)
                .put("source", s.source)
                .put("confidence", s.confidence)
            if (s.headingDeg != null) obj.put("heading_deg", s.headingDeg)
            arr.put(obj)
        }
        return postJson(ROUTE_SYNC_SPEED_LIMITS, bearerToken, JSONObject().put("items", arr))
    }

    override suspend fun syncPois(bearerToken: String, items: List<PoiContributionEntity>): Boolean {
        val arr = JSONArray()
        for (p in items) {
            val obj = JSONObject()
                .put("client_id", p.clientId)
                .put("action_type", p.actionType)
                .put("name", p.name)
                .put("lat", p.lat)
                .put("lon", p.lon)
                .put("category", p.category)
                .put("address", p.address)
                .put("street", p.street)
                .put("house_number", p.houseNumber)
                .put("phone", p.phone)
                .put("opening_hours", p.openingHours)
                .put("note", p.note)
            if (!p.targetPoiKey.isNullOrBlank()) obj.put("target_poi_key", p.targetPoiKey)
            arr.put(obj)
        }
        return postJson(ROUTE_SYNC_POIS, bearerToken, JSONObject().put("items", arr))
    }

    private suspend fun postJson(
        path: String,
        bearerToken: String,
        body: JSONObject
    ): Boolean = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}$path"
        val req = Request.Builder()
            .url(url)
            .header(HEADER_AUTHORIZATION, "Bearer $bearerToken")
            .post(body.toString().toRequestBody(MEDIA_TYPE_JSON))
            .build()
        runCatching {
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    companion object {
        const val ROUTE_SYNC_TRIPS: String = "/v1/sync/trips"
        const val ROUTE_SYNC_FAVORITES: String = "/v1/sync/favorites"
        const val ROUTE_SYNC_CUSTOM_ROUTES: String = "/v1/sync/custom-routes"
        const val ROUTE_SYNC_SPEED_LIMITS: String = "/v1/sync/speed-limits"
        const val ROUTE_SYNC_POIS: String = "/v1/sync/pois"

        private const val HEADER_AUTHORIZATION: String = "Authorization"
        private val MEDIA_TYPE_JSON = "application/json; charset=utf-8".toMediaType()
    }
}
