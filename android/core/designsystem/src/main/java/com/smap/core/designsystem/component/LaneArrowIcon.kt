@file:Suppress("ktlint:standard:function-naming", "MagicNumber")

package com.smap.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.theme.SMapTheme

enum class LaneArrowDirection {
    REVERSE,
    LEFT,
    THROUGH,
    RIGHT
}

data class LaneArrowStripItem(
    val directions: Set<LaneArrowDirection>,
    val highlightedDirections: Set<LaneArrowDirection>? = null
)

/**
 * Shared Canvas-based composite lane arrow icon.
 * Draws a unified bottom stem branching into every enabled direction (reverse / left / through / right).
 * When [highlightedDirections] is non-null, inactive branches are rendered dimmed first and active branches on top.
 */
@Composable
@Suppress("LongParameterList")
fun LaneArrowIcon(
    directions: Set<LaneArrowDirection>,
    modifier: Modifier = Modifier,
    highlightedDirections: Set<LaneArrowDirection>? = null,
    activeColor: Color = SMapTheme.colors.content,
    inactiveColor: Color = SMapTheme.colors.mutedContent.copy(alpha = 0.35f),
    size: Dp = 26.dp
) {
    val active = directions.ifEmpty { setOf(LaneArrowDirection.THROUGH) }
    val highlighted = highlightedDirections ?: active
    val dimmed = active - highlighted
    Canvas(modifier = modifier.size(size)) {
        val strokeWidth = this.size.minDimension * 0.115f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val hasActive = highlighted.isNotEmpty()
        if (dimmed.isNotEmpty()) {
            drawStem(inactiveColor, stroke)
            dimmed.forEach { dir -> drawBranch(dir, inactiveColor, stroke) }
        }
        if (hasActive) {
            drawStem(activeColor, stroke)
            highlighted.forEach { dir -> drawBranch(dir, activeColor, stroke) }
        }
    }
}

@Composable
fun LaneArrowsDividerStrip(
    lanes: List<LaneArrowStripItem>,
    modifier: Modifier = Modifier,
    activeColor: Color = SMapTheme.colors.content,
    inactiveColor: Color = SMapTheme.colors.mutedContent.copy(alpha = 0.35f),
    iconSize: Dp = 26.dp
) {
    val dividerColor = SMapTheme.colors.mutedContent.copy(alpha = 0.25f)
    val containerColor = SMapTheme.colors.surface.copy(alpha = 0.38f)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(SMapTheme.radius.pill)
            .background(containerColor)
            .padding(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xs),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        lanes.forEachIndexed { index, lane ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = SMapTheme.spacing.sm)
                        .width(1.dp)
                        .height(iconSize)
                        .background(dividerColor)
                )
            }
            LaneArrowIcon(
                directions = lane.directions,
                highlightedDirections = lane.highlightedDirections,
                activeColor = activeColor,
                inactiveColor = inactiveColor,
                size = iconSize
            )
        }
    }
}

private fun DrawScope.drawStem(color: Color, stroke: Stroke) {
    val cx = size.width * 0.50f
    drawLine(
        color = color,
        start = Offset(cx, size.height * 0.88f),
        end = Offset(cx, size.height * 0.50f),
        strokeWidth = stroke.width,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawBranch(direction: LaneArrowDirection, color: Color, stroke: Stroke) {
    when (direction) {
        LaneArrowDirection.THROUGH -> drawThroughBranch(color, stroke)
        LaneArrowDirection.LEFT -> drawLeftBranch(color, stroke)
        LaneArrowDirection.RIGHT -> drawRightBranch(color, stroke)
        LaneArrowDirection.REVERSE -> drawReverseBranch(color, stroke)
    }
}

private fun DrawScope.drawThroughBranch(color: Color, stroke: Stroke) {
    val cx = size.width * 0.50f
    val tipY = size.height * 0.14f
    val head = size.minDimension * 0.18f
    drawLine(color, Offset(cx, size.height * 0.52f), Offset(cx, tipY), stroke.width, StrokeCap.Round)
    val arrow = Path().apply {
        moveTo(cx - head, tipY + head)
        lineTo(cx, tipY)
        lineTo(cx + head, tipY + head)
    }
    drawPath(arrow, color, style = stroke)
}

private fun DrawScope.drawLeftBranch(color: Color, stroke: Stroke) {
    val cx = size.width * 0.50f
    val tipX = size.width * 0.14f
    val turnY = size.height * 0.42f
    val head = size.minDimension * 0.16f
    val curve = Path().apply {
        moveTo(cx, size.height * 0.56f)
        quadraticTo(cx, turnY, tipX, turnY)
    }
    drawPath(curve, color, style = stroke)
    val arrow = Path().apply {
        moveTo(tipX + head, turnY - head)
        lineTo(tipX, turnY)
        lineTo(tipX + head, turnY + head)
    }
    drawPath(arrow, color, style = stroke)
}

private fun DrawScope.drawRightBranch(color: Color, stroke: Stroke) {
    val cx = size.width * 0.50f
    val tipX = size.width * 0.86f
    val turnY = size.height * 0.42f
    val head = size.minDimension * 0.16f
    val curve = Path().apply {
        moveTo(cx, size.height * 0.56f)
        quadraticTo(cx, turnY, tipX, turnY)
    }
    drawPath(curve, color, style = stroke)
    val arrow = Path().apply {
        moveTo(tipX - head, turnY - head)
        lineTo(tipX, turnY)
        lineTo(tipX - head, turnY + head)
    }
    drawPath(arrow, color, style = stroke)
}

private fun DrawScope.drawReverseBranch(color: Color, stroke: Stroke) {
    val cx = size.width * 0.50f
    val leftX = size.width * 0.22f
    val archTopY = size.height * 0.20f
    val tipY = size.height * 0.68f
    val head = size.minDimension * 0.14f
    val uTurn = Path().apply {
        moveTo(cx, size.height * 0.52f)
        lineTo(cx, size.height * 0.34f)
        cubicTo(cx, archTopY, leftX, archTopY, leftX, size.height * 0.34f)
        lineTo(leftX, tipY)
    }
    drawPath(uTurn, color, style = stroke)
    val arrow = Path().apply {
        moveTo(leftX - head, tipY - head)
        lineTo(leftX, tipY)
        lineTo(leftX + head, tipY - head)
    }
    drawPath(arrow, color, style = stroke)
}
