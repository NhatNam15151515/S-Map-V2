package com.smap.core.designsystem.tokens

data class MotionTokens(
    val quickMillis: Int,
    val standardMillis: Int,
    val emphasizedMillis: Int,
    val mapCameraMillis: Int,
    val searchDebounceMillis: Int
)

val SMapMotion = MotionTokens(
    quickMillis = 120,
    standardMillis = 220,
    emphasizedMillis = 360,
    mapCameraMillis = 800,
    searchDebounceMillis = 200
)
