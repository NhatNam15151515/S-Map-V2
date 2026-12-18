package com.smap.core.sync

import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.database.entity.TripEntity
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class SyncBatchResult(
    val confirmedIds: List<String> = emptyList(),
    val unauthorized: Boolean = false,
    val succeeded: Boolean = false
)

interface SyncApiClient {
    suspend fun syncTrips(bearerToken: String, items: List<TripEntity>): SyncBatchResult
    suspend fun syncFavorites(bearerToken: String, items: List<FavoritePlaceEntity>): SyncBatchResult
    suspend fun syncCustomRoutes(bearerToken: String, items: List<CustomRouteEntity>): SyncBatchResult
    suspend fun syncSpeedLimits(bearerToken: String, items: List<SpeedLimitContributionEntity>): SyncBatchResult
    suspend fun syncPois(bearerToken: String, items: List<PoiContributionEntity>): SyncBatchResult
}

/**
 * OkHttp sync client matching Go Backend `/v1/sync/...` strict JSON contracts (`DisallowUnknownFields`).
 * Parses `synced_client_ids` / `synced_keys` from server responses so only confirmed rows are marked synced.
 */
class OkHttpSyncApiClient(
    private val baseUrl: String,
    private val client: OkHttpClient = OkHttpClient()
) : SyncApiClient {
    override suspend fun syncTrips(bearerToken: String, items: List<TripEntity>): SyncBatchResult {
        val arr = JSONArray()
        for (t in items) {
            val obj = JSONObject()
                .put("client_id", t.clientId)
                .put("origin_name", t.originName)
                .put("destination_name", t.destinationName)
                .put("vehicle_profile", DEFAULT_VEHICLE_PROFILE)
                .put("start_time", formatRfc3339(t.startTimeMs))
                .put("end_time", formatRfc3339(t.endTimeMs))
                .put("duration_ms", t.durationSeconds * MILLIS_PER_SECOND)
                .put("distance_meters", t.distanceMeters)
                .put("avg_speed_kmh", t.averageSpeedKmh)
                .put("top_speed_kmh", t.maxSpeedKmh)
                .put("has_arrived", true)
            parseJsonArrayOrNull(t.polylineJson)?.let { obj.put("polyline", it) }
            parseJsonArrayOrNull(t.legsJson)?.let { obj.put("legs", it) }
            arr.put(obj)
        }
        return postJson(ROUTE_SYNC_TRIPS, bearerToken, JSONObject().put("trips", arr), KEY_SYNCED_CLIENT_IDS)
    }

    override suspend fun syncFavorites(bearerToken: String, items: List<FavoritePlaceEntity>): SyncBatchResult {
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
        return postJson(ROUTE_SYNC_FAVORITES, bearerToken, JSONObject().put("favorites", arr), KEY_SYNCED_KEYS)
    }

    override suspend fun syncCustomRoutes(bearerToken: String, items: List<CustomRouteEntity>): SyncBatchResult {
        val arr = JSONArray()
        for (r in items) {
            val obj = JSONObject()
                .put("client_id", r.clientId)
                .put("name", r.name)
                .put("vehicle_profile", DEFAULT_VEHICLE_PROFILE)
                .put("distance_meters", r.distanceMeters)
                .put("duration_ms", r.durationSeconds * MILLIS_PER_SECOND)
            parseJsonArrayOrNull(r.waypointsJson)?.let { obj.put("waypoints", it) }
            arr.put(obj)
        }
        return postJson(
            ROUTE_SYNC_CUSTOM_ROUTES,
            bearerToken,
            JSONObject().put("custom_routes", arr),
            KEY_SYNCED_CLIENT_IDS
        )
    }

    override suspend fun syncSpeedLimits(
        bearerToken: String,
        items: List<SpeedLimitContributionEntity>
    ): SyncBatchResult {
        val arr = JSONArray()
        for (s in items) {
            val obj = JSONObject()
                .put("client_id", s.clientId)
                .put("lat", s.lat)
                .put("lon", s.lon)
                .put("speed_limit_kmh", s.speedLimitKmh.toDouble())
                .put("source", normalizeSpeedSource(s.source))
                .put("confidence", s.confidence)
                .put("updated_at", formatRfc3339(s.createdAtMs))
            if (s.headingDeg != null) obj.put("heading_deg", s.headingDeg)
            arr.put(obj)
        }
        return postJson(
            ROUTE_SYNC_SPEED_LIMITS,
            bearerToken,
            JSONObject().put("speed_limits", arr),
            KEY_SYNCED_CLIENT_IDS
        )
    }

    override suspend fun syncPois(bearerToken: String, items: List<PoiContributionEntity>): SyncBatchResult {
        val arr = JSONArray()
        for (p in items) {
            val obj = JSONObject()
                .put("client_id", p.clientId)
                .put("action_type", p.actionType.trim().lowercase())
                .put("name", p.name)
                .put("name_ascii", p.nameAscii)
                .put("lat", p.lat)
                .put("lon", p.lon)
                .put("category", p.category)
                .put("address", p.address)
                .put("street", p.street)
                .put("house_number", p.houseNumber)
                .put("phone", p.phone)
                .put("opening_hours", p.openingHours)
                .put("note", p.note)
                .put("updated_at", formatRfc3339(p.updatedAtMs))
            if (!p.targetPoiKey.isNullOrBlank()) obj.put("target_poi_key", p.targetPoiKey)
            arr.put(obj)
        }
        return postJson(ROUTE_SYNC_POIS, bearerToken, JSONObject().put("pois", arr), KEY_SYNCED_CLIENT_IDS)
    }

    private suspend fun postJson(
        path: String,
        bearerToken: String,
        body: JSONObject,
        confirmedArrayKey: String
    ): SyncBatchResult = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}$path"
        val req = Request.Builder()
            .url(url)
            .header(HEADER_AUTHORIZATION, "Bearer $bearerToken")
            .post(body.toString().toRequestBody(MEDIA_TYPE_JSON))
            .build()
        runCatching {
            client.newCall(req).execute().use { resp ->
                when {
                    resp.code == HTTP_UNAUTHORIZED -> SyncBatchResult(unauthorized = true, succeeded = false)
                    !resp.isSuccessful -> SyncBatchResult(succeeded = false)
                    else -> {
                        val confirmed = parseConfirmedIds(resp.body?.string().orEmpty(), confirmedArrayKey)
                        SyncBatchResult(confirmedIds = confirmed, succeeded = true)
                    }
                }
            }
        }.getOrElse { SyncBatchResult(succeeded = false) }
    }

    private fun parseConfirmedIds(responseBody: String, arrayKey: String): List<String> {
        if (responseBody.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONObject(responseBody).optJSONArray(arrayKey) ?: return emptyList()
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val value = arr.optString(i, "")
                    if (value.isNotBlank()) add(value)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun parseJsonArrayOrNull(rawJson: String): JSONArray? {
        if (rawJson.isBlank()) return null
        return runCatching { JSONArray(rawJson) }.getOrNull()
    }

    private fun formatRfc3339(epochMs: Long): String = Instant.ofEpochMilli(epochMs).toString()

    private fun normalizeSpeedSource(raw: String): String = when {
        raw.contains("ai", ignoreCase = true) -> SOURCE_AI_OFFLINE
        else -> SOURCE_USER_MANUAL
    }

    companion object {
        const val ROUTE_SYNC_TRIPS: String = "/v1/sync/trips"
        const val ROUTE_SYNC_FAVORITES: String = "/v1/sync/favorites"
        const val ROUTE_SYNC_CUSTOM_ROUTES: String = "/v1/sync/custom-routes"
        const val ROUTE_SYNC_SPEED_LIMITS: String = "/v1/sync/speed-limits"
        const val ROUTE_SYNC_POIS: String = "/v1/sync/pois"

        private const val KEY_SYNCED_CLIENT_IDS: String = "synced_client_ids"
        private const val KEY_SYNCED_KEYS: String = "synced_keys"
        private const val DEFAULT_VEHICLE_PROFILE: String = "motorcycle"
        private const val SOURCE_USER_MANUAL: String = "user_manual"
        private const val SOURCE_AI_OFFLINE: String = "ai_offline"
        private const val HEADER_AUTHORIZATION: String = "Authorization"
        private const val HTTP_UNAUTHORIZED: Int = 401
        private const val MILLIS_PER_SECOND: Long = 1_000L
        private val MEDIA_TYPE_JSON = "application/json; charset=utf-8".toMediaType()
    }
}
