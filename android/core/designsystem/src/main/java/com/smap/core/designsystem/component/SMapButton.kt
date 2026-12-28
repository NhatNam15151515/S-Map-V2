@file:Suppress("ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.theme.SMapTheme

private val BUTTON_ICON_SIZE = 18.dp
private const val SECONDARY_BORDER_ALPHA = 0.45f
private const val DESTRUCTIVE_BG_ALPHA = 0.12f
private const val DESTRUCTIVE_BORDER_ALPHA = 0.40f

enum class SMapButtonVariant {
    Primary,
    Secondary,
    Destructive,
    Text
}

@Composable
@Suppress("LongParameterList")
fun SMapButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: SMapButtonVariant = SMapButtonVariant.Primary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    compact: Boolean = false
) {
    val spacing = SMapTheme.spacing
    val colors = SMapTheme.colors
    val contentPadding = if (compact) {
        PaddingValues(horizontal = spacing.sm, vertical = spacing.xs)
    } else {
        PaddingValues(horizontal = spacing.md, vertical = spacing.sm)
    }

    when (variant) {
        SMapButtonVariant.Primary -> Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = SMapTheme.radius.pill,
            contentPadding = contentPadding,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = Color.White)
        ) { ButtonLabelContent(text, icon) }

        SMapButtonVariant.Secondary -> OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = SMapTheme.radius.pill,
            contentPadding = contentPadding,
            border = BorderStroke(
                SMapTheme.glass.borderWidth,
                colors.mutedContent.copy(alpha = SECONDARY_BORDER_ALPHA)
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = colors.glassSurface,
                contentColor = colors.content
            )
        ) { ButtonLabelContent(text, icon) }

        SMapButtonVariant.Destructive -> OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = SMapTheme.radius.pill,
            contentPadding = contentPadding,
            border = BorderStroke(
                SMapTheme.glass.borderWidth,
                colors.danger.copy(alpha = DESTRUCTIVE_BORDER_ALPHA)
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = colors.danger.copy(alpha = DESTRUCTIVE_BG_ALPHA),
                contentColor = colors.danger
            )
        ) { ButtonLabelContent(text, icon) }

        SMapButtonVariant.Text -> TextButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = SMapTheme.radius.pill,
            contentPadding = contentPadding,
            colors = ButtonDefaults.textButtonColors(contentColor = colors.primary)
        ) { ButtonLabelContent(text, icon) }
    }
}

@Composable
private fun ButtonLabelContent(text: String, icon: ImageVector?) {
    if (icon != null) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(BUTTON_ICON_SIZE)
        )
        Spacer(Modifier.width(SMapTheme.spacing.xxs))
    }
    Text(
        text = text,
        style = SMapTheme.typography.label,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * Hàng nút hành động tự co giãn theo [FlowRow]:
 * tự xuống dòng gọn khi màn hình hẹp thay vì ép `weight(1f)` gây cụt chữ tiếng Việt.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SMapActionRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(SMapTheme.spacing.xs),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(SMapTheme.spacing.xs),
    content: @Composable FlowRowScope.() -> Unit
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = horizontalArrangement,
        verticalArrangement = verticalArrangement,
        content = content
    )
}
