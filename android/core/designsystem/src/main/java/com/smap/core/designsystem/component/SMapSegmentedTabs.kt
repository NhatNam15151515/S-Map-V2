@file:Suppress("ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.MotionTokens
import dev.chrisbanes.haze.HazeState

// Keep the requested duration name mapped to the existing motion token.
private val MotionTokens.standardDurationMs: Int
    get() = standardMillis

@Composable
@Suppress("LongParameterList")
fun <T> SMapSegmentedTabs(
    items: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    tone: LiquidGlassTone = LiquidGlassTone.Surface,
    height: Dp = SMapTheme.spacing.segmentedTabHeight
) {
    if (items.isEmpty()) return

    val animatedIndex by animateFloatAsState(
        targetValue = items.indexOf(selected).coerceAtLeast(0).toFloat(),
        animationSpec = tween(
            durationMillis = SMapTheme.motion.standardDurationMs,
            easing = FastOutSlowInEasing
        ),
        label = "segmentedTabSelection"
    )
    LiquidGlassPill(
        modifier = modifier.fillMaxWidth().height(height),
        hazeState = hazeState,
        tone = tone
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(SMapTheme.spacing.xxs).selectableGroup()
        ) {
            val tabWidth = maxWidth / items.size
            LiquidGlassSelectionSurface(
                selected = true,
                modifier = Modifier
                    .offset { IntOffset(x = (tabWidth * animatedIndex).roundToPx(), y = 0) }
                    .width(tabWidth)
                    .fillMaxHeight(),
                shape = SMapTheme.radius.pill,
                includeContentPadding = false
            ) {}
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                items.forEach { item ->
                    SegmentedTabItem(item, item == selected, onSelect, label)
                }
            }
        }
    }
}

@Composable
private fun <T> RowScope.SegmentedTabItem(
    item: T,
    isSelected: Boolean,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String
) {
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(selected = isSelected, onClick = { onSelect(item) }, role = Role.Tab),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label(item),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = SMapTheme.typography.label,
            color = if (isSelected) SMapTheme.colors.selectionContent else SMapTheme.colors.mutedContent,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}
