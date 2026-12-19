@file:Suppress("ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.smap.core.designsystem.R
import com.smap.core.designsystem.theme.SMapTheme

@Preview(name = "Map overlay · Light", uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Map overlay · Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
internal fun LiquidGlassPreview() {
    SMapTheme(mapOverlay = true) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(SMapTheme.colors.primary, SMapTheme.colors.glassSurface, SMapTheme.colors.danger)
                    )
                )
                .padding(SMapTheme.spacing.xl),
            verticalArrangement = Arrangement.spacedBy(SMapTheme.spacing.md)
        ) {
            LiquidGlassPill(selected = true) {
                Text(
                    text = stringResource(R.string.speed_limit_title),
                    style = SMapTheme.typography.label,
                    color = SMapTheme.colors.content
                )
            }
            LiquidGlassSurface {
                Text(
                    text = stringResource(R.string.poi_add_title),
                    modifier = Modifier.padding(SMapTheme.spacing.md),
                    style = SMapTheme.typography.body,
                    color = SMapTheme.colors.content
                )
            }
        }
    }
}
