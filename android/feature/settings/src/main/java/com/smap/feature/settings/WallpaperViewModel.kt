package com.smap.feature.settings

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.wallpaper.AppWallpaperRepository
import com.smap.core.data.wallpaper.LocalWallpaper
import com.smap.core.database.datastore.UserPreferencesDataStore
import com.smap.core.database.datastore.setSelectedWallpaperFileName
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WallpaperUiState(
    val items: List<LocalWallpaper> = emptyList(),
    val selectedFileName: String? = null,
    val isImporting: Boolean = false,
    val importError: Boolean = false
)

sealed interface WallpaperDateBadge {
    data object Today : WallpaperDateBadge
    data object Yesterday : WallpaperDateBadge
    data class FormattedDate(val text: String) : WallpaperDateBadge
}

internal fun formatWallpaperDateLabel(
    addedAtMs: Long,
    nowMs: Long,
    locale: Locale,
    zoneId: ZoneId = ZoneId.systemDefault()
): WallpaperDateBadge {
    val itemDate = Instant.ofEpochMilli(addedAtMs).atZone(zoneId).toLocalDate()
    val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
    return when (itemDate) {
        today -> WallpaperDateBadge.Today
        today.minusDays(1) -> WallpaperDateBadge.Yesterday
        else -> {
            val formatter = DateTimeFormatter.ofPattern("d MMM", locale)
            WallpaperDateBadge.FormattedDate(formatter.format(itemDate))
        }
    }
}

@HiltViewModel
class WallpaperViewModel @Inject constructor(
    private val repository: AppWallpaperRepository,
    private val store: UserPreferencesDataStore
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(WallpaperUiState())
    val uiState: StateFlow<WallpaperUiState> = mutableUiState.asStateFlow()

    init {
        viewModelScope.launch {
            store.preferencesFlow.collect { prefs ->
                mutableUiState.update { it.copy(selectedFileName = prefs.selectedWallpaperFileName) }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val items = repository.listWallpapers()
            mutableUiState.update { it.copy(items = items) }
        }
    }

    fun importUri(contentResolver: ContentResolver, uri: Uri) {
        mutableUiState.update { it.copy(isImporting = true, importError = false) }
        viewModelScope.launch {
            val result = repository.importFromStream(
                openStream = { contentResolver.openInputStream(uri) },
                mimeType = contentResolver.getType(uri)
            )
            result.onSuccess { imported ->
                val items = repository.listWallpapers()
                store.setSelectedWallpaperFileName(imported.fileName)
                mutableUiState.update {
                    it.copy(
                        items = items,
                        selectedFileName = imported.fileName,
                        isImporting = false,
                        importError = false
                    )
                }
            }.onFailure {
                mutableUiState.update { it.copy(isImporting = false, importError = true) }
            }
        }
    }

    fun selectWallpaper(fileName: String?) {
        viewModelScope.launch {
            store.setSelectedWallpaperFileName(fileName)
        }
    }

    fun deleteWallpaper(fileName: String) {
        viewModelScope.launch {
            val wasSelected = mutableUiState.value.selectedFileName == fileName
            repository.deleteWallpaper(fileName)
            if (wasSelected) {
                store.setSelectedWallpaperFileName(null)
            }
            val items = repository.listWallpapers()
            mutableUiState.update {
                it.copy(
                    items = items,
                    selectedFileName = if (wasSelected) null else it.selectedFileName
                )
            }
        }
    }

    fun dismissError() {
        mutableUiState.update { it.copy(importError = false) }
    }
}
