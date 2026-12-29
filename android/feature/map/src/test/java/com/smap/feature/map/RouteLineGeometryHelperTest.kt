package com.smap.feature.map

import com.smap.core.designsystem.tokens.SMapRouteLines
import com.smap.core.domain.config.NavigationConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteLineGeometryHelperTest {
    @Test
    fun widthAndArrowScaleStayCompactUntilStreetZoomAndGrowAtIntersections() {
        assertEquals(OVERVIEW_ZOOM, routeLineStops.first().zoom, TOLERANCE)
        assertEquals(ARROW_START, ARROW_MIN_ZOOM, TOLERANCE)
        assertTrue(routeLineStops.any { it.zoom == ARROW_MIN_ZOOM && it.scale < 1f })
        assertTrue(routeLineStops.zipWithNext().all { (a, b) -> a.zoom < b.zoom && a.scale <= b.scale })
        assertEquals(1f, routeLineStops.single { it.zoom == STREET_START }.scale, TOLERANCE)
        assertEquals(1f, routeLineStops.single { it.zoom == STREET_END }.scale, TOLERANCE)
        assertEquals(INTERSECTION_SCALE, routeLineStops.single { it.zoom == INTERSECTION }.scale, TOLERANCE)
        assertEquals(MAX_ZOOM, routeLineStops.last().zoom, TOLERANCE)
        assertEquals(MAX_SCALE, routeLineStops.last().scale, TOLERANCE)
    }

    @Test
    fun everyStopPreservesCasingThicknessAndAlternativeHierarchy() {
        val tokens = SMapRouteLines
        val border = tokens.casingWidth.value - tokens.mainWidth.value
        for (stop in routeLineStops) {
            val main = stop.main(tokens)
            assertTrue(stop.alternative(tokens) > 0f)
            assertTrue(stop.alternative(tokens) < main)
            assertTrue(main < stop.casing(tokens))
            assertEquals(border, stop.casing(tokens) - main, TOLERANCE)
            assertEquals(tokens.mainWidth.value * stop.scale, main, TOLERANCE)
        }
    }

    @Test
    fun headingIsClockwiseRelativeToCameraAcrossNorth() {
        assertEquals(EAST, relativePuckBearing(NORTH, WEST), TOLERANCE)
        assertEquals(WEST.toFloat(), relativePuckBearing(NORTH, EAST.toDouble()), TOLERANCE)
        assertEquals(0f, relativePuckBearing(WEST, WEST), TOLERANCE)
        assertEquals(EAST, relativePuckBearing(-WEST, NORTH), TOLERANCE)
    }

    @Test
    fun stationaryOrMissingHeadingKeepsLastValidDirectionAndMovingNorthIsValid() {
        val moving = NavigationConfig.STATIONARY_SPEED_MPS
        assertNull(stablePuckBearing(WEST, 0.0, null))
        assertEquals(WEST, stablePuckBearing(NORTH, moving / 2, WEST))
        assertEquals(WEST, stablePuckBearing(null, moving, WEST))
        assertNull(stablePuckBearing(Double.NaN, moving, null))
        assertEquals(NORTH, stablePuckBearing(NORTH, moving, WEST))
    }

    private companion object {
        const val TOLERANCE = 0.0001f
        const val OVERVIEW_ZOOM = 10f
        const val ARROW_START = 13f
        const val STREET_START = 14f
        const val STREET_END = 16f
        const val INTERSECTION = 17f
        const val INTERSECTION_SCALE = 1.5f
        const val MAX_ZOOM = 20f
        const val MAX_SCALE = 2.2f
        const val NORTH = 0.0
        const val EAST = 90f
        const val WEST = 270.0
    }
}
