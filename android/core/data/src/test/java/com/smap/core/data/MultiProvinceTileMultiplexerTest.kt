@file:Suppress("MagicNumber")

package com.smap.core.data

import com.smap.core.data.province.MultiProvinceTileInterceptor
import com.smap.core.data.province.MultiProvinceTileSource
import com.smap.core.data.province.PmTilesArchive
import com.smap.core.data.province.PmTilesCodec
import com.smap.core.data.province.PmTilesEntry
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.domain.model.GeoBounds
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPOutputStream
import okhttp3.Request
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MultiProvinceTileMultiplexerTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    @Test
    fun zxyToTileIdMatchesProtomapsV3SpecVectors() {
        assertEquals(0L, PmTilesCodec.zxyToTileId(0, 0, 0))
        assertEquals(1L, PmTilesCodec.zxyToTileId(1, 0, 0))
        assertEquals(2L, PmTilesCodec.zxyToTileId(1, 0, 1))
        assertEquals(3L, PmTilesCodec.zxyToTileId(1, 1, 1))
        assertEquals(4L, PmTilesCodec.zxyToTileId(1, 1, 0))
        assertEquals(18L, PmTilesCodec.zxyToTileId(2, 2, 1))
        val hcmcZ14 = PmTilesCodec.zxyToTileId(14, 13046, 7702)
        assertTrue(hcmcZ14 > 0L)
    }

    @Test
    fun archiveReadsDirectRunLengthAndLeafDirectoryTilesAcrossCompressionModes() {
        val gzipTileA = "tile-a-mvt".toByteArray()
        val gzipTileRle = "shared-rle-mvt".toByteArray()
        val leafTile = "leaf-tile-mvt".toByteArray()
        val idA = PmTilesCodec.zxyToTileId(10, 815, 481)
        val idRleStart = PmTilesCodec.zxyToTileId(10, 815, 482)
        val idRleSecond = idRleStart + 1L
        val idLeaf = PmTilesCodec.zxyToTileId(10, 816, 481)
        val bounds = GeoBounds(minLat = 10.0, maxLat = 12.0, minLon = 106.0, maxLon = 108.0)

        val gzipArchiveFile = tempFolder.newFile("gzip.pmtiles").apply {
            writeBytes(
                buildPmTilesArchive(
                    ArchiveSpec(
                        bounds = bounds,
                        minZoom = 10,
                        maxZoom = 10,
                        internalCompression = PmTilesCodec.COMPRESSION_GZIP,
                        tileCompression = PmTilesCodec.COMPRESSION_GZIP,
                        directTiles = listOf(idA to gzipTileA),
                        rleTile = Triple(idRleStart, 2, gzipTileRle),
                        leafTiles = listOf(idLeaf to leafTile)
                    )
                )
            )
        }
        PmTilesArchive(gzipArchiveFile).use { archive ->
            assertArrayEquals(gzipTileA, archive.readDecompressedTile(10, 815, 481))
            assertArrayEquals(gzipTileRle, archive.readDecompressedTile(10, 815, 482))
            val rleNextZxy = findZxyMatching(10, 814..817, 480..484, idRleSecond)
            assertNotNull(rleNextZxy)
            val (rx, ry) = requireNotNull(rleNextZxy)
            assertArrayEquals(gzipTileRle, archive.readDecompressedTile(10, rx, ry))
            assertArrayEquals(leafTile, archive.readDecompressedTile(10, 816, 481))
            assertNull(archive.readDecompressedTile(10, 825, 481))
            assertNull(archive.readDecompressedTile(11, 815, 481))
        }

        val rawArchiveFile = tempFolder.newFile("raw.pmtiles").apply {
            writeBytes(
                buildPmTilesArchive(
                    ArchiveSpec(
                        bounds = bounds,
                        minZoom = 10,
                        maxZoom = 10,
                        internalCompression = PmTilesCodec.COMPRESSION_NONE,
                        tileCompression = PmTilesCodec.COMPRESSION_NONE,
                        directTiles = listOf(idA to gzipTileA)
                    )
                )
            )
        }
        PmTilesArchive(rawArchiveFile).use { archive ->
            assertArrayEquals(gzipTileA, archive.readDecompressedTile(10, 815, 481))
        }
    }

    @Test
    fun interceptorServesSeamlessTilesForMultipleProvincesAndUpdatesAfterDelete() {
        val layout = ProvinceStorageLayout(tempFolder.newFolder("files"))
        val sgBytes = "hcmc-vector-tile".toByteArray()
        val ldBytes = "lamdong-vector-tile".toByteArray()
        writeProvinceTiles(
            layout.tilesFile("SG"),
            GeoBounds(10.3, 11.2, 106.3, 107.1),
            listOf(PmTilesCodec.zxyToTileId(10, 815, 481) to sgBytes)
        )
        writeProvinceTiles(
            layout.tilesFile("LD"),
            GeoBounds(11.1, 12.2, 107.3, 108.8),
            listOf(PmTilesCodec.zxyToTileId(10, 820, 479) to ldBytes)
        )

        val source = MultiProvinceTileSource(layout)
        val client = MultiProvinceTileInterceptor.createHttpClient(source)
        val baseUrl = "https://${MultiProvinceTileSource.VIRTUAL_HOST}"
        try {
            val meta = requireNotNull(source.syncInstalledArchives())
            assertEquals(listOf("LD", "SG"), meta.provinceCodes)
            assertTileJson(client, source.tileJsonUrl(meta.fingerprint), meta.fingerprint)
            assertTileBytes(client, "$baseUrl/tiles/10/815/481.mvt", sgBytes)
            assertTileBytes(client, "$baseUrl/tiles/10/820/479.mvt", ldBytes)
            assertEmptyStatus(client, "$baseUrl/tiles/10/830/485.mvt", 204)
            assertEmptyStatus(client, "$baseUrl/tiles/99/0/0.mvt", 404)

            assertTrue(layout.provinceDir("LD").deleteRecursively())
            val afterDelete = requireNotNull(source.syncInstalledArchives())
            assertEquals(listOf("SG"), afterDelete.provinceCodes)
            assertNotEquals(meta.fingerprint, afterDelete.fingerprint)
            assertTileBytes(client, "$baseUrl/tiles/10/815/481.mvt", sgBytes)
            assertEmptyStatus(client, "$baseUrl/tiles/10/820/479.mvt", 204)
        } finally {
            source.close()
        }
    }

    private fun assertTileJson(client: okhttp3.OkHttpClient, url: String, fingerprint: String) {
        client.newCall(Request.Builder().url(url).build()).execute().use { res ->
            assertEquals(200, res.code)
            assertEquals("no-store", res.header("Cache-Control"))
            val body = res.body?.string().orEmpty()
            assertTrue(body.contains("\"bounds\":[106.300000,10.300000,108.800000,12.200000]"))
            assertTrue(body.contains("/tiles/{z}/{x}/{y}.mvt?v=$fingerprint"))
        }
    }

    private fun assertTileBytes(client: okhttp3.OkHttpClient, url: String, expected: ByteArray) {
        client.newCall(Request.Builder().url(url).build()).execute().use { res ->
            assertEquals(200, res.code)
            assertEquals("no-store", res.header("Cache-Control"))
            assertArrayEquals(expected, res.body?.bytes())
        }
    }

    private fun assertEmptyStatus(client: okhttp3.OkHttpClient, url: String, expectedCode: Int) {
        client.newCall(Request.Builder().url(url).build()).execute().use { res ->
            assertEquals(expectedCode, res.code)
            assertNotNull(res.body)
            assertEquals(0, res.body?.bytes()?.size)
        }
    }

    private fun writeProvinceTiles(file: File, bounds: GeoBounds, tiles: List<Pair<Long, ByteArray>>) {
        file.parentFile?.mkdirs()
        file.writeBytes(
            buildPmTilesArchive(
                ArchiveSpec(
                    bounds = bounds,
                    minZoom = 10,
                    maxZoom = 10,
                    internalCompression = PmTilesCodec.COMPRESSION_GZIP,
                    tileCompression = PmTilesCodec.COMPRESSION_GZIP,
                    directTiles = tiles
                )
            )
        )
    }

    private fun findZxyMatching(z: Int, xs: IntRange, ys: IntRange, targetId: Long): Pair<Int, Int>? {
        for (x in xs) {
            for (y in ys) {
                if (PmTilesCodec.zxyToTileId(z, x, y) == targetId) return x to y
            }
        }
        return null
    }

    private data class ArchiveSpec(
        val bounds: GeoBounds,
        val minZoom: Int,
        val maxZoom: Int,
        val internalCompression: Int,
        val tileCompression: Int,
        val directTiles: List<Pair<Long, ByteArray>>,
        val rleTile: Triple<Long, Int, ByteArray>? = null,
        val leafTiles: List<Pair<Long, ByteArray>> = emptyList()
    )

    private fun buildPmTilesArchive(spec: ArchiveSpec): ByteArray {
        val tileData = ByteArrayOutputStream()
        val rootEntries = mutableListOf<PmTilesEntry>()
        spec.directTiles.forEach { (id, raw) ->
            val encoded = encodeBytes(raw, spec.tileCompression)
            rootEntries.add(PmTilesEntry(id, tileData.size().toLong(), encoded.size, 1))
            tileData.write(encoded)
        }
        spec.rleTile?.let { (id, run, raw) ->
            val encoded = encodeBytes(raw, spec.tileCompression)
            rootEntries.add(PmTilesEntry(id, tileData.size().toLong(), encoded.size, run))
            tileData.write(encoded)
        }
        val leafBytes = if (spec.leafTiles.isNotEmpty()) {
            val leafEntries = spec.leafTiles.sortedBy { it.first }.map { (id, raw) ->
                val encoded = encodeBytes(raw, spec.tileCompression)
                val offset = tileData.size().toLong()
                tileData.write(encoded)
                PmTilesEntry(id, offset, encoded.size, 1)
            }
            val packed = encodeBytes(serializeDirectory(leafEntries), spec.internalCompression)
            rootEntries.add(PmTilesEntry(leafEntries.first().tileId, 0L, packed.size, 0))
            packed
        } else {
            ByteArray(0)
        }
        val rootBytes = encodeBytes(serializeDirectory(rootEntries.sortedBy { it.tileId }), spec.internalCompression)
        val metadataBytes = encodeBytes("{}".toByteArray(), spec.internalCompression)
        val header = buildPmTilesHeader(spec, rootBytes.size, metadataBytes.size, leafBytes.size, tileData.size())
        return ByteArrayOutputStream().apply {
            write(header)
            write(rootBytes)
            write(metadataBytes)
            write(leafBytes)
            write(tileData.toByteArray())
        }.toByteArray()
    }

    private fun buildPmTilesHeader(
        spec: ArchiveSpec,
        rootSize: Int,
        metadataSize: Int,
        leafSize: Int,
        dataSize: Int
    ): ByteArray {
        val headerSize = PmTilesCodec.HEADER_BYTES.toLong()
        val metadataOffset = headerSize + rootSize
        val leafOffset = metadataOffset + metadataSize
        val dataOffset = leafOffset + leafSize
        val header = ByteBuffer.allocate(PmTilesCodec.HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        header.put("PMTiles\u0003".toByteArray(Charsets.US_ASCII))
        header.putLong(8, headerSize)
        header.putLong(16, rootSize.toLong())
        header.putLong(24, metadataOffset)
        header.putLong(32, metadataSize.toLong())
        header.putLong(40, leafOffset)
        header.putLong(48, leafSize.toLong())
        header.putLong(56, dataOffset)
        header.putLong(64, dataSize.toLong())
        header.put(97, spec.internalCompression.toByte())
        header.put(98, spec.tileCompression.toByte())
        header.put(99, 1)
        header.put(100, spec.minZoom.toByte())
        header.put(101, spec.maxZoom.toByte())
        header.putInt(102, (spec.bounds.minLon * 1e7).toInt())
        header.putInt(106, (spec.bounds.minLat * 1e7).toInt())
        header.putInt(110, (spec.bounds.maxLon * 1e7).toInt())
        header.putInt(114, (spec.bounds.maxLat * 1e7).toInt())
        header.put(118, spec.minZoom.toByte())
        header.putInt(119, (((spec.bounds.minLon + spec.bounds.maxLon) / 2.0) * 1e7).toInt())
        header.putInt(123, (((spec.bounds.minLat + spec.bounds.maxLat) / 2.0) * 1e7).toInt())
        return header.array()
    }

    private fun serializeDirectory(entries: List<PmTilesEntry>): ByteArray {
        val out = ByteArrayOutputStream()
        writeVarint(out, entries.size.toLong())
        var lastId = 0L
        entries.forEach { entry ->
            writeVarint(out, entry.tileId - lastId)
            lastId = entry.tileId
        }
        entries.forEach { writeVarint(out, it.runLength.toLong()) }
        entries.forEach { writeVarint(out, it.length.toLong()) }
        entries.forEachIndexed { idx, entry ->
            val contiguous = idx > 0 && entry.offset == entries[idx - 1].offset + entries[idx - 1].length
            writeVarint(out, if (contiguous) 0L else entry.offset + 1L)
        }
        return out.toByteArray()
    }

    private fun encodeBytes(raw: ByteArray, compression: Int): ByteArray {
        val output = ByteArrayOutputStream()
        if (compression == PmTilesCodec.COMPRESSION_GZIP) {
            GZIPOutputStream(output).use { it.write(raw) }
            return output.toByteArray()
        }
        return raw
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var remaining = value
        while (true) {
            val lowBits = (remaining and 0x7FL).toInt()
            remaining = remaining ushr 7
            if (remaining == 0L) {
                out.write(lowBits)
                return
            }
            out.write(lowBits or 0x80)
        }
    }
}
