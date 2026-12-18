package com.smap.feature.routing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.domain.model.GeoPoint
import com.smap.core.navigation.NavigationSessionController
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoutingOutcome
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import java.util.Optional
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Module
@InstallIn(SingletonComponent::class)
interface RouteBindings {
    @BindsOptionalOf
    fun engine(): OfflineRoutingEngine

    @BindsOptionalOf
    fun navigation(): NavigationSessionController
}

enum class RoutePanel { MAP, POINTS, LIBRARY, SAVE, EXIT }

data class DrawingState(
    val active: Boolean = false,
    val points: List<GeoPoint> = emptyList(),
    val line: List<GeoPoint> = emptyList(),
    val current: SavedRoute? = null,
    val panel: RoutePanel = RoutePanel.MAP,
    val busy: Boolean = false,
    val navigating: Boolean = false,
    val routable: Boolean = false,
    val message: Int? = null
) {
    val isDraft get() = active && !routable && points.size >= 2
    val dirty get() = points != current?.points.orEmpty()
}

@HiltViewModel
class RouteDrawingViewModel @Inject constructor(
    private val storage: RouteStorage,
    private val engine: Optional<OfflineRoutingEngine>,
    private val navigation: Optional<NavigationSessionController>
) : ViewModel() {
    private val state = MutableStateFlow(DrawingState())
    val ui = state.asStateFlow()
    val saved = storage.routes
    private var job: Job? = null
    private var calculated: CalculatedRoute? = null

    val canNavigate get() = engine.orElse(null)?.isInitialized() == true && navigation.isPresent

    fun requestExit() {
        val current = state.value
        if (current.dirty && !current.navigating) panel(RoutePanel.EXIT) else exit()
    }

    fun panel(value: RoutePanel) {
        if (!state.value.busy) state.update { it.copy(panel = value, message = null) }
    }

    fun begin(point: GeoPoint) = change(listOf(point), null)

    fun append(point: GeoPoint) {
        val points = state.value.points
        if (points.lastOrNull() != point) change(points + point)
    }

    fun change(points: List<GeoPoint>, current: SavedRoute? = state.value.current, start: Boolean = false) {
        if (state.value.navigating || state.value.busy) return
        job?.cancel()
        calculated = null
        state.value = DrawingState(active = true, points = points, current = current, line = points)
        if (points.size < 2) return
        job = viewModelScope.launch {
            try {
                val router = engine.orElse(null)
                val result = router?.takeIf { it.isInitialized() }
                    ?.calculateRoute(points, includeAlternatives = false)
                ensureActive()
                val route = (result as? RoutingOutcome.Success)?.primary
                calculated = route
                state.update { it.copy(line = route?.polyline ?: points, routable = route != null) }
                if (start) startNavigation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state.update { it.copy(message = R.string.route_unavailable) }
            }
        }
    }

    fun startNavigation() {
        val route = calculated
        if (route == null || !navigation.isPresent) {
            state.update { it.copy(message = R.string.route_unavailable) }
            return
        }
        navigation.get().startNavigation(route)
        state.update { it.copy(navigating = true, panel = RoutePanel.MAP) }
    }

    fun exit() {
        if (state.value.busy) return
        if (state.value.navigating) navigation.get().stopNavigation()
        job?.cancel()
        calculated = null
        state.value = DrawingState()
    }

    fun save(name: String) {
        val snapshot = state.value
        if (name.isBlank() || snapshot.points.size < 2) return
        write {
            val row = storage.save(name.trim(), snapshot.points, calculated, snapshot.current)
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
