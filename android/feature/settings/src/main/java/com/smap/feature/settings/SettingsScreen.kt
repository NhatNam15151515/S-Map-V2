@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.smap.core.database.datastore.AppThemeMode
import com.smap.core.database.datastore.AppThemePreset
import com.smap.core.database.datastore.SeasonalEffectMode
import com.smap.core.database.datastore.UserPreferences
import com.smap.core.designsystem.component.LiquidGlassIconButton
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.SMapSegmentedTabs
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState

@Composable
@Suppress("LongParameterList")
fun SettingsScreen(
    model: SettingsViewModel,
    activity: Activity,
    url: String,
    clientId: String,
    provinceMap: ProvinceMapViewModel = hiltViewModel(),
    backdropHaze: HazeState? = null,
    bottomContentPadding: Dp = 0.dp,
    onOpenSpeedAlerts: () -> Unit,
    onOpenMapContributions: () -> Unit,
    onOpenWallpaper: () -> Unit = {}
) {
    val prefs by model.preferences.collectAsState(UserPreferences())
    val packs by model.packs.collectAsState()
    val mapGate by provinceMap.mapGate.collectAsState()
    LaunchedEffect(model, mapGate) { model.refreshPacks() }
    LazyColumn(
        contentPadding = PaddingValues(
            start = SMapTheme.spacing.md,
            top = SMapTheme.spacing.md,
            end = SMapTheme.spacing.md,
            bottom = SMapTheme.spacing.md + bottomContentPadding
        ),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item { Text(stringResource(R.string.settings_title), style = SMapTheme.typography.title) }
        item { AccountCard(model, activity, url, clientId, backdropHaze) }
        item { ProvinceMapPanel(provinceMap, backdropHaze) }
        item {
            SettingsCard(hazeState = backdropHaze) {
                Text(stringResource(R.string.offline))
                Text(stringResource(R.string.packs, packs.base, packs.overlay))
            }
        }
        item {
            SettingsCard(hazeState = backdropHaze) {
                Text(stringResource(R.string.theme))
                Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
                    AppThemeMode.entries.forEach { mode ->
                        Option(prefs.themeMode == mode, themeLabel(mode)) { model.theme(mode) }
                    }
                }
                Text(stringResource(R.string.language))
                Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
                    Option(prefs.locale == VI, R.string.vietnamese) { model.language(VI) }
                    Option(prefs.locale == EN, R.string.english) { model.language(EN) }
                }
            }
        }
        item { SeasonalThemeSection(prefs, model, backdropHaze) }
        item {
            SettingsLink(R.string.app_wallpaper_settings, onOpenWallpaper, backdropHaze)
        }
        item {
            SettingsLink(R.string.speed_alert_settings, onOpenSpeedAlerts, backdropHaze)
        }
        item { SettingsLink(R.string.map_contributions, onOpenMapContributions, backdropHaze) }
    }
}

@Composable
private fun SeasonalThemeSection(
    prefs: UserPreferences,
    model: SettingsViewModel,
    hazeState: HazeState?
) {
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
        Text(
            stringResource(R.string.seasonal_effect_title),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
        SMapSegmentedTabs(
            items = SeasonalEffectMode.entries,
            selected = prefs.seasonalEffect,
            onSelect = model::seasonalEffect,
            label = { stringResource(seasonalEffectLabel(it)) },
            hazeState = hazeState
        )
        Text(
            stringResource(R.string.theme_preset_title),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
        SMapSegmentedTabs(
            items = AppThemePreset.entries,
            selected = prefs.themePreset,
            onSelect = model::themePreset,
            label = { stringResource(themePresetLabel(it)) },
            hazeState = hazeState
        )
    }
}

@Composable
private fun SettingsLink(label: Int, onOpen: () -> Unit, hazeState: HazeState?) {
    SettingsCard(
        modifier = Modifier.clickable(role = Role.Button, onClick = onOpen),
        hazeState = hazeState
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(stringResource(label), Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
fun OfflineMapDownloadScreen(model: ProvinceMapViewModel, onBack: () -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(SMapTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        item {
            LiquidGlassIconButton(
                onBack,
                stringResource(com.smap.core.designsystem.R.string.common_back),
                Icons.AutoMirrored.Filled.ArrowBack
            )
        }
        item { ProvinceMapPanel(model) }
    }
}

private const val VI = "vi"
private const val EN = "en"

private fun themeLabel(mode: AppThemeMode): Int = when (mode) {
    AppThemeMode.SYSTEM -> R.string.system_theme
    AppThemeMode.LIGHT -> R.string.light
    AppThemeMode.DARK -> R.string.dark
}

private fun seasonalEffectLabel(effect: SeasonalEffectMode): Int = when (effect) {
    SeasonalEffectMode.NONE -> R.string.seasonal_effect_none
    SeasonalEffectMode.SNOW -> R.string.seasonal_effect_snow
    SeasonalEffectMode.PEACH_BLOSSOM -> R.string.seasonal_effect_peach
    SeasonalEffectMode.APRICOT_BLOSSOM -> R.string.seasonal_effect_apricot
}

private fun themePresetLabel(preset: AppThemePreset): Int = when (preset) {
    AppThemePreset.DEFAULT -> R.string.theme_preset_default
    AppThemePreset.CHRISTMAS -> R.string.theme_preset_christmas
    AppThemePreset.TET -> R.string.theme_preset_tet
    AppThemePreset.MIDNIGHT -> R.string.theme_preset_midnight
}

@Composable
private fun Option(selected: Boolean, label: Int, click: () -> Unit) {
    LiquidGlassSelectionSurface(
        selected = selected,
        modifier = Modifier
            .selectable(selected = selected, role = Role.RadioButton, onClick = click)
    ) {
        Text(
            stringResource(label),
            color = if (selected) SMapTheme.colors.selectionContent else SMapTheme.colors.mutedContent
        )
    }
}

@Composable
internal fun Toggle(label: Int, value: Boolean, change: (Boolean) -> Unit) {
    Row(
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        Text(stringResource(label), modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = change)
    }
}

@Composable
internal fun SettingsCard(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    content: @Composable () -> Unit
) {
    LiquidGlassSurface(modifier.fillMaxWidth(), hazeState = hazeState) {
        Column(
            Modifier.padding(SMapTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) { content() }
    }
}
