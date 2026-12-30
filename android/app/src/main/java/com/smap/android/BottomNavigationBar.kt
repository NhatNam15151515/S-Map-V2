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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState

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
    val colors = SMapTheme.colors

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().height(SMapTheme.spacing.iconButtonSize)
    ) {
        val tabWidth = maxWidth / tabs.size
        LiquidGlassSelectionSurface(
            selected = true,
            modifier = Modifier
                .offset { IntOffset(x = (tabWidth * animatedSelectedIndex).roundToPx(), y = 0) }
                .width(tabWidth)
                .fillMaxHeight(),
            shape = CircleShape
        ) {}
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { tab ->
                val selected = selectedRoute == tab.route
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
                            onClick = { onTabSelected(tab) }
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
        }
    }
}

private const val BOTTOM_NAV_SPRING_STIFFNESS = 360f
