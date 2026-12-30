package com.smap.core.domain.geometry

import kotlin.math.cos
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapScaleBarFormatterTest {
    @Test
    fun reportsAccurateWidthsAcrossVietnameseLatitudesAndZooms() {
        for (latitude in latitudes) {
            for (zoom in zoomLevels) {
                val scale = requireNotNull(MapScaleBarFormatter.format(latitude, zoom))
                val meters = if (scale.isKilometers) scale.value * METERS_PER_KILOMETER else scale.value
                val resolution = EQUATOR_RESOLUTION * cos(Math.toRadians(latitude)) / 2.0.pow(zoom)
                assertTrue("lat=$latitude zoom=$zoom width=${scale.widthDp}", scale.widthDp in widthRangeDp)
                assertEquals(meters / resolution, scale.widthDp.toDouble(), WIDTH_TOLERANCE_DP)
            }
        }
    }

    @Test
    fun convertsNiceDistancesToKilometersAndMeters() {
        val kilometers = requireNotNull(MapScaleBarFormatter.format(HANOI_LATITUDE, CITY_ZOOM))
        assertEquals(2, kilometers.value)
        assertTrue(kilometers.isKilometers)

        val meters = requireNotNull(MapScaleBarFormatter.format(HANOI_LATITUDE, STREET_ZOOM))
        assertEquals(EXPECTED_STREET_DISTANCE_METERS, meters.value)
        assertFalse(meters.isKilometers)
    }

    @Test
    fun accountsForMapPixelRatioUnlikePhysicalDensityAlone() {
        val base = requireNotNull(MapScaleBarFormatter.format(HANOI_LATITUDE, NEIGHBORHOOD_ZOOM))
        val sameRatio = MapScaleBarFormatter.format(HANOI_LATITUDE, NEIGHBORHOOD_ZOOM, density = TEST_DENSITY)
        val customRatio = MapScaleBarFormatter.format(
            HANOI_LATITUDE,
            NEIGHBORHOOD_ZOOM,
            density = TEST_DENSITY,
            pixelRatio = TEST_DENSITY / 2f
        )
        assertEquals(base, sameRatio)
        assertEquals(base.copy(value = base.value * 2), customRatio)
    }

    @Test
    fun handlesUnusableInputs() {
        assertNull(MapScaleBarFormatter.format(Double.NaN, CITY_ZOOM))
        assertNull(MapScaleBarFormatter.format(HANOI_LATITUDE, CITY_ZOOM, density = 0f))
        assertNull(MapScaleBarFormatter.format(HANOI_LATITUDE, CITY_ZOOM, pixelRatio = 0f))
    }

    private companion object {
        const val EQUATOR_RESOLUTION = 156543.03392
        const val HANOI_LATITUDE = 21.02
        const val METERS_PER_KILOMETER = 1000
        const val WIDTH_TOLERANCE_DP = 0.00001
        const val CITY_ZOOM = 12.0
        const val NEIGHBORHOOD_ZOOM = 16.0
        const val STREET_ZOOM = 18.0
        const val EXPECTED_STREET_DISTANCE_METERS = 50
        const val TEST_DENSITY = 3f
        val latitudes = listOf(10.75, HANOI_LATITUDE)
        val zoomLevels = listOf(5.0, CITY_ZOOM, NEIGHBORHOOD_ZOOM, STREET_ZOOM, 20.0)
        val widthRangeDp = 44f..108f
    }
}
