package com.smap.core.designsystem.tokens

import com.smap.core.designsystem.theme.SMapThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ThemePresetPalettesTest {
    @Test
    fun everyPresetResolvesDistinctColorsForLightAndDarkModes() {
        for (preset in SMapThemePreset.entries) {
            val light = ColorTokens.resolveColors(darkTheme = false, mapOverlay = false, preset = preset)
            val dark = ColorTokens.resolveColors(darkTheme = true, mapOverlay = false, preset = preset)
            assertNotEquals("Light/Dark surface should differ for $preset", light.surface, dark.surface)
            assertNotEquals("Light/Dark content should differ for $preset", light.content, dark.content)
        }
    }

    @Test
    fun newAestheticThemesHaveUniquePrimaryAndBackdropPalettes() {
        val newPresets = listOf(
            SMapThemePreset.SAKURA,
            SMapThemePreset.AURORA,
            SMapThemePreset.OCEAN,
            SMapThemePreset.LAVENDER,
            SMapThemePreset.SUNSET
        )
        val lightPrimaries = newPresets.map {
            ColorTokens.resolveColors(darkTheme = false, mapOverlay = false, preset = it).primary
        }.toSet()
        val darkPrimaries = newPresets.map {
            ColorTokens.resolveColors(darkTheme = true, mapOverlay = false, preset = it).primary
        }.toSet()
        val previewStarts = newPresets.map {
            ThemePresetPalettes.resolveBackdrop(it, darkTheme = false).previewStart
        }.toSet()

        assertEquals(newPresets.size, lightPrimaries.size)
        assertEquals(newPresets.size, darkPrimaries.size)
        assertEquals(newPresets.size, previewStarts.size)
    }

    @Test
    fun mapOverlayPreservesReadableSurfaceColors() {
        for (preset in SMapThemePreset.entries) {
            val lightOverlay = ColorTokens.resolveColors(darkTheme = false, mapOverlay = true, preset = preset)
            val darkOverlay = ColorTokens.resolveColors(darkTheme = true, mapOverlay = true, preset = preset)
            assertEquals(ColorTokens.mapOverlayLight.surface, lightOverlay.surface)
            assertEquals(ColorTokens.mapOverlayDark.surface, darkOverlay.surface)
        }
    }
}
