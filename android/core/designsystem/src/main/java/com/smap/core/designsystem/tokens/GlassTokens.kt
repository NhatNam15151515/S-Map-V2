package com.smap.core.designsystem.tokens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class GlassTokens(
    val blurRadius: Dp,
    val surfaceTintAlpha: Float,
    val fallbackTintAlpha: Float,
    val specularTopLeftAlpha: Float,
    val specularBottomRightAlpha: Float,
    val borderWidth: Dp,
    val highlightAlpha: Float,
    val edgeDepthAlpha: Float,
    val selectionSurfaceAlpha: Float,
    val selectionLightenFraction: Float,
    val sheetTintAlpha: Float,
    val scrimAlpha: Float
)

object GlassTokenValues {
    val light = GlassTokens(
        blurRadius = 20.dp,
        surfaceTintAlpha = 0.20f,
        fallbackTintAlpha = 0.64f,
        specularTopLeftAlpha = 0.68f,
        specularBottomRightAlpha = 0.20f,
        borderWidth = 1.dp,
        highlightAlpha = 0.24f,
        edgeDepthAlpha = 0.06f,
        selectionSurfaceAlpha = 0.78f,
        selectionLightenFraction = 0f,
        sheetTintAlpha = 0.985f,
        scrimAlpha = 0.38f
    )

    val dark = GlassTokens(
        blurRadius = 22.dp,
        surfaceTintAlpha = 0.52f,
        fallbackTintAlpha = 0.78f,
        specularTopLeftAlpha = 0.66f,
        specularBottomRightAlpha = 0.34f,
        borderWidth = 1.5.dp,
        highlightAlpha = 0.18f,
        edgeDepthAlpha = 0.24f,
        selectionSurfaceAlpha = 0.88f,
        selectionLightenFraction = 0.28f,
        sheetTintAlpha = 0.97f,
        scrimAlpha = 0.50f
    )
}
