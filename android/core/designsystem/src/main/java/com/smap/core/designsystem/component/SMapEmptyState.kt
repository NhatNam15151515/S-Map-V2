@file:Suppress("ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState

@Composable
fun SMapEmptyState(
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    inCard: Boolean = true,
    hazeState: HazeState? = null
) {
    if (inCard) {
        LiquidGlassSurface(
            modifier = modifier.fillMaxWidth(),
            hazeState = hazeState,
            shape = SMapTheme.radius.card
        ) {
            EmptyStateContent(message = message, icon = icon)
        }
    } else {
        EmptyStateContent(message = message, icon = icon, modifier = modifier)
    }
}

@Composable
private fun EmptyStateContent(message: String, icon: ImageVector?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(SMapTheme.spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SMapTheme.colors.mutedContent,
                modifier = Modifier.size(SMapTheme.spacing.xl)
            )
        }
        Text(
            text = message,
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.mutedContent,
            textAlign = TextAlign.Center
        )
    }
}
