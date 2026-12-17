package com.smap.core.database.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.smap.core.database.db.DatabaseSchema
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

data class UserPreferences(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val locale: String = DEFAULT_LOCALE,
    val speedAlertVoiceEnabled: Boolean = true,
    val aiSpeedSignCameraEnabled: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val activeTripSnapshotJson: String? = null
) {
    companion object {
        const val DEFAULT_LOCALE: String = "vi"
    }
}

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DatabaseSchema.PREFERENCES_FILE_NAME
)

class UserPreferencesDataStore(
    private val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.userPreferencesDataStore)

    val preferencesFlow: Flow<UserPreferences> = dataStore.data.map { prefs ->
        val themeName = prefs[KEY_THEME_MODE] ?: AppThemeMode.SYSTEM.name
        val theme = AppThemeMode.entries.firstOrNull { it.name == themeName } ?: AppThemeMode.SYSTEM
        UserPreferences(
            themeMode = theme,
            locale = prefs[KEY_LOCALE] ?: UserPreferences.DEFAULT_LOCALE,
            speedAlertVoiceEnabled = prefs[KEY_SPEED_ALERT_VOICE] ?: true,
            aiSpeedSignCameraEnabled = prefs[KEY_AI_SPEED_SIGN_CAMERA] ?: false,
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
            activeTripSnapshotJson = prefs[KEY_ACTIVE_TRIP_SNAPSHOT]
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        dataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setLocale(locale: String) {
        dataStore.edit { it[KEY_LOCALE] = locale }
    }

    suspend fun setSpeedAlertVoiceEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_SPEED_ALERT_VOICE] = enabled }
    }

    suspend fun setAiSpeedSignCameraEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_AI_SPEED_SIGN_CAMERA] = enabled }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[KEY_ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setActiveTripSnapshot(snapshotJson: String?) {
        dataStore.edit { prefs ->
            if (snapshotJson == null) {
                prefs.remove(KEY_ACTIVE_TRIP_SNAPSHOT)
            } else {
                prefs[KEY_ACTIVE_TRIP_SNAPSHOT] = snapshotJson
            }
        }
    }

    private companion object {
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_LOCALE = stringPreferencesKey("locale")
        val KEY_SPEED_ALERT_VOICE = booleanPreferencesKey("speed_alert_voice_enabled")
        val KEY_AI_SPEED_SIGN_CAMERA = booleanPreferencesKey("ai_speed_sign_camera_enabled")
        val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val KEY_ACTIVE_TRIP_SNAPSHOT = stringPreferencesKey("active_trip_snapshot")
    }
}
