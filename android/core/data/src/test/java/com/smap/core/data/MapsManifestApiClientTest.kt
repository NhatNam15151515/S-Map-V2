@file:Suppress("MagicNumber")

package com.smap.core.data

import com.smap.core.data.manifest.OkHttpMapsManifestApiClient
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MapsManifestApiClientTest {
    @Test
    fun directReleaseKeepsAssetPathAndLooksUpProvinceLocally() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"provinces":[{"code":"VN-SG"}]}"""))
        server.start()
        try {
            val api = OkHttpMapsManifestApiClient(
                baseUrl = server.url("/api").toString(),
                provinceManifestUrl = server.url("/release/provinces_manifest.json").toString()
            )
            assertEquals("VN-SG", api.fetchProvinceByCode("vn-sg").code)
            assertEquals("/release/provinces_manifest.json", server.takeRequest().path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun parsesNationalAndProvincesManifests() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "schema_version": 1,
                  "updated_at": "2026-12-17T14:00:00Z",
                  "overlay_pack": {
                    "version": "overlay-20261217",
                    "size_bytes": 2400000,
                    "sha256": "abc",
                    "url": "https://maps.example.com/community_overlay.db"
                  }
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "schema_version": 1,
                  "provinces": [
                    {
                      "code": "VN-SG",
                      "name": "Thành phố Hồ Chí Minh",
                      "region": "nam",
                      "color_slot": 0,
                      "merged_from": ["TP. Hồ Chí Minh", "Bình Dương", "Bà Rịa - Vũng Tàu"],
                      "bbox": [106.35, 10.32, 107.58, 11.52],
                      "base_pack": {
                        "version": "2026.12",
                        "size_bytes": 45000000,
                        "sha256": "sg-sha",
                        "url": "https://maps.example.com/provinces/vn-sg/base-2026.12.zip"
                      }
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.start()
        try {
            val api = OkHttpMapsManifestApiClient(server.url("/").toString())
            val national = api.fetchNationalManifest()
            assertEquals("overlay-20261217", national.overlayPack?.version)

            val provinces = api.fetchProvincesManifest()
            assertEquals(1, provinces.size)
            assertEquals("VN-SG", provinces.first().code)
            assertEquals(3, provinces.first().mergedFrom.size)
            assertNotNull(provinces.first().basePack)
        } finally {
            server.shutdown()
        }
    }
}
