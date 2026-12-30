@file:Suppress("ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState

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
    height: Dp = SMapTheme.spacing.segmentedTabHeight,
    scrollable: Boolean = false
) {
    SMapSlidingTextRow(
        items = items,
        selected = selected,
        onSelect = onSelect,
        label = label,
        modifier = modifier,
        scrollable = scrollable,
        hazeState = hazeState,
        tone = tone,
        height = height
    )
}
