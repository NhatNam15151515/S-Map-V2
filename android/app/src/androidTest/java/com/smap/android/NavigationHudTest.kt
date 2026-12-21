package com.smap.android

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.smap.core.database.datastore.SpeedAlertPreferences
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.navigation.NavigationState
import com.smap.core.navigation.NavigationStatus
import com.smap.core.navigation.SpeedLimitChoice
import com.smap.core.navigation.SpeedLimitConflict
import com.smap.core.routing.CalculatedRoute
import com.smap.feature.navigation.NavigationHud
import com.smap.feature.navigation.NavigationHudActions
import com.smap.feature.navigation.R as NavigationR
import com.smap.feature.navigation.SpeedometerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NavigationHudTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun speedLimitConflictOffersRoadAndPersonalLimits() {
        val conflict = SpeedLimitConflict(50, 40)
        var selected: Pair<SpeedLimitConflict, SpeedLimitChoice>? = null
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    Box(Modifier.fillMaxSize()) {
                        NavigationHud(
                            state = NavigationState(),
                            freeDrive = NavigationState(activeSpeedLimitKmh = 50, speedLimitConflict = conflict),
                            actions = NavigationHudActions(
                                onSpeedLimitConflictChoice = { limits, choice -> selected = limits to choice }
                            )
                        )
                    }
                }
            }
        }

        compose.onNodeWithText(activity.getString(NavigationR.string.navigation_speed_conflict_road, 50))
            .assertIsDisplayed()
        compose.onNodeWithText(activity.getString(NavigationR.string.navigation_speed_conflict_personal, 40))
            .performClick()
        compose.runOnIdle { assertEquals(conflict to SpeedLimitChoice.PERSONAL, selected) }
    }

    @Test
    fun speedLimitRemainsVisibleAfterOverspeedWarningFinishesFlashing() {
        val fix = mutableStateOf(NavigationState(currentSpeedKmh = 35.0, activeSpeedLimitKmh = 50))
        var voiceWarnings = 0
        val settings = SpeedAlertPreferences(vibrationEnabled = false)
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    Box(Modifier.fillMaxSize()) {
                        NavigationHud(
                            state = NavigationState(),
                            freeDrive = fix.value,
                            actions = NavigationHudActions(
                                speedAlertsEnabled = true,
                                speedAlerts = settings,
                                speakOverspeed = { voiceWarnings++ }
                            )
                        )
                    }
                }
            }
        }

        val limit = compose.onNodeWithText("50")
        limit.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { fix.value = fix.value.copy(currentSpeedKmh = 65.0) }
            compose.mainClock.advanceTimeBy(32)
            compose.runOnIdle { assertEquals(1, voiceWarnings) }
            // Allow the initial pulses to finish, including frame boundaries between pulses.
            compose.mainClock.advanceTimeBy(settings.initialSeconds * 1_200L)
            limit.assertIsDisplayed()

            compose.runOnIdle { fix.value = fix.value.copy(currentSpeedKmh = 35.0) }
            compose.mainClock.advanceTimeBy(32)
            limit.assertIsDisplayed()
            compose.runOnIdle { assertEquals(1, voiceWarnings) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun etaPillCanBeDraggedByItsInfoArea() {
        val route = CalculatedRoute(
            polyline = listOf(GeoPoint(10.0, 106.0), GeoPoint(10.1, 106.1)),
            steps = listOf(RouteStep("Le Loi", 500.0, 60.0, 0, 1)),
            distanceMeters = 4_200.0,
            durationSeconds = 1_800.0
        )
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    Box(Modifier.fillMaxSize()) {
                        NavigationHud(
                            state = NavigationState(
                                status = NavigationStatus.NAVIGATING,
                                activeRoute = route,
                                remainingDistanceMeters = 4_200.0,
                                remainingDurationSeconds = 1_800.0
                            ),
                            actions = NavigationHudActions(speedAlertsEnabled = false)
                        )
                    }
                }
            }
        }

        val eta = compose.onNodeWithText(activity.getString(NavigationR.string.navigation_eta, "30 min"))
        val topBeforeDrag = eta.fetchSemanticsNode().boundsInRoot.top
        eta.performTouchInput { swipeUp() }
        val topAfterDrag = eta.fetchSemanticsNode().boundsInRoot.top

        assertTrue(topAfterDrag < topBeforeDrag)
    }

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
                            actions = NavigationHudActions(
                                onStop = { stopped = true },
                                onRecenter = { recentered = true }
                            )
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

    @Test
    fun speedometerOpensQuickPickerAndSendsSelectedLimitWithCurrentDirection() {
        var selectedLimit = 0
        var selectedPoint: GeoPoint? = null
        var selectedHeading = 0.0
        val position = GeoPoint(10.78, 106.65)
        val route = CalculatedRoute(
            polyline = listOf(position, GeoPoint(10.79, 106.66)),
            steps = listOf(RouteStep("Le Loi", 500.0, 60.0, 0, 1)),
            distanceMeters = 1_000.0,
            durationSeconds = 300.0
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
                                snappedPosition = position,
                                cameraBearingDeg = 90.0,
                                currentSpeedKmh = 42.0,
                                activeSpeedLimitKmh = 50
                            ),
                            actions = NavigationHudActions(
                                speedometerState = SpeedometerUiState(),
                                onSpeedLimitSelected = { limit, point, heading ->
                                    selectedLimit = limit
                                    selectedPoint = point
                                    selectedHeading = checkNotNull(heading)
                                }
                            )
                        )
                    }
                }
            }
        }

        compose.onNodeWithText(activity.getString(NavigationR.string.navigation_speed_value, 42))
            .assertIsDisplayed()
        compose.onNodeWithContentDescription(activity.getString(NavigationR.string.navigation_speed_picker_open))
            .performClick()
        compose.onNodeWithText(activity.getString(NavigationR.string.navigation_speed_picker_title))
            .assertIsDisplayed()
        compose.onNodeWithText(activity.getString(NavigationR.string.navigation_speed_option, 60))
            .performClick()
        compose.runOnIdle {
            assertEquals(60, selectedLimit)
            assertEquals(position, selectedPoint)
            assertEquals(90.0, selectedHeading, 0.0)
        }
    }
}
