package com.smap.android

import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.feature.contribution.PoiContributionAction
import com.smap.feature.contribution.PoiContributionDraft
import com.smap.feature.contribution.PoiContributionSheet
import com.smap.feature.contribution.R as PoiR
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PoiUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun formValidatesNameAndPreservesMapCoordinates() {
        val draft = PoiContributionDraft(point = GeoPoint(1.0, 1.0))
        var saved: PoiContributionDraft? = null
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent {
                SMapTheme {
                    PoiContributionSheet(PoiContributionAction.CREATE, draft, {}, { saved = it })
                }
            }
        }
        val save = compose.onNodeWithText(activity.getString(PoiR.string.poi_form_save_new))
        save.performScrollTo().performClick()
        compose.onNodeWithText(activity.getString(PoiR.string.poi_form_name_required))
            .performScrollTo().assertIsDisplayed()
        val name = activity.getString(PoiR.string.poi_category_coffee)
        compose.onAllNodes(hasSetTextAction())[0].performScrollTo().performTextInput(name)
        save.performScrollTo().performClick()
        compose.runOnIdle { assertEquals(draft.copy(name = name), saved) }
    }
}
