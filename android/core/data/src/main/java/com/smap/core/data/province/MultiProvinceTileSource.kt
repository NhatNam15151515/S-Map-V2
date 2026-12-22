package com.smap.core.data.province

import com.smap.core.domain.model.GeoBounds
import java.io.Closeable
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

data class MultiProvinceTilesMetadata(
    val provinceCodes: List<String>,
    val minZoom: Int,
    val maxZoom: Int,
    val bounds: GeoBounds,
    val fingerprint: String
)

/**
 * Multiplexes vector tiles across every installed province `tiles.pmtiles` archive so
 * MapLibre renders multiple provinces seamlessly through a single offline vector source.
 */
class MultiProvinceTileSource(
    private val layout: ProvinceStorageLayout
) : Closeable {
    private val rwLock = ReentrantReadWriteLock()
    private var activeSlots: List<ArchiveSlot> = emptyList()
    private var cachedMetadata: MultiProvinceTilesMetadata? = null

    fun syncInstalledArchives(): MultiProvinceTilesMetadata? = rwLock.write {
        val previousByPath = activeSlots.associateBy(ArchiveSlot::path)
        val nextSlots = mutableListOf<ArchiveSlot>()
        val reusedPaths = mutableSetOf<String>()

        layout.listInstalledProvinceCodes().sorted().forEach { code ->
            val file = layout.tilesFile(code)
            if (!file.isFile) return@forEach
            val path = file.absolutePath
            val lastModified = file.lastModified()
            val length = file.length()
            val reusable = previousByPath[path]?.takeIf {
                it.lastModified == lastModified && it.length == length
            }
            if (reusable != null) {
                reusedPaths.add(path)
                nextSlots.add(reusable)
            } else {
                runCatching { PmTilesArchive(file) }.getOrNull()?.let { archive ->
                    nextSlots.add(ArchiveSlot(code, path, lastModified, length, archive))
                }
            }
        }

        previousByPath.forEach { (path, slot) ->
            if (path !in reusedPaths) runCatching { slot.archive.close() }
        }
        activeSlots = nextSlots
        cachedMetadata = buildMetadata(nextSlots)
        cachedMetadata
    }

    fun getTile(z: Int, x: Int, y: Int): ByteArray? {
        if (rwLock.read { activeSlots.isEmpty() }) syncInstalledArchives()
        val tileBox = PmTilesCodec.tileBounds(z, x, y)
        return rwLock.read {
            for (slot in activeSlots) {
                val header = slot.archive.header
                val matchesZoom = z in header.minZoom..header.maxZoom
                if (matchesZoom && PmTilesCodec.boundsIntersect(tileBox, header.bounds)) {
                    val bytes = runCatching { slot.archive.readDecompressedTile(z, x, y) }.getOrNull()
                    if (bytes != null) return@read bytes
                }
            }
            null
        }
    }

    fun buildTileJson(version: String? = null): String? {
        val meta = rwLock.read { cachedMetadata } ?: syncInstalledArchives() ?: return null
        val ver = version?.takeIf(String::isNotBlank) ?: meta.fingerprint
        val bounds = meta.bounds
        val tileUrl = "https://$VIRTUAL_HOST$TILES_PATH_PREFIX{z}/{x}/{y}.mvt?v=$ver"
        val boundsJson = String.format(
            Locale.US,
            "[%.6f,%.6f,%.6f,%.6f]",
            bounds.minLon,
            bounds.minLat,
            bounds.maxLon,
            bounds.maxLat
        )
        return buildString {
            append("{\"tilejson\":\"2.2.0\",\"scheme\":\"xyz\",\"format\":\"pbf\",")
            append("\"minzoom\":${meta.minZoom},\"maxzoom\":${meta.maxZoom},")
            append("\"bounds\":$boundsJson,\"tiles\":[\"$tileUrl\"]}")
        }
    }

    fun tileJsonUrl(fingerprint: String): String = "https://$VIRTUAL_HOST$TILEJSON_PATH?v=$fingerprint"

    override fun close() = rwLock.write {
        activeSlots.forEach { runCatching { it.archive.close() } }
        activeSlots = emptyList()
        cachedMetadata = null
    }

    private fun buildMetadata(slots: List<ArchiveSlot>): MultiProvinceTilesMetadata? {
        if (slots.isEmpty()) return null
        val headers = slots.map { it.archive.header }
        val union = GeoBounds(
            minLat = headers.minOf { it.bounds.minLat },
            maxLat = headers.maxOf { it.bounds.maxLat },
            minLon = headers.minOf { it.bounds.minLon },
            maxLon = headers.maxOf { it.bounds.maxLon }
        )
        val rawKey = slots.joinToString("|") { "${it.code}:${it.lastModified}:${it.length}" }
        val fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(rawKey.toByteArray(Charsets.UTF_8))
            .take(FINGERPRINT_BYTES)
            .joinToString("") { "%02x".format(it) }
        return MultiProvinceTilesMetadata(
            provinceCodes = slots.map(ArchiveSlot::code),
            minZoom = headers.minOf(PmTilesHeader::minZoom),
            maxZoom = headers.maxOf(PmTilesHeader::maxZoom),
            bounds = union,
            fingerprint = fingerprint
        )
    }

    private data class ArchiveSlot(
        val code: String,
        val path: String,
        val lastModified: Long,
        val length: Long,
        val archive: PmTilesArchive
    )

    companion object {
        const val VIRTUAL_HOST = "smap-offline-tiles.invalid"
        const val TILEJSON_PATH = "/tilejson.json"
        const val TILES_PATH_PREFIX = "/tiles/"
        private const val FINGERPRINT_BYTES = 6
    }
}
