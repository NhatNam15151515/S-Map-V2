package com.smap.core.data.manifest

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class RemotePackInfo(
    val version: String,
    val sizeBytes: Long,
    val sha256: String,
    val url: String
)

data class RemoteProvincePack(
    val code: String,
    val name: String,
    val region: String,
    val colorSlot: Int,
    val mergedFrom: List<String>,
    val bbox: List<Double>,
    val basePack: RemotePackInfo?,
    val overlayPack: RemotePackInfo?
)

data class RemoteNationalManifest(
    val schemaVersion: Int,
    val updatedAt: String,
    val basePack: RemotePackInfo?,
    val overlayPack: RemotePackInfo?
)

interface MapsManifestApiClient {
    suspend fun fetchNationalManifest(): RemoteNationalManifest
    suspend fun fetchProvincesManifest(): List<RemoteProvincePack>
    suspend fun fetchProvinceByCode(code: String): RemoteProvincePack
}

/**
 * OkHttp client for Go Backend `/v1/maps/manifest` and `/v1/maps/provinces` endpoints.
 */
class OkHttpMapsManifestApiClient(
    private val baseUrl: String,
    private val client: OkHttpClient = OkHttpClient(),
    private val provinceManifestUrl: String = ""
) : MapsManifestApiClient {
    override suspend fun fetchNationalManifest(): RemoteNationalManifest {
        val json = getJson(ROUTE_MANIFEST)
        return RemoteNationalManifest(
            schemaVersion = json.optInt("schema_version", 1),
            updatedAt = json.optString("updated_at"),
            basePack = json.optJSONObject("base_pack")?.let(::parsePackInfo),
            overlayPack = json.optJSONObject("overlay_pack")?.let(::parsePackInfo)
        )
    }

    override suspend fun fetchProvincesManifest(): List<RemoteProvincePack> {
        val json = getJson(ROUTE_PROVINCES, provinceManifestUrl)
        val arr = json.getJSONArray("provinces")
        return List(arr.length()) { idx -> parseProvince(arr.getJSONObject(idx)) }
    }

    override suspend fun fetchProvinceByCode(code: String): RemoteProvincePack {
        if (provinceManifestUrl.isNotBlank()) {
            return fetchProvincesManifest().firstOrNull { it.code.equals(code.trim(), ignoreCase = true) }
                ?: throw IOException("Unknown province code")
        }
        val json = getJson("$ROUTE_PROVINCES/${code.trim()}")
        return parseProvince(json)
    }

    private suspend fun getJson(path: String, directUrl: String = ""): JSONObject = withContext(Dispatchers.IO) {
        val url = directUrl.trim().ifEmpty { "${baseUrl.trimEnd('/')}$path" }
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Manifest request failed with HTTP ${resp.code} for $path")
            }
            val body = resp.body?.string().orEmpty()
            JSONObject(body)
        }
    }

    private fun parsePackInfo(obj: JSONObject): RemotePackInfo = RemotePackInfo(
        version = obj.optString("version"),
        sizeBytes = obj.optLong("size_bytes", 0L),
        sha256 = obj.optString("sha256"),
        url = obj.optString("url")
    )

    private fun parseProvince(obj: JSONObject): RemoteProvincePack {
        val mergedArr = obj.optJSONArray("merged_from") ?: JSONArray()
        val mergedFrom = List(mergedArr.length()) { idx -> mergedArr.optString(idx) }
        val bboxArr = obj.optJSONArray("bbox") ?: JSONArray()
        val bbox = List(bboxArr.length()) { idx -> bboxArr.optDouble(idx) }
        return RemoteProvincePack(
            code = obj.optString("code"),
            name = obj.optString("name"),
            region = obj.optString("region"),
            colorSlot = obj.optInt("color_slot", 0),
            mergedFrom = mergedFrom,
            bbox = bbox,
            basePack = obj.optJSONObject("base_pack")?.let(::parsePackInfo),
            overlayPack = obj.optJSONObject("overlay_pack")?.let(::parsePackInfo)
        )
    }

    companion object {
        const val ROUTE_MANIFEST: String = "/v1/maps/manifest"
        const val ROUTE_PROVINCES: String = "/v1/maps/provinces"
        const val ASSET_PROVINCES_GEOJSON: String = "boundaries/vietnam_provinces_2025.geojson"
    }
}
