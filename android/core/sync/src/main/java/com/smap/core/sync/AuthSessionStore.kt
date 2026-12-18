package com.smap.core.sync

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String,
    val displayName: String,
    val apiBaseUrl: String
)

interface AuthSessionStore {
    val sessionFlow: StateFlow<AuthSession?>
    fun currentSession(): AuthSession?
    fun saveSession(session: AuthSession)
    fun clearSession()
}

/**
 * Shared persistent session store backed by `MODE_PRIVATE` SharedPreferences so both foreground UI
 * and background [SMapSyncWorker] read/refresh the exact same signed-in session across app restarts.
 */
class SharedPrefsAuthSessionStore(
    private val prefs: SharedPreferences
) : AuthSessionStore {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    private val _sessionFlow = MutableStateFlow(readFromPrefs())
    override val sessionFlow: StateFlow<AuthSession?> = _sessionFlow.asStateFlow()

    override fun currentSession(): AuthSession? = readFromPrefs().also { _sessionFlow.value = it }

    override fun saveSession(session: AuthSession) {
        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, session.accessToken)
            .putString(KEY_REFRESH_TOKEN, session.refreshToken)
            .putString(KEY_USER_ID, session.userId)
            .putString(KEY_EMAIL, session.email)
            .putString(KEY_DISPLAY_NAME, session.displayName)
            .putString(KEY_API_BASE_URL, session.apiBaseUrl)
            .commit()
        _sessionFlow.value = session
    }

    override fun clearSession() {
        prefs.edit().clear().commit()
        _sessionFlow.value = null
    }

    private fun readFromPrefs(): AuthSession? {
        val access = prefs.getString(KEY_ACCESS_TOKEN, null).orEmpty()
        val baseUrl = prefs.getString(KEY_API_BASE_URL, null).orEmpty()
        if (access.isBlank() || baseUrl.isBlank()) return null
        return AuthSession(
            accessToken = access,
            refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null).orEmpty(),
            userId = prefs.getString(KEY_USER_ID, null).orEmpty(),
            email = prefs.getString(KEY_EMAIL, null).orEmpty(),
            displayName = prefs.getString(KEY_DISPLAY_NAME, null).orEmpty(),
            apiBaseUrl = baseUrl
        )
    }

    private companion object {
        const val PREFS_NAME: String = "smap_auth_session"
        const val KEY_ACCESS_TOKEN: String = "access_token"
        const val KEY_REFRESH_TOKEN: String = "refresh_token"
        const val KEY_USER_ID: String = "user_id"
        const val KEY_EMAIL: String = "email"
        const val KEY_DISPLAY_NAME: String = "display_name"
        const val KEY_API_BASE_URL: String = "api_base_url"
    }
}
