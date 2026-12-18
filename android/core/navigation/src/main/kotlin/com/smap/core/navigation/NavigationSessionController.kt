package com.smap.core.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PolylineProjection
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.SpeedSource
import com.smap.core.domain.model.TrafficHazard
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.domain.navigation.IncrementalRerouteHelper
import com.smap.core.domain.safety.SpeedAlertInput
import com.smap.core.domain.safety.SpeedLimitAlertEvaluator
import com.smap.core.domain.safety.SpeedLimitContributionMatcher
import com.smap.core.domain.safety.TrafficHazardRouteMatcher
import com.smap.core.domain.trip.TripLegExtractor
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.VehicleProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Core Navigation State Machine coordinating GPS ticks, polyline snapping, turn-by-turn progression,
 * off-route detection, unified incremental rerouting, speed-limit contribution matching, route +
 * community hazards, and trip metrics.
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

    private var externalHazards: List<TrafficHazard> = emptyList()
    private var activeHazards: List<TrafficHazard> = emptyList()
    private var speedLimitContributions: List<SpeedLimitContribution> = emptyList()
    private var originLabel: String = ""
    private var destinationLabel: String = ""

    fun startNavigation(
        route: CalculatedRoute,
        hazards: List<TrafficHazard> = emptyList(),
        speedLimitContributions: List<SpeedLimitContribution> = emptyList(),
        originName: String = "",
        destinationName: String = ""
    ) {
        offRouteDetector.reset()
        speedAlertEvaluator.reset()
        metricsTracker.reset()
        externalHazards = hazards
        activeHazards = mergeHazards(RouteHazardExtractor.extract(route), hazards)
        this.speedLimitContributions = speedLimitContributions
        originLabel = originName
        destinationLabel = destinationName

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

    fun updateHazards(hazards: List<TrafficHazard>) {
        externalHazards = hazards
        val route = _state.value.activeRoute
        activeHazards = if (route != null) {
            mergeHazards(RouteHazardExtractor.extract(route), hazards)
        } else {
            hazards
        }
    }

    fun updateSpeedLimitContributions(contributions: List<SpeedLimitContribution>) {
        speedLimitContributions = contributions
    }

    fun buildCompletedTripRecord(nowMs: Long = System.currentTimeMillis()): CompletedTripRecord? {
        val route = _state.value.activeRoute ?: return null
        val points = metricsTracker.snapshotRecordedPoints()
        val metrics = metricsTracker.currentMetrics()
        if (points.size < 2 && metrics.distanceMeters <= 0.0) {
            return null
        }
        val recordedLegs = TripLegExtractor.extractLegs(metricsTracker.snapshotRecordedSteps())
        val legs = recordedLegs.ifEmpty { TripLegExtractor.extractLegs(route.steps) }
        val resolvedOrigin = originLabel.ifBlank {
            legs.firstOrNull()?.streetName.orEmpty().ifBlank {
                route.steps.firstOrNull { it.streetName.isNotBlank() }?.streetName.orEmpty()
            }
        }
        val resolvedDestination = destinationLabel.ifBlank {
            legs.lastOrNull()?.streetName.orEmpty().ifBlank {
                route.steps.lastOrNull { it.streetName.isNotBlank() }?.streetName.orEmpty()
            }
        }
        val startMs = metricsTracker.startedAtMs() ?: nowMs
        val endMs = (metricsTracker.lastTimestampMs() ?: nowMs).coerceAtLeast(startMs)
        return CompletedTripRecord(
            startTimeMs = startMs,
            endTimeMs = endMs,
            metrics = metrics,
            originName = resolvedOrigin,
            destinationName = resolvedDestination,
            recordedPolyline = points,
            legs = legs
        )
    }

    fun stopNavigation() {
        offRouteDetector.reset()
        speedAlertEvaluator.reset()
        metricsTracker.reset()
        externalHazards = emptyList()
        activeHazards = emptyList()
        speedLimitContributions = emptyList()
        originLabel = ""
        destinationLabel = ""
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
        projection: PolylineProjection,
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
        val headingDeg = tick.bearingDeg ?: routeBearing
        val activeLimit = resolveEffectiveSpeedLimit(
            route = route,
            stepIndex = turn.stepIndex,
            snappedPoint = projection.snappedPoint,
            headingDeg = headingDeg
        )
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
            userHeadingDeg = headingDeg,
            hazards = activeHazards
        )
        val (metrics, snapshot) = metricsTracker.onLocation(tick, remainingMeters, turn.currentStreetName)
        val arrived = remainingMeters <= ARRIVAL_THRESHOLD_METERS
        val status = if (arrived) NavigationStatus.ARRIVED else NavigationStatus.NAVIGATING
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

    private fun resolveEffectiveSpeedLimit(
        route: CalculatedRoute,
        stepIndex: Int,
        snappedPoint: GeoPoint,
        headingDeg: Double?
    ): Int? {
        val osmLimit = route.steps.getOrNull(stepIndex)?.maxSpeedKmh
        val candidates = if (osmLimit != null) {
            speedLimitContributions + SpeedLimitContribution(
                id = "osm:step:$stepIndex",
                point = snappedPoint,
                speedLimitKmh = osmLimit,
                headingDeg = headingDeg,
                source = SpeedSource.OSM
            )
        } else {
            speedLimitContributions
        }
        return SpeedLimitContributionMatcher.resolveBestMatch(
            userPosition = snappedPoint,
            userHeadingDeg = headingDeg,
            candidates = candidates
        )?.speedLimitKmh ?: osmLimit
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
        activeHazards = mergeHazards(RouteHazardExtractor.extract(updatedRoute), externalHazards)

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

    private fun mergeHazards(
        routeHazards: List<TrafficHazard>,
        overlayHazards: List<TrafficHazard>
    ): List<TrafficHazard> {
        val dedup = LinkedHashMap<String, TrafficHazard>(routeHazards.size + overlayHazards.size)
        for (h in routeHazards) dedup.putIfAbsent(h.id, h)
        for (h in overlayHazards) dedup.putIfAbsent(h.id, h)
        return dedup.values.toList()
    }

    companion object {
        const val ARRIVAL_THRESHOLD_METERS: Double = 20.0
    }
}
