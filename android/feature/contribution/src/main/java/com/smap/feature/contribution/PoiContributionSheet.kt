@file:Suppress("LongParameterList", "ktlint:standard:function-naming")

package com.smap.feature.contribution

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassBottomSheet
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import dev.chrisbanes.haze.HazeState

enum class PoiContributionAction {
    CREATE,
    EDIT
}

data class PoiContributionDraft(
    val name: String = "",
    val category: String = PoiCategory.OTHER,
    val address: String = "",
    val houseNumber: String = "",
    val alley: String = "",
    val street: String = "",
    val phone: String = "",
    val openingHours: String = "",
    val note: String = "",
    val point: GeoPoint = GeoPoint(0.0, 0.0),
    val editingClientId: String? = null,
    val editingTargetPoiKey: String? = null
)

data class PoiCategoryOption(val key: String, val label: Int)

private const val HOUSE_NUMBER_WEIGHT = 0.35f
private const val STREET_WEIGHT = 0.65f

object PoiCategory {
    const val FOOD = "food"
    const val COFFEE = "coffee"
    const val GAS = "gas"
    const val ATM = "atm"
    const val HOSPITAL = "hospital"
    const val HOTEL = "hotel"
    const val OTHER = "other"

    val options = listOf(
        PoiCategoryOption(FOOD, R.string.poi_category_food),
        PoiCategoryOption(COFFEE, R.string.poi_category_coffee),
        PoiCategoryOption(GAS, R.string.poi_category_gas),
        PoiCategoryOption(ATM, R.string.poi_category_atm),
        PoiCategoryOption(HOSPITAL, R.string.poi_category_hospital),
        PoiCategoryOption(HOTEL, R.string.poi_category_hotel),
        PoiCategoryOption(OTHER, R.string.poi_category_other)
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongMethod")
fun PoiContributionSheet(
    action: PoiContributionAction,
    initialDraft: PoiContributionDraft,
    streetOptions: List<String> = emptyList(),
    alleyOptions: List<String> = listOf(""),
    onStreetQueryChange: (String) -> Unit = {},
    onChangeLocation: (PoiContributionDraft) -> Unit = {},
    onDismiss: () -> Unit,
    onSubmit: (PoiContributionDraft) -> Unit,
    isSaving: Boolean = false,
    errorMessage: String? = null,
    hazeState: HazeState? = null
) {
    var name by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.name) }
    var category by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.category) }
    var houseNumber by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.houseNumber) }
    var alley by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.alley) }
    var street by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.street) }
    var phone by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.phone) }
    var openingHours by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.openingHours) }
    var note by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.note) }
    var categoryMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var alleyMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var streetMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var streetSearchExpanded by rememberSaveable { mutableStateOf(false) }
    var streetQuery by rememberSaveable { mutableStateOf("") }
    var additionalInfoExpanded by rememberSaveable { mutableStateOf(false) }
    var coordinateError by rememberSaveable { mutableStateOf(false) }

    LiquidGlassBottomSheet(onDismissRequest = onDismiss, hazeState = hazeState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = SMapTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
                Icon(
                    imageVector = if (action == PoiContributionAction.CREATE) {
                        Icons.Default.AddLocationAlt
                    } else {
                        Icons.Default.EditLocationAlt
                    },
                    contentDescription = null,
                    tint = SMapTheme.colors.primary
                )
                Column {
                    Text(
                        text = stringResource(
                            if (action == PoiContributionAction.CREATE) {
                                R.string.poi_form_create_title
                            } else {
                                R.string.poi_form_edit_title
                            }
                        ),
                        color = SMapTheme.colors.content,
                        style = SMapTheme.typography.title
                    )
                    Text(
                        text = stringResource(R.string.poi_form_offline_hint),
                        color = SMapTheme.colors.mutedContent,
                        style = SMapTheme.typography.label
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
                PoiFormField(
                    value = houseNumber,
                    onValueChange = { houseNumber = it },
                    label = R.string.poi_form_house_number,
                    modifier = Modifier.weight(HOUSE_NUMBER_WEIGHT)
                )
                PoiAddressSelector(
                    value = alley,
                    label = R.string.poi_form_alley,
                    placeholder = R.string.poi_form_no_alley,
                    options = alleyOptions,
                    expanded = alleyMenuExpanded,
                    onExpandedChange = { alleyMenuExpanded = it },
                    onSelected = { alley = it },
                    noSelectionLabel = R.string.poi_form_no_alley,
                    modifier = Modifier.weight(STREET_WEIGHT)
                )
            }
            PoiAddressSelector(
                value = street,
                label = R.string.poi_form_street,
                placeholder = R.string.poi_form_select_street,
                options = streetOptions + listOf(street).filter(String::isNotBlank),
                expanded = streetMenuExpanded,
                onExpandedChange = { streetMenuExpanded = it },
                onSelected = { street = it },
                query = streetQuery,
                onQueryChange = {
                    streetQuery = it
                    onStreetQueryChange(it)
                },
                searchLabel = R.string.poi_form_search_streets,
                searchExpanded = streetSearchExpanded,
                onSearchExpandedChange = { streetSearchExpanded = it },
                modifier = Modifier.fillMaxWidth()
            )
            PoiFormField(
                value = name,
                onValueChange = { name = it },
                label = R.string.poi_form_name_optional
            )
            LiquidGlassPill {
                Text(
                    text = stringResource(R.string.poi_form_category),
                    color = SMapTheme.colors.mutedContent,
                    style = SMapTheme.typography.label
                )
                TextButton(onClick = { categoryMenuExpanded = true }) {
                    Text(
                        text = stringResource(
                            PoiCategory.options.firstOrNull { it.key == category }?.label
                                ?: R.string.poi_category_other
                        ),
                        color = SMapTheme.colors.content
                    )
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = categoryMenuExpanded, onDismissRequest = { categoryMenuExpanded = false }) {
                    PoiCategory.options.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(stringResource(option.label)) },
                            onClick = {
                                category = option.key
                                categoryMenuExpanded = false
                            }
                        )
                    }
                }
            }
            val openLocationPicker = {
                onChangeLocation(
                    PoiContributionDraft(
                        name = name,
                        category = category,
                        houseNumber = houseNumber,
                        alley = alley,
                        street = street,
                        phone = phone,
                        openingHours = openingHours,
                        note = note,
                        point = initialDraft.point
                    )
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
            ) {
                LiquidGlassPill(
                    Modifier
                        .weight(1f)
                        .clickable(onClick = openLocationPicker)
                ) {
                    Text(
                        text = stringResource(
                            R.string.poi_form_coordinates,
                            initialDraft.point.lat,
                            initialDraft.point.lon
                        ),
                        color = SMapTheme.colors.content,
                        style = SMapTheme.typography.label,
                        maxLines = 1
                    )
                }
                TextButton(onClick = openLocationPicker) {
                    Text(stringResource(R.string.poi_form_change_location), maxLines = 1)
                }
            }
            if (coordinateError) {
                Text(
                    stringResource(R.string.poi_form_invalid_coordinates),
                    color = SMapTheme.colors.danger
                )
            }
            TextButton(onClick = { additionalInfoExpanded = !additionalInfoExpanded }) {
                Text(
                    stringResource(
                        if (additionalInfoExpanded) {
                            R.string.poi_form_hide_additional
                        } else {
                            R.string.poi_form_additional
                        }
                    )
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            if (additionalInfoExpanded) {
                PoiFormField(phone, { phone = it }, R.string.poi_form_phone)
                PoiFormField(openingHours, { openingHours = it }, R.string.poi_form_opening_hours)
                PoiFormField(note, { note = it }, R.string.poi_form_note, maxLines = 3)
            }
            errorMessage?.let { Text(it, color = SMapTheme.colors.danger, style = SMapTheme.typography.label) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.wrapContentWidth()) {
                    Text(stringResource(DesignSystemR.string.common_cancel), maxLines = 1)
                }
                Button(
                    onClick = {
                        val validationError = validatePoiContributionForm(
                            initialDraft.point.lat,
                            initialDraft.point.lon
                        )
                        coordinateError = validationError == PoiContributionFormError.INVALID_COORDINATES
                        if (validationError == null) {
                            onSubmit(
                                PoiContributionDraft(
                                    name = name.trim(),
                                    category = category,
                                    houseNumber = houseNumber,
                                    alley = alley,
                                    street = street,
                                    phone = phone,
                                    openingHours = openingHours,
                                    note = note,
                                    point = initialDraft.point
                                )
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = SMapTheme.spacing.sm, vertical = SMapTheme.spacing.xs),
                    enabled = !isSaving
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(SMapTheme.spacing.xxs))
                    Text(
                        stringResource(
                            if (action == PoiContributionAction.CREATE) {
                                R.string.poi_form_save_new
                            } else {
                                R.string.poi_form_save_changes
                            }
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun PoiAddressSelector(
    value: String,
    label: Int,
    placeholder: Int,
    options: List<String>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    noSelectionLabel: Int? = null,
    query: String = "",
    onQueryChange: ((String) -> Unit)? = null,
    searchLabel: Int? = null,
    searchExpanded: Boolean = false,
    onSearchExpandedChange: (Boolean) -> Unit = {}
) {
    val displayValue = if (value.isBlank() && noSelectionLabel != null) {
        stringResource(noSelectionLabel)
    } else {
        value
    }
    val menuOptions = buildList {
        if (noSelectionLabel != null) add("")
        addAll(options)
        if (value.isNotBlank()) add(value)
    }.distinct()

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        modifier = modifier
    ) {
        OutlinedTextField(
            value = displayValue,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
            label = { Text(stringResource(label)) },
            placeholder = { Text(stringResource(placeholder)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            textStyle = SMapTheme.typography.body,
            shape = SMapTheme.radius.input
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) }
        ) {
            if (searchLabel != null && onQueryChange != null) {
                PoiAddressSearchControls(
                    query = query,
                    searchLabel = searchLabel,
                    searchExpanded = searchExpanded,
                    onQueryChange = onQueryChange,
                    onSearchExpandedChange = onSearchExpandedChange
                )
            }
            menuOptions.forEach { option ->
                PoiAddressOptionItem(
                    option = option,
                    selected = option.equals(value, ignoreCase = true),
                    noSelectionLabel = noSelectionLabel,
                    onClick = {
                        onSelected(option)
                        onExpandedChange(false)
                    }
                )
            }
        }
    }
}

@Composable
private fun PoiAddressSearchControls(
    query: String,
    searchLabel: Int,
    searchExpanded: Boolean,
    onQueryChange: (String) -> Unit,
    onSearchExpandedChange: (Boolean) -> Unit
) {
    DropdownMenuItem(
        text = { Text(stringResource(searchLabel)) },
        onClick = { onSearchExpandedChange(!searchExpanded) }
    )
    if (searchExpanded) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            label = { Text(stringResource(searchLabel)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SMapTheme.spacing.sm),
            shape = SMapTheme.radius.input
        )
    }
}

@Composable
private fun PoiAddressOptionItem(
    option: String,
    selected: Boolean,
    noSelectionLabel: Int?,
    onClick: () -> Unit
) {
    val optionLabel = if (option.isBlank() && noSelectionLabel != null) {
        stringResource(noSelectionLabel)
    } else {
        option
    }
    DropdownMenuItem(
        text = { Text(optionLabel) },
        trailingIcon = if (selected) {
            {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = SMapTheme.colors.primary
                )
            }
        } else {
            null
        },
        onClick = onClick
    )
}

@Composable
private fun PoiFormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: Int,
    modifier: Modifier = Modifier,
    maxLines: Int = 1
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        maxLines = maxLines,
        textStyle = SMapTheme.typography.body,
        shape = SMapTheme.radius.card
    )
}

@Preview(name = "POI create form")
@Composable
fun PoiContributionSheetPreview() {
    SMapTheme(mapOverlay = true) {
        PoiContributionSheet(
            action = PoiContributionAction.CREATE,
            initialDraft = PoiContributionDraft(),
            onDismiss = {},
            onSubmit = {}
        )
    }
}
