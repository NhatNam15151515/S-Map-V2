package com.smap.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.download.DownloadProgress
import com.smap.core.data.manifest.MapsManifestApiClient
import com.smap.core.data.manifest.RemoteProvincePack
import com.smap.core.data.province.MultiProvinceMapManager
import com.smap.core.data.province.ProvinceDownloadSpec
import com.smap.core.data.province.ProvinceStorageLayout
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ProvinceDownloadPhase {
    IDLE,
    DOWNLOADING,
    PAUSED,
    ERROR
}

data class ProvinceMapState(
    val boundaries: List<ProvinceBoundary> = emptyList(),
    val manifest: Map<String, RemoteProvincePack> = emptyMap(),
    val installed: Set<String> = emptySet(),
    val selectedCode: String? = null,
    val focusedCode: String? = null,
    val query: String = "",
    val downloadingCode: String? = null,
    val downloadPhase: ProvinceDownloadPhase = ProvinceDownloadPhase.IDLE,
    val progress: DownloadProgress? = null,
    val errorMessage: Int? = null,
    val isLoading: Boolean = true
)

@HiltViewModel
class ProvinceMapViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val manifests: MapsManifestApiClient,
    private val manager: MultiProvinceMapManager,
    private val layout: ProvinceStorageLayout
) : ViewModel() {
    private val openRequests = Channel<String>(Channel.CONFLATED)
    val openProvince = openRequests.receiveAsFlow()
    val mapGate = manager.gateState
    private val state = MutableStateFlow(ProvinceMapState())
    val uiState = state.asStateFlow()
    private var downloadJob: Job? = null
    private var pauseJob: Job? = null
    private var loadJob: Job? = null

    fun load(retry: Boolean = false) {
        if (loadJob?.isActive == true || (!retry && state.value.manifest.isNotEmpty())) return
        loadJob = viewModelScope.launch {
            state.update { it.copy(isLoading = true, errorMessage = null) }
            val boundaries = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    loadProvinceBoundaries(context)
                }
            }.getOrElse {
                state.update {
                    it.copy(isLoading = false, errorMessage = R.string.province_manifest_error)
                }
                return@launch
            }
            state.update { it.copy(boundaries = boundaries, installed = installedCodes()) }
            runCatching { manifests.fetchProvincesManifest() }
                .onSuccess { packs ->
                    val published = publishedProvincePacks(packs, boundaries)
                    state.update {
                        it.copy(
                            manifest = published,
                            isLoading = false,
                            errorMessage = if (published.isEmpty()) R.string.province_manifest_error else null
                        )
                    }
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    state.update { current ->
                        current.copy(isLoading = false, errorMessage = R.string.province_manifest_error)
                    }
                }
        }
    }

    fun search(query: String) {
        val matches = state.value.boundaries.filter { province ->
            province.downloadable &&
                province.searchNames().any {
                    it.normalizeProvinceName().contains(query.normalizeProvinceName())
                }
        }
        state.update {
            val match = matches.singleOrNull().takeIf { query.isNotBlank() }
            it.copy(
                query = query,
                focusedCode = match?.code,
                selectedCode = null
            )
        }
    }

    fun select(code: String, focus: Boolean = false) {
        state.update {
            it.copy(
                query = if (focus) it.query else "",
                selectedCode = code,
                focusedCode = if (focus) code else null
            )
        }
    }

    fun open(code: String) {
        if (code in state.value.installed) {
            clearSelection()
            openRequests.trySend(code.removePrefix("VN-"))
        }
    }

    fun clearSelection() {
        state.update { it.copy(selectedCode = null) }
    }

    fun download(code: String, resume: Boolean = false) {
        if (downloadJob?.isActive == true && pauseJob?.isActive != true) return
        val pack = state.value.manifest[code.mapKey()] ?: run {
            state.update { it.copy(errorMessage = R.string.province_pack_unavailable) }
            return
        }
        val basePack = pack.basePack
        if (basePack == null) {
            state.update { it.copy(errorMessage = R.string.province_pack_unavailable) }
            return
        }
        val priorPause = pauseJob
        downloadJob = viewModelScope.launch {
            priorPause?.join()
            state.update {
                it.copy(
                    downloadingCode = code,
                    downloadPhase = ProvinceDownloadPhase.DOWNLOADING,
                    progress = if (resume) it.progress else null,
                    errorMessage = null
                )
            }
            try {
                manager.installProvince(
                    ProvinceDownloadSpec(
                        provinceCode = code.removePrefix("VN-"),
                        baseZipUrl = basePack.url,
                        baseZipSha256 = basePack.sha256,
                        overlayUrl = pack.overlayPack?.url,
                        overlaySha256 = pack.overlayPack?.sha256
                    )
                ) { progress -> state.update { it.copy(progress = progress) } }
                state.update {
                    it.copy(
                        installed = installedCodes(),
                        downloadingCode = null,
                        downloadPhase = ProvinceDownloadPhase.IDLE,
                        progress = null,
                        errorMessage = null
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.update {
                    it.copy(
                        downloadingCode = null,
                        downloadPhase = ProvinceDownloadPhase.ERROR,
                        errorMessage = R.string.province_download_error
                    )
                }
            }
        }
    }

    fun pause() {
        val job = downloadJob ?: return
        state.update { it.copy(downloadPhase = ProvinceDownloadPhase.PAUSED) }
        pauseJob = viewModelScope.launch {
            job.cancel()
            job.join()
        }
    }

    fun remove(code: String) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            manager.deleteProvince(code.removePrefix("VN-"))
            state.update { it.copy(installed = installedCodes()) }
        }
    }

    fun refreshInstalled() {
        state.update { it.copy(installed = installedCodes()) }
    }

    private fun installedCodes(): Set<String> = layout.listInstalledProvinceCodes().map { it.mapKey() }.toSet()
}

internal fun String.mapKey(): String = "VN-${trim().uppercase().removePrefix("VN-")}"

private fun ProvinceBoundary.searchNames(): List<String> = listOf(name) + mergedFrom
