package com.smap.feature.routing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smap.core.data.province.MultiProvinceRoutingManager
import com.smap.core.domain.model.GeoPoint
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.RoutingErrorCode
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.VehicleProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RoutePreviewStatus {
    IDLE,
    LOADING,
    READY,
    ERROR
}

data class RoutePreviewUiState(
    val visible: Boolean = false,
    val status: RoutePreviewStatus = RoutePreviewStatus.IDLE,
    val origin: GeoPoint? = null,
    val destination: GeoPoint? = null,
    val destinationName: String? = null,
    val alternatives: List<CalculatedRoute> = emptyList(),
    val selectedRouteIndex: Int = 0,
    val errorMessage: Int? = null,
    val requestId: Int = 0,
    val preferredProvinceCode: String? = null
) {
    val profile: VehicleProfile get() = VehicleProfile.MOTORCYCLE
    val selectedRoute: CalculatedRoute? get() = alternatives.getOrNull(selectedRouteIndex)
}

@HiltViewModel
class RoutePreviewViewModel @Inject constructor(
    private val manager: MultiProvinceRoutingManager
) : ViewModel() {
    private val state = MutableStateFlow(RoutePreviewUiState())
    val uiState = state.asStateFlow()

    private var requestGeneration = 0
    private var routeJob: Job? = null

    fun requestRoute(
        origin: GeoPoint?,
        destination: GeoPoint,
        destinationName: String,
        preferredProvinceCode: String?
    ) {
        routeJob?.cancel()
        val requestId = ++requestGeneration
        state.value = RoutePreviewUiState(
            visible = true,
            status = if (origin == null) RoutePreviewStatus.ERROR else RoutePreviewStatus.LOADING,
            origin = origin,
            destination = destination,
            destinationName = destinationName,
            errorMessage = if (origin == null) R.string.route_preview_location_required else null,
            requestId = requestId,
            preferredProvinceCode = preferredProvinceCode
        )
        if (origin == null) return

        routeJob = viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    manager.calculateRoute(
                        waypoints = listOf(origin, destination),
                        profile = VehicleProfile.MOTORCYCLE,
                        includeAlternatives = true,
                        preferredProvinceCode = preferredProvinceCode
                    )
                }
                if (requestId != requestGeneration) return@launch
                when (outcome) {
                    is RoutingOutcome.Success -> state.update {
                        it.copy(
                            status = RoutePreviewStatus.READY,
                            alternatives = listOf(outcome.primary) + outcome.alternatives,
                            selectedRouteIndex = 0,
                            errorMessage = null
                        )
                    }
                    is RoutingOutcome.Failure -> state.update {
                        it.copy(status = RoutePreviewStatus.ERROR, errorMessage = outcome.code.toMessage())
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (requestId == requestGeneration) {
                    state.update {
                        it.copy(status = RoutePreviewStatus.ERROR, errorMessage = R.string.route_preview_failed)
                    }
                }
            }
        }
    }

    fun selectAlternative(index: Int) {
        state.update { current ->
            if (current.status != RoutePreviewStatus.READY || index !in current.alternatives.indices) {
                current
            } else {
                current.copy(selectedRouteIndex = index)
            }
        }
    }

    fun dismiss() {
        routeJob?.cancel()
        routeJob = null
        requestGeneration++
        state.value = RoutePreviewUiState()
    }

    private fun RoutingErrorCode.toMessage(): Int = when (this) {
        RoutingErrorCode.NOT_INITIALIZED -> R.string.route_preview_graph_missing
        RoutingErrorCode.INVALID_WAYPOINTS -> R.string.route_preview_invalid
        RoutingErrorCode.NO_ROUTE_FOUND -> R.string.route_preview_no_route
        RoutingErrorCode.ENGINE_FAILURE -> R.string.route_preview_failed
    }
}
