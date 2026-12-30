@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.contribution

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.smap.core.designsystem.R as DesignSystemR
import com.smap.core.designsystem.component.LiquidGlassSelectionSurface
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.SMapButton
import com.smap.core.designsystem.component.SMapButtonVariant
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.poi.SavedPlaceLabel
import dev.chrisbanes.haze.HazeState

@Composable
internal fun SavedPlacePicker(
    state: PoiQuickCardState,
    actions: PoiQuickCardActions,
    onClose: () -> Unit,
    hazeState: HazeState?
) {
    var changedLabel by rememberSaveable(state.poi.poiKey) { mutableStateOf<SavedPlaceLabel?>(null) }
    var changedNote by rememberSaveable(state.poi.poiKey) { mutableStateOf<String?>(null) }
    val label = changedLabel ?: state.preferredSaveLabel ?: state.savedPlace?.label ?: SavedPlaceLabel.WANT_TO_GO
    val note = changedNote ?: state.savedPlace?.note.orEmpty()
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.saved_place_picker_title),
                modifier = Modifier.weight(1f),
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.title
            )
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = stringResource(DesignSystemR.string.common_cancel),
                    tint = SMapTheme.colors.content
                )
            }
        }
        SavedPlaceOptions(label, { changedLabel = it }, hazeState)
        SavedPlaceNoteField(note, { changedNote = it }, hazeState)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs, Alignment.End)
        ) {
            if (state.savedPlace != null) {
                SMapButton(
                    text = stringResource(R.string.saved_place_remove),
                    onClick = {
                        actions.onRemoveSavedPlace()
                        onClose()
                    },
                    variant = SMapButtonVariant.Destructive,
                    compact = true
                )
            }
            SMapButton(
                text = stringResource(R.string.saved_place_save),
                onClick = {
                    actions.onSavePlace(label, note.trim())
                    onClose()
                },
                compact = true
            )
        }
    }
}

@Composable
private fun SavedPlaceOptions(
    selected: SavedPlaceLabel,
    onSelect: (SavedPlaceLabel) -> Unit,
    hazeState: HazeState?
) {
    LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = SMapTheme.radius.input, hazeState = hazeState) {
        Column(
            modifier = Modifier.selectableGroup().padding(SMapTheme.spacing.xxs),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)
        ) {
            SavedPlaceLabel.entries.chunked(2).forEach { options ->
                Row(horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)) {
                    options.forEach { label ->
                        SavedPlaceOption(
                            label = label,
                            selected = selected == label,
                            onClick = { onSelect(label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedPlaceOption(label: SavedPlaceLabel, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    LiquidGlassSelectionSurface(
        selected = selected,
        modifier = modifier.selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
    ) {
        Row(
            modifier = Modifier.heightIn(min = SMapTheme.spacing.xxl),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xs)
        ) {
            Icon(label.savedPlaceIcon, contentDescription = null, tint = label.savedPlaceColor(SMapTheme.isDarkTheme))
            Text(
                text = stringResource(label.savedPlaceTitleRes),
                color = SMapTheme.colors.content,
                style = SMapTheme.typography.label
            )
        }
    }
}

@Composable
private fun SavedPlaceNoteField(note: String, onChange: (String) -> Unit, hazeState: HazeState?) {
    val title = stringResource(R.string.saved_place_note)
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.xxs)) {
        Text(title, color = SMapTheme.colors.content, style = SMapTheme.typography.label)
        LiquidGlassSurface(modifier = Modifier.fillMaxWidth(), shape = SMapTheme.radius.input, hazeState = hazeState) {
            BasicTextField(
                value = note,
                onValueChange = onChange,
                modifier = Modifier.fillMaxWidth().padding(SMapTheme.spacing.sm)
                    .semantics { contentDescription = title },
                textStyle = SMapTheme.typography.body.copy(color = SMapTheme.colors.content),
                cursorBrush = SolidColor(SMapTheme.colors.primary),
                maxLines = 2,
                decorationBox = { input ->
                    if (note.isEmpty()) {
                        Text(
                            stringResource(R.string.saved_place_note_hint),
                            color = SMapTheme.colors.mutedContent,
                            style = SMapTheme.typography.body
                        )
                    }
                    input()
                }
            )
        }
    }
}
