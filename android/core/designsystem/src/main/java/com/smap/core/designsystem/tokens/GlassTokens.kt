package com.smap.core.designsystem.tokens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class GlassTokens(
    val blurRadius: Dp,
    val surfaceTintAlpha: Float,
    val fallbackTintAlpha: Float,
    val specularTopLeftAlpha: Float,
    val specularBottomRightAlpha: Float,
    val borderWidth: Dp
)

object GlassTokenValues {
    val light = GlassTokens(
        blurRadius = 20.dp,
        surfaceTintAlpha = 0.62f,
        fallbackTintAlpha = 0.86f,
        specularTopLeftAlpha = 0.65f,
        specularBottomRightAlpha = 0.18f,
        borderWidth = 1.dp
    )

    val dark = GlassTokens(
        blurRadius = 22.dp,
        surfaceTintAlpha = 0.58f,
        fallbackTintAlpha = 0.84f,
        specularTopLeftAlpha = 0.38f,
        specularBottomRightAlpha = 0.10f,
        borderWidth = 1.dp
    )
}
