@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.ActiveLaneGuidance
import com.smap.core.domain.model.LaneAdvisoryKind
import com.smap.core.domain.model.LaneArrowItem
import com.smap.core.domain.model.LaneDirection

@Composable
internal fun formatLaneAdvisory(laneGuidance: ActiveLaneGuidance?): String {
    val guidance = laneGuidance ?: return ""
    return when (guidance.advisory) {
        LaneAdvisoryKind.KEEP_LEFT_FOR_BRIDGE ->
            stringResource(R.string.navigation_lane_keep_left_bridge, guidance.targetName).trim()
        LaneAdvisoryKind.KEEP_RIGHT_FOR_BRIDGE ->
            stringResource(R.string.navigation_lane_keep_right_bridge, guidance.targetName).trim()
        LaneAdvisoryKind.KEEP_LEFT_TURN -> stringResource(R.string.navigation_lane_keep_left_turn)
        LaneAdvisoryKind.KEEP_RIGHT_TURN -> stringResource(R.string.navigation_lane_keep_right_turn)
        LaneAdvisoryKind.NONE -> ""
    }
}

@Composable
internal fun LaneArrowsStrip(
    lanes: List<LaneArrowItem>,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val mutedColor = SMapTheme.colors.mutedContent.copy(alpha = DIMMED_LANE_ALPHA)
    val dividerColor = SMapTheme.colors.mutedContent.copy(alpha = DIVIDER_ALPHA)
    val containerColor = SMapTheme.colors.surface.copy(alpha = STRIP_CONTAINER_ALPHA)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(SMapTheme.radius.pill)
            .background(containerColor)
            .padding(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xxs),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        lanes.forEachIndexed { index, lane ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = SMapTheme.spacing.xs)
                        .width(DIVIDER_WIDTH_DP.dp)
                        .height(SMapTheme.spacing.lg)
                        .background(dividerColor)
                )
            }
            LaneDirectionIcon(
                direction = primaryDirection(lane.directions),
                tint = if (lane.highlighted) accentColor else mutedColor
            )
        }
    }
}

@Composable
private fun LaneDirectionIcon(direction: LaneDirection, tint: Color) {
    Icon(
        imageVector = Icons.Default.ArrowUpward,
        contentDescription = stringResource(R.string.navigation_lane_guidance_cd),
        tint = tint,
        modifier = Modifier
            .size(SMapTheme.spacing.navSecondaryIconSize)
            .graphicsLayer { rotationZ = laneRotation(direction) }
    )
}

private fun primaryDirection(directions: Set<LaneDirection>): LaneDirection = when {
    LaneDirection.THROUGH in directions -> LaneDirection.THROUGH
    LaneDirection.SLIGHT_LEFT in directions -> LaneDirection.SLIGHT_LEFT
    LaneDirection.SLIGHT_RIGHT in directions -> LaneDirection.SLIGHT_RIGHT
    LaneDirection.LEFT in directions -> LaneDirection.LEFT
    LaneDirection.RIGHT in directions -> LaneDirection.RIGHT
    LaneDirection.U_TURN_LEFT in directions -> LaneDirection.U_TURN_LEFT
    LaneDirection.U_TURN_RIGHT in directions -> LaneDirection.U_TURN_RIGHT
    else -> LaneDirection.THROUGH
}

private fun laneRotation(direction: LaneDirection): Float = when (direction) {
    LaneDirection.LEFT -> ROT_LEFT
    LaneDirection.SLIGHT_LEFT -> ROT_SLIGHT_LEFT
    LaneDirection.THROUGH, LaneDirection.NONE -> ROT_STRAIGHT
    LaneDirection.SLIGHT_RIGHT -> ROT_SLIGHT_RIGHT
    LaneDirection.RIGHT -> ROT_RIGHT
    LaneDirection.U_TURN_LEFT, LaneDirection.U_TURN_RIGHT -> ROT_UTURN
}

private const val DIMMED_LANE_ALPHA = 0.35f
private const val DIVIDER_ALPHA = 0.25f
private const val STRIP_CONTAINER_ALPHA = 0.35f
private const val DIVIDER_WIDTH_DP = 1
private const val ROT_LEFT = -90f
private const val ROT_SLIGHT_LEFT = -45f
private const val ROT_STRAIGHT = 0f
private const val ROT_SLIGHT_RIGHT = 45f
private const val ROT_RIGHT = 90f
private const val ROT_UTURN = 180f
