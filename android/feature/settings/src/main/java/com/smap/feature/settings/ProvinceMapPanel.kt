@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.smap.core.designsystem.component.LiquidGlassSurface
import com.smap.core.designsystem.theme.SMapTheme

@Composable
internal fun ProvinceMapPanel(model: ProvinceMapViewModel, apiBaseUrl: String) {
    val state by model.uiState.collectAsState()
    LaunchedEffect(apiBaseUrl) { model.load(apiBaseUrl) }
    Column(verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.sm)) {
        LiquidGlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(SMapTheme.spacing.md)) {
                Text(stringResource(R.string.province_map_title), style = SMapTheme.typography.title)
                OutlinedTextField(
                    value = state.query,
                    onValueChange = model::search,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.province_search_hint)) },
                    singleLine = true
                )
            }
        }
        state.errorMessage?.let {
            Text(stringResource(it), color = SMapTheme.colors.danger, style = SMapTheme.typography.body)
            if (it == R.string.province_manifest_error) {
                TextButton(onClick = { model.load(apiBaseUrl, retry = true) }) {
                    Text(stringResource(R.string.province_manifest_retry))
                }
            }
        }
        if (state.isLoading) {
            CircularProgressIndicator()
        } else if (state.boundaries.isNotEmpty()) {
            ProvinceMapCanvas(
                provinces = state.boundaries,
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
