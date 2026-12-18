@file:Suppress("ktlint:standard:function-naming")

package com.smap.android

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.smap.core.designsystem.component.LiquidGlassPill
import com.smap.core.designsystem.theme.SMapTheme
import com.smap.core.domain.model.GeoPoint
import com.smap.core.location.AndroidFusedLocationSource
import com.smap.core.location.DevGpsSimulatorController
import com.smap.feature.routing.RouteDrawingViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay

@HiltViewModel
class SimulatorDockModel @Inject constructor(val gps: DevGpsSimulatorController) : ViewModel()

@Composable
internal fun LocationControls(routes: RouteDrawingViewModel, content: @Composable (GeoPoint?) -> Unit) {
    if (!BuildConfig.ENABLE_DEV_SIMULATOR) {
        content(null)
        return
    }
    val model: SimulatorDockModel = hiltViewModel()
    val gps = model.gps
    SideEffect { routes.simulatedLocation = true }
    val tick by gps.ticks.collectAsState(initial = null)
    val drawing by routes.ui.collectAsState()
    Column {
        Box(Modifier.weight(1f)) { content(tick?.point ?: gps.currentPosition) }
        SimulatorDock(gps, drawing.navigating)
    }
}

private const val MAX_SPEED_KMH = 60f
private const val DIRECTION_STEP = 45.0

@Composable
internal fun SimulatorDock(gps: DevGpsSimulatorController, navigating: Boolean) {
    var playing by remember(navigating) { mutableStateOf(false) }
    var speed by remember(gps) { mutableFloatStateOf(gps.speedKmh.toFloat()) }
    LaunchedEffect(playing, navigating) {
        while (playing && navigating) {
            delay(AndroidFusedLocationSource.DEFAULT_INTERVAL_MS)
            gps.stepRouteOneSecond()
        }
    }
    LiquidGlassPill(modifier = Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(enabled = navigating, onClick = { playing = !playing }) {
            Text(stringResource(if (playing) R.string.sim_pause else R.string.sim_play))
        }
        Text(stringResource(R.string.sim_speed, speed.toInt()))
        Slider(value = speed, onValueChange = {
            speed = it
            gps.speedKmh = it.toDouble()
        }, valueRange = 0f..MAX_SPEED_KMH, modifier = Modifier.width(SMapTheme.spacing.xl * 4))
        DirectionPad(gps)
        TextButton(onClick = { gps.injectLateralNoise() }) { Text(stringResource(R.string.sim_noise)) }
        TextButton(onClick = { gps.injectZeroSpeedDrop() }) { Text(stringResource(R.string.sim_zero)) }
    }
}

@Composable
private fun DirectionPad(gps: DevGpsSimulatorController) {
    val labels = androidx.compose.ui.res.stringArrayResource(R.array.sim_directions)
    val indices = labels.indices.toList()
    val north = indices.first()
    val east = indices.size / 4
    val south = east * 2
    val west = south + east
    Column {
        listOf(
            listOf(indices.last(), north, north + 1),
            listOf(west, null, east),
            listOf(south + 1, south, south - 1)
        ).forEach { row ->
            Row {
                row.forEach { direction ->
                    TextButton(enabled = direction != null, onClick = {
                        direction?.let { gps.moveManual(it * DIRECTION_STEP) }
                    }) { Text(direction?.let(labels::get).orEmpty()) }
                }
            }
        }
    }
}
