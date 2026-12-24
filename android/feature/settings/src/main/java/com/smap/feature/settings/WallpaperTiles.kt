@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.smap.core.data.wallpaper.LocalWallpaper
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.liquidGlassRim
import com.smap.core.designsystem.component.rememberDecodedWallpaper
import com.smap.core.designsystem.theme.SMapTheme

private const val PORTRAIT_TILE_ASPECT = 0.62f
private const val DEFAULT_LOGO_ALPHA = 0.35f
private const val DEFAULT_ACCENT_TOP_ALPHA = 0.14f
private const val DEFAULT_ACCENT_BOTTOM_ALPHA = 0.04f

@Composable
internal fun DefaultWallpaperTile(
    selected: Boolean,
    @DrawableRes defaultLogoRes: Int?,
    onClick: () -> Unit
) {
    val shape = SMapTheme.radius.input
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(PORTRAIT_TILE_ASPECT)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        SMapTheme.colors.primary.copy(alpha = DEFAULT_ACCENT_TOP_ALPHA),
                        SMapTheme.colors.surface,
                        SMapTheme.colors.primary.copy(alpha = DEFAULT_ACCENT_BOTTOM_ALPHA)
                    )
                )
            )
            .border(tileBorder(selected), shape)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onClick)
    ) {
        if (defaultLogoRes != null) {
            Image(
                painter = painterResource(defaultLogoRes),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(SMapTheme.spacing.sm)
                    .graphicsLayer { alpha = DEFAULT_LOGO_ALPHA }
            )
        }
        TileDateBadge(
            text = stringResource(R.string.wallpaper_default_label),
            modifier = Modifier.align(Alignment.TopStart).padding(SMapTheme.spacing.xs)
        )
        SelectionBadge(
            selected = selected,
            modifier = Modifier.align(Alignment.TopEnd).padding(SMapTheme.spacing.xs)
        )
    }
}

@Composable
internal fun AddWallpaperTile(onClick: () -> Unit) {
    LiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(PORTRAIT_TILE_ASPECT)
            .clip(SMapTheme.radius.input)
            .clickable(role = Role.Button, onClick = onClick),
        shape = SMapTheme.radius.input
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(SMapTheme.spacing.xs),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = SMapTheme.colors.primary,
                modifier = Modifier.size(SMapTheme.spacing.xl)
            )
            Text(
                text = stringResource(R.string.wallpaper_add_action),
                style = SMapTheme.typography.label,
                color = SMapTheme.colors.content,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = SMapTheme.spacing.xxs)
            )
        }
    }
}

@Composable
internal fun LocalWallpaperTile(
    item: LocalWallpaper,
    selected: Boolean,
    onSelect: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    val shape = SMapTheme.radius.input
    val locale = LocalConfiguration.current.locales[0]
    val nowMs = remember { System.currentTimeMillis() }
    val badge = remember(item.addedAtMs, nowMs, locale) {
        formatWallpaperDateLabel(item.addedAtMs, nowMs, locale)
    }
    val badgeText = when (badge) {
        WallpaperDateBadge.Today -> stringResource(R.string.wallpaper_today_label)
        WallpaperDateBadge.Yesterday -> stringResource(R.string.wallpaper_yesterday_label)
        is WallpaperDateBadge.FormattedDate -> badge.text
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(PORTRAIT_TILE_ASPECT)
            .clip(shape)
            .background(SMapTheme.colors.glassFallback)
            .border(tileBorder(selected), shape)
            .semantics { this.selected = selected }
            .clickable(role = Role.RadioButton, onClick = onSelect)
    ) {
        val density = LocalDensity.current
        val bitmap = rememberDecodedWallpaper(
            file = item.file,
            targetWidthPx = with(density) { maxWidth.roundToPx() },
            targetHeightPx = with(density) { maxHeight.roundToPx() }
        )
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = badgeText,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        TileDateBadge(badgeText, Modifier.align(Alignment.TopStart).padding(SMapTheme.spacing.xs))
        SelectionBadge(selected, Modifier.align(Alignment.TopEnd).padding(SMapTheme.spacing.xs))
        DeleteWallpaperButton(onDeleteRequest, Modifier.align(Alignment.BottomEnd).padding(SMapTheme.spacing.xs))
    }
}

@Composable
private fun DeleteWallpaperButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(SMapTheme.spacing.xl)
            .clip(CircleShape)
            .background(SMapTheme.colors.glassFallback.copy(alpha = SMapTheme.glass.badgeSurfaceAlpha))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Delete,
            contentDescription = stringResource(R.string.wallpaper_delete_action),
            tint = SMapTheme.colors.content,
            modifier = Modifier.size(SMapTheme.spacing.md)
        )
    }
}

@Composable
private fun TileDateBadge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(SMapTheme.radius.pill)
            .background(SMapTheme.colors.glassFallback.copy(alpha = SMapTheme.glass.badgeSurfaceAlpha))
            .padding(horizontal = SMapTheme.spacing.xs, vertical = SMapTheme.spacing.xxs)
    ) {
        Text(
            text = text,
            style = SMapTheme.typography.label,
            color = SMapTheme.colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SelectionBadge(selected: Boolean, modifier: Modifier = Modifier) {
    val size = SMapTheme.spacing.selectionBadgeSize
    if (selected) {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(SMapTheme.colors.primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = SMapTheme.colors.rimHighlight,
                modifier = Modifier.size(SMapTheme.spacing.md)
            )
        }
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .border(
                    width = SMapTheme.spacing.tileBorderWidth,
                    color = SMapTheme.colors.rimHighlight.copy(alpha = SMapTheme.glass.inactiveRingAlpha),
                    shape = CircleShape
                )
        )
    }
}

@Composable
private fun tileBorder(selected: Boolean): BorderStroke = if (selected) {
    BorderStroke(SMapTheme.spacing.tileBorderWidth, SMapTheme.colors.primary)
} else {
    BorderStroke(SMapTheme.glass.borderWidth, liquidGlassRim())
}
