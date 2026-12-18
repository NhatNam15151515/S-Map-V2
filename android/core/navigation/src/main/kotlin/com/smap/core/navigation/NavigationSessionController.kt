package com.smap.core.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.TrafficHazard
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.domain.navigation.IncrementalRerouteHelper
import com.smap.core.domain.safety.SpeedAlertInput
import com.smap.core.domain.safety.SpeedLimitAlertEvaluator
import com.smap.core.domain.safety.TrafficHazardRouteMatcher
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.VehicleProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Core Navigation State Machine coordinating GPS ticks, polyline snapping, turn-by-turn progression,
 * off-route detection, unified incremental rerouting, speed alerts, hazards, and trip metrics.
 */
class NavigationSessionController(
    private val routingEngine: OfflineRoutingEngine,
    private val vehicleProfile: VehicleProfile = VehicleProfile.MOTORCYCLE,
    private val offRouteDetector: OffRouteDetector = OffRouteDetector(),
    private val speedAlertEvaluator: SpeedLimitAlertEvaluator = SpeedLimitAlertEvaluator(),
    private val metricsTracker: TripMetricsTracker = TripMetricsTracker()
) {
    private val _state = MutableStateFlow(NavigationState())
    val state: StateFlow<NavigationState> = _state.asStateFlow()

    private var activeHazards: List<TrafficHazard> = emptyList()

    fun startNavigation(route: CalculatedRoute, hazards: List<TrafficHazard> = emptyList()) {
        offRouteDetector.reset()
        speedAlertEvaluator.reset()
        metricsTracker.reset()
        activeHazards = hazards

        val firstStep = route.steps.firstOrNull()
        val secondStep = route.steps.getOrNull(1)
        _state.value = NavigationState(
            status = NavigationStatus.NAVIGATING,
            activeRoute = route,
            snappedPosition = route.polyline.firstOrNull(),
            currentStepIndex = 0,
            currentStreetName = firstStep?.streetName.orEmpty(),
            distanceToNextTurnMeters = firstStep?.distanceMeters ?: 0.0,
            remainingDistanceMeters = route.distanceMeters,
            remainingDurationSeconds = route.durationSeconds,
            currentManeuver = firstStep?.maneuver ?: TurnManeuver.STRAIGHT,
            nextManeuver = secondStep?.maneuver,
            nextStreetName = secondStep?.streetName.orEmpty()
        )
    }

    fun stopNavigation() {
        offRouteDetector.reset()
        speedAlertEvaluator.reset()
        metricsTracker.reset()
        activeHazards = emptyList()
        _state.value = NavigationState(status = NavigationStatus.IDLE)
    }

    suspend fun onGpsTick(tick: GpsTick, speedAlertsEnabled: Boolean = true): NavigationState {
        val current = _state.value
        val route = current.activeRoute
        val invalidTick = current.status != NavigationStatus.NAVIGATING ||
            route == null ||
            route.polyline.size < 2 ||
            tick.accuracyMeters > NavigationConfig.MAX_ACCEPTABLE_ACCURACY_METERS
        if (invalidTick) return current

        val projection = MapGeometryUtils.projectPointOntoPolyline(tick.point, route!!.polyline) ?: return current
        val routeBearing = MapGeometryUtils.lookaheadBearingDegrees(route.polyline, projection.alongTrackMeters)
        val shouldReroute = offRouteDetector.evaluate(
            crossTrackMeters = projection.crossTrackMeters,
            speedKmh = tick.speedKmh,
            accuracyMeters = tick.accuracyMeters,
            userBearingDeg = tick.bearingDeg,
            routeBearingDeg = routeBearing
        )
        return if (shouldReroute) {
            performUnifiedIncrementalReroute(tick, current, route)
        } else {
            buildProgressedState(tick, current, route, projection, routeBearing, speedAlertsEnabled)
        }
    }

    @Suppress("LongParameterList")
    private fun buildProgressedState(
        tick: GpsTick,
        current: NavigationState,
        route: CalculatedRoute,
        projection: com.smap.core.domain.model.PolylineProjection,
        routeBearing: Double?,
        speedAlertsEnabled: Boolean
    ): NavigationState {
        val totalLength = MapGeometryUtils.polylineLengthMeters(route.polyline)
        val remainingMeters = (totalLength - projection.alongTrackMeters).coerceAtLeast(0.0)
        val remainingFraction = if (totalLength > 0.0) (remainingMeters / totalLength).coerceIn(0.0, 1.0) else 0.0
        val turn = TurnByTurnEngine.evaluate(
            polyline = route.polyline,
            steps = route.steps,
            alongTrackMeters = projection.alongTrackMeters,
            previousStepIndex = current.currentStepIndex
        )
        val activeLimit = route.steps.getOrNull(turn.stepIndex)?.maxSpeedKmh
        val speedAlert = speedAlertEvaluator.evaluate(
            SpeedAlertInput(
                currentSpeedKmh = tick.speedKmh,
                activeLimitKmh = activeLimit,
                upcomingLimitKmh = route.steps.getOrNull(turn.stepIndex + 1)?.maxSpeedKmh,
                distanceToUpcomingMeters = turn.distanceToNextTurnMeters,
                nowMs = tick.timestampMs,
                alertsEnabled = speedAlertsEnabled
            )
        )
        val hazards = TrafficHazardRouteMatcher.matchAhead(
            routePolyline = route.polyline,
            userAlongTrackMeters = projection.alongTrackMeters,
            userHeadingDeg = tick.bearingDeg ?: routeBearing,
            hazards = activeHazards
        )
        val (metrics, snapshot) = metricsTracker.onLocation(tick, remainingMeters)
        val status = if (remainingMeters <= ARRIVAL_THRESHOLD_METERS) {
            NavigationStatus.ARRIVED
        } else {
            NavigationStatus.NAVIGATING
        }
        val next = current.copy(
            status = status,
            snappedPosition = projection.snappedPoint,
            cameraBearingDeg = routeBearing ?: tick.bearingDeg,
            currentStepIndex = turn.stepIndex,
            currentStreetName = turn.currentStreetName,
            distanceToNextTurnMeters = turn.distanceToNextTurnMeters,
            remainingDistanceMeters = remainingMeters,
            remainingDurationSeconds = route.durationSeconds * remainingFraction,
            currentSpeedKmh = tick.speedKmh,
            activeSpeedLimitKmh = activeLimit,
            speedAlert = speedAlert,
            matchedHazards = hazards,
            tripMetrics = metrics,
            latestSnapshot = snapshot ?: current.latestSnapshot,
            currentManeuver = turn.currentManeuver,
            nextManeuver = turn.nextManeuver,
            nextStreetName = turn.nextStreetName
        )
        _state.value = next
        return next
    }

    private suspend fun performUnifiedIncrementalReroute(
        tick: GpsTick,
        current: NavigationState,
        existingRoute: CalculatedRoute
    ): NavigationState {
        _state.value = current.copy(status = NavigationStatus.REROUTING)
        val anchor = IncrementalRerouteHelper.findRejoinAnchor(tick.point, existingRoute.polyline)
        val targetPoint = anchor?.anchorPoint ?: existingRoute.polyline.last()
        val outcome = routingEngine.calculateRoute(
            waypoints = listOf(tick.point, targetPoint),
            profile = vehicleProfile,
            includeAlternatives = false
        )

        offRouteDetector.reset()
        val updatedRoute = if (outcome is RoutingOutcome.Success && anchor != null) {
            val spliced = IncrementalRerouteHelper.spliceRoute(
                bridgeSegment = outcome.primary.polyline,
                existingRoute = existingRoute.polyline,
                anchorIndex = anchor.anchorIndex
            )
            val splicedLength = MapGeometryUtils.polylineLengthMeters(spliced)
            existingRoute.copy(
                polyline = spliced,
                distanceMeters = splicedLength
            )
        } else if (outcome is RoutingOutcome.Success) {
            outcome.primary
        } else {
            existingRoute
        }

        val next = current.copy(
            status = NavigationStatus.NAVIGATING,
            activeRoute = updatedRoute,
            snappedPosition = tick.point,
            remainingDistanceMeters = updatedRoute.distanceMeters,
            rerouteCount = current.rerouteCount + 1
        )
        _state.value = next
        return next
    }

    companion object {
        const val ARRIVAL_THRESHOLD_METERS: Double = 20.0
    }
}
