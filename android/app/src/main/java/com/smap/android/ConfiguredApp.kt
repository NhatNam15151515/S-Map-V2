@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.app.Activity
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import com.smap.core.data.province.MultiProvinceTileSource
import com.smap.core.database.datastore.AppThemeMode
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.feature.settings.SettingsViewModel
import java.util.Locale

@Composable
internal fun ConfiguredApp(
    activity: Activity,
    tileSource: MultiProvinceTileSource? = null
) {
    val model: SettingsViewModel = hiltViewModel()
    val prefs by model.preferences.collectAsState(initial = null)
    val currentPrefs = prefs ?: return
    val config = LocalConfiguration.current
    val localized = remember(config, currentPrefs.locale) {
        ContextThemeWrapper(activity, activity.theme).apply {
            applyOverrideConfiguration(
                Configuration(config).apply { setLocale(Locale.forLanguageTag(currentPrefs.locale)) }
            )
        }
    }
    val dark = when (currentPrefs.themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    CompositionLocalProvider(
        LocalConfiguration provides localized.resources.configuration,
        LocalContext provides localized
    ) {
        SMapTheme(darkTheme = dark, mapOverlay = true) {
            SMapNavigation(
                activity = activity,
                settings = model,
                alerts = currentPrefs.speedAlerts,
                onboardingCompleted = currentPrefs.onboardingCompleted,
                cachedMapState = currentPrefs.cachedMapState,
                tileSource = tileSource
            )
        }
    }
}
