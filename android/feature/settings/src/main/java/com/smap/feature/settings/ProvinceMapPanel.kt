@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming", "LongMethod")

package com.smap.feature.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.component.liquidGlassRim
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState

@Composable
internal fun ProvinceMapPanel(
    model: ProvinceMapViewModel,
    hazeState: HazeState? = null
) {
    val state by model.uiState.collectAsState()
    LaunchedEffect(model) { model.load() }
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
        LiquidGlassSurface(
            Modifier.fillMaxWidth(),
            hazeState = hazeState
        ) {
            Column(Modifier.fillMaxWidth().padding(SMapTheme.spacing.md)) {
                Text(stringResource(R.string.province_map_title), style = SMapTheme.typography.title)
                OutlinedTextField(
                    value = state.query,
                    onValueChange = model::search,
                    modifier = Modifier.fillMaxWidth().border(
                        SMapTheme.glass.borderWidth,
                        liquidGlassRim(),
                        SMapTheme.radius.input
                    ),
                    label = { Text(stringResource(R.string.province_search_hint)) },
                    singleLine = true,
                    shape = SMapTheme.radius.input,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = SMapTheme.colors.glassSurface,
                        unfocusedContainerColor = SMapTheme.colors.glassSurface,
                        unfocusedBorderColor = Color.Transparent
                    )
                )
            }
        }
        state.errorMessage?.let {
            Text(stringResource(it), color = SMapTheme.colors.danger, style = SMapTheme.typography.body)
            if (it == R.string.province_manifest_error) {
                TextButton(onClick = { model.load(retry = true) }) {
                    Text(stringResource(R.string.province_manifest_retry))
                }
            }
        }
        if (state.isLoading) {
            CircularProgressIndicator()
        } else if (state.boundaries.isNotEmpty()) {
            ProvinceMapCanvas(
                provinces = state.boundaries,
                manifest = state.manifest,
                selectedCode = state.selectedCode,
                focusedCode = state.focusedCode,
                installed = state.installed,
                onProvinceSelected = { model.select(it) }
            )
            Text(
                stringResource(R.string.province_boundary_attribution),
                style = SMapTheme.typography.label,
                color = SMapTheme.colors.mutedContent
            )
        }
        val selected = state.boundaries.firstOrNull { it.code == state.selectedCode && it.downloadable }
        if (selected != null) {
            ProvinceMapSheet(selected, state, model, model::clearSelection)
        }
    }
}
