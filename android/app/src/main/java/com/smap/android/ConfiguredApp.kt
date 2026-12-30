@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import com.smap.core.data.province.MultiProvinceTileSource
import com.smap.core.database.datastore.AppThemeMode
import com.smap.core.database.datastore.AppThemePreset
import com.smap.core.database.datastore.SeasonalEffectMode
import com.smap.core.designsystem.component.SeasonalEffect
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.theme.SMapThemePreset
import com.smap.feature.settings.SettingsViewModel
import java.util.Locale

@Composable
internal fun ConfiguredApp(
    activity: ComponentActivity,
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
        SMapTheme(darkTheme = dark, preset = currentPrefs.themePreset.toDesignPreset()) {
            val background = SMapTheme.colors.surface
            LaunchedEffect(activity, dark) {
                val barColor = background.toArgb()
                val style = if (dark) SystemBarStyle.dark(barColor) else SystemBarStyle.light(barColor, barColor)
                activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            Box(Modifier.fillMaxSize().background(background)) {
                SMapNavigation(
                    activity = activity,
                    settings = model,
                    alerts = currentPrefs.speedAlerts,
                    onboardingCompleted = currentPrefs.onboardingCompleted,
                    cachedMapState = currentPrefs.cachedMapState,
                    mapColorSchemeMode = currentPrefs.mapColorSchemeMode,
                    tintMapWithTheme = currentPrefs.tintMapWithTheme,
                    selectedWallpaperFileName = currentPrefs.selectedWallpaperFileName,
                    seasonalEffect = currentPrefs.seasonalEffect.toDesignEffect(),
                    tileSource = tileSource
                )
            }
        }
    }
}

private fun AppThemePreset.toDesignPreset(): SMapThemePreset = when (this) {
    AppThemePreset.DEFAULT -> SMapThemePreset.DEFAULT
    AppThemePreset.SAKURA -> SMapThemePreset.SAKURA
    AppThemePreset.AURORA -> SMapThemePreset.AURORA
    AppThemePreset.OCEAN -> SMapThemePreset.OCEAN
    AppThemePreset.LAVENDER -> SMapThemePreset.LAVENDER
    AppThemePreset.SUNSET -> SMapThemePreset.SUNSET
    AppThemePreset.CHRISTMAS -> SMapThemePreset.CHRISTMAS
    AppThemePreset.TET -> SMapThemePreset.TET
    AppThemePreset.MIDNIGHT -> SMapThemePreset.MIDNIGHT
}

private fun SeasonalEffectMode.toDesignEffect(): SeasonalEffect = when (this) {
    SeasonalEffectMode.NONE -> SeasonalEffect.NONE
    SeasonalEffectMode.SNOW -> SeasonalEffect.SNOW
    SeasonalEffectMode.PEACH_BLOSSOM -> SeasonalEffect.PEACH_BLOSSOM
    SeasonalEffectMode.APRICOT_BLOSSOM -> SeasonalEffect.APRICOT_BLOSSOM
    SeasonalEffectMode.AURORA_STARS -> SeasonalEffect.AURORA_STARS
    SeasonalEffectMode.LAVENDER_PETALS -> SeasonalEffect.LAVENDER_PETALS
}
