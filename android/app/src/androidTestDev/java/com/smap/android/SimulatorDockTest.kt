package com.smap.android

import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.location.DevGpsSimulatorController
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SimulatorDockTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun directionMovesPuckWithoutActiveRoute() {
        val gps = DevGpsSimulatorController()
        val start = gps.currentPosition
        val activity = compose.activity
        compose.runOnUiThread { activity.setContent { SMapTheme { SimulatorDock(gps, false) } } }
        compose.onNodeWithText(activity.getString(R.string.sim_play)).assertIsNotEnabled()
        val north = activity.resources.getStringArray(R.array.sim_directions).first()
        compose.onNodeWithText(north).performScrollTo().performClick()
        compose.runOnIdle { assertTrue(gps.currentPosition.lat > start.lat) }
    }
}
