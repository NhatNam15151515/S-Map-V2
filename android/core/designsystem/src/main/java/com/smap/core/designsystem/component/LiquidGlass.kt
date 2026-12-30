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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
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
import androidx.compose.ui.graphics.vector.ImageVector
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

val LocalLiquidGlassBackdrop = staticCompositionLocalOf<HazeState?> { null }

val LocalMapCameraMoving = compositionLocalOf { false }

enum class LiquidGlassTone {
    Surface,
    Sheet,
    MapOverlay
}

@Composable
fun liquidGlassRim(): Brush {
    val colors = SMapTheme.colors
    val glass = SMapTheme.glass
    return Brush.linearGradient(
        colors = listOf(
            colors.rimHighlight.copy(alpha = glass.specularTopLeftAlpha),
            colors.rimHighlight.copy(alpha = glass.specularBottomRightAlpha)
        )
    )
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
    val rim = liquidGlassRim()
    val isDark = SMapTheme.isDarkTheme
    val thumbTopAlpha = if (isDark) SELECTION_TOP_ALPHA_DARK else SELECTION_TOP_ALPHA_LIGHT
    val thumbBottomAlpha = if (isDark) SELECTION_BOTTOM_ALPHA_DARK else SELECTION_BOTTOM_ALPHA_LIGHT
    val glassBrush = Brush.verticalGradient(
        colors = listOf(
            colors.rimHighlight.copy(alpha = thumbTopAlpha),
            colors.glassSurface,
            colors.rimHighlight.copy(alpha = thumbBottomAlpha)
        )
    )
    val thumbShadow = colors.shadow.copy(alpha = glass.shadowAlpha * SELECTION_SHADOW_FACTOR)

    Box(modifier = modifier) {
        if (selected) {
            Box(
                Modifier.matchParentSize()
                    .shadow(
                        elevation = SMapTheme.spacing.xxs,
                        shape = shape,
                        clip = false,
                        ambientColor = thumbShadow,
                        spotColor = thumbShadow
                    )
                    .clip(shape)
                    .background(colors.rimHighlight.copy(alpha = glass.selectionSurfaceAlpha), shape)
                    .background(glassBrush, shape)
                    .border(BorderStroke(glass.borderWidth, rim), shape)
            )
        }
        if (includeContentPadding) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(shape)
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                contentAlignment = Alignment.Center,
                content = content
            )
        } else {
            Box(
                modifier = Modifier.matchParentSize().clip(shape),
                content = content
            )
        }
    }
}

private const val SELECTION_TOP_ALPHA_LIGHT = 0.56f
private const val SELECTION_BOTTOM_ALPHA_LIGHT = 0.20f
private const val SELECTION_TOP_ALPHA_DARK = 0.26f
private const val SELECTION_BOTTOM_ALPHA_DARK = 0.08f
private const val SELECTION_SHADOW_FACTOR = 0.85f

private fun Modifier.glassTintOverlay(tintOverlay: Color, shape: Shape): Modifier = if (
    tintOverlay != Color.Unspecified && tintOverlay.alpha > 0f
) {
    background(tintOverlay, shape)
} else {
    this
}

@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    shape: Shape = SMapTheme.radius.card,
    tone: LiquidGlassTone = LiquidGlassTone.Surface,
    isCameraMovingFast: Boolean = false,
    tintOverlay: Color = Color.Unspecified,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = SMapTheme.colors
    val glass = SMapTheme.glass
    val backdrop = hazeState ?: LocalLiquidGlassBackdrop.current
    val movingFast = isCameraMovingFast || LocalMapCameraMoving.current
    val blurEnabled = backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !movingFast
    val fill = when {
        tone == LiquidGlassTone.Sheet && !blurEnabled -> colors.glassFallback.copy(alpha = glass.sheetTintAlpha)
        tone == LiquidGlassTone.MapOverlay && !blurEnabled -> colors.glassFallback.copy(alpha = glass.mapFallbackAlpha)
        else -> colors.glassSurface
    }
    val rim = liquidGlassRim()
    val hazeModifier = if (blurEnabled) {
        Modifier.hazeEffect(state = backdrop) {
            backgroundColor = colors.glassFallback
            tints = listOf(dev.chrisbanes.haze.HazeTint(fill))
            blurRadius = glass.blurRadius
            noiseFactor = 0f
            if (tone == LiquidGlassTone.Sheet) {
                fallbackTint = dev.chrisbanes.haze.HazeTint(colors.glassFallback.copy(alpha = glass.sheetTintAlpha))
            }
        }
    } else {
        Modifier.background(fill, shape)
    }

    Box(modifier = modifier) {
        if (glass.shadowAlpha > 0f) {
            val shadow = colors.shadow.copy(alpha = glass.shadowAlpha)
            Box(
                Modifier.matchParentSize()
                    .drawWithCache {
                        val edge = shape.createOutline(size, layoutDirection, this)
                        val outline = Path().apply { addOutline(edge) }
                        onDrawWithContent {
                            clipPath(outline, ClipOp.Difference) { this@onDrawWithContent.drawContent() }
                        }
                    }
                    .shadow(
                        SMapTheme.spacing.glassElevation,
                        shape,
                        clip = false,
                        ambientColor = shadow,
                        spotColor = shadow
                    )
            )
        }
        Box(
            Modifier.matchParentSize()
                .clip(shape)
                .then(hazeModifier)
                .glassTintOverlay(tintOverlay, shape)
                .border(BorderStroke(glass.borderWidth, rim), shape)
        )
        CompositionLocalProvider(
            LocalContentColor provides colors.content,
            LocalLiquidGlassBackdrop provides null
        ) { content() }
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
