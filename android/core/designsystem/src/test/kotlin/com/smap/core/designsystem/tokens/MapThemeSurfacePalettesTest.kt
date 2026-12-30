package com.smap.core.designsystem.tokens

import com.smap.core.designsystem.theme.SMapThemePreset
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MapThemeSurfacePalettesTest {
    @Test
    fun defaultOrDisabledReturnsNull() {
        assertNull(MapThemeSurfacePalettes.resolve(SMapThemePreset.DEFAULT, isDark = false, enabled = true))
        assertNull(MapThemeSurfacePalettes.resolve(SMapThemePreset.DEFAULT, isDark = true, enabled = true))
        assertNull(MapThemeSurfacePalettes.resolve(SMapThemePreset.SAKURA, isDark = false, enabled = false))
    }

    @Test
    fun everyThemedPresetHasDistinctLightAndDarkMapPalettes() {
        val themedPresets = SMapThemePreset.entries.filterNot { it == SMapThemePreset.DEFAULT }
        for (preset in themedPresets) {
            val light = MapThemeSurfacePalettes.resolve(preset, isDark = false, enabled = true)
            val dark = MapThemeSurfacePalettes.resolve(preset, isDark = true, enabled = true)
            assertNotNull("Expected light map palette for $preset", light)
            assertNotNull("Expected dark map palette for $preset", dark)
            assertNotEquals(light?.background, dark?.background)
            assertNotEquals(light?.labelPrimary, dark?.labelPrimary)
        }
    }
}
