@file:Suppress("LongParameterList", "ktlint:standard:function-naming")

package com.smap.feature.contribution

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
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
    val street: String = "",
    val phone: String = "",
    val openingHours: String = "",
    val note: String = "",
    val point: GeoPoint = GeoPoint(0.0, 0.0)
)

data class PoiCategoryOption(val key: String, val label: Int)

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
    onDismiss: () -> Unit,
    onSubmit: (PoiContributionDraft) -> Unit,
    isSaving: Boolean = false,
    errorMessage: String? = null,
    hazeState: HazeState? = null
) {
    var name by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.name) }
    var category by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.category) }
    var address by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.address) }
    var houseNumber by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.houseNumber) }
    var street by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.street) }
    var phone by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.phone) }
    var openingHours by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.openingHours) }
    var note by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.note) }
    var latitude by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.point.lat.toString()) }
    var longitude by rememberSaveable(initialDraft) { mutableStateOf(initialDraft.point.lon.toString()) }
    var categoryMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var nameError by rememberSaveable { mutableStateOf(false) }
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
            PoiFormField(name, {
                name = it
                nameError = false
            }, R.string.poi_form_name, hasError = nameError)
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
                DropdownMenu(
                    expanded = categoryMenuExpanded,
                    onDismissRequest = { categoryMenuExpanded = false }
                ) {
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
            PoiFormField(address, { address = it }, R.string.poi_form_address)
            Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
                PoiFormField(
                    value = houseNumber,
                    onValueChange = { houseNumber = it },
                    label = R.string.poi_form_house_number,
                    modifier = Modifier.weight(1f)
                )
                PoiFormField(
                    value = street,
                    onValueChange = { street = it },
                    label = R.string.poi_form_street,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
                PoiFormField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = R.string.poi_form_phone,
                    modifier = Modifier.weight(1f)
                )
                PoiFormField(
                    value = openingHours,
                    onValueChange = { openingHours = it },
                    label = R.string.poi_form_opening_hours,
                    modifier = Modifier.weight(1f)
                )
            }
            PoiFormField(note, { note = it }, R.string.poi_form_note, maxLines = 3)
            Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)) {
                PoiFormField(
                    value = latitude,
                    onValueChange = {
                        latitude = it
                        coordinateError = false
                    },
                    label = R.string.poi_form_latitude,
                    modifier = Modifier.weight(1f),
                    hasError = coordinateError
                )
                PoiFormField(
                    value = longitude,
                    onValueChange = {
                        longitude = it
                        coordinateError = false
                    },
                    label = R.string.poi_form_longitude,
                    modifier = Modifier.weight(1f),
                    hasError = coordinateError
                )
            }
            if (nameError) Text(stringResource(R.string.poi_form_name_required), color = SMapTheme.colors.danger)
            if (coordinateError) {
                Text(stringResource(R.string.poi_form_invalid_coordinates), color = SMapTheme.colors.danger)
            }
            errorMessage?.let { Text(it, color = SMapTheme.colors.danger, style = SMapTheme.typography.label) }
            Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(stringResource(DesignSystemR.string.common_cancel))
                }
                Button(
                    onClick = {
                        val lat = latitude.toDoubleOrNull()
                        val lon = longitude.toDoubleOrNull()
                        val validationError = validatePoiContributionForm(name, lat, lon)
                        nameError = validationError == PoiContributionFormError.NAME_REQUIRED
                        coordinateError = validationError == PoiContributionFormError.INVALID_COORDINATES
                        if (validationError == null) {
                            onSubmit(
                                PoiContributionDraft(
                                    name = name.trim(),
                                    category = category,
                                    address = address,
                                    houseNumber = houseNumber,
                                    street = street,
                                    phone = phone,
                                    openingHours = openingHours,
                                    note = note,
                                    point = GeoPoint(requireNotNull(lat), requireNotNull(lon))
                                )
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !isSaving
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Text(
                        stringResource(
                            if (action == PoiContributionAction.CREATE) {
                                R.string.poi_form_save_new
                            } else {
                                R.string.poi_form_save_changes
                            }
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun PoiFormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: Int,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    hasError: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        maxLines = maxLines,
        isError = hasError,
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
