package com.smap.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.smap.core.designsystem.tokens.BridgeBannerPalette
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.designsystem.tokens.GlassTokenValues
import com.smap.core.designsystem.tokens.GlassTokens
import com.smap.core.designsystem.tokens.MotionTokens
import com.smap.core.designsystem.tokens.RadiusTokens
import com.smap.core.designsystem.tokens.RouteLineTokens
import com.smap.core.designsystem.tokens.SMapColors
import com.smap.core.designsystem.tokens.SMapMotion
import com.smap.core.designsystem.tokens.SMapRadius
import com.smap.core.designsystem.tokens.SMapRouteLines
import com.smap.core.designsystem.tokens.SMapSpacing
import com.smap.core.designsystem.tokens.SMapTypography
import com.smap.core.designsystem.tokens.SMapTypographyTokens
import com.smap.core.designsystem.tokens.SpacingTokens
import com.smap.core.designsystem.tokens.StatusBadgePalette
import com.smap.core.designsystem.tokens.ThemeBackdropPalette
import com.smap.core.designsystem.tokens.ThemePresetPalettes

private val LocalSMapColors = staticCompositionLocalOf { ColorTokens.light }
private val LocalSMapGlass = staticCompositionLocalOf { GlassTokenValues.light }
private val LocalSMapDarkTheme = staticCompositionLocalOf { false }
private val LocalSMapSpacing = staticCompositionLocalOf { SMapSpacing }
private val LocalSMapRadius = staticCompositionLocalOf { SMapRadius }
private val LocalSMapRouteLines = staticCompositionLocalOf { SMapRouteLines }
private val LocalSMapTypography = staticCompositionLocalOf { SMapTypographyTokens }
private val LocalSMapMotion = staticCompositionLocalOf { SMapMotion }
private val LocalSMapBridgeBanner = staticCompositionLocalOf { ColorTokens.bridgeBannerLight }
private val LocalSMapStatusBadges = staticCompositionLocalOf { ColorTokens.statusBadgeLight }
private val LocalSMapPreset = staticCompositionLocalOf { SMapThemePreset.DEFAULT }
private val LocalSMapBackdrop = staticCompositionLocalOf {
    ThemePresetPalettes.resolveBackdrop(SMapThemePreset.DEFAULT, darkTheme = false)
}

enum class SMapThemePreset {
    DEFAULT,
    SAKURA,
    AURORA,
    OCEAN,
    LAVENDER,
    SUNSET,
    CHRISTMAS,
    TET,
    MIDNIGHT
}

object SMapTheme {
    val isDarkTheme: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapDarkTheme.current

    val colors: SMapColors
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapColors.current

    val glass: GlassTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapGlass.current

    val spacing: SpacingTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapSpacing.current

    val radius: RadiusTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapRadius.current

    val routeLines: RouteLineTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapRouteLines.current

    val typography: SMapTypography
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapTypography.current

    val motion: MotionTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapMotion.current

    val bridgeBanner: BridgeBannerPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapBridgeBanner.current

    val statusBadges: StatusBadgePalette
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapStatusBadges.current

    val backdrop: ThemeBackdropPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapBackdrop.current

    val preset: SMapThemePreset
        @Composable
        @ReadOnlyComposable
        get() = LocalSMapPreset.current
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun SMapTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    mapOverlay: Boolean = false,
    preset: SMapThemePreset = SMapThemePreset.DEFAULT,
    content: @Composable () -> Unit
) {
    val colors = ColorTokens.resolveColors(darkTheme = darkTheme, mapOverlay = mapOverlay, preset = preset)
    val glass = if (darkTheme) GlassTokenValues.dark else GlassTokenValues.light
    val bridgeBanner = if (darkTheme) ColorTokens.bridgeBannerDark else ColorTokens.bridgeBannerLight
    val statusBadges = if (darkTheme) ColorTokens.statusBadgeDark else ColorTokens.statusBadgeLight
    val backdrop = ThemePresetPalettes.resolveBackdrop(preset = preset, darkTheme = darkTheme)

    CompositionLocalProvider(
        LocalSMapColors provides colors,
        LocalSMapGlass provides glass,
        LocalSMapDarkTheme provides darkTheme,
        LocalSMapSpacing provides SMapSpacing,
        LocalSMapRadius provides SMapRadius,
        LocalSMapRouteLines provides SMapRouteLines,
        LocalSMapTypography provides SMapTypographyTokens,
        LocalSMapMotion provides SMapMotion,
        LocalSMapBridgeBanner provides bridgeBanner,
        LocalSMapStatusBadges provides statusBadges,
        LocalSMapPreset provides preset,
        LocalSMapBackdrop provides backdrop
    ) {
        val palette = if (darkTheme) darkColorScheme() else lightColorScheme()
        MaterialTheme(
            colorScheme = palette.copy(
                primary = colors.primary,
                secondaryContainer = colors.primary.copy(alpha = glass.edgeDepthAlpha),
                onSecondaryContainer = colors.primary,
                outline = colors.mutedContent,
                onSurfaceVariant = colors.mutedContent,
                surface = colors.surface,
                onSurface = colors.content,
                background = colors.surface,
                onBackground = colors.content,
                error = colors.danger
            ),
            typography = Typography().copy(
                displayLarge = SMapTypographyTokens.display,
                displayMedium = SMapTypographyTokens.display,
                displaySmall = SMapTypographyTokens.title,
                headlineLarge = SMapTypographyTokens.title,
                headlineMedium = SMapTypographyTokens.title,
                headlineSmall = SMapTypographyTokens.title,
                titleLarge = SMapTypographyTokens.title,
                titleMedium = SMapTypographyTokens.title,
                titleSmall = SMapTypographyTokens.label,
                bodyLarge = SMapTypographyTokens.body,
                bodyMedium = SMapTypographyTokens.body,
                bodySmall = SMapTypographyTokens.label,
                labelLarge = SMapTypographyTokens.label,
                labelMedium = SMapTypographyTokens.label,
                labelSmall = SMapTypographyTokens.label
            ),
            content = content
        )
    }
}
