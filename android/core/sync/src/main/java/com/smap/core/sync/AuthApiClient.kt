package com.smap.core.sync

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String,
    val displayName: String
)

interface AuthApiClient {
    suspend fun signInWithGoogle(idToken: String): AuthTokens
    suspend fun refresh(refreshToken: String): AuthTokens
    suspend fun logout(refreshToken: String): Boolean
}

/**
 * OkHttp Auth client for Go Backend `/v1/auth/{google,refresh,logout}` (`#21 [A17]`).
 */
class OkHttpAuthApiClient(
    private val baseUrl: String,
    private val client: OkHttpClient = OkHttpClient()
) : AuthApiClient {
    override suspend fun signInWithGoogle(idToken: String): AuthTokens {
        val body = JSONObject().put("id_token", idToken)
        return parseTokens(postForJson(ROUTE_AUTH_GOOGLE, body))
    }

    override suspend fun refresh(refreshToken: String): AuthTokens {
        val body = JSONObject().put("refresh_token", refreshToken)
        return parseTokens(postForJson(ROUTE_AUTH_REFRESH, body))
    }

    override suspend fun logout(refreshToken: String): Boolean = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}$ROUTE_AUTH_LOGOUT"
        val body = JSONObject().put("refresh_token", refreshToken)
        val req = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(MEDIA_TYPE_JSON))
            .build()
        runCatching {
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    private suspend fun postForJson(path: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val url = "${baseUrl.trimEnd('/')}$path"
        val req = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(MEDIA_TYPE_JSON))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Auth request failed with HTTP ${resp.code} for $path")
            }
            JSONObject(resp.body?.string().orEmpty())
        }
    }

    private fun parseTokens(json: JSONObject): AuthTokens {
        val user = json.optJSONObject("user")
        return AuthTokens(
            accessToken = json.optString("access_token"),
            refreshToken = json.optString("refresh_token"),
            userId = user?.optString("id").orEmpty(),
            email = user?.optString("email").orEmpty(),
            displayName = user?.optString("display_name").orEmpty()
        )
    }

    companion object {
        const val ROUTE_AUTH_GOOGLE: String = "/v1/auth/google"
        const val ROUTE_AUTH_REFRESH: String = "/v1/auth/refresh"
        const val ROUTE_AUTH_LOGOUT: String = "/v1/auth/logout"
        private val MEDIA_TYPE_JSON = "application/json; charset=utf-8".toMediaType()
    }
}
