package com.smap.android

import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.feature.settings.AccountAction
import com.smap.feature.settings.R as SettingsR
import org.junit.Rule
import org.junit.Test

class AccountActionTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun showsLogoutOnlyAfterSessionExists() {
        val signedIn = mutableStateOf(false)
        val activity = compose.activity
        compose.runOnUiThread {
            activity.setContent { SMapTheme { AccountAction(signedIn.value, true) {} } }
        }
        compose.onNodeWithText(activity.getString(SettingsR.string.login)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(SettingsR.string.logout)).assertDoesNotExist()
        compose.runOnIdle { signedIn.value = true }
        compose.onNodeWithText(activity.getString(SettingsR.string.logout)).assertIsDisplayed()
    }
}
