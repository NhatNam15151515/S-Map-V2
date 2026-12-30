@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.contribution

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.ColorTokens
import com.smap.core.domain.poi.SavedMapPlace
import com.smap.core.domain.poi.SavedPlaceLabel

val SavedPlaceLabel.savedPlaceIcon
    get() = when (this) {
        SavedPlaceLabel.WANT_TO_GO -> Icons.Default.Flag
        SavedPlaceLabel.FAVORITE -> Icons.Default.Favorite
        SavedPlaceLabel.HOME -> Icons.Default.Home
        SavedPlaceLabel.WORK -> Icons.Default.Work
    }

val SavedPlaceLabel.savedPlaceTitleRes
    get() = when (this) {
        SavedPlaceLabel.WANT_TO_GO -> R.string.saved_place_want_to_go
        SavedPlaceLabel.FAVORITE -> R.string.saved_place_favorite
        SavedPlaceLabel.HOME -> R.string.saved_place_home
        SavedPlaceLabel.WORK -> R.string.saved_place_work
    }

fun SavedPlaceLabel.savedPlaceColor(isDark: Boolean) = when (this) {
    SavedPlaceLabel.WANT_TO_GO -> ColorTokens.mapSavedWantToGo
    SavedPlaceLabel.FAVORITE -> ColorTokens.mapSavedFavorite
    SavedPlaceLabel.HOME -> ColorTokens.mapSavedHome
    SavedPlaceLabel.WORK -> ColorTokens.mapSavedWork
}.badge(isDark)

@Composable
internal fun SavedPlaceDetails(place: SavedMapPlace) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
    ) {
        Icon(
            place.label.savedPlaceIcon,
            contentDescription = null,
            tint = place.label.savedPlaceColor(SMapTheme.isDarkTheme)
        )
        Text(
            text = stringResource(place.label.savedPlaceTitleRes),
            color = SMapTheme.colors.content,
            style = SMapTheme.typography.label
        )
    }
    place.note.takeIf(String::isNotBlank)?.let {
        Text(
            text = stringResource(R.string.saved_place_note_value, it),
            color = SMapTheme.colors.content,
            style = SMapTheme.typography.body
        )
    }
}
