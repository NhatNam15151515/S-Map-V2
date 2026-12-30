@file:Suppress("ktlint:standard:function-naming")

package com.smap.feature.map

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.designsystem.tokens.SMapColors
import com.smap.core.domain.geometry.MapScaleBarFormatter
import com.smap.core.domain.geometry.ScaleBarSpec
import kotlin.math.abs
import org.maplibre.android.maps.MapLibreMap

@Composable
internal fun MapLibreComposition.MapScaleBar(modifier: Modifier) {
    if (!camera.styleReady || !uiState.allowsScaleBar()) return
    val map = camera.map ?: return
    val pixelRatio = camera.mapView?.pixelRatio ?: density.density
    val spec = rememberScaleBarSpec(map, density.density, pixelRatio) ?: return
    ScaleBar(spec, colors, modifier)
}

private fun MapUiState.allowsScaleBar(): Boolean = !drawing &&
    !replay &&
    !isNavigating &&
    !searchResultsActive &&
    !routePreviewActive &&
    !contributionEditActive

@Composable
private fun rememberScaleBarSpec(map: MapLibreMap, density: Float, pixelRatio: Float): ScaleBarSpec? {
    var spec by remember(map) { mutableStateOf<ScaleBarSpec?>(null) }
    DisposableEffect(map, density, pixelRatio) {
        var lastSampleTime = SystemClock.uptimeMillis()
        fun updateScale() {
            lastSampleTime = SystemClock.uptimeMillis()
            val position = map.cameraPosition
            val next = position.target?.let { target ->
                MapScaleBarFormatter.format(
                    target.latitude,
                    position.zoom + WEB_MERCATOR_ZOOM_OFFSET,
                    density,
                    pixelRatio
                )
            }
            if (scaleBarChanged(spec, next)) spec = next
        }
        val onMove = MapLibreMap.OnCameraMoveListener {
            if (SystemClock.uptimeMillis() - lastSampleTime >= SCALE_UPDATE_INTERVAL_MS) updateScale()
        }
        val onIdle = MapLibreMap.OnCameraIdleListener { updateScale() }
        map.addOnCameraMoveListener(onMove)
        map.addOnCameraIdleListener(onIdle)
        updateScale()
        onDispose {
            map.removeOnCameraMoveListener(onMove)
            map.removeOnCameraIdleListener(onIdle)
        }
    }
    return spec
}

private fun scaleBarChanged(previous: ScaleBarSpec?, current: ScaleBarSpec?): Boolean {
    if (previous == null || current == null) return previous != current
    return previous.value != current.value ||
        previous.isKilometers != current.isKilometers ||
        abs(previous.widthDp - current.widthDp) >= SCALE_WIDTH_UPDATE_DP
}

@Composable
private fun ScaleBar(spec: ScaleBarSpec, colors: SMapColors, modifier: Modifier) {
    val spacing = SMapTheme.spacing
    val strokeWidth = SMapTheme.glass.borderWidth
    Column(
        modifier = modifier
            .background(colors.glassFallback.copy(alpha = SMapTheme.glass.mapFallbackAlpha), SMapTheme.radius.input)
            .padding(horizontal = spacing.xs, vertical = spacing.xxs),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val label = if (spec.isKilometers) R.string.map_scale_kilometers else R.string.map_scale_meters
        Text(stringResource(label, spec.value), color = colors.content, style = SMapTheme.typography.navigationLabel)
        Canvas(Modifier.width(spec.widthDp.dp).height(spacing.xxs)) {
            val stroke = strokeWidth.toPx()
            val bottom = size.height - stroke / 2f
            val scale = Path().apply {
                moveTo(0f, 0f)
                lineTo(0f, bottom)
                lineTo(size.width, bottom)
                lineTo(size.width, 0f)
            }
            drawPath(scale, color = colors.content, style = Stroke(stroke))
        }
    }
}

// MapLibre's world starts at 512 style pixels instead of 256 at zoom zero.
private const val WEB_MERCATOR_ZOOM_OFFSET = 1.0
private const val SCALE_UPDATE_INTERVAL_MS = 100L
private const val SCALE_WIDTH_UPDATE_DP = 1f
