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

data class RoutePlace(
    val point: GeoPoint,
    val name: String = "",
    val isCurrentLocation: Boolean = false
)

data class RouteStopsBannerActions(
    val onToggleExpanded: () -> Unit,
    val onEditOrigin: () -> Unit,
    val onEditStop: (Int) -> Unit,
    val onRemoveStop: (Int) -> Unit,
    val onEditDestination: () -> Unit,
    val onReverse: () -> Unit
)

data class MultiStopRouteRequest(
    val origin: RoutePlace?,
    val stops: List<RoutePlace>,
    val destination: RoutePlace?,
    val preferredProvinceCode: String? = null,
    val showPreview: Boolean = true,
    val fitCamera: Boolean = true
)

data class RoutePreviewUiState(
    val visible: Boolean = false,
    val status: RoutePreviewStatus = RoutePreviewStatus.IDLE,
    val originPlace: RoutePlace? = null,
    val stops: List<RoutePlace> = emptyList(),
    val destinationPlace: RoutePlace? = null,
    val alternatives: List<CalculatedRoute> = emptyList(),
    val selectedRouteIndex: Int = 0,
    val errorMessage: Int? = null,
    val requestId: Int = 0,
    val preferredProvinceCode: String? = null
) {
    val origin: GeoPoint? get() = originPlace?.point
    val destination: GeoPoint? get() = destinationPlace?.point
    val destinationName: String? get() = destinationPlace?.name?.takeIf(String::isNotBlank)
    val allWaypoints: List<GeoPoint>
        get() = buildList {
            originPlace?.point?.let(::add)
            addAll(stops.map(RoutePlace::point))
            destinationPlace?.point?.let(::add)
        }
    val hasActivePlan: Boolean get() = originPlace != null && destinationPlace != null
    val profile: VehicleProfile get() = VehicleProfile.MOTORCYCLE
    val selectedRoute: CalculatedRoute? get() = alternatives.getOrNull(selectedRouteIndex)
}

@HiltViewModel
@Suppress("TooManyFunctions")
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
        val originPlace = origin?.let { RoutePlace(point = it, isCurrentLocation = true) }
        val destinationPlace = RoutePlace(point = destination, name = destinationName)
        requestMultiStopRoute(
            MultiStopRouteRequest(
                origin = originPlace,
                stops = emptyList(),
                destination = destinationPlace,
                preferredProvinceCode = preferredProvinceCode
            )
        )
    }

    fun requestMultiStopRoute(
        request: MultiStopRouteRequest,
        onRouteReady: ((CalculatedRoute, List<GeoPoint>) -> Unit)? = null
    ) {
        routeJob?.cancel()
        val requestId = ++requestGeneration
        val nextFitId = if (request.fitCamera) requestId else state.value.requestId
        val waypoints = buildList {
            request.origin?.point?.let(::add)
            addAll(request.stops.map(RoutePlace::point))
            request.destination?.point?.let(::add)
        }
        val missingEndpoints = waypoints.size < MIN_ROUTE_WAYPOINTS
        state.value = RoutePreviewUiState(
            visible = request.showPreview,
            status = if (missingEndpoints) RoutePreviewStatus.ERROR else RoutePreviewStatus.LOADING,
            originPlace = request.origin,
            stops = request.stops,
            destinationPlace = request.destination,
            errorMessage = if (missingEndpoints) R.string.route_preview_location_required else null,
            requestId = nextFitId,
            preferredProvinceCode = request.preferredProvinceCode
        )
        if (missingEndpoints) return

        routeJob = viewModelScope.launch {
            runRouteCalculation(requestId, request, waypoints, onRouteReady)
        }
    }

    private suspend fun runRouteCalculation(
        requestId: Int,
        request: MultiStopRouteRequest,
        waypoints: List<GeoPoint>,
        onRouteReady: ((CalculatedRoute, List<GeoPoint>) -> Unit)?
    ) {
        try {
            val outcome = withContext(Dispatchers.IO) {
                manager.calculateRoute(
                    waypoints = waypoints,
                    profile = VehicleProfile.MOTORCYCLE,
                    includeAlternatives = request.stops.isEmpty(),
                    preferredProvinceCode = request.preferredProvinceCode
                )
            }
            if (requestId != requestGeneration) return
            when (outcome) {
                is RoutingOutcome.Success -> {
                    val allRoutes = listOf(outcome.primary) + outcome.alternatives
                    state.update {
                        it.copy(
                            status = RoutePreviewStatus.READY,
                            alternatives = allRoutes,
                            selectedRouteIndex = 0,
                            errorMessage = null
                        )
                    }
                    onRouteReady?.invoke(outcome.primary, waypoints)
                }
                is RoutingOutcome.Failure -> state.update {
                    it.copy(
                        visible = true,
                        status = RoutePreviewStatus.ERROR,
                        errorMessage = outcome.code.toMessage()
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (requestId == requestGeneration) {
                state.update {
                    it.copy(
                        visible = true,
                        status = RoutePreviewStatus.ERROR,
                        errorMessage = R.string.route_preview_failed
                    )
                }
            }
        }
    }

    fun updateOrigin(place: RoutePlace, preferredProvinceCode: String? = state.value.preferredProvinceCode) {
        val current = state.value
        requestMultiStopRoute(
            MultiStopRouteRequest(
                origin = place,
                stops = current.stops,
                destination = current.destinationPlace,
                preferredProvinceCode = preferredProvinceCode,
                fitCamera = false
            )
        )
    }

    fun updateDestination(place: RoutePlace, preferredProvinceCode: String? = state.value.preferredProvinceCode) {
        val current = state.value
        requestMultiStopRoute(
            MultiStopRouteRequest(
                origin = current.originPlace,
                stops = current.stops,
                destination = place,
                preferredProvinceCode = preferredProvinceCode,
                fitCamera = false
            )
        )
    }

    fun addOrReplaceStop(
        place: RoutePlace,
        replaceIndex: Int? = null,
        preferredProvinceCode: String? = state.value.preferredProvinceCode,
        showPreview: Boolean = true,
        onRouteReady: ((CalculatedRoute, List<GeoPoint>) -> Unit)? = null
    ) {
        val current = state.value
        val updatedStops = current.stops.toMutableList()
        if (replaceIndex != null && replaceIndex in updatedStops.indices) {
            updatedStops[replaceIndex] = place
        } else {
            updatedStops.add(place)
        }
        requestMultiStopRoute(
            MultiStopRouteRequest(
                origin = current.originPlace,
                stops = updatedStops,
                destination = current.destinationPlace,
                preferredProvinceCode = preferredProvinceCode,
                showPreview = showPreview,
                fitCamera = false
            ),
            onRouteReady = onRouteReady
        )
    }

    fun removeStop(index: Int) {
        val current = state.value
        if (index !in current.stops.indices) return
        val updatedStops = current.stops.toMutableList().apply { removeAt(index) }
        requestMultiStopRoute(
            MultiStopRouteRequest(
                origin = current.originPlace,
                stops = updatedStops,
                destination = current.destinationPlace,
                preferredProvinceCode = current.preferredProvinceCode
            )
        )
    }

    fun reverseRoute() {
        val current = state.value
        val allPlaces = buildList {
            current.originPlace?.let(::add)
            addAll(current.stops)
            current.destinationPlace?.let(::add)
        }
        if (allPlaces.size < MIN_ROUTE_WAYPOINTS) return
        val reversed = allPlaces.reversed()
        requestMultiStopRoute(
            MultiStopRouteRequest(
                origin = reversed.first(),
                stops = reversed.subList(1, reversed.lastIndex),
                destination = reversed.last(),
                preferredProvinceCode = current.preferredProvinceCode
            )
        )
    }

    fun hideForNavigation() {
        state.update { it.copy(visible = false) }
    }

    fun reopenPreview(latestLocation: GeoPoint? = null) {
        val current = state.value
        val destination = current.destinationPlace ?: return
        if (current.originPlace?.isCurrentLocation == false) {
            state.update { it.copy(visible = true) }
            return
        }
        val origin = when {
            latestLocation == null || current.originPlace?.isCurrentLocation == false -> current.originPlace ?: return
            else -> current.originPlace?.copy(point = latestLocation)
                ?: RoutePlace(latestLocation, isCurrentLocation = true)
        }
        val refresh = origin != current.originPlace
        if (!refresh && current.selectedRoute != null && current.status == RoutePreviewStatus.READY) {
            state.update { it.copy(visible = true) }
        } else {
            requestMultiStopRoute(
                MultiStopRouteRequest(
                    origin = origin,
                    stops = current.stops,
                    destination = destination,
                    preferredProvinceCode = current.preferredProvinceCode,
                    fitCamera = refresh
                )
            )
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

    private companion object {
        const val MIN_ROUTE_WAYPOINTS = 2
    }
}
