package com.smap.core.designsystem.tokens

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class RadiusTokens(
    val pill: Shape,
    val card: Shape,
    val input: Shape,
    val sheet: Shape,
    val cardSize: Dp,
    val speedometerDialSize: Dp,
    val speedLimitSignSize: Dp
)

val SMapRadius = RadiusTokens(
    pill = RoundedCornerShape(999.dp),
    card = RoundedCornerShape(24.dp),
    input = RoundedCornerShape(18.dp),
    sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    cardSize = 24.dp,
    speedometerDialSize = 72.dp,
    speedLimitSignSize = 48.dp
)
