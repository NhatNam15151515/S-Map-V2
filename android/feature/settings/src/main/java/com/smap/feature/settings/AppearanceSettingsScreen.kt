@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smap.core.database.datastore.AppThemeMode
import com.smap.core.database.datastore.UserPreferences
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.SMapSlidingTextRow
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState

@Composable
@Suppress("LongParameterList")
fun AppearanceSettingsScreen(
    model: SettingsViewModel,
    onBack: () -> Unit,
    onOpenWallpaper: () -> Unit,
    backdropHaze: HazeState? = null,
    bottomContentPadding: Dp = 0.dp
) {
    val prefs by model.preferences.collectAsState(UserPreferences())
    LazyColumn(
        contentPadding = PaddingValues(
            start = SMapTheme.spacing.md,
            top = SMapTheme.spacing.md,
            end = SMapTheme.spacing.md,
            bottom = SMapTheme.spacing.md + bottomContentPadding
        ),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item { AppearanceHeader(onBack, backdropHaze) }
        item { AppearanceDisplayCard(prefs, model, backdropHaze) }
        item { AppearanceThemeCard(prefs, model, backdropHaze) }
        item { AppearanceEffectCard(prefs, model, backdropHaze) }
        item {
            SettingsLink(
                label = R.string.app_wallpaper_settings,
                onOpen = onOpenWallpaper,
                hazeState = backdropHaze
            )
        }
    }
}

@Composable
private fun AppearanceHeader(onBack: () -> Unit, hazeState: HazeState?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        LiquidGlassIconButton(
            onClick = onBack,
            contentDescription = stringResource(DesignSystemR.string.common_back),
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            hazeState = hazeState
        )
        Text(
            text = stringResource(R.string.appearance_settings_title),
            style = SMapTheme.typography.title,
            color = SMapTheme.colors.content
        )
    }
}

@Composable
private fun AppearanceDisplayCard(
    prefs: UserPreferences,
    model: SettingsViewModel,
    hazeState: HazeState?
) {
    SettingsCard(hazeState = hazeState) {
        Text(
            text = stringResource(R.string.theme),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
        SMapSlidingTextRow(
            items = AppThemeMode.entries,
            selected = prefs.themeMode,
            onSelect = model::theme,
            label = { stringResource(themeLabel(it)) },
            hazeState = hazeState
        )
        MapColorSchemeSelector(
            selected = prefs.mapColorSchemeMode,
            onSelect = model::mapColorSchemeMode,
            hazeState = hazeState
        )
        Toggle(R.string.tint_map_with_theme, prefs.tintMapWithTheme, model::tintMapWithTheme)
    }
}

@Composable
private fun AppearanceThemeCard(
    prefs: UserPreferences,
    model: SettingsViewModel,
    hazeState: HazeState?
) {
    SettingsCard(hazeState = hazeState) {
        Text(
            text = stringResource(R.string.theme_preset_title),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
        ThemePresetGallery(
            selected = prefs.themePreset,
            onSelect = model::themePreset,
            hazeState = hazeState
        )
    }
}

@Composable
private fun AppearanceEffectCard(
    prefs: UserPreferences,
    model: SettingsViewModel,
    hazeState: HazeState?
) {
    SettingsCard(hazeState = hazeState) {
        Text(
            text = stringResource(R.string.seasonal_effect_title),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
        SeasonalEffectGallery(
            selected = prefs.seasonalEffect,
            onSelect = model::seasonalEffect,
            hazeState = hazeState
        )
    }
}

private fun themeLabel(mode: AppThemeMode): Int = when (mode) {
    AppThemeMode.SYSTEM -> R.string.system_theme
    AppThemeMode.LIGHT -> R.string.light
    AppThemeMode.DARK -> R.string.dark
}
