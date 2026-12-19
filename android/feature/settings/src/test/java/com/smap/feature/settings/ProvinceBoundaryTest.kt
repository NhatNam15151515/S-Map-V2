package com.smap.feature.settings

import com.smap.core.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProvinceBoundaryTest {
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
