package com.smap.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.database.datastore.AppThemeMode
import com.smap.core.database.datastore.AppThemePreset
import com.smap.core.database.datastore.MapColorSchemeMode
import com.smap.core.database.datastore.SeasonalEffectMode
import com.smap.core.database.datastore.SpeedAlertTiming
import com.smap.core.database.datastore.UserPreferencesDataStore
import com.smap.core.database.datastore.setMapColorSchemeMode
import com.smap.core.database.datastore.setSeasonalEffect
import com.smap.core.database.datastore.setThemePreset
import com.smap.core.database.datastore.setTintMapWithTheme
import com.smap.core.sync.AuthSession
import com.smap.core.sync.AuthSyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class OfflinePacks(val base: Int, val overlay: Int)

internal fun ProvinceStorageLayout.inventory(): OfflinePacks {
    val provinces = listInstalledProvinceCodes()
    val baseFiles = provinces.map(::tilesFile) + nationalPoiDbFile()
    val overlayFiles = provinces.map(::overlayDbFile) + nationalOverlayDbFile()
    return OfflinePacks(baseFiles.count { it.isFile }, overlayFiles.count { it.isFile })
}

internal fun resolveAccountProfile(
    firebase: AccountProfile?,
    synced: AuthSession?
): AccountProfile? = firebase ?: synced?.let {
    AccountProfile(uid = it.userId, email = it.email, displayName = it.displayName)
}

internal fun isConfiguredApiUrl(url: String): Boolean = url.isNotBlank() &&
    !url.contains("example.invalid", ignoreCase = true)

@HiltViewModel
@Suppress("TooManyFunctions")
class SettingsViewModel @Inject constructor(
    private val store: UserPreferencesDataStore,
    private val auth: AuthSyncManager,
    private val firebaseAuth: FirebaseAuthGateway,
    private val layout: ProvinceStorageLayout
) : ViewModel() {
    val preferences = store.preferencesFlow
    internal val session: StateFlow<AccountProfile?> = combine(
        firebaseAuth.accountFlow,
        auth.sessionFlow,
        ::resolveAccountProfile
    ).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(SESSION_STOP_TIMEOUT_MS),
        initialValue = resolveAccountProfile(firebaseAuth.accountFlow.value, auth.sessionFlow.value)
    )
    private val inventory = MutableStateFlow(OfflinePacks(0, 0))
    internal val packs = inventory.asStateFlow()

    fun refreshPacks() {
        viewModelScope.launch(Dispatchers.IO) {
            inventory.value = layout.inventory()
        }
    }

    suspend fun login(url: String, token: String): Boolean {
        val firebaseResult = firebaseAuth.signInWithGoogleIdToken(token)
        if (isConfiguredApiUrl(url)) {
            auth.signInWithGoogle(url, token)
        } else if (firebaseResult.isSuccess) {
            auth.enqueueBackgroundSync()
        }
        return firebaseResult.isSuccess
    }

    suspend fun logout() {
        firebaseAuth.signOut()
        auth.signOut()
    }

    private companion object {
        const val SESSION_STOP_TIMEOUT_MS = 5_000L
    }

    fun theme(value: AppThemeMode) {
        viewModelScope.launch { store.setThemeMode(value) }
    }

    fun language(value: String) {
        viewModelScope.launch { store.setLocale(value) }
    }

    fun seasonalEffect(value: SeasonalEffectMode) {
        viewModelScope.launch { store.setSeasonalEffect(value) }
    }

    fun themePreset(value: AppThemePreset) {
        viewModelScope.launch { store.setThemePreset(value) }
    }

    fun mapColorSchemeMode(value: MapColorSchemeMode) {
        viewModelScope.launch { store.setMapColorSchemeMode(value) }
    }

    fun tintMapWithTheme(enabled: Boolean) {
        viewModelScope.launch { store.setTintMapWithTheme(enabled) }
    }

    fun alerts(value: Boolean) {
        viewModelScope.launch { store.setSpeedAlertVoiceEnabled(value) }
    }

    fun alertVibration(value: Boolean) {
        viewModelScope.launch { store.setSpeedAlertVibrationEnabled(value) }
    }

    fun alertFlash(value: Boolean) {
        viewModelScope.launch { store.setSpeedAlertFlashEnabled(value) }
    }

    fun alertTiming(timing: SpeedAlertTiming, value: Int) {
        viewModelScope.launch { store.setSpeedAlertTiming(timing, value) }
    }

    fun camera(value: Boolean) {
        viewModelScope.launch { store.setAiSpeedSignCameraEnabled(value) }
    }

    fun completeOnboarding() {
        viewModelScope.launch { store.setOnboardingCompleted(true) }
    }

    fun cacheMapState(state: com.smap.core.database.datastore.CachedMapState) {
        viewModelScope.launch { store.setCachedMapState(state) }
    }
}
