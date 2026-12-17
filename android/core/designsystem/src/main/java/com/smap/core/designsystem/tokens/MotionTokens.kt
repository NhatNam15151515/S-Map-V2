package com.smap.core.designsystem.tokens

data class MotionTokens(
    val quickMillis: Int,
    val standardMillis: Int,
    val emphasizedMillis: Int
)

val SMapMotion = MotionTokens(
    quickMillis = 120,
    standardMillis = 220,
    emphasizedMillis = 360
)
