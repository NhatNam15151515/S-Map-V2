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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ProvinceDownloadPhase {
    IDLE,
    DOWNLOADING,
    PAUSED,
    VERIFYING,
    INSTALLED,
    FAILED
}

data class ProvinceDownloadState(
    val phase: ProvinceDownloadPhase = ProvinceDownloadPhase.IDLE,
    val progress: DownloadProgress? = null,
    val errorMessage: Int? = null
)

data class ProvinceMapState(
    val boundaries: List<ProvinceBoundary> = emptyList(),
    val manifest: Map<String, RemoteProvincePack> = emptyMap(),
    val installed: Set<String> = emptySet(),
    val selectedCode: String? = null,
    val focusedCode: String? = null,
    val query: String = "",
    val downloads: Map<String, ProvinceDownloadState> = emptyMap(),
    val errorMessage: Int? = null,
    val isLoading: Boolean = true
) {
    val activeDownloadCode: String?
        get() = downloads.entries.firstOrNull { (_, entry) ->
            entry.phase == ProvinceDownloadPhase.DOWNLOADING || entry.phase == ProvinceDownloadPhase.VERIFYING
        }?.key

    fun downloadStateOf(code: String): ProvinceDownloadState {
        val key = code.mapKey()
        val tracked = downloads[key]
        if (tracked != null) return tracked
        return if (key in installed) {
            ProvinceDownloadState(phase = ProvinceDownloadPhase.INSTALLED)
        } else {
            ProvinceDownloadState(phase = ProvinceDownloadPhase.IDLE)
        }
    }
}

@HiltViewModel
@Suppress("TooManyFunctions")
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
    private var activeJob: Job? = null
    private var activeCode: String? = null
    private var activeGeneration: Long = 0L
    private var loadJob: Job? = null

    fun load(retry: Boolean = false) {
        if (loadJob?.isActive == true || (!retry && state.value.manifest.isNotEmpty())) return
        loadJob = viewModelScope.launch {
            state.update { it.copy(isLoading = true, errorMessage = null) }
            val boundaries = runCatching {
                withContext(Dispatchers.IO) { loadProvinceBoundaries(context) }
            }.getOrElse {
                state.update { it.copy(isLoading = false, errorMessage = R.string.province_manifest_error) }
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
        val key = code.mapKey()
        if (key in state.value.installed) {
            clearSelection()
            openRequests.trySend(key.removePrefix(VN_PREFIX))
        }
    }

    fun clearSelection() {
        state.update { it.copy(selectedCode = null) }
    }

    fun download(code: String, resume: Boolean = false) {
        val key = code.mapKey()
        val pack = state.value.manifest[key]
        val basePack = pack?.basePack
        if (pack == null || basePack == null) {
            updateProvinceDownload(key) {
                it.copy(phase = ProvinceDownloadPhase.FAILED, errorMessage = R.string.province_pack_unavailable)
            }
            return
        }
        val currentState = state.value.downloadStateOf(key)
        val occupiesSlot = currentState.phase == ProvinceDownloadPhase.DOWNLOADING ||
            currentState.phase == ProvinceDownloadPhase.VERIFYING
        if (activeCode == key && activeJob?.isActive == true && occupiesSlot) {
            return
        }

        val previousJob = activeJob
        val previousCode = activeCode
        if (previousCode != null && previousCode != key && previousJob?.isActive == true) {
            updateProvinceDownload(previousCode) {
                it.copy(phase = ProvinceDownloadPhase.PAUSED, errorMessage = null)
            }
            previousJob.cancel()
        }

        val generation = ++activeGeneration
        activeCode = key
        updateProvinceDownload(key) { existing ->
            ProvinceDownloadState(
                phase = ProvinceDownloadPhase.DOWNLOADING,
                progress = if (resume) existing.progress else null,
                errorMessage = null
            )
        }

        activeJob = viewModelScope.launch {
            previousJob?.join()
            if (generation != activeGeneration) return@launch
            runInstallJob(key, generation, pack, basePack.url, basePack.sha256)
        }
    }

    fun pause(code: String? = null) {
        val key = (code ?: activeCode)?.mapKey() ?: return
        val current = state.value.downloadStateOf(key)
        if (current.phase != ProvinceDownloadPhase.DOWNLOADING) return
        val jobToStop = if (activeCode == key) {
            activeGeneration++
            activeCode = null
            activeJob.also { activeJob = null }
        } else {
            null
        }
        updateProvinceDownload(key) { it.copy(phase = ProvinceDownloadPhase.PAUSED, errorMessage = null) }
        jobToStop?.cancel()
    }

    fun cancel(code: String) {
        val key = code.mapKey()
        val jobToStop = if (activeCode == key) {
            activeGeneration++
            activeCode = null
            activeJob.also { activeJob = null }
        } else {
            null
        }
        jobToStop?.cancel()
        state.update { current ->
            val updatedMap = current.downloads - key
            current.copy(downloads = updatedMap)
        }
        viewModelScope.launch {
            jobToStop?.join()
            withContext(Dispatchers.IO) {
                manager.cleanupPartialDownload(key.removePrefix(VN_PREFIX))
            }
            state.update { it.copy(installed = installedCodes()) }
        }
    }

    fun remove(code: String) {
        val key = code.mapKey()
        cancel(key)
        viewModelScope.launch(Dispatchers.IO) {
            manager.deleteProvince(key.removePrefix(VN_PREFIX))
            state.update { it.copy(installed = installedCodes()) }
        }
    }

    fun refreshInstalled() {
        state.update { it.copy(installed = installedCodes()) }
    }

    private suspend fun runInstallJob(
        key: String,
        generation: Long,
        pack: RemoteProvincePack,
        baseUrl: String,
        baseSha256: String
    ) {
        try {
            manager.installProvince(
                spec = ProvinceDownloadSpec(
                    provinceCode = key.removePrefix(VN_PREFIX),
                    baseZipUrl = baseUrl,
                    baseZipSha256 = baseSha256,
                    overlayUrl = pack.overlayPack?.url,
                    overlaySha256 = pack.overlayPack?.sha256
                ),
                onProgress = { progress ->
                    if (generation == activeGeneration && activeCode == key) {
                        updateProvinceDownload(key) { it.copy(progress = progress) }
                    }
                },
                onVerifying = {
                    if (generation == activeGeneration && activeCode == key) {
                        updateProvinceDownload(key) { it.copy(phase = ProvinceDownloadPhase.VERIFYING) }
                    }
                }
            )
            if (generation == activeGeneration) {
                activeCode = null
                activeJob = null
                state.update { current ->
                    current.copy(
                        installed = installedCodes(),
                        downloads = current.downloads - key
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (generation == activeGeneration) {
                activeCode = null
                activeJob = null
                updateProvinceDownload(key) {
                    it.copy(phase = ProvinceDownloadPhase.FAILED, errorMessage = R.string.province_download_error)
                }
            }
        }
    }

    private fun updateProvinceDownload(
        key: String,
        transform: (ProvinceDownloadState) -> ProvinceDownloadState
    ) {
        state.update { current ->
            val prev = current.downloadStateOf(key)
            current.copy(downloads = current.downloads + (key to transform(prev)))
        }
    }

    private fun installedCodes(): Set<String> = layout.listInstalledProvinceCodes().map { it.mapKey() }.toSet()

    private companion object {
        const val VN_PREFIX = "VN-"
    }
}

internal fun String.mapKey(): String = "VN-${trim().uppercase().removePrefix("VN-")}"

private fun ProvinceBoundary.searchNames(): List<String> = listOf(name) + mergedFrom
