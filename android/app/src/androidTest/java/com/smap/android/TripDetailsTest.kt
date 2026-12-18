package com.smap.android

import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import com.smap.core.database.codec.TripPayloadCodec
import com.smap.core.database.entity.TripEntity
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.TripLeg
import com.smap.feature.activity.TripDetailsContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TripDetailsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun rendersRecordedGpsAndStreetName() {
        val points = listOf(GeoPoint(10.0, 106.0), GeoPoint(10.1, 106.1))
        val leg = TripLeg("Lê Lợi", 500.0, 60.0, 30.0, 40.0)
        val trip = TripEntity(
            "id", 0L, 60_000L, 500.0, 60L, 30.0, 40.0, "A", "B",
            legsJson = TripPayloadCodec.encodeLegs(listOf(leg)),
            polylineJson = TripPayloadCodec.encodePolyline(points)
        )
        compose.runOnUiThread {
            compose.activity.setContent {
                SMapTheme { TripDetailsContent(trip, { assertEquals(points, it) }, {}) }
            }
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(leg.streetName))
        compose.onNodeWithText(leg.streetName).assertIsDisplayed()
    }
}
