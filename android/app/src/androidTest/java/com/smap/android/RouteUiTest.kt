package com.smap.android

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.hilt.navigation.compose.hiltViewModel
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.feature.routing.DrawingControls
import com.smap.feature.routing.DrawingTarget
import com.smap.feature.routing.R as RouteR
import com.smap.feature.routing.RouteDrawingViewModel
import com.smap.feature.routing.append
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RouteUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun addCenterAndReverseStops() {
        val activity = compose.activity
        val first = GeoPoint(1.0, 1.0)
        val second = GeoPoint(2.0, 2.0)
        lateinit var model: RouteDrawingViewModel
        var searchOpened = false
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    Box {
                        model = hiltViewModel()
                        DrawingTarget(second, model, onPickCenter = { model.append(second) })
                        DrawingControls(model, true, onSearch = { searchOpened = true })
                    }
                }
            }
        }
        compose.runOnIdle { model.change(listOf(first)) }
        compose.onNodeWithText(activity.getString(RouteR.string.route_add)).performClick()
        compose.onNodeWithContentDescription(activity.getString(RouteR.string.route_target)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(RouteR.string.route_points, 2)).performClick()
        compose.onNodeWithText(activity.getString(RouteR.string.route_reverse)).performClick()
        compose.runOnIdle { assertEquals(listOf(second, first), model.ui.value.points) }
        compose.onNodeWithText(activity.getString(RouteR.string.route_search)).performClick()
        compose.runOnIdle { assertEquals(true, searchOpened) }
    }
}
