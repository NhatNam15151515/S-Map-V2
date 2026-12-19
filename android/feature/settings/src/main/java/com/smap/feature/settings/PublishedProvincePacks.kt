package com.smap.feature.settings

import com.smap.core.data.manifest.RemotePackInfo
import com.smap.core.data.manifest.RemoteProvincePack
import java.net.URI

internal fun publishedProvincePacks(
    packs: List<RemoteProvincePack>,
    boundaries: List<ProvinceBoundary>
): Map<String, RemoteProvincePack> {
    val provinceCodes = boundaries.filter(ProvinceBoundary::downloadable).map { it.code }.toSet()
    return packs.mapNotNull { pack ->
        val code = pack.code.mapKey()
        val base = pack.basePack?.takeIf(RemotePackInfo::isPublished)
        if (code !in provinceCodes || base == null) return@mapNotNull null
        code to pack.copy(
            code = code,
            basePack = base,
            overlayPack = pack.overlayPack?.takeIf(RemotePackInfo::isPublished)
        )
    }.toMap()
}

private fun RemotePackInfo.isPublished(): Boolean {
    val hasMetadata = version.isNotBlank() && sizeBytes > 0 && SHA256_HEX.matches(sha256)
    return hasMetadata && url.isDownloadUrl()
}

private fun String.isDownloadUrl(): Boolean = runCatching {
    val uri = URI(this)
    uri.scheme in DOWNLOAD_SCHEMES && !uri.host.isNullOrBlank()
}.getOrDefault(false)

private val SHA256_HEX = Regex("[0-9a-fA-F]{64}")
private val DOWNLOAD_SCHEMES = setOf("https", "http")
