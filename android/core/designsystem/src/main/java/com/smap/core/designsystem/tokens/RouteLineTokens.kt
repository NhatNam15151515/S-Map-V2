package com.smap.core.designsystem.tokens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class RouteLineTokens(
    val casingWidth: Dp,
    val mainWidth: Dp,
    val alternativeWidth: Dp,
    val previewBottomInset: Dp
)

val SMapRouteLines = RouteLineTokens(
    casingWidth = 13.5.dp,
    mainWidth = 9.5.dp,
    alternativeWidth = 8.5.dp,
    previewBottomInset = 224.dp
)
