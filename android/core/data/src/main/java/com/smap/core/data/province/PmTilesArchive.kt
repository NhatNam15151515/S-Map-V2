package com.smap.core.data.province

import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh

data class PmTilesHeader(
    val rootOffset: Long,
    val rootLength: Long,
    val leafDirOffset: Long,
    val leafDirLength: Long,
    val tileDataOffset: Long,
    val tileDataLength: Long,
    val internalCompression: Int,
    val tileCompression: Int,
    val tileType: Int,
    val minZoom: Int,
    val maxZoom: Int,
    val bounds: GeoBounds,
    val center: GeoPoint
)

data class PmTilesEntry(
    val tileId: Long,
    val offset: Long,
    val length: Int,
    val runLength: Int
)

/**
 * Thread-safe PMTiles v3 reader backed by positional [FileChannel] reads.
 * Root directory entries stay in memory; leaf directories use a bounded LRU cache.
 */
class PmTilesArchive(file: File) : Closeable {
    private val channel: FileChannel = FileChannel.open(file.toPath(), StandardOpenOption.READ)
    val header: PmTilesHeader
    private val rootEntries: List<PmTilesEntry>
    private val leafCacheLock = Any()
    private val leafCache = object : LinkedHashMap<Long, List<PmTilesEntry>>(
        LEAF_CACHE_CAPACITY,
        LEAF_CACHE_LOAD_FACTOR,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Long, List<PmTilesEntry>>?
        ): Boolean = size > LEAF_CACHE_CAPACITY
    }

    init {
        val headerBytes = readFully(0L, HEADER_BYTES)
        header = PmTilesCodec.parseHeader(headerBytes)
        val rootRaw = readFully(header.rootOffset, header.rootLength.toInt())
        rootEntries = PmTilesCodec.deserializeDirectory(rootRaw, header.internalCompression)
    }

    fun readDecompressedTile(z: Int, x: Int, y: Int): ByteArray? {
        val inZoom = z in header.minZoom..header.maxZoom
        val intersects = inZoom && PmTilesCodec.boundsIntersect(PmTilesCodec.tileBounds(z, x, y), header.bounds)
        val entry = if (intersects) findTileEntry(PmTilesCodec.zxyToTileId(z, x, y)) else null
        return entry?.let {
            val raw = readFully(header.tileDataOffset + it.offset, it.length)
            PmTilesCodec.decompress(raw, header.tileCompression)
        }
    }

    private fun findTileEntry(tileId: Long): PmTilesEntry? {
        var entries = rootEntries
        repeat(MAX_DIRECTORY_DEPTH) {
            val match = PmTilesCodec.findTile(entries, tileId) ?: return null
            if (match.runLength > 0) return match
            entries = loadLeafDirectory(match.offset, match.length)
        }
        return null
    }

    private fun loadLeafDirectory(offset: Long, length: Int): List<PmTilesEntry> {
        synchronized(leafCacheLock) {
            leafCache[offset]?.let { return it }
        }
        val raw = readFully(header.leafDirOffset + offset, length)
        val parsed = PmTilesCodec.deserializeDirectory(raw, header.internalCompression)
        synchronized(leafCacheLock) {
            leafCache[offset] = parsed
        }
        return parsed
    }

    private fun readFully(offset: Long, length: Int): ByteArray {
        val result = ByteArray(length)
        val buffer = ByteBuffer.wrap(result)
        var position = offset
        while (buffer.hasRemaining()) {
            val read = channel.read(buffer, position)
            check(read >= 0) { "Unexpected EOF reading PMTiles at offset $position" }
            position += read
        }
        return result
    }

    override fun close() {
        channel.close()
    }

    private companion object {
        const val HEADER_BYTES = 127
        const val MAX_DIRECTORY_DEPTH = 4
        const val LEAF_CACHE_CAPACITY = 128
        const val LEAF_CACHE_LOAD_FACTOR = 0.75f
    }
}

internal object PmTilesCodec {
    const val HEADER_BYTES = 127
    const val COMPRESSION_NONE = 1
    const val COMPRESSION_GZIP = 2
    const val MAX_ZOOM = 31

    private const val SIGNATURE = "PMTiles\u0003"
    private const val ROOT_OFFSET_POS = 8
    private const val ROOT_LENGTH_POS = 16
    private const val LEAF_DIR_OFFSET_POS = 40
    private const val LEAF_DIR_LENGTH_POS = 48
    private const val TILE_DATA_OFFSET_POS = 56
    private const val TILE_DATA_LENGTH_POS = 64
    private const val INTERNAL_COMPRESSION_POS = 97
    private const val TILE_COMPRESSION_POS = 98
    private const val TILE_TYPE_POS = 99
    private const val MIN_ZOOM_POS = 100
    private const val MAX_ZOOM_POS = 101
    private const val BOUNDS_POS = 102
    private const val CENTER_POS = 119
    private const val UNSIGNED_BYTE_MASK = 0xFF
    private const val E7_SCALE = 10_000_000.0
    private const val HILBERT_DIVISOR = 3L
    private const val VARINT_DATA_MASK = 0x7F
    private const val VARINT_CONT_MASK = 0x80
    private const val VARINT_SHIFT_BITS = 7
    private const val FULL_LON_DEGREES = 360.0
    private const val HALF_LON_DEGREES = 180.0
    private const val BOUNDS_EPSILON = 1e-5

    fun parseHeader(bytes: ByteArray): PmTilesHeader {
        require(bytes.size >= HEADER_BYTES) { "PMTiles header too short: ${bytes.size}" }
        val signature = String(bytes, 0, SIGNATURE.length, Charsets.US_ASCII)
        require(signature == SIGNATURE) { "Unsupported PMTiles header signature" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val rootOffset = buf.getLong(ROOT_OFFSET_POS)
        val rootLength = buf.getLong(ROOT_LENGTH_POS)
        val minZoom = buf.get(MIN_ZOOM_POS).toInt() and UNSIGNED_BYTE_MASK
        val maxZoom = buf.get(MAX_ZOOM_POS).toInt() and UNSIGNED_BYTE_MASK
        require(rootOffset >= HEADER_BYTES.toLong() && rootLength > 0L) { "Invalid PMTiles root directory" }
        require(minZoom <= maxZoom) { "Invalid PMTiles zoom range: $minZoom..$maxZoom" }

        buf.position(BOUNDS_POS)
        val west = buf.int / E7_SCALE
        val south = buf.int / E7_SCALE
        val east = buf.int / E7_SCALE
        val north = buf.int / E7_SCALE
        buf.position(CENTER_POS)
        val centerLon = buf.int / E7_SCALE
        val centerLat = buf.int / E7_SCALE
        return PmTilesHeader(
            rootOffset = rootOffset,
            rootLength = rootLength,
            leafDirOffset = buf.getLong(LEAF_DIR_OFFSET_POS),
            leafDirLength = buf.getLong(LEAF_DIR_LENGTH_POS),
            tileDataOffset = buf.getLong(TILE_DATA_OFFSET_POS),
            tileDataLength = buf.getLong(TILE_DATA_LENGTH_POS),
            internalCompression = buf.get(INTERNAL_COMPRESSION_POS).toInt() and UNSIGNED_BYTE_MASK,
            tileCompression = buf.get(TILE_COMPRESSION_POS).toInt() and UNSIGNED_BYTE_MASK,
            tileType = buf.get(TILE_TYPE_POS).toInt() and UNSIGNED_BYTE_MASK,
            minZoom = minZoom,
            maxZoom = maxZoom,
            bounds = GeoBounds(minLat = south, maxLat = north, minLon = west, maxLon = east),
            center = GeoPoint(lat = centerLat, lon = centerLon)
        )
    }

    fun zxyToTileId(z: Int, x: Int, y: Int): Long {
        require(z in 0..MAX_ZOOM) { "Tile zoom out of range: $z" }
        val limit = (1L shl z) - 1L
        var cx = x.toLong()
        var cy = y.toLong()
        require(cx in 0L..limit && cy in 0L..limit) { "Tile coordinate out of range: $z/$x/$y" }

        var acc = ((1L shl (z * 2)) - 1L) / HILBERT_DIVISOR
        var a = z - 1
        while (a >= 0) {
            val s = 1L shl a
            val rx = s and cx
            val ry = s and cy
            acc += ((HILBERT_DIVISOR * rx) xor ry) shl a
            val rotated = rotate(s, cx, cy, rx, ry)
            cx = rotated.first
            cy = rotated.second
            a -= 1
        }
        return acc
    }

    fun findTile(entries: List<PmTilesEntry>, tileId: Long): PmTilesEntry? {
        var low = 0
        var high = entries.size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val cmp = tileId.compareTo(entries[mid].tileId)
            when {
                cmp > 0 -> low = mid + 1
                cmp < 0 -> high = mid - 1
                else -> return entries[mid]
            }
        }
        if (high >= 0) {
            val candidate = entries[high]
            val matchesLeaf = candidate.runLength == 0
            val matchesRun = tileId - candidate.tileId < candidate.runLength.toLong()
            if (matchesLeaf || matchesRun) return candidate
        }
        return null
    }

    fun deserializeDirectory(raw: ByteArray, compression: Int): List<PmTilesEntry> {
        val input = ByteArrayInputStream(decompress(raw, compression))
        val count = readVarint(input).toInt()
        val tileIds = LongArray(count)
        var lastId = 0L
        for (i in 0 until count) {
            lastId += readVarint(input)
            tileIds[i] = lastId
        }
        val runLengths = IntArray(count) { readVarint(input).toInt() }
        val lengths = IntArray(count) { readVarint(input).toInt() }
        val offsets = LongArray(count)
        for (i in 0 until count) {
            val encoded = readVarint(input)
            offsets[i] = if (i > 0 && encoded == 0L) offsets[i - 1] + lengths[i - 1] else encoded - 1L
        }
        return List(count) { i -> PmTilesEntry(tileIds[i], offsets[i], lengths[i], runLengths[i]) }
    }

    fun decompress(raw: ByteArray, compression: Int): ByteArray = when {
        raw.isEmpty() || compression == COMPRESSION_NONE -> raw
        compression == COMPRESSION_GZIP -> GZIPInputStream(ByteArrayInputStream(raw)).use { it.readBytes() }
        else -> error("Unsupported PMTiles compression: $compression")
    }

    fun tileBounds(z: Int, x: Int, y: Int): GeoBounds {
        val n = (1L shl z).toDouble()
        val west = x / n * FULL_LON_DEGREES - HALF_LON_DEGREES
        val east = (x + 1) / n * FULL_LON_DEGREES - HALF_LON_DEGREES
        val north = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y / n))))
        val south = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * (y + 1) / n))))
        return GeoBounds(minLat = south, maxLat = north, minLon = west, maxLon = east)
    }

    fun boundsIntersect(a: GeoBounds, b: GeoBounds): Boolean {
        val latOverlap = a.maxLat + BOUNDS_EPSILON >= b.minLat && a.minLat - BOUNDS_EPSILON <= b.maxLat
        val lonOverlap = a.maxLon + BOUNDS_EPSILON >= b.minLon && a.minLon - BOUNDS_EPSILON <= b.maxLon
        return latOverlap && lonOverlap
    }

    private fun rotate(n: Long, x: Long, y: Long, rx: Long, ry: Long): Pair<Long, Long> {
        if (ry != 0L) return x to y
        val nx = if (rx != 0L) n - 1L - x else x
        val ny = if (rx != 0L) n - 1L - y else y
        return ny to nx
    }

    private fun readVarint(input: ByteArrayInputStream): Long {
        var shift = 0
        var result = 0L
        while (true) {
            val raw = input.read()
            check(raw >= 0) { "Unexpected EOF reading PMTiles varint" }
            result = result or ((raw and VARINT_DATA_MASK).toLong() shl shift)
            if ((raw and VARINT_CONT_MASK) == 0) return result
            shift += VARINT_SHIFT_BITS
            check(shift <= Long.SIZE_BITS) { "PMTiles varint overflow" }
        }
    }
}
