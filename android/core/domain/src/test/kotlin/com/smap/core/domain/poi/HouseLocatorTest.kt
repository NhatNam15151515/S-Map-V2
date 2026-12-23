@file:Suppress("MagicNumber")

package com.smap.core.domain.poi

import com.smap.core.domain.model.AddressConfidence
import com.smap.core.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HouseLocatorTest {
    private val origin = GeoPoint(10.0, 106.0)
    private val low = HouseAnchor("66", origin, 1, 0.0, 5.0)
    private val high = HouseAnchor("70", origin, 1, 100.0, 5.0)

    @Test
    fun followsBendWithLateralOffsetAndIgnoresOddNumbers() {
        val match = HouseLocator.locate("68", listOf(low, high, high.copy(number = "69"))) { _, m ->
            assertEquals(50.0, m, 0.01)
            RoadSegment(origin, 100000.0, RoadVertex(40.0, 40.0, 0.0), RoadVertex(100.0, 40.0, 60.0))
        }
        assertEquals(AddressConfidence.INTERPOLATED, match?.confidence)
        assertEquals(106.00035, requireNotNull(match).point.lon, 1e-8)
        assertEquals(10.0 + 10.0 / 111195, match.point.lat, 1e-8)
    }

    @Test
    fun rejectsLongGapsWrongSideAndDisconnectedRoads() {
        for (other in listOf(high.copy(metres = 300.0), high.copy(offset = -5.0), high.copy(line = 2))) {
            val match = HouseLocator.locate("68", listOf(low, other)) { _, _ -> error("No interpolation") }
            assertNull(match)
        }
        assertNull(HouseLocator.locate("200", listOf(low)) { _, _ -> null })
    }

    @Test
    fun prefersExactAlleyOtherwiseUsesOnlyEntrance() {
        val house = low.copy(number = "185/12/4")
        val entrance = high.copy(number = "185")
        fun locate(items: List<HouseAnchor>) = HouseLocator.locate(house.number, items) { _, _ -> null }
        assertEquals(AddressConfidence.EXACT, locate(listOf(entrance, house))?.confidence)
        assertEquals(AddressConfidence.NEAREST_ANCHOR, locate(listOf(entrance))?.confidence)
        assertNull(locate(listOf(house.copy(number = "185/12/2"))))
    }

    @Test
    fun rejectsResetInsideBracketAndCapsDeepFrontages() {
        val reset = low.copy(number = "2", metres = 45.0)
        val m = HouseLocator.locate("68", listOf(low, reset, high)) { _, _ -> error("Crossed reset") }
        assertEquals(AddressConfidence.NEAREST_ANCHOR, m?.confidence)
        val anchors = listOf(low.copy(offset = -30.0), high.copy(offset = -40.0))
        val result = HouseLocator.locate("68", anchors) { _, _ ->
            RoadSegment(origin, 100000.0, RoadVertex(0.0, 0.0, 0.0), RoadVertex(100.0, 100.0, 0.0))
        }
        assertEquals(10.0 - 12.0 / 111195, requireNotNull(result).point.lat, 1e-8)
    }

    @Test
    fun usesMediansForDuplicateObservationsOnSameSide() {
        val observations = listOf(low, low.copy(metres = 20.0, offset = 9.0), high)
        val match = HouseLocator.locate("68", observations) { _, m ->
            assertEquals(55.0, m, 0.01)
            RoadSegment(origin, 100000.0, RoadVertex(0.0, 0.0, 0.0), RoadVertex(100.0, 100.0, 0.0))
        }
        assertEquals(10.0 + 6.0 / 111195, requireNotNull(match).point.lat, 1e-8)
        assertEquals("70", HouseLocator.locate("72", listOf(high, low)) { _, _ -> null }?.nearestNumber)
    }
}
