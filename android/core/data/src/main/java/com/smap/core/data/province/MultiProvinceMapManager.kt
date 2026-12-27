package com.smap.core.data.province

import com.smap.core.data.download.AtomicZipExtractor
import com.smap.core.data.download.DownloadProgress
import com.smap.core.data.download.FileDownloader
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class OfflineMapGateState(
    val installedProvinceCodes: Set<String> = emptySet(),
    val hasNationalPack: Boolean = false
) {
    /**
     * Offline map gate: users only need >= 1 installed province (or national pack)
     * to unlock offline search, voice search, routing, and speed alerts.
     */
    val isReady: Boolean
        get() = installedProvinceCodes.isNotEmpty() || hasNationalPack
}

data class ProvinceDownloadSpec(
    val provinceCode: String,
    val baseZipUrl: String,
    val baseZipSha256: String,
    val overlayUrl: String? = null,
    val overlaySha256: String? = null
)

/**
 * Manages downloading, verifying (SHA-256), extracting, and deleting individual
 * 2025 province packs while maintaining the reactive [OfflineMapGateState].
 */
class MultiProvinceMapManager(
    private val layout: ProvinceStorageLayout,
    private val downloader: FileDownloader,
    private val cacheDir: File
) {
    private val _gateState = MutableStateFlow(computeGateState())
    val gateState: StateFlow<OfflineMapGateState> = _gateState.asStateFlow()

    fun refreshState(): OfflineMapGateState {
        val state = computeGateState()
        _gateState.value = state
        return state
    }

    suspend fun installProvince(
        spec: ProvinceDownloadSpec,
        onProgress: (DownloadProgress) -> Unit = {},
        onVerifying: () -> Unit = {}
    ): OfflineMapGateState {
        val normCode = spec.provinceCode.trim().uppercase()
        val zipCache = File(cacheDir, "pack_${normCode.lowercase()}.zip")
        downloader.download(
            url = spec.baseZipUrl,
            destination = zipCache,
            expectedSha256 = spec.baseZipSha256,
            onProgress = onProgress
        )
        onVerifying()
        withContext(Dispatchers.IO) {
            try {
                AtomicZipExtractor.extract(
                    zipCache,
                    layout.provinceDir(normCode),
                    setOf(
                        ProvinceStorageLayout.FILE_TILES,
                        ProvinceStorageLayout.FILE_GRAPH,
                        ProvinceStorageLayout.FILE_POI_DB
                    )
                )
            } finally {
                zipCache.delete()
            }
        }

        if (!spec.overlayUrl.isNullOrBlank()) {
            downloader.download(
                url = spec.overlayUrl,
                destination = layout.overlayDbFile(normCode),
                expectedSha256 = spec.overlaySha256
            )
        }
        return refreshState()
    }

    suspend fun updateProvinceOverlay(
        provinceCode: String,
        overlayUrl: String,
        expectedSha256: String?
    ): File {
        val target = layout.overlayDbFile(provinceCode)
        return downloader.download(
            url = overlayUrl,
            destination = target,
            expectedSha256 = expectedSha256
        )
    }

    fun cleanupPartialDownload(provinceCode: String) {
        val normCode = provinceCode.trim().uppercase()
        val zipCache = File(cacheDir, "pack_${normCode.lowercase()}.zip")
        val zipPart = File(cacheDir, "${zipCache.name}$PART_SUFFIX")
        val overlayFile = layout.overlayDbFile(normCode)
        val overlayPart = File(overlayFile.parentFile, "${overlayFile.name}$PART_SUFFIX")
        val provinceDir = layout.provinceDir(normCode)
        val extractTmp = File(provinceDir.parentFile, "${provinceDir.name}$EXTRACT_TMP_SUFFIX")
        zipCache.delete()
        zipPart.delete()
        overlayPart.delete()
        if (extractTmp.exists()) extractTmp.deleteRecursively()
    }

    fun deleteProvince(provinceCode: String): OfflineMapGateState {
        val dir = layout.provinceDir(provinceCode)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
        return refreshState()
    }

    fun provinceSizeBytes(provinceCode: String): Long {
        val dir = layout.provinceDir(provinceCode)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun computeGateState(): OfflineMapGateState = OfflineMapGateState(
        installedProvinceCodes = layout.listInstalledProvinceCodes(),
        hasNationalPack = layout.nationalPoiDbFile().exists()
    )

    private companion object {
        const val PART_SUFFIX = ".part"
        const val EXTRACT_TMP_SUFFIX = ".extract_tmp"
    }
}
