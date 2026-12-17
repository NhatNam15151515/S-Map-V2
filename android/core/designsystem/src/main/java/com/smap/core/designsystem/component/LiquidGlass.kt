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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

enum class LiquidGlassTone {
    Surface,
    MapOverlay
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
    val tint = if (blurEnabled) glass.surfaceTintAlpha else glass.fallbackTintAlpha
    val fill = when (tone) {
        LiquidGlassTone.Surface -> colors.glassSurface
        LiquidGlassTone.MapOverlay -> colors.glassFallback
    }
    val rim = Brush.linearGradient(
        colors = listOf(
            colors.rimHighlight.copy(alpha = glass.specularTopLeftAlpha),
            colors.rimLowlight.copy(alpha = glass.specularBottomRightAlpha)
        )
    )
    val hazeModifier = if (blurEnabled) {
        Modifier.hazeEffect(state = hazeState) {
            backgroundColor = fill.copy(alpha = tint)
            blurRadius = glass.blurRadius
        }
    } else {
        Modifier.background(fill.copy(alpha = tint), shape)
    }

    Box(
        modifier = modifier
            .shadow(SMapTheme.spacing.glassElevation, shape)
            .clip(shape)
            .then(hazeModifier)
            .border(BorderStroke(glass.borderWidth, rim), shape),
        content = content
    )
}

@Composable
fun LiquidGlassPill(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    content: @Composable RowScope.() -> Unit
) {
    LiquidGlassSurface(
        modifier = modifier,
        hazeState = hazeState,
        shape = SMapTheme.radius.pill,
        tone = LiquidGlassTone.MapOverlay
    ) {
        Row(
            modifier = Modifier.padding(horizontal = SMapTheme.spacing.md, vertical = SMapTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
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
                tint = SMapTheme.colors.content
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
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = Color.Transparent,
        scrimColor = SMapTheme.colors.shadow.copy(alpha = SMapTheme.glass.fallbackTintAlpha),
        dragHandle = null
    ) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            hazeState = hazeState,
            shape = SMapTheme.radius.sheet,
            tone = LiquidGlassTone.MapOverlay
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
