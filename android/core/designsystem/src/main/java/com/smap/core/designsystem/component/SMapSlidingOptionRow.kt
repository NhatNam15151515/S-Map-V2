@file:Suppress("ktlint:standard:function-naming", "LongParameterList")

package com.smap.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt

private data class ItemBoundsPx(val left: Float, val width: Float)

/**
 * Shared dumb horizontal selector inspired by the Liquid Glass bottom navigation bar:
 * - Zero click ripple/flash (`indication = null`)
 * - Smooth sliding Liquid Glass pill indicator
 * - Supports both evenly distributed rows (`scrollable = false`) and horizontally scrollable rows (`scrollable = true`)
 */
@Composable
fun <T> SMapSlidingOptionRow(
    items: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = false,
    hazeState: HazeState? = null,
    tone: LiquidGlassTone = LiquidGlassTone.Surface,
    height: Dp = SMapTheme.spacing.segmentedTabHeight,
    shape: Shape = SMapTheme.radius.pill,
    itemHorizontalPadding: Dp = SMapTheme.spacing.md,
    itemContent: @Composable BoxScope.(item: T, selected: Boolean) -> Unit
) {
    if (items.isEmpty()) return
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth().height(height),
        hazeState = hazeState,
        shape = shape,
        tone = tone
    ) {
        if (scrollable) {
            ScrollableSlidingContent(
                items = items,
                selected = selected,
                onSelect = onSelect,
                thumbShape = shape,
                itemHorizontalPadding = itemHorizontalPadding,
                itemContent = itemContent
            )
        } else {
            FixedSlidingContent(
                items = items,
                selected = selected,
                onSelect = onSelect,
                thumbShape = shape,
                itemContent = itemContent
            )
        }
    }
}

@Composable
fun <T> SMapSlidingTextRow(
    items: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    scrollable: Boolean = false,
    hazeState: HazeState? = null,
    tone: LiquidGlassTone = LiquidGlassTone.Surface,
    height: Dp = SMapTheme.spacing.segmentedTabHeight
) {
    SMapSlidingOptionRow(
        items = items,
        selected = selected,
        onSelect = onSelect,
        modifier = modifier,
        scrollable = scrollable,
        hazeState = hazeState,
        tone = tone,
        height = height
    ) { item, isSelected ->
        val textColor by animateColorAsState(
            targetValue = if (isSelected) SMapTheme.colors.selectionContent else SMapTheme.colors.mutedContent,
            animationSpec = tween(durationMillis = LABEL_TINT_MILLIS, easing = FastOutSlowInEasing),
            label = "slidingOptionTextColor"
        )
        Text(
            text = label(item),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = SMapTheme.typography.label,
            color = textColor,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
private fun <T> FixedSlidingContent(
    items: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    thumbShape: Shape,
    itemContent: @Composable BoxScope.(item: T, selected: Boolean) -> Unit
) {
    val selectedIndex = items.indexOf(selected)
    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.coerceAtLeast(0).toFloat(),
        animationSpec = SlideSpringSpec,
        label = "fixedSlidingThumb"
    )
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().padding(SMapTheme.spacing.xxs).selectableGroup()
    ) {
        val density = LocalDensity.current
        val tabWidth = maxWidth / items.size
        val thumbWidthPx = with(density) { tabWidth.toPx() }
        val thumbLeftPx = thumbWidthPx * animatedIndex
        val thumbModifier = Modifier
            .offset { IntOffset(x = thumbLeftPx.roundToInt(), y = 0) }
            .width(tabWidth)
            .fillMaxHeight()
        if (selectedIndex >= 0) {
            LiquidGlassSelectionUnderlay(shape = thumbShape, modifier = thumbModifier)
        }
        Row(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassLensRefraction(
                    thumbLeftPx = thumbLeftPx,
                    thumbWidthPx = thumbWidthPx,
                    enabled = selectedIndex >= 0
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val isSelected = item == selected
                val interactionSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = isSelected,
                            interactionSource = interactionSource,
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelect(item) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    itemContent(item, isSelected)
                }
            }
        }
        if (selectedIndex >= 0) {
            LiquidGlassSelectionOverlay(shape = thumbShape, modifier = thumbModifier)
        }
    }
}

@Composable
private fun <T> ScrollableSlidingContent(
    items: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    thumbShape: Shape,
    itemHorizontalPadding: Dp,
    itemContent: @Composable BoxScope.(item: T, selected: Boolean) -> Unit
) {
    val scrollState = rememberScrollState()
    val boundsByIndex = remember(items.size) { mutableStateMapOf<Int, ItemBoundsPx>() }
    val selectedIndex = items.indexOf(selected)
    val targetBounds = boundsByIndex[selectedIndex]
    val animatedLeft by animateFloatAsState(
        targetValue = targetBounds?.left ?: 0f,
        animationSpec = SlideSpringSpec,
        label = "scrollableSlidingLeft"
    )
    val animatedWidth by animateFloatAsState(
        targetValue = targetBounds?.width ?: 0f,
        animationSpec = SlideSpringSpec,
        label = "scrollableSlidingWidth"
    )
    val density = LocalDensity.current
    val scrollLeadPx = with(density) { SCROLL_LEAD_DP.toPx() }
    LaunchedEffect(selectedIndex, targetBounds) {
        if (targetBounds != null) {
            val destination = (targetBounds.left - scrollLeadPx).roundToInt().coerceAtLeast(0)
            scrollState.animateScrollTo(destination)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(SMapTheme.spacing.xxs)
            .horizontalScroll(scrollState)
            .selectableGroup()
    ) {
        val showThumb = selectedIndex >= 0 && animatedWidth > 0f
        val thumbModifier = Modifier
            .offset { IntOffset(x = animatedLeft.roundToInt(), y = 0) }
            .width(with(density) { animatedWidth.toDp() })
            .fillMaxHeight()
        if (showThumb) {
            LiquidGlassSelectionUnderlay(shape = thumbShape, modifier = thumbModifier)
        }
        ScrollableSlidingItems(
            items = items,
            selected = selected,
            onSelect = onSelect,
            itemHorizontalPadding = itemHorizontalPadding,
            modifier = Modifier.liquidGlassLensRefraction(
                thumbLeftPx = animatedLeft,
                thumbWidthPx = animatedWidth,
                enabled = showThumb
            ),
            onBoundsMeasured = { index, bounds -> boundsByIndex[index] = bounds },
            itemContent = itemContent
        )
        if (showThumb) {
            LiquidGlassSelectionOverlay(shape = thumbShape, modifier = thumbModifier)
        }
    }
}

@Composable
private fun <T> ScrollableSlidingItems(
    items: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    itemHorizontalPadding: Dp,
    modifier: Modifier = Modifier,
    onBoundsMeasured: (Int, ItemBoundsPx) -> Unit,
    itemContent: @Composable BoxScope.(item: T, selected: Boolean) -> Unit
) {
    Row(
        modifier = modifier.fillMaxHeight(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEachIndexed { index, item ->
            val isSelected = item == selected
            val interactionSource = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .onGloballyPositioned { coords ->
                        onBoundsMeasured(
                            index,
                            ItemBoundsPx(
                                left = coords.positionInParent().x,
                                width = coords.size.width.toFloat()
                            )
                        )
                    }
                    .selectable(
                        selected = isSelected,
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(item) }
                    )
                    .padding(horizontal = itemHorizontalPadding),
                contentAlignment = Alignment.Center
            ) {
                itemContent(item, isSelected)
            }
        }
    }
}

private const val SLIDE_SPRING_STIFFNESS = 380f
private val SlideSpringSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = SLIDE_SPRING_STIFFNESS
)
private const val LABEL_TINT_MILLIS = 260
private val SCROLL_LEAD_DP = 48.dp
