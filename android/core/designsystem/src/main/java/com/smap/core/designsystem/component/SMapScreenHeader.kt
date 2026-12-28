@file:Suppress("ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.R
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState

private const val BACK_ICON_VIEWPORT = 24f

private val HeaderBackArrowIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "SMapHeaderBackArrow",
        defaultWidth = BACK_ICON_VIEWPORT.dp,
        defaultHeight = BACK_ICON_VIEWPORT.dp,
        viewportWidth = BACK_ICON_VIEWPORT,
        viewportHeight = BACK_ICON_VIEWPORT
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(20f, 11f)
            horizontalLineTo(7.83f)
            lineToRelative(5.59f, -5.59f)
            lineTo(12f, 4f)
            lineToRelative(-8f, 8f)
            lineToRelative(8f, 8f)
            lineToRelative(1.41f, -1.41f)
            lineTo(7.83f, 13f)
            horizontalLineTo(20f)
            verticalLineToRelative(-2f)
            close()
        }
    }.build()
}

/**
 * Header thống nhất cho các màn hình phụ.
 * Thanh header tự bọc [LiquidGlassSurface]; các nút bên trong KHÔNG chạy thêm pass Haze
 * (chống Glass-in-Glass) mà dùng nền tròn nhẹ [SMapHeaderActionButton].
 */
@Composable
fun SMapScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    hazeState: HazeState? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth(),
        hazeState = hazeState,
        shape = SMapTheme.radius.card
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(SMapTheme.spacing.xxs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                SMapHeaderActionButton(
                    onClick = onBack,
                    icon = HeaderBackArrowIcon,
                    contentDescription = stringResource(R.string.common_back)
                )
            } else if (trailing != null) {
                Spacer(Modifier.size(SMapTheme.spacing.iconButtonSize))
            }
            Text(
                text = title,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = SMapTheme.spacing.xs),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = SMapTheme.typography.title,
                color = SMapTheme.colors.content
            )
            when {
                trailing != null -> trailing()
                onBack != null -> Spacer(Modifier.size(SMapTheme.spacing.iconButtonSize))
            }
        }
    }
}

/**
 * Nút icon tròn đặt bên trong bề mặt kính (như [SMapScreenHeader]):
 * không gọi [dev.chrisbanes.haze.hazeEffect] để tránh lồng blur Glass-in-Glass.
 */
@Composable
fun SMapHeaderActionButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = SMapTheme.colors
    val glass = SMapTheme.glass
    val rim = liquidGlassRim()
    Box(
        modifier = modifier
            .size(SMapTheme.spacing.iconButtonSize)
            .clip(CircleShape)
            .background(colors.rimHighlight.copy(alpha = glass.selectionSurfaceAlpha), CircleShape)
            .border(BorderStroke(glass.borderWidth, rim), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.matchParentSize()
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) colors.content else colors.mutedContent
            )
        }
    }
}
