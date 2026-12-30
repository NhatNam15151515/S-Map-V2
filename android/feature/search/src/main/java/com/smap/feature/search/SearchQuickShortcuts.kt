@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.domain.model.PoiItem

internal fun LazyListScope.searchShortcutsSection(
    homePlace: PoiItem?,
    workPlace: PoiItem?,
    recentPlaces: List<PoiItem>,
    onPlaceSelected: (PoiItem) -> Unit
) {
    if (homePlace != null || workPlace != null) {
        item(key = "home-work-shortcuts") {
            HomeWorkShortcutRow(
                homePlace = homePlace,
                workPlace = workPlace,
                onPlaceSelected = onPlaceSelected
            )
        }
    }
    if (recentPlaces.isNotEmpty()) {
        item(key = "recent-places-header") {
            Text(
                text = stringResource(R.string.search_recently_viewed_places),
                modifier = Modifier.padding(
                    horizontal = SMapTheme.spacing.md,
                    vertical = SMapTheme.spacing.xxs
                ),
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.title
            )
        }
        items(recentPlaces, key = { "recent-place-${it.poiKey}" }) { place ->
            RecentPlaceRow(place = place, onClick = { onPlaceSelected(place) })
        }
    }
}

@Composable
private fun HomeWorkShortcutRow(
    homePlace: PoiItem?,
    workPlace: PoiItem?,
    onPlaceSelected: (PoiItem) -> Unit
) {
    val isDark = SMapTheme.isDarkTheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = SMapTheme.spacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        ShortcutCard(
            title = stringResource(R.string.search_shortcut_home),
            subtitle = homePlace?.name?.ifBlank { homePlace.address }
                ?: stringResource(R.string.search_shortcut_not_set),
            icon = Icons.Default.Home,
            accent = ColorTokens.mapSavedHome.badge(isDark),
            enabled = homePlace != null,
            onClick = { homePlace?.let(onPlaceSelected) },
            modifier = Modifier.weight(1f)
        )
        ShortcutCard(
            title = stringResource(R.string.search_shortcut_work),
            subtitle = workPlace?.name?.ifBlank { workPlace.address }
                ?: stringResource(R.string.search_shortcut_not_set),
            icon = Icons.Default.Work,
            accent = ColorTokens.mapSavedWork.badge(isDark),
            enabled = workPlace != null,
            onClick = { workPlace?.let(onPlaceSelected) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
@Suppress("LongParameterList")
private fun ShortcutCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = SMapTheme.spacing
    LiquidGlassSurface(
        modifier = modifier
            .clip(SMapTheme.radius.input)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = SMapTheme.radius.input
    ) {
        Row(
            modifier = Modifier.padding(horizontal = spacing.sm, vertical = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs)
        ) {
            Box(
                modifier = Modifier
                    .size(spacing.xl)
                    .background(accent.copy(alpha = BADGE_BG_ALPHA), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(spacing.md)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = SMapTheme.colors.content,
                    style = SMapTheme.typography.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = SMapTheme.colors.mutedContent,
                    style = SMapTheme.typography.navigationLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RecentPlaceRow(place: PoiItem, onClick: () -> Unit) {
    val spacing = SMapTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = spacing.md, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
    ) {
        Box(
            modifier = Modifier
                .size(spacing.xl)
                .background(SMapTheme.colors.mutedContent.copy(alpha = BADGE_BG_ALPHA), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = null,
                tint = SMapTheme.colors.mutedContent,
                modifier = Modifier.size(spacing.md)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = place.name.ifBlank { place.address },
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            place.address.takeIf { it.isNotBlank() && it != place.name }?.let { address ->
                Text(
                    text = address,
                    color = SMapTheme.colors.mutedContent,
                    style = SMapTheme.typography.navigationLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private const val BADGE_BG_ALPHA = 0.16f
