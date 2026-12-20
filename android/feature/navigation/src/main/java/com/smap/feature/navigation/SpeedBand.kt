package com.smap.feature.navigation

import com.smap.core.navigation.NavigationState

internal enum class SpeedBand { UNKNOWN, BELOW, NEAR, OVER }

internal fun speedBand(state: NavigationState): SpeedBand {
    val limit = state.activeSpeedLimitKmh ?: return SpeedBand.UNKNOWN
    val margin = limit - state.currentSpeedKmh
    return when {
        margin < 0.0 -> SpeedBand.OVER
        margin <= NEAR_LIMIT_MARGIN_KMH -> SpeedBand.NEAR
        else -> SpeedBand.BELOW
    }
}

private const val NEAR_LIMIT_MARGIN_KMH = 5.0
