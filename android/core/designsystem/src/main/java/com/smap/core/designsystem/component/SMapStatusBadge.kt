@file:Suppress("ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.BadgeColorPair
import com.smap.core.designsystem.tokens.StatusBadgePalette

private val BADGE_ICON_SIZE = 14.dp

enum class SMapBadgeTone {
    Neutral,
    Info,
    Success,
    Warning,
    Danger,
    Accent
}

fun resolveStatusBadgeColors(
    tone: SMapBadgeTone,
    palette: StatusBadgePalette
): BadgeColorPair = when (tone) {
    SMapBadgeTone.Neutral -> palette.neutral
    SMapBadgeTone.Info -> palette.info
    SMapBadgeTone.Success -> palette.success
    SMapBadgeTone.Warning -> palette.warning
    SMapBadgeTone.Danger -> palette.danger
    SMapBadgeTone.Accent -> palette.accent
}

@Composable
fun SMapStatusBadge(
    text: String,
    tone: SMapBadgeTone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val colors = resolveStatusBadgeColors(tone, SMapTheme.statusBadges)
    val shape = SMapTheme.radius.pill
    Row(
        modifier = modifier
            .clip(shape)
            .background(colors.container, shape)
            .border(BorderStroke(SMapTheme.glass.borderWidth, colors.border), shape)
            .padding(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.content,
                modifier = Modifier.size(BADGE_ICON_SIZE)
            )
        }
        Text(
            text = text,
            style = SMapTheme.typography.navigationLabel,
            fontWeight = FontWeight.SemiBold,
            color = colors.content,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
