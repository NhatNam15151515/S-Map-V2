@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.TurnManeuver

@Composable
internal fun ManeuverIcon(
    maneuver: TurnManeuver,
    size: Dp = SMapTheme.spacing.navPrimaryIconSize,
    tint: Color = SMapTheme.colors.primary
) {
    val isArrival = maneuver == TurnManeuver.ARRIVE
    val isRoundabout = maneuver == TurnManeuver.ROUNDABOUT
    Icon(
        imageVector = when {
            isArrival -> Icons.Default.Flag
            isRoundabout -> Icons.Default.Autorenew
            else -> Icons.Default.ArrowUpward
        },
        contentDescription = stringResource(maneuverLabel(maneuver)),
        modifier = Modifier.size(size).graphicsLayer {
            if (!isArrival && !isRoundabout) rotationZ = maneuverRotation(maneuver)
        },
        tint = tint
    )
}

@StringRes
internal fun maneuverLabel(maneuver: TurnManeuver): Int = when (maneuver) {
    TurnManeuver.STRAIGHT -> R.string.navigation_maneuver_straight
    TurnManeuver.SLIGHT_LEFT -> R.string.navigation_maneuver_slight_left
    TurnManeuver.TURN_LEFT -> R.string.navigation_maneuver_left
    TurnManeuver.SHARP_LEFT -> R.string.navigation_maneuver_sharp_left
    TurnManeuver.SLIGHT_RIGHT -> R.string.navigation_maneuver_slight_right
    TurnManeuver.TURN_RIGHT -> R.string.navigation_maneuver_right
    TurnManeuver.SHARP_RIGHT -> R.string.navigation_maneuver_sharp_right
    TurnManeuver.U_TURN_LEFT -> R.string.navigation_maneuver_uturn_left
    TurnManeuver.U_TURN_RIGHT -> R.string.navigation_maneuver_uturn_right
    TurnManeuver.ROUNDABOUT -> R.string.navigation_maneuver_roundabout
    TurnManeuver.KEEP_LEFT -> R.string.navigation_maneuver_keep_left
    TurnManeuver.KEEP_RIGHT -> R.string.navigation_maneuver_keep_right
    TurnManeuver.ARRIVE -> R.string.navigation_maneuver_arrive
}

private fun maneuverRotation(maneuver: TurnManeuver): Float = when (maneuver) {
    TurnManeuver.SLIGHT_LEFT, TurnManeuver.KEEP_LEFT -> LEFT_SLIGHT_ROTATION
    TurnManeuver.TURN_LEFT -> LEFT_ROTATION
    TurnManeuver.SHARP_LEFT -> LEFT_SHARP_ROTATION
    TurnManeuver.SLIGHT_RIGHT, TurnManeuver.KEEP_RIGHT -> RIGHT_SLIGHT_ROTATION
    TurnManeuver.TURN_RIGHT -> RIGHT_ROTATION
    TurnManeuver.SHARP_RIGHT -> RIGHT_SHARP_ROTATION
    TurnManeuver.U_TURN_LEFT, TurnManeuver.U_TURN_RIGHT -> U_TURN_ROTATION
    TurnManeuver.STRAIGHT, TurnManeuver.ROUNDABOUT, TurnManeuver.ARRIVE -> STRAIGHT_ROTATION
}

private const val LEFT_SLIGHT_ROTATION = -45f
private const val LEFT_ROTATION = -90f
private const val LEFT_SHARP_ROTATION = -135f
private const val RIGHT_SLIGHT_ROTATION = 45f
private const val RIGHT_ROTATION = 90f
private const val RIGHT_SHARP_ROTATION = 135f
private const val U_TURN_ROTATION = 180f
private const val STRAIGHT_ROTATION = 0f
