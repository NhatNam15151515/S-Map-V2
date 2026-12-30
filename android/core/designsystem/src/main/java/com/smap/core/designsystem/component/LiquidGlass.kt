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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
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
    Box(modifier = modifier) {
        if (selected) {
            LiquidGlassSelectionThumb(shape = shape)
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
            content()
        }
    }
}

private data class SelectionThumbPalette(
    val topAlpha: Float,
    val upperAlpha: Float,
    val clearAlpha: Float,
    val bottomAlpha: Float,
    val tintTop: Float,
    val tintMid: Float,
    val tintBottom: Float,
    val rimTop: Float,
    val rimMid: Float,
    val rimBottom: Float,
    val glintTop: Float,
    val causticBottom: Float,
    val shadowAlpha: Float,
    val hairlineAlpha: Float
) {
    fun prismTint(primary: Color): Brush = Brush.linearGradient(
        colorStops = arrayOf(
            0.0f to primary.copy(alpha = tintTop),
            THUMB_CENTER_STOP to primary.copy(alpha = tintMid),
            1.0f to primary.copy(alpha = tintBottom)
        )
    )

    fun refractionFill(rimHighlight: Color): Brush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to rimHighlight.copy(alpha = topAlpha),
            THUMB_UPPER_STOP to rimHighlight.copy(alpha = upperAlpha),
            THUMB_LOWER_STOP to rimHighlight.copy(alpha = clearAlpha),
            1.0f to rimHighlight.copy(alpha = bottomAlpha)
        )
    )

    fun specularRim(rimHighlight: Color): Brush = Brush.linearGradient(
        colorStops = arrayOf(
            0.0f to rimHighlight.copy(alpha = rimTop),
            THUMB_CENTER_STOP to rimHighlight.copy(alpha = rimMid),
            1.0f to rimHighlight.copy(alpha = rimBottom)
        )
    )
}

@Composable
private fun BoxScope.LiquidGlassSelectionThumb(shape: Shape) {
    val colors = SMapTheme.colors
    val palette = if (SMapTheme.isDarkTheme) DarkSelectionThumbPalette else LightSelectionThumbPalette
    val topGlintColor = colors.rimHighlight.copy(alpha = palette.glintTop)
    val bottomCausticColor = colors.rimHighlight.copy(alpha = palette.causticBottom)

    LiquidGlassOuterShadow(
        shape = shape,
        elevation = SMapTheme.spacing.xxs,
        shadowColor = colors.shadow.copy(alpha = palette.shadowAlpha)
    )
    Box(
        Modifier.matchParentSize()
            .clip(shape)
            .background(palette.prismTint(colors.primary), shape)
            .background(palette.refractionFill(colors.rimHighlight), shape)
            .drawWithCache {
                val radius = (size.maxDimension * THUMB_GLINT_RADIUS_FACTOR).coerceAtLeast(1f)
                val topGlint = Brush.radialGradient(
                    colors = listOf(topGlintColor, Color.Transparent),
                    center = Offset(size.width * THUMB_CENTER_STOP, 0f),
                    radius = radius
                )
                val bottomCaustic = Brush.radialGradient(
                    colors = listOf(bottomCausticColor, Color.Transparent),
                    center = Offset(size.width * THUMB_CENTER_STOP, size.height),
                    radius = radius * THUMB_CAUSTIC_RADIUS_FACTOR
                )
                onDrawBehind {
                    drawRect(brush = topGlint)
                    drawRect(brush = bottomCaustic)
                }
            }
            .border(BorderStroke(THUMB_OUTER_HAIRLINE_WIDTH, colors.shadow.copy(alpha = palette.hairlineAlpha)), shape)
            .border(BorderStroke(SMapTheme.spacing.tileBorderWidth, palette.specularRim(colors.rimHighlight)), shape)
    )
}

@Composable
private fun BoxScope.LiquidGlassOuterShadow(
    shape: Shape,
    elevation: androidx.compose.ui.unit.Dp,
    shadowColor: Color
) {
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
                elevation = elevation,
                shape = shape,
                clip = false,
                ambientColor = shadowColor,
                spotColor = shadowColor
            )
    )
}

private val LightSelectionThumbPalette = SelectionThumbPalette(
    topAlpha = 0.58f,
    upperAlpha = 0.14f,
    clearAlpha = 0.04f,
    bottomAlpha = 0.28f,
    tintTop = 0.09f,
    tintMid = 0.03f,
    tintBottom = 0.07f,
    rimTop = 0.96f,
    rimMid = 0.22f,
    rimBottom = 0.74f,
    glintTop = 0.34f,
    causticBottom = 0.20f,
    shadowAlpha = 0.16f,
    hairlineAlpha = 0.08f
)

private val DarkSelectionThumbPalette = SelectionThumbPalette(
    topAlpha = 0.30f,
    upperAlpha = 0.08f,
    clearAlpha = 0.03f,
    bottomAlpha = 0.16f,
    tintTop = 0.18f,
    tintMid = 0.08f,
    tintBottom = 0.14f,
    rimTop = 0.56f,
    rimMid = 0.12f,
    rimBottom = 0.36f,
    glintTop = 0.20f,
    causticBottom = 0.12f,
    shadowAlpha = 0.28f,
    hairlineAlpha = 0.20f
)

private const val THUMB_UPPER_STOP = 0.28f
private const val THUMB_CENTER_STOP = 0.50f
private const val THUMB_LOWER_STOP = 0.74f
private const val THUMB_GLINT_RADIUS_FACTOR = 0.62f
private const val THUMB_CAUSTIC_RADIUS_FACTOR = 0.78f
private val THUMB_OUTER_HAIRLINE_WIDTH = 0.5.dp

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
