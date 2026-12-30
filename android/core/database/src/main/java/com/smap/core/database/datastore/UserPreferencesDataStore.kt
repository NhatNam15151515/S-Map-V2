package com.smap.core.database.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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

enum class SeasonalEffectMode {
    NONE,
    SNOW,
    PEACH_BLOSSOM,
    APRICOT_BLOSSOM,
    AURORA_STARS,
    LAVENDER_PETALS
}

enum class AppThemePreset {
    DEFAULT,
    SAKURA,
    AURORA,
    OCEAN,
    LAVENDER,
    SUNSET,
    CHRISTMAS,
    TET,
    MIDNIGHT
}

enum class MapColorSchemeMode {
    AUTO,
    LIGHT,
    DARK
}

data class CachedMapState(
    val lat: Double? = null,
    val lon: Double? = null,
    val zoom: Double? = null,
    val bearing: Double? = null,
    val isDarkMap: Boolean? = null,
    val activeProvinceCode: String? = null
) {
    val hasCamera: Boolean get() = lat != null && lon != null && zoom != null
}

data class UserPreferences(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val locale: String = DEFAULT_LOCALE,
    val speedAlerts: SpeedAlertPreferences = SpeedAlertPreferences(),
    val aiSpeedSignCameraEnabled: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val activeTripSnapshotJson: String? = null,
    val cachedMapState: CachedMapState = CachedMapState(),
    val selectedWallpaperFileName: String? = null,
    val seasonalEffect: SeasonalEffectMode = SeasonalEffectMode.NONE,
    val themePreset: AppThemePreset = AppThemePreset.DEFAULT,
    val mapColorSchemeMode: MapColorSchemeMode = MapColorSchemeMode.AUTO,
    val tintMapWithTheme: Boolean = true
) {
    val speedAlertVoiceEnabled: Boolean get() = speedAlerts.voiceEnabled

    companion object {
        const val DEFAULT_LOCALE: String = "vi"
    }
}

data class SpeedAlertPreferences(
    val voiceEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val flashEnabled: Boolean = true,
    val nearMinutes: Int = SpeedAlertTiming.NEAR_WAIT.defaultValue,
    val initialSeconds: Int = SpeedAlertTiming.INITIAL_WARNING.defaultValue,
    val repeatSeconds: Int = SpeedAlertTiming.OVERSPEED_REPEAT.defaultValue
)

private const val SHORT_ALERT_INTERVAL = 3
private const val STANDARD_ALERT_INTERVAL = 5
private const val LONG_ALERT_INTERVAL = 10
private const val DEFAULT_INITIAL_WARNING_SECONDS = 7
private const val MAX_REPEAT_SECONDS = 15

enum class SpeedAlertTiming(val defaultValue: Int, val options: List<Int>, key: String) {
    NEAR_WAIT(
        STANDARD_ALERT_INTERVAL,
        listOf(1, SHORT_ALERT_INTERVAL, STANDARD_ALERT_INTERVAL, LONG_ALERT_INTERVAL),
        "speed_alert_near_minutes"
    ),
    INITIAL_WARNING(
        DEFAULT_INITIAL_WARNING_SECONDS,
        listOf(SHORT_ALERT_INTERVAL, STANDARD_ALERT_INTERVAL, DEFAULT_INITIAL_WARNING_SECONDS, LONG_ALERT_INTERVAL),
        "speed_alert_initial_seconds"
    ),
    OVERSPEED_REPEAT(
        STANDARD_ALERT_INTERVAL,
        listOf(SHORT_ALERT_INTERVAL, STANDARD_ALERT_INTERVAL, LONG_ALERT_INTERVAL, MAX_REPEAT_SECONDS),
        "speed_alert_repeat_seconds"
    );

    internal val preferenceKey = intPreferencesKey(key)

    internal fun read(prefs: Preferences): Int = prefs[preferenceKey]?.takeIf { it in options } ?: defaultValue
}

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DatabaseSchema.PREFERENCES_FILE_NAME
)

class UserPreferencesDataStore(
    internal val dataStore: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.userPreferencesDataStore)

    val preferencesFlow: Flow<UserPreferences> = dataStore.data.map { prefs ->
        val themeName = prefs[KEY_THEME_MODE] ?: AppThemeMode.SYSTEM.name
        val theme = AppThemeMode.entries.firstOrNull { it.name == themeName } ?: AppThemeMode.SYSTEM
        val seasonalName = prefs[KEY_SEASONAL_EFFECT] ?: SeasonalEffectMode.NONE.name
        val seasonalEffect = SeasonalEffectMode.entries.firstOrNull { it.name == seasonalName }
            ?: SeasonalEffectMode.NONE
        val presetName = prefs[KEY_THEME_PRESET] ?: AppThemePreset.DEFAULT.name
        val themePreset = AppThemePreset.entries.firstOrNull { it.name == presetName }
            ?: AppThemePreset.DEFAULT
        val mapSchemeName = prefs[KEY_MAP_COLOR_SCHEME] ?: MapColorSchemeMode.AUTO.name
        val mapColorSchemeMode = MapColorSchemeMode.entries.firstOrNull { it.name == mapSchemeName }
            ?: MapColorSchemeMode.AUTO
        UserPreferences(
            themeMode = theme,
            locale = prefs[KEY_LOCALE] ?: UserPreferences.DEFAULT_LOCALE,
            speedAlerts = SpeedAlertPreferences(
                voiceEnabled = prefs[KEY_SPEED_ALERT_VOICE] ?: true,
                vibrationEnabled = prefs[KEY_SPEED_ALERT_VIBRATION] ?: true,
                flashEnabled = prefs[KEY_SPEED_ALERT_FLASH] ?: true,
                nearMinutes = SpeedAlertTiming.NEAR_WAIT.read(prefs),
                initialSeconds = SpeedAlertTiming.INITIAL_WARNING.read(prefs),
                repeatSeconds = SpeedAlertTiming.OVERSPEED_REPEAT.read(prefs)
            ),
            aiSpeedSignCameraEnabled = prefs[KEY_AI_SPEED_SIGN_CAMERA] ?: false,
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
            activeTripSnapshotJson = prefs[KEY_ACTIVE_TRIP_SNAPSHOT],
            cachedMapState = CachedMapState(
                lat = prefs[KEY_LAST_MAP_LAT],
                lon = prefs[KEY_LAST_MAP_LON],
                zoom = prefs[KEY_LAST_MAP_ZOOM],
                bearing = prefs[KEY_LAST_MAP_BEARING],
                isDarkMap = prefs[KEY_LAST_MAP_DARK],
                activeProvinceCode = prefs[KEY_LAST_PROVINCE_CODE]
            ),
            selectedWallpaperFileName = prefs[KEY_WALLPAPER_FILE],
            seasonalEffect = seasonalEffect,
            themePreset = themePreset,
            mapColorSchemeMode = mapColorSchemeMode,
            tintMapWithTheme = prefs[KEY_TINT_MAP_WITH_THEME] ?: true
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

    suspend fun setSpeedAlertVibrationEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_SPEED_ALERT_VIBRATION] = enabled }
    }

    suspend fun setSpeedAlertFlashEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_SPEED_ALERT_FLASH] = enabled }
    }

    suspend fun setSpeedAlertTiming(timing: SpeedAlertTiming, value: Int) {
        require(value in timing.options)
        dataStore.edit { it[timing.preferenceKey] = value }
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

    suspend fun setCachedMapState(state: CachedMapState) {
        dataStore.edit { prefs ->
            state.lat?.let { prefs[KEY_LAST_MAP_LAT] = it }
            state.lon?.let { prefs[KEY_LAST_MAP_LON] = it }
            state.zoom?.let { prefs[KEY_LAST_MAP_ZOOM] = it }
            state.bearing?.let { prefs[KEY_LAST_MAP_BEARING] = it }
            state.isDarkMap?.let { prefs[KEY_LAST_MAP_DARK] = it }
            state.activeProvinceCode?.let { prefs[KEY_LAST_PROVINCE_CODE] = it }
        }
    }

    internal companion object {
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_LOCALE = stringPreferencesKey("locale")
        val KEY_SPEED_ALERT_VOICE = booleanPreferencesKey("speed_alert_voice_enabled")
        val KEY_SPEED_ALERT_VIBRATION = booleanPreferencesKey("speed_alert_vibration_enabled")
        val KEY_SPEED_ALERT_FLASH = booleanPreferencesKey("speed_alert_flash_enabled")
        val KEY_AI_SPEED_SIGN_CAMERA = booleanPreferencesKey("ai_speed_sign_camera_enabled")
        val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val KEY_ACTIVE_TRIP_SNAPSHOT = stringPreferencesKey("active_trip_snapshot")
        val KEY_LAST_MAP_LAT = doublePreferencesKey("last_map_lat")
        val KEY_LAST_MAP_LON = doublePreferencesKey("last_map_lon")
        val KEY_LAST_MAP_ZOOM = doublePreferencesKey("last_map_zoom")
        val KEY_LAST_MAP_BEARING = doublePreferencesKey("last_map_bearing")
        val KEY_LAST_MAP_DARK = booleanPreferencesKey("last_map_style_dark")
        val KEY_LAST_PROVINCE_CODE = stringPreferencesKey("last_province_code")
        val KEY_WALLPAPER_FILE = stringPreferencesKey("selected_wallpaper_file")
        val KEY_SEASONAL_EFFECT = stringPreferencesKey("seasonal_effect")
        val KEY_THEME_PRESET = stringPreferencesKey("theme_preset")
        val KEY_MAP_COLOR_SCHEME = stringPreferencesKey("map_color_scheme")
        val KEY_TINT_MAP_WITH_THEME = booleanPreferencesKey("tint_map_with_theme")
    }
}

suspend fun UserPreferencesDataStore.setSelectedWallpaperFileName(fileName: String?) {
    dataStore.edit { prefs ->
        if (fileName.isNullOrBlank()) {
            prefs.remove(UserPreferencesDataStore.KEY_WALLPAPER_FILE)
        } else {
            prefs[UserPreferencesDataStore.KEY_WALLPAPER_FILE] = fileName
        }
    }
}

suspend fun UserPreferencesDataStore.setSeasonalEffect(effect: SeasonalEffectMode) {
    dataStore.edit { it[UserPreferencesDataStore.KEY_SEASONAL_EFFECT] = effect.name }
}

suspend fun UserPreferencesDataStore.setThemePreset(preset: AppThemePreset) {
    dataStore.edit { it[UserPreferencesDataStore.KEY_THEME_PRESET] = preset.name }
}

suspend fun UserPreferencesDataStore.setMapColorSchemeMode(mode: MapColorSchemeMode) {
    dataStore.edit { it[UserPreferencesDataStore.KEY_MAP_COLOR_SCHEME] = mode.name }
}

suspend fun UserPreferencesDataStore.setTintMapWithTheme(enabled: Boolean) {
    dataStore.edit { it[UserPreferencesDataStore.KEY_TINT_MAP_WITH_THEME] = enabled }
}
