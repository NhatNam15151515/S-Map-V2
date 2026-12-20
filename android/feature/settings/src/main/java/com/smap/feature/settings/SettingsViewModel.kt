package com.smap.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.database.datastore.AppThemeMode
import com.smap.core.database.datastore.SpeedAlertTiming
import com.smap.core.database.datastore.UserPreferencesDataStore
import com.smap.core.sync.AuthSyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class OfflinePacks(val base: Int, val overlay: Int)

internal fun ProvinceStorageLayout.inventory(): OfflinePacks {
    val provinces = listInstalledProvinceCodes()
    val baseFiles = provinces.map(::tilesFile) + nationalPoiDbFile()
    val overlayFiles = provinces.map(::overlayDbFile) + nationalOverlayDbFile()
    return OfflinePacks(baseFiles.count { it.isFile }, overlayFiles.count { it.isFile })
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val store: UserPreferencesDataStore,
    private val auth: AuthSyncManager,
    private val layout: ProvinceStorageLayout
) : ViewModel() {
    val preferences = store.preferencesFlow
    internal val session = auth.sessionFlow
    private val inventory = MutableStateFlow(OfflinePacks(0, 0))
    internal val packs = inventory.asStateFlow()

    fun refreshPacks() {
        viewModelScope.launch(Dispatchers.IO) {
            inventory.value = layout.inventory()
        }
    }

    suspend fun login(url: String, token: String): Boolean = auth.signInWithGoogle(url, token).isSuccess

    suspend fun logout() = auth.signOut()

    fun theme(value: AppThemeMode) {
        viewModelScope.launch { store.setThemeMode(value) }
    }

    fun language(value: String) {
        viewModelScope.launch { store.setLocale(value) }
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
}
