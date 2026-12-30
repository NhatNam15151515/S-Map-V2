@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.smap.core.designsystem.component.LiquidGlassPill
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
    SearchCategoryOption(SearchCategoryId.PHARMACY, R.string.search_category_pharmacy, Icons.Default.LocalPharmacy),
    SearchCategoryOption(
        SearchCategoryId.SUPERMARKET,
        R.string.search_category_supermarket,
        Icons.Default.LocalGroceryStore
    ),
    SearchCategoryOption(SearchCategoryId.PARKING, R.string.search_category_parking, Icons.Default.LocalParking),
    SearchCategoryOption(SearchCategoryId.ATM, R.string.search_category_atm, Icons.Default.AccountBalance),
    SearchCategoryOption(SearchCategoryId.HOSPITAL, R.string.search_category_hospital, Icons.Default.LocalHospital),
    SearchCategoryOption(SearchCategoryId.HOTEL, R.string.search_category_hotel, Icons.Default.Hotel)
)

object SearchCategoryId {
    const val ALL = "all"
    const val FOOD = "food"
    const val COFFEE = "coffee"
    const val GAS = "gas"
    const val PHARMACY = "pharmacy"
    const val SUPERMARKET = "supermarket"
    const val PARKING = "parking"
    const val ATM = "atm"
    const val HOSPITAL = "hospital"
    const val HOTEL = "hotel"
}

@Composable
@Suppress("LongParameterList")
fun SearchCategoryChips(
    selectedCategory: String?,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    includeAll: Boolean = true,
    horizontalContentPadding: androidx.compose.ui.unit.Dp = SMapTheme.spacing.md
) {
    val options = if (includeAll) SEARCH_CATEGORIES else SEARCH_CATEGORIES.filterNot { it.id == SearchCategoryId.ALL }
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = horizontalContentPadding)
    ) {
        items(options, key = SearchCategoryOption::id) { category ->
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
