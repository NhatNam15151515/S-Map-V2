package com.smap.android

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.navigation.NavigationState
import com.smap.core.navigation.NavigationStatus
import com.smap.core.routing.CalculatedRoute
import com.smap.feature.navigation.NavigationHud
import com.smap.feature.navigation.R as NavigationR
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class NavigationHudTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun showsTurnEtaAndDispatchesNavigationActions() {
        var stopped = false
        var recentered = false
        val route = CalculatedRoute(
            polyline = listOf(GeoPoint(10.0, 106.0), GeoPoint(10.1, 106.1)),
            steps = listOf(
                RouteStep("Le Loi", 500.0, 60.0, 0, 1),
                RouteStep("Tran Hung Dao", 800.0, 120.0, 1, 1)
            ),
            distanceMeters = 4_200.0,
            durationSeconds = 1_800.0
        )
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    Box {
                        NavigationHud(
                            state = NavigationState(
                                status = NavigationStatus.NAVIGATING,
                                activeRoute = route,
                                currentStepIndex = 0,
                                distanceToNextTurnMeters = 120.0,
                                remainingDistanceMeters = 4_200.0,
                                remainingDurationSeconds = 1_800.0,
                                currentManeuver = TurnManeuver.TURN_RIGHT,
                                nextManeuver = TurnManeuver.STRAIGHT,
                                nextStreetName = "Tran Hung Dao"
                            ),
                            onStop = { stopped = true },
                            onRecenter = { recentered = true }
                        )
                    }
                }
            }
        }
        compose.onNodeWithText(activity.getString(NavigationR.string.navigation_turn_distance, "120 m"))
            .assertIsDisplayed()
        compose.onNodeWithText("Le Loi").assertIsDisplayed()
        compose.onNodeWithText(activity.getString(NavigationR.string.navigation_after))
            .assertIsDisplayed()
        compose.onNodeWithText("Tran Hung Dao").assertIsDisplayed()
        compose.onNodeWithText(activity.getString(NavigationR.string.navigation_eta, "30 min"))
            .assertIsDisplayed()
        compose.onNodeWithContentDescription(activity.getString(NavigationR.string.navigation_maneuver_right))
            .assertIsDisplayed()
        compose.onNodeWithContentDescription(activity.getString(NavigationR.string.navigation_maneuver_straight))
            .assertIsDisplayed()
        compose.onNodeWithContentDescription(activity.getString(NavigationR.string.navigation_recenter))
            .performClick()
        compose.onNodeWithContentDescription(activity.getString(NavigationR.string.navigation_stop))
            .performClick()
        compose.runOnIdle {
            assertEquals(true, recentered)
            assertEquals(true, stopped)
        }
    }
}
