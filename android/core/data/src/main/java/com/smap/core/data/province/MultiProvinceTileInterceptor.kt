package com.smap.core.data.province

import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * In-process OkHttp interceptor that serves multiplexed offline vector tiles to MapLibre
 * without opening local TCP ports or requiring network access (works in Airplane Mode).
 */
class MultiProvinceTileInterceptor(
    private val tileSource: MultiProvinceTileSource
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.host.equals(MultiProvinceTileSource.VIRTUAL_HOST, ignoreCase = true)) {
            return chain.proceed(request)
        }
        val path = request.url.encodedPath
        return when {
            path == MultiProvinceTileSource.TILEJSON_PATH -> handleTileJson(request)
            path.startsWith(MultiProvinceTileSource.TILES_PATH_PREFIX) -> handleTile(request, path)
            else -> emptyResponse(request, HTTP_NOT_FOUND, "Not Found")
        }
    }

    private fun handleTileJson(request: Request): Response {
        tileSource.syncInstalledArchives()
        val json = tileSource.buildTileJson(request.url.queryParameter(VERSION_QUERY_PARAM))
            ?: return emptyResponse(request, HTTP_NOT_FOUND, "No installed province tiles")
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(HTTP_OK)
            .message("OK")
            .header(CACHE_CONTROL_HEADER, CACHE_CONTROL_NO_STORE)
            .body(json.toResponseBody(JSON_MEDIA_TYPE))
            .build()
    }

    private fun handleTile(request: Request, path: String): Response {
        val match = TILE_PATH_REGEX.matchEntire(path)
        val z = match?.groupValues?.get(ZOOM_GROUP)?.toIntOrNull()
        val x = match?.groupValues?.get(X_GROUP)?.toIntOrNull()
        val y = match?.groupValues?.get(Y_GROUP)?.toIntOrNull()
        val isValid = z != null &&
            x != null &&
            y != null &&
            z in 0..PmTilesCodec.MAX_ZOOM &&
            x.toLong() in 0L until (1L shl z) &&
            y.toLong() in 0L until (1L shl z)
        if (!isValid) {
            return emptyResponse(request, HTTP_NOT_FOUND, "Invalid tile coordinates")
        }
        val bytes = tileSource.getTile(requireNotNull(z), requireNotNull(x), requireNotNull(y))
        return if (bytes != null) {
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(HTTP_OK)
                .message("OK")
                .header(CACHE_CONTROL_HEADER, CACHE_CONTROL_NO_STORE)
                .body(bytes.toResponseBody(MVT_MEDIA_TYPE))
                .build()
        } else {
            emptyResponse(request, HTTP_NO_CONTENT, "No Content")
        }
    }

    // MapLibre's OkHttpCallback drops responses whose body is null, so always attach an empty body.
    private fun emptyResponse(request: Request, code: Int, message: String): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(message)
        .header(CACHE_CONTROL_HEADER, CACHE_CONTROL_NO_STORE)
        .body(ByteArray(0).toResponseBody(null))
        .build()

    companion object {
        private val TILE_PATH_REGEX = Regex("^/tiles/(\\d{1,2})/(\\d+)/(\\d+)\\.mvt$")
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val MVT_MEDIA_TYPE = "application/vnd.mapbox-vector-tile".toMediaType()
        private const val CACHE_CONTROL_HEADER = "Cache-Control"
        private const val CACHE_CONTROL_NO_STORE = "no-store"
        private const val VERSION_QUERY_PARAM = "v"
        private const val HTTP_OK = 200
        private const val HTTP_NO_CONTENT = 204
        private const val HTTP_NOT_FOUND = 404
        private const val ZOOM_GROUP = 1
        private const val X_GROUP = 2
        private const val Y_GROUP = 3
        private const val MAX_REQUESTS_PER_HOST = 20

        fun createHttpClient(tileSource: MultiProvinceTileSource): OkHttpClient = OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = MAX_REQUESTS_PER_HOST })
            .addInterceptor(MultiProvinceTileInterceptor(tileSource))
            .build()
    }
}
