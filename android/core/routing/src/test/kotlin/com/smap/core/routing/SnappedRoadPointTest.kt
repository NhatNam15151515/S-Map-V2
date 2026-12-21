@file:Suppress("MagicNumber")

package com.smap.core.routing

import com.smap.core.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Test

class SnappedRoadPointTest {
    private val road = SnappedRoadPoint(
        snappedPoint = GeoPoint(10.78, 106.65),
        distanceMeters = 0.0,
        forwardLimitKmh = 50,
        forwardBearingDeg = 90.0
    )

    @Test
    fun `one known limit applies in both directions`() {
        assertEquals(50, road.speedLimitForHeading(90.0))
        assertEquals(50, road.speedLimitForHeading(270.0))
        assertEquals(50, road.speedLimitForHeading(null))
    }

    @Test
    fun `two distinct limits use the matching road direction`() {
        val directional = road.copy(reverseLimitKmh = 40)
        assertEquals(50, directional.speedLimitForHeading(90.0))
        assertEquals(40, directional.speedLimitForHeading(270.0))
        assertEquals(null, directional.speedLimitForHeading(null))
    }
}
