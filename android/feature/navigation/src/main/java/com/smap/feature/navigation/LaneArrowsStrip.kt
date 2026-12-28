@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.component.LaneArrowDirection
import com.smap.core.designsystem.component.LaneArrowStripItem
import com.smap.core.designsystem.component.LaneArrowsDividerStrip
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
    val stripItems = remember(lanes) {
        lanes.map { lane ->
            LaneArrowStripItem(
                directions = lane.directions.map(::toArrowDirection).toSet(),
                highlightedDirections = if (lane.highlighted) {
                    lane.highlightedDirections.map(::toArrowDirection).toSet()
                } else {
                    emptySet()
                }
            )
        }
    }
    LaneArrowsDividerStrip(
        lanes = stripItems,
        modifier = modifier,
        activeColor = accentColor,
        inactiveColor = mutedColor,
        iconSize = SMapTheme.spacing.navSecondaryIconSize
    )
}

private fun toArrowDirection(direction: LaneDirection): LaneArrowDirection = when (direction) {
    LaneDirection.U_TURN_LEFT, LaneDirection.U_TURN_RIGHT -> LaneArrowDirection.REVERSE
    LaneDirection.LEFT, LaneDirection.SLIGHT_LEFT -> LaneArrowDirection.LEFT
    LaneDirection.THROUGH, LaneDirection.NONE -> LaneArrowDirection.THROUGH
    LaneDirection.RIGHT, LaneDirection.SLIGHT_RIGHT -> LaneArrowDirection.RIGHT
}

private const val DIMMED_LANE_ALPHA = 0.35f
