@file:Suppress("MagicNumber")

package com.smap.core.designsystem.tokens

import androidx.compose.ui.graphics.Color
import com.smap.core.designsystem.theme.SMapThemePreset

data class ThemeBackdropPalette(
    val topStart: Color,
    val center: Color,
    val bottomEnd: Color,
    val previewStart: Color,
    val previewEnd: Color
)

object ThemePresetPalettes {
    fun resolveColors(
        base: SMapColors,
        darkTheme: Boolean,
        mapOverlay: Boolean,
        preset: SMapThemePreset
    ): SMapColors = when (preset) {
        SMapThemePreset.DEFAULT -> base
        SMapThemePreset.SAKURA -> sakuraColors(base, darkTheme, mapOverlay)
        SMapThemePreset.AURORA -> auroraColors(base, darkTheme, mapOverlay)
        SMapThemePreset.OCEAN -> oceanColors(base, darkTheme, mapOverlay)
        SMapThemePreset.LAVENDER -> lavenderColors(base, darkTheme, mapOverlay)
        SMapThemePreset.SUNSET -> sunsetColors(base, darkTheme, mapOverlay)
        SMapThemePreset.CHRISTMAS -> christmasColors(base, darkTheme)
        SMapThemePreset.TET -> tetColors(base, darkTheme)
        SMapThemePreset.MIDNIGHT -> midnightColors(base, darkTheme)
    }

    fun resolveBackdrop(preset: SMapThemePreset, darkTheme: Boolean): ThemeBackdropPalette {
        val map = if (darkTheme) darkBackdrops else lightBackdrops
        return map.getValue(preset)
    }

    private val lightBackdrops = mapOf(
        SMapThemePreset.DEFAULT to ThemeBackdropPalette(
            topStart = Color(0xFFF6F9FE),
            center = Color(0xFFEDF3FA),
            bottomEnd = Color(0xFFE7EFFA),
            previewStart = Color(0xFF1A73E8),
            previewEnd = Color(0xFF64B5F6)
        ),
        SMapThemePreset.SAKURA to ThemeBackdropPalette(
            topStart = Color(0xFFFFF0F5),
            center = Color(0xFFFFE4EC),
            bottomEnd = Color(0xFFF4FAF5),
            previewStart = Color(0xFFD84A7E),
            previewEnd = Color(0xFFFFB7CE)
        ),
        SMapThemePreset.AURORA to ThemeBackdropPalette(
            topStart = Color(0xFFECFCF8),
            center = Color(0xFFE5F6FD),
            bottomEnd = Color(0xFFEBF1FF),
            previewStart = Color(0xFF00897B),
            previewEnd = Color(0xFF4CC9F0)
        ),
        SMapThemePreset.OCEAN to ThemeBackdropPalette(
            topStart = Color(0xFFEAF7FF),
            center = Color(0xFFE1F2FE),
            bottomEnd = Color(0xFFD9EEFA),
            previewStart = Color(0xFF0077B6),
            previewEnd = Color(0xFF48CAE4)
        ),
        SMapThemePreset.LAVENDER to ThemeBackdropPalette(
            topStart = Color(0xFFF6F1FF),
            center = Color(0xFFEEE5FF),
            bottomEnd = Color(0xFFFFF1F6),
            previewStart = Color(0xFF7E57C2),
            previewEnd = Color(0xFFDDA7F9)
        ),
        SMapThemePreset.SUNSET to ThemeBackdropPalette(
            topStart = Color(0xFFFFF3E8),
            center = Color(0xFFFFE5DC),
            bottomEnd = Color(0xFFFBE9F2),
            previewStart = Color(0xFFE65100),
            previewEnd = Color(0xFFFF70A6)
        ),
        SMapThemePreset.CHRISTMAS to ThemeBackdropPalette(
            topStart = Color(0xFFFFF5F5),
            center = Color(0xFFF4FAF5),
            bottomEnd = Color(0xFFFFF8F2),
            previewStart = Color(0xFFB71C1C),
            previewEnd = Color(0xFF2E7D32)
        ),
        SMapThemePreset.TET to ThemeBackdropPalette(
            topStart = Color(0xFFFFF9EB),
            center = Color(0xFFFFF1DB),
            bottomEnd = Color(0xFFFFEFEA),
            previewStart = Color(0xFFC62828),
            previewEnd = Color(0xFFFFB300)
        ),
        SMapThemePreset.MIDNIGHT to ThemeBackdropPalette(
            topStart = Color(0xFFEEF1FF),
            center = Color(0xFFE6EBFF),
            bottomEnd = Color(0xFFEDF2FA),
            previewStart = Color(0xFF3949AB),
            previewEnd = Color(0xFF7986CB)
        )
    )

    private val darkBackdrops = mapOf(
        SMapThemePreset.DEFAULT to ThemeBackdropPalette(
            topStart = Color(0xFF0B1018),
            center = Color(0xFF0F1724),
            bottomEnd = Color(0xFF131D2E),
            previewStart = Color(0xFF1A73E8),
            previewEnd = Color(0xFF8AB4F8)
        ),
        SMapThemePreset.SAKURA to ThemeBackdropPalette(
            topStart = Color(0xFF1B1017),
            center = Color(0xFF281623),
            bottomEnd = Color(0xFF18141E),
            previewStart = Color(0xFFFF85B3),
            previewEnd = Color(0xFFFFD1DC)
        ),
        SMapThemePreset.AURORA to ThemeBackdropPalette(
            topStart = Color(0xFF081426),
            center = Color(0xFF0F2537),
            bottomEnd = Color(0xFF0A2424),
            previewStart = Color(0xFF48E5C2),
            previewEnd = Color(0xFF3A86FF)
        ),
        SMapThemePreset.OCEAN to ThemeBackdropPalette(
            topStart = Color(0xFF041022),
            center = Color(0xFF0A2342),
            bottomEnd = Color(0xFF093145),
            previewStart = Color(0xFF0077B6),
            previewEnd = Color(0xFF90E0EF)
        ),
        SMapThemePreset.LAVENDER to ThemeBackdropPalette(
            topStart = Color(0xFF170F26),
            center = Color(0xFF25183C),
            bottomEnd = Color(0xFF20152B),
            previewStart = Color(0xFFB388FF),
            previewEnd = Color(0xFFFFB7C5)
        ),
        SMapThemePreset.SUNSET to ThemeBackdropPalette(
            topStart = Color(0xFF1E1019),
            center = Color(0xFF2E1822),
            bottomEnd = Color(0xFF241510),
            previewStart = Color(0xFFF72585),
            previewEnd = Color(0xFFF8961E)
        ),
        SMapThemePreset.CHRISTMAS to ThemeBackdropPalette(
            topStart = Color(0xFF1B1013),
            center = Color(0xFF152019),
            bottomEnd = Color(0xFF111815),
            previewStart = Color(0xFFC62828),
            previewEnd = Color(0xFF43A047)
        ),
        SMapThemePreset.TET to ThemeBackdropPalette(
            topStart = Color(0xFF21130E),
            center = Color(0xFF2B1810),
            bottomEnd = Color(0xFF1F160E),
            previewStart = Color(0xFFD32F2F),
            previewEnd = Color(0xFFFFCA28)
        ),
        SMapThemePreset.MIDNIGHT to ThemeBackdropPalette(
            topStart = Color(0xFF0A0F24),
            center = Color(0xFF111936),
            bottomEnd = Color(0xFF162044),
            previewStart = Color(0xFF3F51B5),
            previewEnd = Color(0xFF7986CB)
        )
    )

    private fun sakuraColors(base: SMapColors, darkTheme: Boolean, mapOverlay: Boolean): SMapColors = if (darkTheme) {
        base.copy(
            primary = Color(0xFFFF85B3),
            surface = if (mapOverlay) base.surface else Color(0xFF180F15),
            selectionContent = Color(0xFFFFD6E7),
            glassSurface = Color(0xFF2B1823).copy(alpha = 0.28f),
            glassFallback = Color(0xFF271721)
        )
    } else {
        base.copy(
            content = if (mapOverlay) base.content else Color(0xFF3D222B),
            mutedContent = if (mapOverlay) base.mutedContent else Color(0xFF73535E),
            primary = Color(0xFFD84A7E),
            surface = if (mapOverlay) base.surface else Color(0xFFFFF4F7),
            selectionContent = Color(0xFF9C1F52),
            glassSurface = Color(0xFFFFEBF1).copy(alpha = 0.34f),
            glassFallback = Color(0xFFFFF0F5)
        )
    }

    private fun auroraColors(base: SMapColors, darkTheme: Boolean, mapOverlay: Boolean): SMapColors = if (darkTheme) {
        base.copy(
            primary = Color(0xFF48E5C2),
            surface = if (mapOverlay) base.surface else Color(0xFF0A1421),
            selectionContent = Color(0xFFE0FBFC),
            glassSurface = Color(0xFF132638).copy(alpha = 0.28f),
            glassFallback = Color(0xFF132535)
        )
    } else {
        base.copy(
            content = if (mapOverlay) base.content else Color(0xFF102A2E),
            mutedContent = if (mapOverlay) base.mutedContent else Color(0xFF46666B),
            primary = Color(0xFF00897B),
            surface = if (mapOverlay) base.surface else Color(0xFFEDFBF8),
            selectionContent = Color(0xFF005B4F),
            glassSurface = Color(0xFFE3F9F5).copy(alpha = 0.34f),
            glassFallback = Color(0xFFEBF9F7)
        )
    }

    private fun oceanColors(base: SMapColors, darkTheme: Boolean, mapOverlay: Boolean): SMapColors = if (darkTheme) {
        base.copy(
            primary = Color(0xFF56CCF2),
            surface = if (mapOverlay) base.surface else Color(0xFF061322),
            selectionContent = Color(0xFFCAF0F8),
            glassSurface = Color(0xFF0E253D).copy(alpha = 0.28f),
            glassFallback = Color(0xFF10263B)
        )
    } else {
        base.copy(
            content = if (mapOverlay) base.content else Color(0xFF0E273B),
            mutedContent = if (mapOverlay) base.mutedContent else Color(0xFF48657A),
            primary = Color(0xFF0077B6),
            surface = if (mapOverlay) base.surface else Color(0xFFEDF7FF),
            selectionContent = Color(0xFF023E8A),
            glassSurface = Color(0xFFE3F3FF).copy(alpha = 0.34f),
            glassFallback = Color(0xFFEBF6FF)
        )
    }

    private fun lavenderColors(base: SMapColors, darkTheme: Boolean, mapOverlay: Boolean): SMapColors = if (darkTheme) {
        base.copy(
            primary = Color(0xFFC9A7FF),
            surface = if (mapOverlay) base.surface else Color(0xFF150E22),
            selectionContent = Color(0xFFF3E8FF),
            glassSurface = Color(0xFF261A3D).copy(alpha = 0.28f),
            glassFallback = Color(0xFF241838)
        )
    } else {
        base.copy(
            content = if (mapOverlay) base.content else Color(0xFF2A1E3D),
            mutedContent = if (mapOverlay) base.mutedContent else Color(0xFF64557A),
            primary = Color(0xFF7E57C2),
            surface = if (mapOverlay) base.surface else Color(0xFFF6F1FF),
            selectionContent = Color(0xFF4A2599),
            glassSurface = Color(0xFFF0E8FF).copy(alpha = 0.34f),
            glassFallback = Color(0xFFF4EEFF)
        )
    }

    private fun sunsetColors(base: SMapColors, darkTheme: Boolean, mapOverlay: Boolean): SMapColors = if (darkTheme) {
        base.copy(
            primary = Color(0xFFFFA552),
            surface = if (mapOverlay) base.surface else Color(0xFF1C1015),
            selectionContent = Color(0xFFFFE5B4),
            glassSurface = Color(0xFF301A21).copy(alpha = 0.28f),
            glassFallback = Color(0xFF2C181F)
        )
    } else {
        base.copy(
            content = if (mapOverlay) base.content else Color(0xFF361F18),
            mutedContent = if (mapOverlay) base.mutedContent else Color(0xFF75574C),
            primary = Color(0xFFE65100),
            surface = if (mapOverlay) base.surface else Color(0xFFFFF4EB),
            selectionContent = Color(0xFFBF360C),
            glassSurface = Color(0xFFFFECDF).copy(alpha = 0.34f),
            glassFallback = Color(0xFFFFF2E8)
        )
    }

    private fun christmasColors(base: SMapColors, darkTheme: Boolean): SMapColors = if (darkTheme) {
        base.copy(
            primary = Color(0xFFC62828),
            selectionContent = Color(0xFFA5D6A7),
            glassSurface = Color(0xFF1A1416).copy(alpha = 0.26f)
        )
    } else {
        base.copy(
            primary = Color(0xFFB71C1C),
            selectionContent = Color(0xFF1B5E20),
            glassSurface = Color(0xFFFFF8F6).copy(alpha = 0.30f)
        )
    }

    private fun tetColors(base: SMapColors, darkTheme: Boolean): SMapColors = if (darkTheme) {
        base.copy(
            primary = Color(0xFFC62828),
            selectionContent = Color(0xFFFFE082),
            glassSurface = Color(0xFF1E1712).copy(alpha = 0.26f)
        )
    } else {
        base.copy(
            primary = Color(0xFFC62828),
            selectionContent = Color(0xFF9A5700),
            glassSurface = Color(0xFFFFFBF2).copy(alpha = 0.30f)
        )
    }

    private fun midnightColors(base: SMapColors, darkTheme: Boolean): SMapColors = if (darkTheme) {
        base.copy(
            primary = Color(0xFF5C6BC0),
            selectionContent = Color(0xFFE8EAF6),
            glassSurface = Color(0xFF111626).copy(alpha = 0.26f)
        )
    } else {
        base.copy(
            primary = Color(0xFF3949AB),
            selectionContent = Color(0xFF1A237E),
            glassSurface = Color(0xFFF3F5FF).copy(alpha = 0.30f)
        )
    }
}
