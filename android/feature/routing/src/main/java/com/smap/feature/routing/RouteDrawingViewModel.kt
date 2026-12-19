package com.smap.feature.routing

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.province.MultiProvinceRoutingManager
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.location.LiveNavigationRunner
import com.smap.core.navigation.NavigationState
import com.smap.core.navigation.NavigationStatus
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.VehicleProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RoutePanel { MAP, POINTS, LIBRARY, SAVE, EXIT }

data class DrawingState(
    val navigation: NavigationState = NavigationState(),
    val active: Boolean = false,
    val points: List<GeoPoint> = emptyList(),
    val labels: Map<GeoPoint, String> = emptyMap(),
    val focus: GeoPoint? = null,
    val line: List<GeoPoint> = emptyList(),
    val markers: List<GeoPoint> = points,
    val calculating: Boolean = false,
    val position: GeoPoint? = null,
    val bearing: Double? = null,
    val current: SavedRoute? = null,
    val panel: RoutePanel = RoutePanel.MAP,
    val busy: Boolean = false,
    val navigating: Boolean = false,
    val routable: Boolean = false,
    val message: Int? = null
) {
    val isDraft get() = active && !calculating && !routable && points.size >= 2
    val canSave get() = points.size >= 2 && !calculating
    val dirty get() = points != current?.points.orEmpty()
}

fun RouteDrawingViewModel.append(point: GeoPoint) {
    val points = ui.value.points
    if (points.lastOrNull() != point) change(points + point)
}

@HiltViewModel
class RouteDrawingViewModel @Inject constructor(
    private val storage: RouteStorage,
    private val manager: MultiProvinceRoutingManager,
    private val runner: LiveNavigationRunner,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val state = MutableStateFlow(DrawingState())
    val ui = state.asStateFlow()
    val saved = storage.routes
    private var job: Job? = null
    private var calculated: CalculatedRoute? = null

    var speedAlertsEnabled = true
    var simulatedLocation = false
    var provinceCode: String? = null

    init {
        viewModelScope.launch {
            runner.state.collect { session ->
                state.update { current ->
                    if (!current.navigating) return@update current
                    when (session.status) {
                        NavigationStatus.IDLE -> DrawingState(navigation = session)
                        NavigationStatus.ARRIVED -> current.copy(
                            navigation = session,
                            navigating = false,
                            position = null,
                            bearing = null,
                            message = R.string.route_arrived
                        )
                        else -> current.copy(
                            navigation = session,
                            position = session.snappedPosition,
                            bearing = session.cameraBearingDeg,
                            line = session.activeRoute?.polyline ?: current.line
                        )
                    }
                }
            }
        }
    }

    fun requestExit() {
        val current = state.value
        if (current.dirty && !current.navigating) panel(RoutePanel.EXIT) else exit()
    }

    fun panel(value: RoutePanel) {
        if (!state.value.busy) state.update { it.copy(panel = value, message = null) }
    }

    fun addPlace(poi: PoiItem, newRoute: Boolean = false) {
        val before = if (newRoute) DrawingState() else state.value
        val address = poi.address.ifBlank { listOf(poi.houseNumber, poi.street).joinToString(" ").trim() }
        val label = listOf(poi.name, address).filter(String::isNotBlank).distinct().joinToString("\n")
        val points = if (before.points.lastOrNull() == poi.point) before.points else before.points + poi.point
        change(points, before.current, labels = before.labels + (poi.point to label))
        state.update { it.copy(focus = poi.point) }
    }

    fun change(
        points: List<GeoPoint>,
        current: SavedRoute? = state.value.current,
        start: Boolean = false,
        profile: VehicleProfile = VehicleProfile.MOTORCYCLE,
        labels: Map<GeoPoint, String> = if (current === state.value.current) {
            state.value.labels
        } else {
            current?.labels.orEmpty()
        }
    ) {
        if (state.value.navigating || state.value.busy) return
        job?.cancel()
        calculated = null
        state.value = DrawingState(
            active = true,
            points = points,
            focus = current?.takeUnless { it === state.value.current }?.points?.firstOrNull(),
            labels = labels.filterKeys { it in points }.filterValues(String::isNotBlank),
            current = current,
            line = emptyList(),
            calculating = points.size >= 2
        )
        if (points.isEmpty()) return
        val province = provinceCode
        job = viewModelScope.launch {
            try {
                val (route, snaps) = withContext(Dispatchers.IO) {
                    val result = if (points.size < 2) {
                        null
                    } else {
                        manager.calculateRoute(
                            points,
                            profile = profile,
                            includeAlternatives = false,
                            preferredProvinceCode = province
                        )
                    }
                    val primary = (result as? RoutingOutcome.Success)?.primary
                    primary to points.associateWith { manager.snapToRoad(it, province) }
                }
                ensureActive()
                calculated = route
                state.update {
                    it.copy(
                        line = route?.polyline.orEmpty(),
                        markers = points.map { point -> snaps[point]?.snappedPoint ?: point },
                        labels = snaps.mapValues { entry -> entry.value?.streetName.orEmpty() }
                            .filterValues(String::isNotBlank) + it.labels,
                        calculating = false,
                        routable = route != null
                    )
                }
                if (start) startNavigation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                state.update { it.copy(calculating = false, message = R.string.route_unavailable) }
            }
        }
    }

    fun startNavigation(route: CalculatedRoute? = null, routePoints: List<GeoPoint> = state.value.points) {
        if (route != null) {
            if (state.value.navigating) return
            calculated = route
            state.update {
                it.copy(
                    active = false,
                    points = routePoints,
                    line = route.polyline,
                    markers = routePoints,
                    calculating = false,
                    routable = true,
                    current = null
                )
            }
        }
        val routeToStart = calculated
        val permission = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        when {
            routeToStart == null -> state.update { it.copy(message = R.string.route_unavailable) }
            !simulatedLocation && permission != PackageManager.PERMISSION_GRANTED -> state.update {
                it.copy(message = R.string.route_permission)
            }
            else -> {
                runner.start(
                    routeToStart,
                    viewModelScope,
                    useDevSimulator = simulatedLocation,
                    speedAlertsEnabled = speedAlertsEnabled,
                    originName = routeToStart.steps.firstOrNull { it.streetName.isNotBlank() }?.streetName.orEmpty(),
                    destinationName = routeToStart.steps.lastOrNull { it.streetName.isNotBlank() }?.streetName.orEmpty()
                )
                state.update {
                    it.copy(
                        navigating = true,
                        panel = RoutePanel.MAP,
                        position = runner.state.value.snappedPosition,
                        message = null
                    )
                }
            }
        }
    }

    override fun onCleared() {
        if (state.value.navigating) runner.stop()
    }

    fun exit() {
        if (state.value.busy) return
        if (state.value.navigating) runner.stop(viewModelScope)
        job?.cancel()
        calculated = null
        state.value = DrawingState()
    }

    fun save(name: String) {
        val snapshot = state.value
        if (!snapshot.canSave || name.isBlank()) return
        write {
            val row = storage.save(name.trim(), snapshot.points, calculated, snapshot.current, snapshot.labels)
            state.update { it.copy(current = row, panel = RoutePanel.MAP, message = R.string.route_saved) }
        }
    }

    fun delete(id: String) = write {
        storage.delete(id)
        state.update { if (it.current?.id == id) it.copy(current = null) else it }
    }

    private fun write(block: suspend () -> Unit) {
        if (state.value.busy) return
        state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.update { it.copy(message = R.string.route_error) }
            } finally {
                state.update { it.copy(busy = false) }
            }
        }
    }
}
