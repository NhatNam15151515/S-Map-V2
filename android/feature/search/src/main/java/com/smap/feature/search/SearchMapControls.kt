@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.window.Dialog
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.LiquidGlassTone
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState

private data class SearchCategoryOption(
    val id: String,
    val label: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector?
)

private val SEARCH_CATEGORIES = listOf(
    SearchCategoryOption(SearchCategoryId.ALL, R.string.search_category_all, null),
    SearchCategoryOption(SearchCategoryId.FOOD, R.string.search_category_food, Icons.Default.Restaurant),
    SearchCategoryOption(SearchCategoryId.COFFEE, R.string.search_category_coffee, Icons.Default.Coffee),
    SearchCategoryOption(SearchCategoryId.GAS, R.string.search_category_gas, Icons.Default.LocalGasStation),
    SearchCategoryOption(SearchCategoryId.ATM, R.string.search_category_atm, Icons.Default.AccountBalance),
    SearchCategoryOption(SearchCategoryId.HOSPITAL, R.string.search_category_hospital, Icons.Default.LocalHospital),
    SearchCategoryOption(SearchCategoryId.HOTEL, R.string.search_category_hotel, Icons.Default.Hotel)
)

object SearchCategoryId {
    const val ALL = "all"
    const val FOOD = "food"
    const val COFFEE = "coffee"
    const val GAS = "gas"
    const val ATM = "atm"
    const val HOSPITAL = "hospital"
    const val HOTEL = "hotel"
}

@Composable
fun SearchCategoryChips(
    selectedCategory: String,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = SMapTheme.spacing.md)
    ) {
        items(SEARCH_CATEGORIES, key = SearchCategoryOption::id) { category ->
            val selected = category.id == selectedCategory
            LiquidGlassPill(
                modifier = Modifier.selectable(
                    selected = selected,
                    role = Role.RadioButton,
                    onClick = { onCategorySelected(category.id) }
                ),
                selected = selected,
                hazeState = hazeState
            ) {
                category.icon?.let { icon ->
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) SMapTheme.colors.content else SMapTheme.colors.mutedContent
                    )
                }
                Text(
                    text = stringResource(category.label),
                    modifier = Modifier.padding(
                        start = if (category.icon == null) SMapTheme.spacing.xxs else SMapTheme.spacing.xs
                    ),
                    color = SMapTheme.colors.content,
                    style = SMapTheme.typography.label
                )
            }
        }
    }
}

@Composable
fun SearchThisAreaButton(
    isVisible: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null
) {
    if (isVisible) {
        LiquidGlassPill(
            modifier = modifier.clickable(
                enabled = !isLoading,
                role = Role.Button,
                onClick = onClick
            ),
            hazeState = hazeState
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(end = SMapTheme.spacing.xs),
                    color = SMapTheme.colors.primary
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = SMapTheme.colors.primary
                )
            }
            Text(
                text = stringResource(
                    if (isLoading) R.string.searching_this_area else R.string.search_this_area
                ),
                modifier = Modifier.padding(start = SMapTheme.spacing.xs),
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.label
            )
        }
    }
}

@Composable
fun VoiceSearchDialog(
    state: VoiceSearchUiState,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        LiquidGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            tone = LiquidGlassTone.MapOverlay,
            shape = SMapTheme.radius.sheet
        ) {
            VoiceSearchDialogContent(state, onStop, onRetry, onDismiss)
        }
    }
}

@Composable
private fun VoiceSearchDialogContent(
    state: VoiceSearchUiState,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(SMapTheme.spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        Icon(
            imageVector = Icons.Default.Mic,
            contentDescription = null,
            tint = SMapTheme.colors.primary
        )
        Text(
            text = stringResource(R.string.voice_search_title),
            color = SMapTheme.colors.content,
            style = SMapTheme.typography.title
        )
        Text(
            text = stringResource(state.status.messageResource),
            color = SMapTheme.colors.mutedContent,
            style = SMapTheme.typography.body
        )
        if (state.recognizedText.isNotBlank()) {
            Text(
                text = state.recognizedText,
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.body
            )
        }
        VoiceSearchDialogActions(state.status, onStop, onRetry, onDismiss)
    }
}

@Composable
private fun VoiceSearchDialogActions(
    status: VoiceSearchStatus,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
        TextButton(onClick = onDismiss) {
            Text(
                text = stringResource(DesignSystemR.string.common_cancel),
                color = SMapTheme.colors.mutedContent
            )
        }
        when (status) {
            VoiceSearchStatus.LISTENING -> TextButton(onClick = onStop) {
                Text(text = stringResource(R.string.voice_search_stop), color = SMapTheme.colors.primary)
            }
            VoiceSearchStatus.ERROR,
            VoiceSearchStatus.PERMISSION_DENIED,
            VoiceSearchStatus.UNAVAILABLE -> TextButton(onClick = onRetry) {
                Text(text = stringResource(DesignSystemR.string.retry), color = SMapTheme.colors.primary)
            }
            VoiceSearchStatus.INITIALIZING,
            VoiceSearchStatus.IDLE,
            VoiceSearchStatus.SUCCESS -> Unit
        }
    }
}

@Preview(name = "Search map controls")
@Composable
fun SearchMapControlsPreview() {
    SMapTheme(mapOverlay = true) {
        Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.md)) {
            SearchCategoryChips(
                selectedCategory = SearchCategoryId.COFFEE,
                onCategorySelected = {}
            )
            SearchThisAreaButton(isVisible = true, isLoading = false, onClick = {})
        }
    }
}
