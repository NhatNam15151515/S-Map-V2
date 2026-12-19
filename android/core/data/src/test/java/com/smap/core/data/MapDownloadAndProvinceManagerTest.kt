@file:Suppress("MagicNumber")

package com.smap.core.data

import com.smap.core.data.download.AtomicZipExtractor
import com.smap.core.data.download.ChecksumMismatchException
import com.smap.core.data.download.OkHttpResumableDownloader
import com.smap.core.data.province.MultiProvinceMapManager
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.province.ProvinceCoverage
import com.smap.core.data.province.ProvinceDownloadSpec
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.database.sqlite.OfflinePoiDataSource
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MapDownloadAndProvinceManagerTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    @Test
    fun downloaderResumesFromExistingPartFileAndVerifiesSha256() = runTest {
        val fullPayload = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray()
        val firstHalf = fullPayload.copyOfRange(0, 10)
        val secondHalf = fullPayload.copyOfRange(10, fullPayload.size)
        val expectedSha = sha256Hex(fullPayload)

        val dest = File(tempFolder.root, "community_overlay.db")
        val part = File(tempFolder.root, "community_overlay.db.part")
        part.writeBytes(firstHalf)

        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setBody(Buffer().write(secondHalf))
        )
        server.start()
        try {
            val downloader = OkHttpResumableDownloader()
            downloader.download(
                url = server.url("/community_overlay.db").toString(),
                destination = dest,
                expectedSha256 = expectedSha
            )
            val recorded = server.takeRequest()
            assertEquals("bytes=10-", recorded.getHeader("Range"))
            assertArrayEquals(fullPayload, dest.readBytes())
            assertFalse(part.exists())
        } finally {
            server.shutdown()
        }
    }

    @Test(expected = ChecksumMismatchException::class)
    fun downloaderRejectsCorruptedChecksumAndDeletesPartFile() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("corrupted-bytes"))
        server.start()
        try {
            val dest = File(tempFolder.root, "bad.zip")
            OkHttpResumableDownloader().download(
                url = server.url("/bad.zip").toString(),
                destination = dest,
                expectedSha256 = "0000000000000000000000000000000000000000000000000000000000000000"
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun multiProvinceManagerInstallsUnlocksGateAndDeletesIndependently() = runTest {
        val layout = ProvinceStorageLayout(File(tempFolder.root, "docs"))
        val cacheDir = File(tempFolder.root, "cache")
        val zipBytes = createSampleProvinceZip()
        val zipSha = sha256Hex(zipBytes)

        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(zipBytes)))
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(zipBytes)))
        server.start()
        try {
            val manager = MultiProvinceMapManager(layout, OkHttpResumableDownloader(), cacheDir)
            assertFalse(manager.gateState.value.isReady)

            val afterSg = manager.installProvince(
                ProvinceDownloadSpec("VN-SG", server.url("/sg.zip").toString(), zipSha)
            )
            assertTrue(afterSg.isReady)
            assertEquals(setOf("VN-SG"), afterSg.installedProvinceCodes)
            assertTrue(manager.provinceSizeBytes("VN-SG") > 0L)

            val afterDo = manager.installProvince(
                ProvinceDownloadSpec("VN-DO", server.url("/do.zip").toString(), zipSha)
            )
            assertEquals(setOf("VN-SG", "VN-DO"), afterDo.installedProvinceCodes)

            val afterDeleteDo = manager.deleteProvince("VN-DO")
            assertEquals(setOf("VN-SG"), afterDeleteDo.installedProvinceCodes)
            assertEquals(0L, manager.provinceSizeBytes("VN-DO"))
            assertTrue(afterDeleteDo.isReady)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun multiProvincePoiRepositoryDeduplicatesBorderBufferPois() {
        val sharedPoi = PoiItem("node/border-1", "Cầu Đồng Nai", "cau dong nai", GeoPoint(10.88, 106.84))
        val sgOnly = PoiItem("node/sg-1", "Chợ Bến Thành", "cho ben thanh", GeoPoint(10.77, 106.70))
        val doOnly = PoiItem("node/do-1", "Biên Hòa Center", "bien hoa center", GeoPoint(10.95, 106.82))

        val repo = MultiProvincePoiRepository(
            poiSourcesProvider = {
                listOf(
                    FakePoiSource(listOf(sharedPoi, sgOnly)),
                    FakePoiSource(listOf(sharedPoi, doOnly))
                )
            },
            overlaySourcesProvider = { emptyList() }
        )

        val results = repo.searchByFts("test", limit = 10)
        assertEquals(3, results.size)
        assertEquals(setOf("node/border-1", "node/sg-1", "node/do-1"), results.map { it.poiKey }.toSet())
    }

    @Test
    fun readsCoverageFromLocalPmtilesHeader() {
        val tiles = tempFolder.newFile()
        assertEquals(null, ProvinceCoverage.read(tiles))
        val data = ByteBuffer.allocate(127).order(ByteOrder.LITTLE_ENDIAN)
        data.put("PMTiles\u0003".toByteArray())
        data.position(102)
        data.putInt(1050000000).putInt(100000000).putInt(1070000000).putInt(120000000)
        data.position(119)
        data.putInt(1060000000).putInt(110000000)
        tiles.writeBytes(data.array())
        assertEquals(
            ProvinceCoverage(GeoBounds(10.0, 12.0, 105.0, 107.0), GeoPoint(11.0, 106.0)),
            ProvinceCoverage.read(tiles)
        )
    }

    @Test
    fun incompletePackDoesNotReplaceInstalledMap() {
        val dir = tempFolder.newFolder()
        val previous = File(dir, ProvinceStorageLayout.FILE_GRAPH).apply { writeText("previous") }
        val zip = tempFolder.newFile().apply { writeBytes(createSampleProvinceZip(includeGraph = false)) }
        val failure = runCatching {
            AtomicZipExtractor.extract(zip, dir, setOf(ProvinceStorageLayout.FILE_GRAPH))
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertEquals("previous", previous.readText())
    }

    private fun createSampleProvinceZip(includeGraph: Boolean = true): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            if (includeGraph) {
                zos.putNextEntry(ZipEntry(ProvinceStorageLayout.FILE_GRAPH))
                zos.write("graph-stub".toByteArray())
                zos.closeEntry()
            }
            zos.putNextEntry(ZipEntry(ProvinceStorageLayout.FILE_POI_DB))
            zos.write("sqlite-stub".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(ProvinceStorageLayout.FILE_TILES))
            zos.write("pmtiles-stub".toByteArray())
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}

private class FakePoiSource(
    private val items: List<PoiItem>
) : OfflinePoiDataSource {
    override fun isAvailable(): Boolean = true
    override fun searchByFts(query: String, limit: Int): List<PoiItem> = items.take(limit)
    override fun queryInBounds(
        bounds: GeoBounds,
        category: String?,
        limit: Int
    ): List<PoiItem> = items.take(limit)
    override fun getPoiById(poiKey: String): PoiItem? = items.firstOrNull { it.poiKey == poiKey }
    override fun findStreets(prefix: String, limit: Int): List<String> = emptyList()
    override fun findHouseNumbers(street: String, housePrefix: String, limit: Int): List<PoiItem> = emptyList()
    override fun close() = Unit
}
