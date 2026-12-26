package com.smap.feature.navigation

import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.navigation.NavigationState
import com.smap.core.routing.CalculatedRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationBannerQueueTest {
    private val sampleQueue = listOf(
        NavigationBannerStep(TurnManeuver.STRAIGHT, "Hẻm 185 Ni Sư Huỳnh Liên", LONG_STEP_M),
        NavigationBannerStep(TurnManeuver.TURN_LEFT, "Ni Sư Huỳnh Liên", MEDIUM_STEP_M),
        NavigationBannerStep(TurnManeuver.TURN_RIGHT, "Âu Cơ", FINAL_STEP_M),
        NavigationBannerStep(TurnManeuver.ARRIVE, "6Seven Restaurant", 0.0)
    )

    @Test
    fun longStraightAbove1kmShowsCurrentStepPrimaryAndNextStepSecondary() {
        val pair = resolveNavigationBanners(
            steps = sampleQueue,
            currentStepIndex = 0,
            remainingDistanceMeters = DIST_1500_M
        )
        assertEquals(TurnManeuver.STRAIGHT, pair.primary.maneuver)
        assertEquals(PrimaryBannerStyle.CONTINUE_STRAIGHT, pair.primary.style)
        assertEquals(DIST_1500_M, pair.primary.distanceMeters, EPSILON)
        assertEquals("Hẻm 185 Ni Sư Huỳnh Liên", pair.primary.streetName)

        val secondary = requireNotNull(pair.secondary)
        assertEquals(TurnManeuver.TURN_LEFT, secondary.maneuver)
        assertEquals("Ni Sư Huỳnh Liên", secondary.streetName)
        assertFalse(secondary.showThenPrefix)
    }

    @Test
    fun approachingTurnAt950mPromotesNextStepAndPreviewsStepAfter() {
        val pair = resolveNavigationBanners(
            steps = sampleQueue,
            currentStepIndex = 0,
            remainingDistanceMeters = DIST_950_M
        )
        assertEquals(TurnManeuver.TURN_LEFT, pair.primary.maneuver)
        assertEquals(PrimaryBannerStyle.TURN_ACTION, pair.primary.style)
        assertEquals(DIST_950_M, pair.primary.distanceMeters, EPSILON)
        assertEquals("Ni Sư Huỳnh Liên", pair.primary.streetName)

        val secondary = requireNotNull(pair.secondary)
        assertEquals(TurnManeuver.TURN_RIGHT, secondary.maneuver)
        assertEquals("Âu Cơ", secondary.streetName)
        assertTrue(secondary.showThenPrefix)
    }

    @Test
    fun short16mDeparturePromotesFirstTurnImmediately() {
        val pair = resolveNavigationBanners(
            steps = sampleQueue,
            currentStepIndex = 0,
            remainingDistanceMeters = DIST_16_M
        )
        assertEquals(TurnManeuver.TURN_LEFT, pair.primary.maneuver)
        assertEquals(DIST_16_M, pair.primary.distanceMeters, EPSILON)
        assertEquals("Ni Sư Huỳnh Liên", pair.primary.streetName)
        assertNotNull(pair.secondary)
        assertEquals(TurnManeuver.TURN_RIGHT, pair.secondary?.maneuver)
        assertEquals("Âu Cơ", pair.secondary?.streetName)
        assertTrue(pair.secondary?.showThenPrefix == true)
    }

    @Test
    fun advancingStepIndexShiftsSlidingWindowAndHidesSecondaryOnArrive() {
        val midPair = resolveNavigationBanners(
            steps = sampleQueue,
            currentStepIndex = 1,
            remainingDistanceMeters = DIST_300_M
        )
        assertEquals(TurnManeuver.TURN_RIGHT, midPair.primary.maneuver)
        assertEquals("Âu Cơ", midPair.primary.streetName)
        assertEquals(TurnManeuver.ARRIVE, midPair.secondary?.maneuver)

        val finalPair = resolveNavigationBanners(
            steps = sampleQueue,
            currentStepIndex = 2,
            remainingDistanceMeters = DIST_120_M
        )
        assertEquals(TurnManeuver.ARRIVE, finalPair.primary.maneuver)
        assertEquals(PrimaryBannerStyle.ARRIVE, finalPair.primary.style)
        assertEquals("6Seven Restaurant", finalPair.primary.streetName)
        assertNull(finalPair.secondary)
    }

    @Test
    fun blankStreetNameUsesTowardStreetOnStraightAndCleanActionOnTurn() {
        val namelessQueue = listOf(
            NavigationBannerStep(TurnManeuver.STRAIGHT, "", DIST_1400_M),
            NavigationBannerStep(TurnManeuver.TURN_LEFT, "", DIST_200_M),
            NavigationBannerStep(TurnManeuver.ARRIVE, "", 0.0)
        )
        val farPair = resolveNavigationBanners(namelessQueue, 0, DIST_1200_M)
        assertEquals("", farPair.primary.streetName)
        assertEquals("", farPair.primary.towardStreetName)
        assertEquals("", farPair.secondary?.streetName)

        val nearPair = resolveNavigationBanners(namelessQueue, 0, DIST_200_M)
        assertEquals(TurnManeuver.TURN_LEFT, nearPair.primary.maneuver)
        assertEquals("", nearPair.primary.streetName)
    }

    @Test
    fun rerouteResetsQueueFromActiveRouteImmediately() {
        val reroutedSteps = listOf(
            RouteStep("Lạc Long Quân", DIST_120_M, REROUTE_LEG1_SEC, 0, 1, maneuver = TurnManeuver.STRAIGHT),
            RouteStep("Âu Cơ", DIST_500_M, REROUTE_LEG2_SEC, 1, 2, maneuver = TurnManeuver.U_TURN_LEFT),
            RouteStep("Điểm đến mới", 0.0, 0.0, 2, 2, maneuver = TurnManeuver.ARRIVE)
        )
        val navState = NavigationState(
            activeRoute = CalculatedRoute(emptyList(), reroutedSteps, REROUTE_TOTAL_M, REROUTE_TOTAL_SEC),
            currentStepIndex = 0,
            distanceToNextTurnMeters = DIST_85_M
        )
        val pair = resolveNavigationBanners(navState)
        assertEquals(TurnManeuver.U_TURN_LEFT, pair.primary.maneuver)
        assertEquals("Âu Cơ", pair.primary.streetName)
        assertEquals(TurnManeuver.ARRIVE, pair.secondary?.maneuver)
        assertTrue(pair.secondary?.showThenPrefix == true)
    }

    private companion object {
        const val EPSILON = 0.01
        const val LONG_STEP_M = 1_600.0
        const val MEDIUM_STEP_M = 350.0
        const val FINAL_STEP_M = 800.0
        const val DIST_1500_M = 1_500.0
        const val DIST_1400_M = 1_400.0
        const val DIST_1200_M = 1_200.0
        const val DIST_950_M = 950.0
        const val DIST_500_M = 500.0
        const val DIST_300_M = 300.0
        const val DIST_200_M = 200.0
        const val DIST_120_M = 120.0
        const val DIST_85_M = 85.0
        const val DIST_16_M = 16.0
        const val REROUTE_LEG1_SEC = 20.0
        const val REROUTE_LEG2_SEC = 60.0
        const val REROUTE_TOTAL_M = 620.0
        const val REROUTE_TOTAL_SEC = 80.0
    }
}
