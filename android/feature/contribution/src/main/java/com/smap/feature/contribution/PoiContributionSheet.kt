@file:Suppress("LongParameterList", "ktlint:standard:function-naming")

package com.smap.feature.contribution

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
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
import com.smap.core.designsystem.component.SMapActionRow
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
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
    val fields = rememberPoiSheetFields(initialDraft)
    var coordinateError by rememberSaveable { mutableStateOf(false) }

    LiquidGlassBottomSheet(onDismissRequest = onDismiss, hazeState = hazeState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = SMapTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
        ) {
            PoiSheetHeader(action)
            PoiSheetFormFields(fields, streetOptions, alleyOptions, onStreetQueryChange)
            PoiSheetLocation(initialDraft.point) { onChangeLocation(fields.toDraft(initialDraft)) }
            if (coordinateError) {
                Text(
                    stringResource(R.string.poi_form_invalid_coordinates),
                    color = SMapTheme.colors.danger
                )
            }
            PoiSheetAdditionalInfo(fields)
            errorMessage?.let { Text(it, color = SMapTheme.colors.danger, style = SMapTheme.typography.label) }
            PoiSheetFooter(
                action = action,
                isSaving = isSaving,
                onDismiss = onDismiss,
                onSubmit = {
                    val validationError = validatePoiContributionForm(initialDraft.point.lat, initialDraft.point.lon)
                    coordinateError = validationError == PoiContributionFormError.INVALID_COORDINATES
                    if (validationError == null) {
                        onSubmit(fields.toDraft(initialDraft, trimName = true))
                    }
                }
            )
        }
    }
}

private class PoiSheetFields(
    val name: MutableState<String>,
    val category: MutableState<String>,
    val houseNumber: MutableState<String>,
    val alley: MutableState<String>,
    val street: MutableState<String>,
    val phone: MutableState<String>,
    val openingHours: MutableState<String>,
    val note: MutableState<String>
) {
    fun toDraft(initialDraft: PoiContributionDraft, trimName: Boolean = false) = PoiContributionDraft(
        name = if (trimName) name.value.trim() else name.value,
        category = category.value,
        houseNumber = houseNumber.value,
        alley = alley.value,
        street = street.value,
        phone = phone.value,
        openingHours = openingHours.value,
        note = note.value,
        point = initialDraft.point,
        editingClientId = initialDraft.editingClientId,
        editingTargetPoiKey = initialDraft.editingTargetPoiKey
    )
}

@Composable
private fun rememberPoiSheetFields(initialDraft: PoiContributionDraft): PoiSheetFields = PoiSheetFields(
    name = rememberSaveable(initialDraft) { mutableStateOf(initialDraft.name) },
    category = rememberSaveable(initialDraft) { mutableStateOf(initialDraft.category) },
    houseNumber = rememberSaveable(initialDraft) { mutableStateOf(initialDraft.houseNumber) },
    alley = rememberSaveable(initialDraft) { mutableStateOf(initialDraft.alley) },
    street = rememberSaveable(initialDraft) { mutableStateOf(initialDraft.street) },
    phone = rememberSaveable(initialDraft) { mutableStateOf(initialDraft.phone) },
    openingHours = rememberSaveable(initialDraft) { mutableStateOf(initialDraft.openingHours) },
    note = rememberSaveable(initialDraft) { mutableStateOf(initialDraft.note) }
)

@Composable
private fun PoiSheetHeader(action: PoiContributionAction) {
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
}

@Composable
private fun PoiSheetFormFields(
    fields: PoiSheetFields,
    streetOptions: List<String>,
    alleyOptions: List<String>,
    onStreetQueryChange: (String) -> Unit
) {
    var alleyMenuExpanded by rememberSaveable { mutableStateOf(false) }

    Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
        PoiFormField(
            value = fields.houseNumber.value,
            onValueChange = { fields.houseNumber.value = it },
            label = R.string.poi_form_house_number,
            modifier = Modifier.weight(HOUSE_NUMBER_WEIGHT)
        )
        PoiAddressSelector(
            value = fields.alley.value,
            label = R.string.poi_form_alley,
            placeholder = R.string.poi_form_no_alley,
            options = alleyOptions,
            expanded = alleyMenuExpanded,
            onExpandedChange = { alleyMenuExpanded = it },
            onSelected = { fields.alley.value = it },
            noSelectionLabel = R.string.poi_form_no_alley,
            modifier = Modifier.weight(STREET_WEIGHT)
        )
    }
    PoiSheetStreet(fields, streetOptions, onStreetQueryChange)
    PoiFormField(
        value = fields.name.value,
        onValueChange = { fields.name.value = it },
        label = R.string.poi_form_name_optional
    )
    PoiSheetCategory(fields)
}

@Composable
private fun PoiSheetStreet(
    fields: PoiSheetFields,
    streetOptions: List<String>,
    onStreetQueryChange: (String) -> Unit
) {
    var streetMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var streetSearchExpanded by rememberSaveable { mutableStateOf(false) }
    var streetQuery by rememberSaveable { mutableStateOf("") }

    PoiAddressSelector(
        value = fields.street.value,
        label = R.string.poi_form_street,
        placeholder = R.string.poi_form_select_street,
        options = streetOptions + listOf(fields.street.value).filter(String::isNotBlank),
        expanded = streetMenuExpanded,
        onExpandedChange = { streetMenuExpanded = it },
        onSelected = { fields.street.value = it },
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
}

@Composable
private fun PoiSheetCategory(fields: PoiSheetFields) {
    var categoryMenuExpanded by rememberSaveable { mutableStateOf(false) }

    LiquidGlassPill {
        Text(
            text = stringResource(R.string.poi_form_category),
            color = SMapTheme.colors.mutedContent,
            style = SMapTheme.typography.label
        )
        SMapButton(
            text = stringResource(
                PoiCategory.options.firstOrNull { it.key == fields.category.value }?.label
                    ?: R.string.poi_category_other
            ),
            onClick = { categoryMenuExpanded = true },
            variant = SMapButtonVariant.Text,
            icon = Icons.Default.ArrowDropDown,
            compact = true
        )
        DropdownMenu(expanded = categoryMenuExpanded, onDismissRequest = { categoryMenuExpanded = false }) {
            PoiCategory.options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.label)) },
                    onClick = {
                        fields.category.value = option.key
                        categoryMenuExpanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun PoiSheetLocation(point: GeoPoint, openLocationPicker: () -> Unit) {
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
                    point.lat,
                    point.lon
                ),
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.label,
                maxLines = 1
            )
        }
        SMapButton(
            text = stringResource(R.string.poi_form_change_location),
            onClick = openLocationPicker,
            variant = SMapButtonVariant.Text,
            compact = true
        )
    }
}

@Composable
private fun PoiSheetAdditionalInfo(fields: PoiSheetFields) {
    var additionalInfoExpanded by rememberSaveable { mutableStateOf(false) }

    SMapButton(
        text = stringResource(
            if (additionalInfoExpanded) {
                R.string.poi_form_hide_additional
            } else {
                R.string.poi_form_additional
            }
        ),
        onClick = { additionalInfoExpanded = !additionalInfoExpanded },
        variant = SMapButtonVariant.Text,
        icon = Icons.Default.ArrowDropDown,
        compact = true
    )
    if (additionalInfoExpanded) {
        PoiFormField(fields.phone.value, { fields.phone.value = it }, R.string.poi_form_phone)
        PoiFormField(fields.openingHours.value, { fields.openingHours.value = it }, R.string.poi_form_opening_hours)
        PoiFormField(fields.note.value, { fields.note.value = it }, R.string.poi_form_note, maxLines = 3)
    }
}

@Composable
private fun PoiSheetFooter(
    action: PoiContributionAction,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit
) {
    SMapActionRow(
        horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm, Alignment.End)
    ) {
        SMapButton(
            text = stringResource(DesignSystemR.string.common_cancel),
            onClick = onDismiss,
            variant = SMapButtonVariant.Text,
            compact = true
        )
        SMapButton(
            text = stringResource(
                if (action == PoiContributionAction.CREATE) {
                    R.string.poi_form_save_new
                } else {
                    R.string.poi_form_save_changes
                }
            ),
            onClick = onSubmit,
            variant = SMapButtonVariant.Primary,
            icon = Icons.Default.Check,
            enabled = !isSaving,
            compact = true
        )
    }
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
