@file:Suppress("ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState

private const val CONNECTOR_STROKE_MULTIPLIER = 2
private const val RING_BORDER_MULTIPLIER = 2
private const val CONNECTOR_ALPHA = 0.45f
private const val BADGE_FONT_SIZE_SP = 11f
private const val MAX_BADGE_FONT_SCALE = 1.15f
private const val BADGE_LETTER_SPACING_SP = -0.3f

@Composable
@Suppress("LongParameterList")
fun SMapTimelineItem(
    badgeLabel: String,
    ringColor: Color,
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SMapTimelineRail(
            badgeLabel = badgeLabel,
            ringColor = ringColor,
            isFirst = isFirst,
            isLast = isLast
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = SMapTheme.spacing.xs)
        ) {
            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                hazeState = hazeState,
                shape = SMapTheme.radius.card
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(SMapTheme.spacing.md),
                    verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs),
                    content = content
                )
            }
        }
    }
}

@Composable
fun SMapTimelineRail(
    badgeLabel: String,
    ringColor: Color,
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier
) {
    val badgeSize = SMapTheme.spacing.iconButtonSize
    val branchWidth = SMapTheme.spacing.sm
    val railWidth = badgeSize + branchWidth
    val ringStroke = SMapTheme.glass.borderWidth * RING_BORDER_MULTIPLIER
    val lineStrokeWidth = SMapTheme.glass.borderWidth * CONNECTOR_STROKE_MULTIPLIER
    val connectorColor = SMapTheme.colors.mutedContent.copy(alpha = CONNECTOR_ALPHA)

    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val badgeFontSize = (BADGE_FONT_SIZE_SP * (minOf(fontScale, MAX_BADGE_FONT_SCALE) / fontScale)).sp

    Box(
        modifier = modifier
            .width(railWidth)
            .fillMaxHeight()
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val badgeRadius = badgeSize.toPx() / 2f
            val centerX = badgeRadius
            val centerY = size.height / 2f
            val strokePx = lineStrokeWidth.toPx()
            if (!isFirst) {
                drawLine(connectorColor, Offset(centerX, 0f), Offset(centerX, centerY - badgeRadius), strokePx)
            }
            if (!isLast) {
                drawLine(connectorColor, Offset(centerX, centerY + badgeRadius), Offset(centerX, size.height), strokePx)
            }
            drawLine(connectorColor, Offset(centerX + badgeRadius, centerY), Offset(size.width, centerY), strokePx)
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(badgeSize)
                .clip(CircleShape)
                .background(SMapTheme.colors.surface)
                .border(ringStroke, ringColor, CircleShape)
                .padding(horizontal = SMapTheme.spacing.xxs),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badgeLabel,
                style = SMapTheme.typography.navigationLabel.copy(
                    fontSize = badgeFontSize,
                    letterSpacing = BADGE_LETTER_SPACING_SP.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = SMapTheme.colors.content,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
