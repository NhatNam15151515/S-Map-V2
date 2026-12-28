@file:Suppress("LongParameterList", "ktlint:standard:function-naming")

package com.smap.feature.contribution

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.theme.SMapTheme

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun PoiAddressSelector(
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
internal fun PoiAddressSearchControls(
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
internal fun PoiAddressOptionItem(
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
internal fun PoiFormField(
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
