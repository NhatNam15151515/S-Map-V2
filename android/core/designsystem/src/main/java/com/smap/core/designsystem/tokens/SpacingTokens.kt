package com.smap.core.designsystem.tokens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class SpacingTokens(
    val xxs: Dp,
    val xs: Dp,
    val sm: Dp,
    val md: Dp,
    val lg: Dp,
    val xl: Dp,
    val xxl: Dp,
    val iconButtonSize: Dp,
    val glassElevation: Dp,
    val sheetHandleWidth: Dp,
    val sheetHandleHeight: Dp,
    val splashLogoSize: Dp,
    val selectionBadgeSize: Dp,
    val tileBorderWidth: Dp,
    val segmentedTabHeight: Dp,
    val navPrimaryIconSize: Dp,
    val navSecondaryIconSize: Dp
)

val SMapSpacing = SpacingTokens(
    xxs = 4.dp,
    xs = 8.dp,
    sm = 12.dp,
    md = 16.dp,
    lg = 20.dp,
    xl = 24.dp,
    xxl = 32.dp,
    iconButtonSize = 48.dp,
    glassElevation = 8.dp,
    sheetHandleWidth = 32.dp,
    sheetHandleHeight = 4.dp,
    splashLogoSize = 112.dp,
    selectionBadgeSize = 24.dp,
    tileBorderWidth = 1.5.dp,
    segmentedTabHeight = 52.dp,
    navPrimaryIconSize = 38.dp,
    navSecondaryIconSize = 21.dp
)
