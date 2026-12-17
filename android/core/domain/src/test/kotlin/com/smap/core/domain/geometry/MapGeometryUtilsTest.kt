@file:Suppress("MagicNumber")

package com.smap.core.domain.geometry

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.navigation.IncrementalRerouteHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapGeometryUtilsTest {
    @Test
    fun haversineAndBearingMatchExpectedValues() {
        val start = GeoPoint(lat = 10.7700, lon = 106.6500)
        val north = GeoPoint(lat = 10.7710, lon = 106.6500)

        val dist = MapGeometryUtils.haversineMeters(start, north)
        assertTrue("Expected ~111m, got $dist", dist in 105.0..118.0)

        val bearing = MapGeometryUtils.bearingDegrees(start, north)
        assertEquals(0.0, bearing, 1.0)
        assertEquals(20.0, MapGeometryUtils.angularDiffDegrees(350.0, 10.0), 0.01)
    }

    @Test
    fun projectPointOntoPolylineAndLookaheadBearing() {
        val route = listOf(
            GeoPoint(10.7700, 106.6500),
            GeoPoint(10.7710, 106.6500),
            GeoPoint(10.7720, 106.6500)
        )
        val probe = GeoPoint(10.7705, 106.6501)
        val proj = MapGeometryUtils.projectPointOntoPolyline(probe, route)
        assertNotNull(proj)
        assertEquals(0, proj!!.segmentIndex)
        assertTrue("Cross-track should be ~11m, got ${proj.crossTrackMeters}", proj.crossTrackMeters in 8.0..15.0)

        val lookahead = MapGeometryUtils.lookaheadBearingDegrees(route, proj.alongTrackMeters)
        assertNotNull(lookahead)
        assertEquals(0.0, lookahead!!, 1.0)
    }

    @Test
    fun incrementalRerouteFindsAnchorAndSplicesUntouchedTail() {
        val route = listOf(
            GeoPoint(10.7700, 106.6500),
            GeoPoint(10.7710, 106.6500),
            GeoPoint(10.7720, 106.6500),
            GeoPoint(10.7730, 106.6500),
            GeoPoint(10.7740, 106.6500)
        )
        val deviated = GeoPoint(10.7702, 106.6506)
        val anchor = IncrementalRerouteHelper.findRejoinAnchor(deviated, route)
        assertNotNull(anchor)
        assertTrue("Anchor should be ahead of start", anchor!!.anchorIndex in 1..route.lastIndex)

        val bridge = listOf(deviated, anchor.anchorPoint)
        val spliced = IncrementalRerouteHelper.spliceRoute(bridge, route, anchor.anchorIndex)
        assertEquals(deviated, spliced.first())
        assertEquals(route.last(), spliced.last())
    }
}
