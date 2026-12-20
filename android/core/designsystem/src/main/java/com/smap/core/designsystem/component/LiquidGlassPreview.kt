@file:Suppress("ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.smap.core.designsystem.R
import com.smap.core.designsystem.theme.SMapTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

@Preview(name = "Map overlay · Light", uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Map overlay · Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
internal fun LiquidGlassPreview() {
    val hazeState = remember { HazeState() }
    SMapTheme(mapOverlay = true) {
        Box(Modifier.fillMaxSize()) {
            LiquidGlassPreviewBackdrop(hazeState)
            LiquidGlassPreviewSurfaces(hazeState)
        }
    }
}

@Composable
private fun LiquidGlassPreviewBackdrop(hazeState: HazeState) {
    val colors = SMapTheme.colors
    val spacing = SMapTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.glassTint)
            .hazeSource(hazeState)
            .padding(spacing.xl),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        Text(
            text = stringResource(R.string.poi_add_title),
            style = SMapTheme.typography.title,
            color = colors.content
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(spacing.xl)
                .background(colors.primary.copy(alpha = 0.55f))
        )
        Text(
            text = stringResource(R.string.speed_limit_title),
            style = SMapTheme.typography.title,
            color = colors.danger
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.LiquidGlassPreviewSurfaces(hazeState: HazeState) {
    val colors = SMapTheme.colors
    val spacing = SMapTheme.spacing
    Column(
        modifier = Modifier.align(Alignment.TopStart).padding(spacing.xl),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        LiquidGlassPill(hazeState = hazeState, selected = true) {
            Text(
                text = stringResource(R.string.speed_limit_title),
                style = SMapTheme.typography.label,
                color = colors.content
            )
        }
        LiquidGlassSurface(hazeState = hazeState) {
            Text(
                text = stringResource(R.string.poi_add_title),
                modifier = Modifier.padding(spacing.md),
                style = SMapTheme.typography.body,
                color = colors.content
            )
        }
    }
}
