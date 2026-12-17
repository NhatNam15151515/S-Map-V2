@file:Suppress("MagicNumber")

package com.smap.core.domain.safety

import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.HazardType
import com.smap.core.domain.model.PoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.SpeedSource
import com.smap.core.domain.model.TrafficHazard
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.domain.trip.TripLegExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainEnginesTest {
    @Test
    fun speedLimitAlertEvaluatorTriggersUpcomingAndOverspeedWithCooldown() {
        val evaluator = SpeedLimitAlertEvaluator()

        val upcoming = evaluator.evaluate(
            SpeedAlertInput(
                currentSpeedKmh = 45.0,
                activeLimitKmh = 60,
                upcomingLimitKmh = 50,
                distanceToUpcomingMeters = 18.0,
                nowMs = 1_000L
            )
        )
        assertEquals(SpeedAlertKind.UPCOMING_LIMIT_FAR, upcoming.kind)
        assertTrue(upcoming.shouldSpeak)

        val over1 = evaluator.evaluate(
            SpeedAlertInput(
                currentSpeedKmh = 55.0,
                activeLimitKmh = 50,
                nowMs = 5_000L
            )
        )
        assertEquals(SpeedAlertKind.OVERSPEED, over1.kind)
        assertTrue(over1.shouldSpeak)

        val overCooldown = evaluator.evaluate(
            SpeedAlertInput(
                currentSpeedKmh = 56.0,
                activeLimitKmh = 50,
                nowMs = 10_000L
            )
        )
        assertEquals(SpeedAlertKind.OVERSPEED, overCooldown.kind)
        assertFalse(overCooldown.shouldSpeak)
    }

    @Test
    fun trafficHazardMatcherFiltersParallelRoadsAndOppositeDirection() {
        val route = listOf(
            GeoPoint(10.7700, 106.6500),
            GeoPoint(10.7720, 106.6500)
        )
        val hazards = listOf(
            TrafficHazard("cam-ok", HazardType.SPEED_CAMERA, GeoPoint(10.7707, 106.6500), 50, 5.0),
            TrafficHazard("cam-opposite", HazardType.SPEED_CAMERA, GeoPoint(10.7707, 106.6500), 50, 180.0),
            TrafficHazard("cam-parallel", HazardType.SPEED_CAMERA, GeoPoint(10.7707, 106.6505), 50, 0.0)
        )
        val matched = TrafficHazardRouteMatcher.matchAhead(
            routePolyline = route,
            userAlongTrackMeters = 0.0,
            userHeadingDeg = 0.0,
            hazards = hazards
        )
        assertEquals(1, matched.size)
        assertEquals("cam-ok", matched.first().hazard.id)
    }

    @Test
    fun speedLimitContributionPrioritizesManualOverOsmOverAi() {
        val userPos = GeoPoint(10.7800, 106.6600)
        val candidates = listOf(
            SpeedLimitContribution("ai", userPos, 60, 90.0, SpeedSource.AI_OFFLINE),
            SpeedLimitContribution("osm", userPos, 50, 90.0, SpeedSource.OSM),
            SpeedLimitContribution("manual", userPos, 40, 95.0, SpeedSource.USER_MANUAL),
            SpeedLimitContribution("opp", userPos, 30, 270.0, SpeedSource.USER_MANUAL)
        )
        val best = SpeedLimitContributionMatcher.resolveBestMatch(userPos, 90.0, candidates)
        assertNotNull(best)
        assertEquals("manual", best!!.id)
        assertEquals(40, best.speedLimitKmh)
    }

    @Test
    fun stabilityFilterConfirmsAfterTwoHighConfidenceFramesInWindow() {
        val filter = SpeedSignStabilityFilter()
        assertNull(filter.submit(SpeedSignDetection(50, 0.70, 1_000L)))
        assertNull(filter.submit(SpeedSignDetection(50, 0.85, 2_000L)))
        assertEquals(50, filter.submit(SpeedSignDetection(50, 0.88, 4_500L)))
    }

    @Test
    fun poiOverlayMergesCreateAndUpdateAndFiltersDiacriticInsensitive() {
        val base = listOf(
            PoiItem("node/1", "Quán Cà Phê Cũ", "quan ca phe cu", GeoPoint(10.78, 106.68), address = "Âu Cơ")
        )
        val contribs = listOf(
            PoiContribution("c1", PoiActionType.UPDATE, "node/1", "Cà Phê Độc Lập", GeoPoint(10.78, 106.68)),
            PoiContribution("c2", PoiActionType.CREATE, null, "Phở Hòa Pasteur", GeoPoint(10.79, 106.69))
        )
        val merged = PoiContributionOverlayHelper.applyOverlay(base, contribs)
        assertEquals(2, merged.size)

        val found = PoiContributionOverlayHelper.filterPois(
            pois = merged,
            query = "pho hoa",
            bounds = GeoBounds(10.77, 10.80, 106.67, 106.70)
        )
        assertEquals(1, found.size)
        assertEquals("Phở Hòa Pasteur", found.first().name)
    }

    @Test
    fun tripLegExtractorMergesSameStreetAndPreservesRealNames() {
        val steps = listOf(
            RouteStep("Hồng Lạc", 120.0, 20.0, 0, 1),
            RouteStep("Hồng Lạc", 80.0, 15.0, 1, 2),
            RouteStep("Âu Cơ", 350.0, 50.0, 2, 3),
            RouteStep("Độc Lập", 500.0, 70.0, 3, 4)
        )
        val legs = TripLegExtractor.extractLegs(steps)
        assertEquals(3, legs.size)
        assertEquals("Hồng Lạc", legs[0].streetName)
        assertEquals(200.0, legs[0].distanceMeters, 0.01)
        assertEquals("Âu Cơ", legs[1].streetName)
        assertEquals("Độc Lập", legs[2].streetName)
    }
}
