@file:Suppress("LongParameterList", "MatchingDeclarationName", "ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

enum class LiquidGlassTone {
    Surface,
    Sheet,
    MapOverlay
}

@Composable
fun LiquidGlassSelectionSurface(
    selected: Boolean,
    modifier: Modifier = Modifier,
    shape: Shape = SMapTheme.radius.pill,
    horizontalPadding: androidx.compose.ui.unit.Dp = SMapTheme.spacing.md,
    verticalPadding: androidx.compose.ui.unit.Dp = SMapTheme.spacing.sm,
    includeContentPadding: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = SMapTheme.colors
    val glass = SMapTheme.glass
    val rim = Brush.linearGradient(
        colors = listOf(
            colors.rimHighlight.copy(alpha = glass.specularTopLeftAlpha),
            colors.rimLowlight.copy(alpha = glass.specularBottomRightAlpha)
        )
    )
    val selectionFill = if (SMapTheme.isDarkTheme) {
        lerp(colors.glassSurface, colors.content, glass.selectionLightenFraction)
    } else {
        colors.glassTint
    }

    Box(modifier = modifier.clip(shape)) {
        if (selected) {
            Box(
                Modifier.matchParentSize()
                    .background(selectionFill.copy(alpha = glass.selectionSurfaceAlpha), shape)
                    .border(BorderStroke(glass.borderWidth, rim), shape)
            )
        }
        if (includeContentPadding) {
            Box(
                Modifier.padding(horizontal = horizontalPadding, vertical = verticalPadding),
                content = content
            )
        } else {
            content()
        }
    }
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    shape: Shape = SMapTheme.radius.card,
    tone: LiquidGlassTone = LiquidGlassTone.Surface,
    isCameraMovingFast: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = SMapTheme.colors
    val glass = SMapTheme.glass
    val blurEnabled = hazeState != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isCameraMovingFast
    val tint = when {
        tone == LiquidGlassTone.Sheet -> glass.sheetTintAlpha
        blurEnabled -> glass.surfaceTintAlpha
        else -> glass.fallbackTintAlpha
    }
    val fill = when (tone) {
        LiquidGlassTone.Surface, LiquidGlassTone.Sheet -> colors.glassSurface
        LiquidGlassTone.MapOverlay -> colors.glassFallback
    }
    val tintColor = if (SMapTheme.isDarkTheme || tone == LiquidGlassTone.Sheet) fill else colors.glassTint
    val rim = Brush.linearGradient(
        colors = listOf(
            colors.rimHighlight.copy(alpha = glass.specularTopLeftAlpha),
            colors.rimLowlight.copy(alpha = glass.specularBottomRightAlpha)
        )
    )
    val hazeModifier = if (blurEnabled) {
        Modifier.hazeEffect(state = hazeState) {
            backgroundColor = fill
            tints = listOf(dev.chrisbanes.haze.HazeTint(tintColor.copy(alpha = tint)))
            blurRadius = glass.blurRadius
        }
    } else {
        Modifier.background(tintColor.copy(alpha = tint), shape)
    }

    val sheen = Brush.verticalGradient(
        GLASS_HIGHLIGHT_START to colors.rimHighlight.copy(alpha = glass.highlightAlpha),
        GLASS_HIGHLIGHT_END to Color.Transparent,
        GLASS_DEPTH_START to Color.Transparent,
        GLASS_DEPTH_END to colors.rimLowlight.copy(alpha = glass.edgeDepthAlpha)
    )

    Box(modifier = modifier) {
        Box(
            Modifier.matchParentSize()
                .drawWithCache {
                    val edge = shape.createOutline(size, layoutDirection, this)
                    val outline = Path().apply { addOutline(edge) }
                    onDrawWithContent {
                        clipPath(outline, ClipOp.Difference) { this@onDrawWithContent.drawContent() }
                    }
                }
                .shadow(SMapTheme.spacing.glassElevation, shape, clip = false)
        )
        Box(
            Modifier.matchParentSize()
                .clip(shape)
                .then(hazeModifier)
                .background(sheen, shape)
                .border(BorderStroke(glass.borderWidth, rim), shape)
        )
        CompositionLocalProvider(LocalContentColor provides colors.content) { content() }
    }
}

@Composable
fun LiquidGlassPill(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    horizontalPadding: androidx.compose.ui.unit.Dp = SMapTheme.spacing.md,
    tone: LiquidGlassTone = LiquidGlassTone.MapOverlay,
    selected: Boolean = false,
    selectionOnly: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val pillContent: @Composable BoxScope.() -> Unit = {
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = horizontalPadding, vertical = SMapTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
    if (selectionOnly) {
        LiquidGlassSelectionSurface(
            selected = selected,
            modifier = modifier,
            shape = SMapTheme.radius.pill,
            includeContentPadding = false,
            content = pillContent
        )
    } else {
        LiquidGlassSurface(
            modifier = modifier,
            hazeState = hazeState,
            shape = SMapTheme.radius.pill,
            tone = tone
        ) {
            LiquidGlassSelectionSurface(
                selected = selected,
                shape = SMapTheme.radius.pill,
                includeContentPadding = false,
                content = pillContent
            )
        }
    }
}

@Composable
fun LiquidGlassIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    enabled: Boolean = true
) {
    LiquidGlassSurface(
        modifier = modifier.size(SMapTheme.spacing.iconButtonSize),
        hazeState = hazeState,
        shape = CircleShape,
        tone = LiquidGlassTone.MapOverlay
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.matchParentSize()
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) SMapTheme.colors.content else SMapTheme.colors.mutedContent
            )
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun LiquidGlassBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    heightFraction: Float? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = Color.Transparent,
        scrimColor = SMapTheme.colors.shadow.copy(alpha = SMapTheme.glass.scrimAlpha),
        dragHandle = null
    ) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth().then(
                if (heightFraction == null) Modifier else Modifier.fillMaxHeight(heightFraction)
            ),
            hazeState = hazeState,
            shape = SMapTheme.radius.sheet,
            tone = LiquidGlassTone.Sheet
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SMapTheme.spacing.lg)
                    .padding(bottom = SMapTheme.spacing.xl)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(vertical = SMapTheme.spacing.sm)
                        .size(
                            width = SMapTheme.spacing.sheetHandleWidth,
                            height = SMapTheme.spacing.sheetHandleHeight
                        )
                        .clip(CircleShape)
                        .background(
                            SMapTheme.colors.mutedContent.copy(
                                alpha = SMapTheme.glass.specularBottomRightAlpha
                            )
                        )
                )
                content()
            }
        }
    }
}

private const val GLASS_HIGHLIGHT_START = 0f
private const val GLASS_HIGHLIGHT_END = 0.36f
private const val GLASS_DEPTH_START = 0.78f
private const val GLASS_DEPTH_END = 1f
