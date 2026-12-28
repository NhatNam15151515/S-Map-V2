package com.smap.core.designsystem.component

import androidx.compose.ui.graphics.Color
import com.smap.core.designsystem.tokens.ColorTokens
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SMapStatusBadgeTest {

    @Test
    fun resolveStatusBadgeColors_mapsAllTonesCorrectly() {
        val light = ColorTokens.statusBadgeLight
        assertEquals(light.neutral, resolveStatusBadgeColors(SMapBadgeTone.Neutral, light))
        assertEquals(light.info, resolveStatusBadgeColors(SMapBadgeTone.Info, light))
        assertEquals(light.success, resolveStatusBadgeColors(SMapBadgeTone.Success, light))
        assertEquals(light.warning, resolveStatusBadgeColors(SMapBadgeTone.Warning, light))
        assertEquals(light.danger, resolveStatusBadgeColors(SMapBadgeTone.Danger, light))
        assertEquals(light.accent, resolveStatusBadgeColors(SMapBadgeTone.Accent, light))
    }

    @Test
    fun allLightAndDarkBadgeTones_meetWcagAaContrast() {
        SMapBadgeTone.entries.forEach { tone ->
            val lightPair = resolveStatusBadgeColors(tone, ColorTokens.statusBadgeLight)
            val lightBg = compositeOver(lightPair.container, ColorTokens.light.surface)
            val lightRatio = contrastRatio(lightPair.content, lightBg)
            assertTrue(
                "Light $tone contrast $lightRatio must be >= 4.5",
                lightRatio >= MIN_WCAG_AA_CONTRAST
            )

            val darkPair = resolveStatusBadgeColors(tone, ColorTokens.statusBadgeDark)
            val darkBg = compositeOver(darkPair.container, ColorTokens.dark.surface)
            val darkRatio = contrastRatio(darkPair.content, darkBg)
            assertTrue(
                "Dark $tone contrast $darkRatio must be >= 4.5",
                darkRatio >= MIN_WCAG_AA_CONTRAST
            )
        }
    }

    private fun compositeOver(foreground: Color, background: Color): Color {
        val alpha = foreground.alpha
        val inv = 1f - alpha
        return Color(
            red = foreground.red * alpha + background.red * inv,
            green = foreground.green * alpha + background.green * inv,
            blue = foreground.blue * alpha + background.blue * inv,
            alpha = 1f
        )
    }

    private fun contrastRatio(c1: Color, c2: Color): Double {
        val l1 = relativeLuminance(c1)
        val l2 = relativeLuminance(c2)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + LUMINANCE_OFFSET) / (darker + LUMINANCE_OFFSET)
    }

    private fun relativeLuminance(color: Color): Double {
        val r = linearize(color.red.toDouble())
        val g = linearize(color.green.toDouble())
        val b = linearize(color.blue.toDouble())
        return LUMA_R * r + LUMA_G * g + LUMA_B * b
    }

    private fun linearize(channel: Double): Double = if (channel <= SRGB_THRESHOLD) {
        channel / SRGB_DIVISOR
    } else {
        ((channel + SRGB_OFFSET) / SRGB_SCALE).pow(SRGB_GAMMA)
    }

    companion object {
        private const val MIN_WCAG_AA_CONTRAST = 4.5
        private const val LUMINANCE_OFFSET = 0.05
        private const val LUMA_R = 0.2126
        private const val LUMA_G = 0.7152
        private const val LUMA_B = 0.0722
        private const val SRGB_THRESHOLD = 0.03928
        private const val SRGB_DIVISOR = 12.92
        private const val SRGB_OFFSET = 0.055
        private const val SRGB_SCALE = 1.055
        private const val SRGB_GAMMA = 2.4
    }
}
