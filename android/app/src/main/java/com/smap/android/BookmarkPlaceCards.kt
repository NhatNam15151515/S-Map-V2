@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.poi.SavedMapPlace
import com.smap.core.domain.poi.SavedPlaceLabel
import com.smap.feature.contribution.savedPlaceColor
import com.smap.feature.contribution.savedPlaceIcon
import com.smap.feature.contribution.savedPlaceTitleRes

@Composable
internal fun BookmarkShortcutCard(label: SavedPlaceLabel, poi: PoiItem?, actions: BookmarkActions) {
    val onOpen = {
        if (poi == null) actions.onChooseShortcut(label) else actions.onOpenPlace(poi)
    }
    BookmarkCard(onOpen = onOpen) {
        SavedLabelTitle(label)
        if (poi == null) {
            Text(
                text = stringResource(R.string.bookmark_shortcut_unset),
                color = SMapTheme.colors.mutedContent,
                style = SMapTheme.typography.body
            )
        } else {
            PlaceTitleAndAddress(poi)
            SMapButton(
                text = stringResource(R.string.bookmark_shortcut_directions),
                onClick = { actions.onDirectionsToPlace(poi) },
                variant = SMapButtonVariant.Text,
                icon = Icons.Default.Directions,
                compact = true
            )
        }
    }
}

@Composable
internal fun BookmarkPlaceCard(
    poi: PoiItem,
    actions: BookmarkActions,
    onRemove: () -> Unit,
    saved: SavedMapPlace? = null
) {
    BookmarkCard(onOpen = { actions.onOpenPlace(poi) }) {
        saved?.let { SavedLabelTitle(it.label) }
        PlaceTitleAndAddress(poi)
        saved?.note?.takeIf(String::isNotBlank)?.let { note ->
            Text(
                text = note,
                color = SMapTheme.colors.mutedContent,
                style = SMapTheme.typography.label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        BookmarkPlaceButtons(poi, actions, onRemove, isRecent = saved == null)
    }
}

@Composable
private fun BookmarkCard(onOpen: () -> Unit, content: @Composable () -> Unit) {
    LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth().clip(SMapTheme.radius.card).clickable(onClick = onOpen),
        shape = SMapTheme.radius.card
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
        ) {
            content()
        }
    }
}

@Composable
private fun SavedLabelTitle(label: SavedPlaceLabel) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        Icon(
            imageVector = label.savedPlaceIcon,
            contentDescription = null,
            modifier = Modifier.size(SMapTheme.spacing.navSecondaryIconSize),
            tint = label.savedPlaceColor(SMapTheme.isDarkTheme)
        )
        Text(
            text = stringResource(label.savedPlaceTitleRes),
            color = SMapTheme.colors.content,
            style = SMapTheme.typography.label
        )
    }
}

@Composable
private fun PlaceTitleAndAddress(poi: PoiItem) {
    val title = poi.name.ifBlank { poi.address.ifBlank { stringResource(R.string.bookmark_unnamed_place) } }
    Text(
        text = title,
        style = SMapTheme.typography.title,
        color = SMapTheme.colors.content,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
    if (poi.address.isNotBlank() && poi.address != title) {
        Text(
            text = poi.address,
            style = SMapTheme.typography.body,
            color = SMapTheme.colors.mutedContent,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun BookmarkPlaceButtons(poi: PoiItem, actions: BookmarkActions, onRemove: () -> Unit, isRecent: Boolean) {
    SMapActionRow {
        if (isRecent) {
            SMapButton(
                text = stringResource(R.string.bookmark_open_on_map),
                onClick = { actions.onOpenPlace(poi) },
                variant = SMapButtonVariant.Text,
                compact = true
            )
        }
        SMapButton(
            text = stringResource(R.string.bookmark_directions),
            onClick = { actions.onDirectionsToPlace(poi) },
            variant = SMapButtonVariant.Text,
            compact = true
        )
        SMapButton(
            text = stringResource(if (isRecent) R.string.bookmark_remove_recent else R.string.bookmark_remove_favorite),
            onClick = onRemove,
            variant = SMapButtonVariant.Destructive,
            compact = true
        )
    }
}
