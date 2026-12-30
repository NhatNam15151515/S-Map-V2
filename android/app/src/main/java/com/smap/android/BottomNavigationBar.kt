@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSelectionOverlay
import com.smap.core.designsystem.component.LiquidGlassSelectionUnderlay
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.component.liquidGlassLensRefraction
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt

@Composable
internal fun SMapBottomBar(
    selectedRoute: String?,
    hazeState: HazeState?,
    onTabSelected: (BottomTab) -> Unit,
    tabs: List<BottomTab>
) {
    Box(Modifier.fillMaxWidth()) {
        LiquidGlassPill(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = SMapTheme.spacing.xs, vertical = SMapTheme.spacing.xs),
            hazeState = hazeState,
            horizontalPadding = SMapTheme.spacing.xxs,
            tone = LiquidGlassTone.Surface
        ) {
            BottomBarTabs(tabs, selectedRoute, onTabSelected)
        }
    }
}

@Composable
private fun BottomBarTabs(
    tabs: List<BottomTab>,
    selectedRoute: String?,
    onTabSelected: (BottomTab) -> Unit
) {
    val selectedIndex = tabs.indexOfFirst { it.route == selectedRoute }.coerceAtLeast(0)
    val animatedSelectedIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = BOTTOM_NAV_SPRING_STIFFNESS
        ),
        label = "bottomNavSelection"
    )

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().height(SMapTheme.spacing.iconButtonSize)
    ) {
        val density = LocalDensity.current
        val tabWidth = maxWidth / tabs.size
        val thumbWidthPx = with(density) { tabWidth.toPx() }
        val thumbLeftPx = thumbWidthPx * animatedSelectedIndex
        val thumbModifier = Modifier
            .offset { IntOffset(x = thumbLeftPx.roundToInt(), y = 0) }
            .width(tabWidth)
            .fillMaxHeight()
        LiquidGlassSelectionUnderlay(shape = CircleShape, modifier = thumbModifier)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassLensRefraction(
                    thumbLeftPx = thumbLeftPx,
                    thumbWidthPx = thumbWidthPx
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                BottomBarTabItem(
                    tab = tab,
                    selected = selectedRoute == tab.route,
                    onClick = { onTabSelected(tab) }
                )
            }
        }
        LiquidGlassSelectionOverlay(shape = CircleShape, modifier = thumbModifier)
    }
}

@Composable
private fun RowScope.BottomBarTabItem(
    tab: BottomTab,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = SMapTheme.colors
    val iconTint by animateColorAsState(
        targetValue = if (selected) colors.selectionContent else colors.mutedContent,
        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
        label = "bottomNavIconTint-${tab.route}"
    )
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(CircleShape)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = stringResource(tab.contentDescriptionResource),
            tint = iconTint
        )
    }
}

private const val BOTTOM_NAV_SPRING_STIFFNESS = 360f
