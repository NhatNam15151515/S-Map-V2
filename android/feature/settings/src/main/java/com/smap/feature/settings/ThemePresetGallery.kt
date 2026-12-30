@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smap.core.database.datastore.AppThemePreset
import com.smap.core.database.datastore.MapColorSchemeMode
import com.smap.core.database.datastore.SeasonalEffectMode
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.SMapSegmentedTabs
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.theme.SMapThemePreset
import com.smap.core.designsystem.tokens.ThemePresetPalettes
import dev.chrisbanes.haze.HazeState

@Composable
internal fun SeasonalEffectGallery(
    selected: SeasonalEffectMode,
    onSelect: (SeasonalEffectMode) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
        contentPadding = PaddingValues(vertical = SMapTheme.spacing.xxs)
    ) {
        items(SeasonalEffectMode.entries, key = SeasonalEffectMode::name) { effect ->
            val isSelected = effect == selected
            LiquidGlassSelectionSurface(
                selected = isSelected,
                modifier = Modifier.selectable(
                    selected = isSelected,
                    role = Role.RadioButton,
                    onClick = { onSelect(effect) }
                )
            ) {
                Text(
                    text = stringResource(seasonalEffectLabel(effect)),
                    color = if (isSelected) SMapTheme.colors.selectionContent else SMapTheme.colors.mutedContent,
                    style = SMapTheme.typography.label
                )
            }
        }
    }
}

@Composable
internal fun ThemePresetGallery(
    selected: AppThemePreset,
    onSelect: (AppThemePreset) -> Unit
) {
    val isDark = SMapTheme.isDarkTheme
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
        contentPadding = PaddingValues(vertical = SMapTheme.spacing.xxs)
    ) {
        items(AppThemePreset.entries, key = AppThemePreset::name) { preset ->
            val palette = ThemePresetPalettes.resolveBackdrop(preset.toDesignPreset(), isDark)
            val isSelected = preset == selected
            ThemeSwatchCard(
                label = stringResource(themePresetLabel(preset)),
                startColor = palette.previewStart,
                endColor = palette.previewEnd,
                selected = isSelected,
                onClick = { onSelect(preset) }
            )
        }
    }
}

@Composable
internal fun MapColorSchemeSelector(
    selected: MapColorSchemeMode,
    onSelect: (MapColorSchemeMode) -> Unit,
    hazeState: HazeState?
) {
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
        Text(
            text = stringResource(R.string.map_color_scheme_title),
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.mutedContent
        )
        SMapSegmentedTabs(
            items = MapColorSchemeMode.entries,
            selected = selected,
            onSelect = onSelect,
            label = { stringResource(mapColorSchemeLabel(it)) },
            hazeState = hazeState
        )
    }
}

@Composable
private fun ThemeSwatchCard(
    label: String,
    startColor: Color,
    endColor: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val spacing = SMapTheme.spacing
    LiquidGlassSelectionSurface(
        selected = selected,
        modifier = Modifier
            .width(SWATCH_CARD_WIDTH)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = spacing.xxs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.xs)
        ) {
            Box(
                modifier = Modifier
                    .size(SWATCH_DOT_SIZE)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(startColor, endColor)))
                    .border(
                        width = SWATCH_BORDER_WIDTH,
                        color = Color.White.copy(alpha = SWATCH_BORDER_ALPHA),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(SWATCH_CHECK_SIZE)
                    )
                }
            }
            Text(
                text = label,
                color = if (selected) SMapTheme.colors.selectionContent else SMapTheme.colors.mutedContent,
                style = SMapTheme.typography.navigationLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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

internal fun themePresetLabel(preset: AppThemePreset): Int = when (preset) {
    AppThemePreset.DEFAULT -> R.string.theme_preset_default
    AppThemePreset.SAKURA -> R.string.theme_preset_sakura
    AppThemePreset.AURORA -> R.string.theme_preset_aurora
    AppThemePreset.OCEAN -> R.string.theme_preset_ocean
    AppThemePreset.LAVENDER -> R.string.theme_preset_lavender
    AppThemePreset.SUNSET -> R.string.theme_preset_sunset
    AppThemePreset.CHRISTMAS -> R.string.theme_preset_christmas
    AppThemePreset.TET -> R.string.theme_preset_tet
    AppThemePreset.MIDNIGHT -> R.string.theme_preset_midnight
}

private fun seasonalEffectLabel(effect: SeasonalEffectMode): Int = when (effect) {
    SeasonalEffectMode.NONE -> R.string.seasonal_effect_none
    SeasonalEffectMode.SNOW -> R.string.seasonal_effect_snow
    SeasonalEffectMode.PEACH_BLOSSOM -> R.string.seasonal_effect_peach
    SeasonalEffectMode.APRICOT_BLOSSOM -> R.string.seasonal_effect_apricot
    SeasonalEffectMode.AURORA_STARS -> R.string.seasonal_effect_stars
    SeasonalEffectMode.LAVENDER_PETALS -> R.string.seasonal_effect_lavender
}

private fun mapColorSchemeLabel(mode: MapColorSchemeMode): Int = when (mode) {
    MapColorSchemeMode.AUTO -> R.string.map_color_scheme_auto
    MapColorSchemeMode.LIGHT -> R.string.light
    MapColorSchemeMode.DARK -> R.string.dark
}

private val SWATCH_CARD_WIDTH = 86.dp
private val SWATCH_DOT_SIZE = 32.dp
private val SWATCH_CHECK_SIZE = 18.dp
private val SWATCH_BORDER_WIDTH = 1.5.dp
private const val SWATCH_BORDER_ALPHA = 0.85f
