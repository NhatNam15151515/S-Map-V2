package com.smap.feature.settings

import com.smap.core.data.manifest.RemotePackInfo
import com.smap.core.data.manifest.RemoteProvincePack
import com.smap.core.domain.model.GeoPoint
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProvinceBoundaryTest {
    @Test
    fun bundledBoundariesMatchProvincePacksAndContainTheirCenters() {
        val asset = File("src/main/assets", ASSET_PROVINCES_2025)
        val boundaries = ProvinceBoundaryParser.parse(asset.readText())
        val provinces = boundaries.filter(ProvinceBoundary::downloadable)

        val archipelagoCodes = boundaries.filterNot(ProvinceBoundary::downloadable).map { it.code }.toSet()
        assertEquals(PROVINCE_COUNT, provinces.size)
        assertEquals(PROVINCE_COUNT, provinces.map(ProvinceBoundary::code).toSet().size)
        assertEquals(setOf("VN-HS", "VN-TS"), archipelagoCodes)
        assertTrue(provinces.all { it.containsPoint(it.center) })
        assertTrue(provinces.all { province -> province.polygons.any { it.first().size > OLD_PLACEHOLDER_RING_SIZE } })
        assertEquals("VN-SG", provinces.single { it.containsPoint(HO_CHI_MINH_CITY_CENTER) }.code)
    }

    @Test
    fun onlyPublishedPackagesForKnownProvincesAreDownloadable() {
        val boundaries = ProvinceBoundaryParser.parse(File("src/main/assets", ASSET_PROVINCES_2025).readText())
        val released = RemotePackInfo("1", TEST_PACK_BYTES, "a".repeat(CHECKSUM_LENGTH), TEST_PACK_URL)
        val pending = released.copy(sizeBytes = 0, sha256 = "")
        val packs = publishedProvincePacks(
            listOf(
                pack("vn-sg", released, pending),
                pack("VN-HN", pending),
                pack("VN-HS", released),
                pack("VN-UNKNOWN", released)
            ),
            boundaries
        )

        assertEquals(setOf("VN-SG"), packs.keys)
        assertEquals(released, packs.getValue("VN-SG").basePack)
        assertEquals(null, packs.getValue("VN-SG").overlayPack)
    }

    private fun pack(code: String, base: RemotePackInfo, overlay: RemotePackInfo? = null) = RemoteProvincePack(
        code = code,
        name = code,
        region = "",
        colorSlot = 0,
        mergedFrom = emptyList(),
        bbox = emptyList(),
        basePack = base,
        overlayPack = overlay
    )

    @Test
    fun parsesGeoJsonPolygonCoordinatesAndMergedNames() {
        val boundary = ProvinceBoundaryParser.parse(SAMPLE_GEOJSON).single()

        assertEquals(PROVINCE_CODE, boundary.code)
        assertEquals(listOf(CURRENT_PROVINCE_ALIAS, OLD_PROVINCE_NAME), boundary.mergedFrom)
        assertEquals(listOf(OLD_PROVINCE_NAME), boundary.formerNames())
        assertEquals(GeoPoint(FIRST_POINT_LATITUDE, FIRST_POINT_LONGITUDE), boundary.polygons.single().single().first())
        assertTrue(boundary.containsPoint(GeoPoint(CENTER_LATITUDE, CENTER_LONGITUDE)))
        assertFalse(boundary.containsPoint(GeoPoint(OUTSIDE_LATITUDE, OUTSIDE_LONGITUDE)))
    }

    private companion object {
        const val PROVINCE_COUNT = 34
        const val OLD_PLACEHOLDER_RING_SIZE = 9
        const val TEST_PACK_BYTES = 250L
        const val CHECKSUM_LENGTH = 64
        const val TEST_PACK_URL = "https://maps.example.invalid/base.zip"
        val HO_CHI_MINH_CITY_CENTER = GeoPoint(10.7769, 106.7009)
        const val PROVINCE_CODE = "VN-BN"
        const val CURRENT_PROVINCE_ALIAS = "Bắc Ninh"
        const val OLD_PROVINCE_NAME = "Bắc Giang"
        const val CENTER_LATITUDE = 21.0
        const val CENTER_LONGITUDE = 106.0
        const val OUTSIDE_LATITUDE = 23.0
        const val OUTSIDE_LONGITUDE = 108.0
        const val FIRST_POINT_LATITUDE = 20.0
        const val FIRST_POINT_LONGITUDE = 105.0
        const val SAMPLE_GEOJSON = """
            {"features":[
              {
                "properties": {
                  "feature_type":"province",
                  "province_code":"VN-BN",
                  "name":"Tỉnh Bắc Ninh",
                  "merged_from":["Bắc Ninh","Bắc Giang"],
                  "color_slot":1,
                  "center_lat":21.0,
                  "center_lon":106.0,
                  "bbox":[105.0,20.0,107.0,22.0]
                },
                "geometry": {
                  "type":"Polygon",
                  "coordinates":[[
                    [105.0,20.0],[107.0,20.0],[107.0,22.0],
                    [105.0,22.0],[105.0,20.0]
                  ]]
                }
              }
            ]}
            """
    }
}
