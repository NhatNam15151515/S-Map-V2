package com.smap.core.designsystem.tokens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class GlassTokens(
    val blurRadius: Dp,
    val mapFallbackAlpha: Float,
    val specularTopLeftAlpha: Float,
    val specularBottomRightAlpha: Float,
    val borderWidth: Dp,
    val edgeDepthAlpha: Float,
    val selectionSurfaceAlpha: Float,
    val shadowAlpha: Float,
    val sheetTintAlpha: Float,
    val scrimAlpha: Float,
    val wallpaperScrimAlpha: Float,
    val badgeSurfaceAlpha: Float,
    val inactiveRingAlpha: Float
)

object GlassTokenValues {
    val light = GlassTokens(
        blurRadius = 11.dp,
        mapFallbackAlpha = 0.82f,
        specularTopLeftAlpha = 0.90f,
        specularBottomRightAlpha = 0.20f,
        borderWidth = 1.dp,
        edgeDepthAlpha = 0.06f,
        selectionSurfaceAlpha = 0.90f,
        shadowAlpha = 0.08f,
        sheetTintAlpha = 0.985f,
        scrimAlpha = 0.38f,
        wallpaperScrimAlpha = 0.22f,
        badgeSurfaceAlpha = 0.78f,
        inactiveRingAlpha = 0.85f
    )

    val dark = GlassTokens(
        blurRadius = 12.dp,
        mapFallbackAlpha = 0.85f,
        specularTopLeftAlpha = 0.28f,
        specularBottomRightAlpha = 0.05f,
        borderWidth = 1.dp,
        edgeDepthAlpha = 0.24f,
        selectionSurfaceAlpha = 0.18f,
        shadowAlpha = 0f,
        sheetTintAlpha = 0.97f,
        scrimAlpha = 0.50f,
        wallpaperScrimAlpha = 0.42f,
        badgeSurfaceAlpha = 0.68f,
        inactiveRingAlpha = 0.75f
    )
}
