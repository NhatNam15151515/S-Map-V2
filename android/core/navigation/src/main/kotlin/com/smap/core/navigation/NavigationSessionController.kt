package com.smap.core.navigation

import com.smap.core.domain.config.NavigationConfig
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.ActiveBridgeGuidance
import com.smap.core.domain.model.ActiveLaneGuidance
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.LaneAdvisoryKind
import com.smap.core.domain.model.LaneHint
import com.smap.core.domain.model.PolylineProjection
import com.smap.core.domain.model.RoadClassKind
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.TrafficHazard
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.domain.navigation.BridgeSegmentExtractor
import com.smap.core.domain.navigation.IncrementalRerouteHelper
import com.smap.core.domain.navigation.LaneHeuristicEvaluator
import com.smap.core.domain.navigation.LaneHintRouteMatcher
import com.smap.core.domain.navigation.LaneMatchInput
import com.smap.core.domain.safety.SpeedAlertInput
import com.smap.core.domain.safety.SpeedLimitAlertEvaluator
import com.smap.core.domain.safety.TrafficHazardRouteMatcher
import com.smap.core.domain.trip.TripLegExtractor
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.VehicleProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private const val MILLIS_PER_SECOND = 1_000.0

/**
 * Core Navigation State Machine coordinating GPS ticks, polyline snapping, turn-by-turn progression,
 * off-route detection, unified incremental rerouting, speed-limit contribution matching, route +
 * community hazards, and trip metrics.
 */
@Suppress("TooManyFunctions")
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
    private var activeLaneHints: List<LaneHint> = emptyList()
    private val scopedSpeedLimit = ScopedSpeedLimit<Int>()
    private val _speedLimitChoices = MutableStateFlow<Map<SpeedLimitConflict, SpeedLimitChoice>>(emptyMap())
    val speedLimitChoices = _speedLimitChoices.asStateFlow()
    private var originLabel: String = ""
    private var destinationLabel: String = ""
    private var sessionVersion = 0L
    private var routeWaypoints: List<GeoPoint> = emptyList()
    private var pendingWaypointIndices: List<Int> = emptyList()
    private var lastOfferedWaypoints: List<Int> = emptyList()
    private var requestedSkips: Set<Int> = emptySet()
    private var activeProfile = vehicleProfile

    @Suppress("LongParameterList")
    fun startNavigation(
        route: CalculatedRoute,
        hazards: List<TrafficHazard> = emptyList(),
        speedLimitContributions: List<SpeedLimitContribution> = emptyList(),
        originName: String = "",
        destinationName: String = "",
        waypoints: List<GeoPoint> = emptyList(),
        profile: VehicleProfile = vehicleProfile
    ) {
        sessionVersion++
        routeWaypoints = waypoints.toList()
        pendingWaypointIndices = (1 until waypoints.lastIndex).toList()
        lastOfferedWaypoints = emptyList()
        requestedSkips = emptySet()
        activeProfile = profile
        offRouteDetector.reset()
        speedAlertEvaluator.reset()
        scopedSpeedLimit.clear()
        metricsTracker.reset()
        externalHazards = hazards
        activeHazards = mergeHazards(RouteHazardExtractor.extract(route), hazards)
        this.speedLimitContributions = speedLimitContributions
        originLabel = originName
        destinationLabel = destinationName

        val firstStep = route.steps.firstOrNull()
        val secondStep = route.steps.getOrNull(1)
        val initialBearing = if (route.polyline.size >= 2) {
            MapGeometryUtils.bearingDegrees(route.polyline[0], route.polyline[1])
        } else {
            null
        }
        _state.value = NavigationState(
            status = NavigationStatus.NAVIGATING,
            activeRoute = route,
            originalSpeedLimitKmh = firstStep?.maxSpeedKmh,
            activeSpeedLimitKmh = firstStep?.maxSpeedKmh,
            snappedPosition = route.polyline.firstOrNull(),
            cameraBearingDeg = initialBearing,
            travelBearingDeg = initialBearing,
            currentStepIndex = 0,
            currentStreetName = firstStep?.streetName.orEmpty(),
            distanceToNextTurnMeters = firstStep?.distanceMeters ?: 0.0,
            remainingDistanceMeters = route.distanceMeters,
            remainingDurationSeconds = route.durationSeconds,
            currentManeuver = firstStep?.maneuver ?: TurnManeuver.STRAIGHT,
            nextManeuver = secondStep?.maneuver,
            nextStreetName = secondStep?.streetName.orEmpty(),
            activeProfile = activeProfile,
            activeBridgeGuidance = BridgeSegmentExtractor.evaluateActiveBridge(route.bridgeSegments, 0.0)
        )
    }

    fun updateLaneHints(hints: List<LaneHint>) {
        activeLaneHints = hints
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

    fun chooseSpeedLimit(conflict: SpeedLimitConflict, choice: SpeedLimitChoice) {
        _speedLimitChoices.update { it + (conflict to choice) }
    }

    fun buildCompletedTripRecord(nowMs: Long = System.currentTimeMillis()): CompletedTripRecord? {
        val route = _state.value.activeRoute ?: return null
        val points = metricsTracker.snapshotRecordedPoints()
        val metrics = metricsTracker.currentMetrics()
        if (points.size < 2 && metrics.distanceMeters <= 0.0) {
            return null
        }
        val startMs = metricsTracker.startedAtMs() ?: nowMs
        val endMs = (metricsTracker.lastTimestampMs() ?: nowMs).coerceAtLeast(startMs)
        val recordedLegs = TripLegExtractor.extractLegs(
            metricsTracker.snapshotRecordedSteps(),
            fallbackStartMs = startMs
        )
        val legs = recordedLegs.ifEmpty {
            TripLegExtractor.extractLegs(route.steps, fallbackStartMs = startMs)
        }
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

    fun dismissWaypointSkip() {
        _state.value = _state.value.copy(waypointSkipProposal = null)
    }

    fun requestWaypointSkip(indices: Set<Int>) {
        val proposal = _state.value.waypointSkipProposal ?: return
        requestedSkips = indices.intersect(proposal.waypointIndices.toSet())
        dismissWaypointSkip()
    }

    fun stopNavigation() {
        sessionVersion++
        requestedSkips = emptySet()
        routeWaypoints = emptyList()
        pendingWaypointIndices = emptyList()
        lastOfferedWaypoints = emptyList()
        _speedLimitChoices.value = emptyMap()
        offRouteDetector.reset()
        speedAlertEvaluator.reset()
        scopedSpeedLimit.clear()
        metricsTracker.reset()
        externalHazards = emptyList()
        activeHazards = emptyList()
        speedLimitContributions = emptyList()
        activeLaneHints = emptyList()
        originLabel = ""
        destinationLabel = ""
        _state.value = NavigationState(status = NavigationStatus.IDLE)
    }

    @Suppress("ReturnCount")
    suspend fun onGpsTick(tick: GpsTick, speedAlertsEnabled: Boolean = true): NavigationState {
        val current = _state.value
        val route = current.activeRoute
        val invalidTick = current.status != NavigationStatus.NAVIGATING ||
            route == null ||
            route.polyline.size < 2 ||
            tick.accuracyMeters > NavigationConfig.MAX_DEGRADED_ACCURACY_METERS
        if (invalidTick) return current

        val projection = projectNavigationPosition(tick, current, route!!) ?: return current
        val routeBearing = MapGeometryUtils.lookaheadBearingDegrees(route.polyline, projection.alongTrackMeters)
        val shouldReroute = offRouteDetector.evaluate(
            crossTrackMeters = projection.crossTrackMeters,
            speedKmh = tick.speedKmh,
            accuracyMeters = tick.accuracyMeters,
            userBearingDeg = tick.bearingDeg,
            routeBearingDeg = routeBearing
        )
        val skipped = requestedSkips.intersect(pendingWaypointIndices.toSet())
        requestedSkips = emptySet()
        if (skipped.isNotEmpty()) return applyWaypointSkip(tick, current, skipped)
        val nextWaypoint = pendingWaypointIndices.firstOrNull()
        val reached = nextWaypoint != null &&
            MapGeometryUtils.haversineMeters(tick.point, routeWaypoints[nextWaypoint]) <=
            NavigationConfig.WAYPOINT_VISIT_RADIUS_METERS
        if (reached) pendingWaypointIndices = pendingWaypointIndices.drop(1)
        val progress = if (reached) current.copy(waypointSkipProposal = null) else current
        if (shouldReroute) {
            return if (routeWaypoints.size >= 2) {
                rerouteViaWaypoints(tick, progress)
            } else {
                performUnifiedIncrementalReroute(tick, progress, route)
            }
        }
        return buildProgressedState(tick, progress, route, projection, routeBearing, speedAlertsEnabled)
    }

    @Suppress("ReturnCount")
    private fun projectNavigationPosition(
        tick: GpsTick,
        current: NavigationState,
        route: CalculatedRoute
    ): PolylineProjection? {
        val closest = MapGeometryUtils.projectPointOntoPolyline(tick.point, route.polyline) ?: return null
        if (current.routeSegmentIndex == null) return closest
        val lastFix = metricsTracker.lastTimestampMs() ?: return closest
        val elapsed = tick.timestampMs - lastFix
        if (elapsed !in 1..NavigationConfig.ROUTE_PROGRESS_FIX_GAP_MS) return closest
        val previousAlong = MapGeometryUtils.polylineLengthMeters(route.polyline) - current.remainingDistanceMeters
        val travel = maxOf(tick.speedMps, current.currentSpeedKmh / GpsTick.MPS_TO_KMH) * elapsed / MILLIS_PER_SECOND
        val window = travel + NavigationConfig.OFF_ROUTE_THRESHOLD_METERS
        val nearby = (previousAlong - window)..(previousAlong + window)
        if (closest.alongTrackMeters in nearby) return closest
        return MapGeometryUtils.projectPointOntoPolyline(tick.point, route.polyline, nearby)
            ?.takeIf { it.crossTrackMeters <= NavigationConfig.OFF_ROUTE_THRESHOLD_METERS }
            ?: closest
    }

    private fun arrivalStatus(remainingMeters: Double, crossTrackMeters: Double): NavigationStatus {
        val arrived = pendingWaypointIndices.isEmpty() &&
            remainingMeters <= ARRIVAL_THRESHOLD_METERS &&
            crossTrackMeters <= ARRIVAL_THRESHOLD_METERS
        return if (arrived) NavigationStatus.ARRIVED else NavigationStatus.NAVIGATING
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
            route.polyline,
            route.steps,
            projection.alongTrackMeters,
            current.currentStepIndex
        )
        val headingDeg = tick.bearingDeg ?: routeBearing
        val reading = resolveSpeedLimit(route, turn.stepIndex, projection, tick)
        val choices = speedLimitChoices.value
        val activeLimit = reading.effectiveLimit(choices)
        val speedAlert = evaluateSpeedAlert(tick, activeLimit, route, turn, speedAlertsEnabled)
        val hazards = TrafficHazardRouteMatcher.matchAhead(
            route.polyline,
            projection.alongTrackMeters,
            headingDeg,
            activeHazards
        )
        val (metrics, snapshot) = metricsTracker.onLocation(tick, remainingMeters, turn.currentStreetName)
        val next = current.copy(
            status = arrivalStatus(remainingMeters, projection.crossTrackMeters),
            snappedPosition = projection.snappedPoint,
            routeSegmentIndex = projection.segmentIndex,
            cameraBearingDeg = routeBearing ?: tick.bearingDeg,
            travelBearingDeg = headingDeg,
            currentStepIndex = turn.stepIndex,
            currentStreetName = turn.currentStreetName,
            distanceToNextTurnMeters = turn.distanceToNextTurnMeters,
            remainingDistanceMeters = remainingMeters,
            remainingDurationSeconds = route.durationSeconds * remainingFraction,
            currentSpeedKmh = tick.speedKmh,
            activeSpeedLimitKmh = activeLimit,
            originalSpeedLimitKmh = reading.roadLimitKmh,
            speedLimitConflict = reading.conflict?.takeUnless(choices::containsKey),
            speedAlert = speedAlert,
            matchedHazards = hazards,
            tripMetrics = metrics,
            latestSnapshot = snapshot ?: current.latestSnapshot,
            currentManeuver = turn.currentManeuver,
            nextManeuver = turn.nextManeuver,
            nextStreetName = turn.nextStreetName,
            activeProfile = activeProfile,
            activeBridgeGuidance = bridgeAt(route, projection.alongTrackMeters),
            activeLaneGuidance = evaluateLanes(route, projection.alongTrackMeters, headingDeg, turn)
        )
        _state.value = next
        return next
    }

    private fun resolveSpeedLimit(
        route: CalculatedRoute,
        stepIndex: Int,
        projection: PolylineProjection,
        tick: GpsTick
    ): SpeedLimitReading {
        val step = route.steps.getOrNull(stepIndex)
        val segment = projection.segmentIndex
        val roadHeading = MapGeometryUtils.bearingDegrees(route.polyline[segment], route.polyline[segment + 1])
        val headingError = tick.bearingDeg?.let { MapGeometryUtils.angularDiffDegrees(roadHeading, it) }
        val reverseThreshold =
            NavigationConfig.HALF_CIRCLE_DEGREES - NavigationConfig.SPEED_CONTRIBUTION_HEADING_TOLERANCE_DEG
        val reversing = headingError != null && headingError > reverseThreshold
        if (reversing) scopedSpeedLimit.clear()
        val onRoute = !reversing && projection.crossTrackMeters <= NavigationConfig.OFF_ROUTE_THRESHOLD_METERS
        val isOnBridge = bridgeAt(route, projection.alongTrackMeters) != null
        return scopedSpeedLimit.resolve(
            road = stepIndex.takeIf { step != null && onRoute },
            tick = tick.copy(bearingDeg = tick.bearingDeg ?: roadHeading),
            position = if (onRoute) projection.snappedPoint else tick.point,
            roadLimitKmh = step?.maxSpeedKmh.takeIf { onRoute },
            signs = speedLimitContributions,
            isOnBridge = isOnBridge,
            vehicleType = activeProfile.name
        )
    }

    private suspend fun rerouteViaWaypoints(tick: GpsTick, current: NavigationState): NavigationState {
        val version = sessionVersion
        _state.value = current.copy(status = NavigationStatus.REROUTING, waypointSkipProposal = null)
        val pending = pendingWaypointIndices
        val baseline = routeVia(tick.point, pending)
        if (version != sessionVersion) return _state.value
        val proposal = if (baseline != null && pending.isNotEmpty() && lastOfferedWaypoints != pending) {
            findFasterWaypointSkip(tick.point, pending, baseline.durationSeconds, version)
        } else {
            null
        }
        if (version != sessionVersion) return _state.value
        if (proposal != null) lastOfferedWaypoints = pending
        offRouteDetector.reset()
        return publishReplacement(current, baseline, proposal)
    }

    private suspend fun findFasterWaypointSkip(
        position: GeoPoint,
        pending: List<Int>,
        baselineSeconds: Double,
        version: Long
    ): WaypointSkipProposal? {
        val rankedRejoins = (1..pending.size).sortedWith(
            compareBy<Int> { offset ->
                val rejoin = pending.getOrNull(offset) ?: routeWaypoints.lastIndex
                MapGeometryUtils.haversineMeters(position, routeWaypoints[rejoin])
            }.thenByDescending { it }
        )
        for (offset in rankedRejoins) {
            if (version != sessionVersion) return null
            val alternative = routeVia(position, pending.drop(offset)) ?: continue
            if (alternative.durationSeconds < baselineSeconds) return WaypointSkipProposal(pending.take(offset))
        }
        return null
    }

    private suspend fun applyWaypointSkip(
        tick: GpsTick,
        current: NavigationState,
        skipped: Set<Int>
    ): NavigationState {
        val version = sessionVersion
        val kept = pendingWaypointIndices.filterNot { it in skipped }
        _state.value = current.copy(status = NavigationStatus.REROUTING)
        val replacement = routeVia(tick.point, kept)
        if (version != sessionVersion) return _state.value
        if (replacement != null) pendingWaypointIndices = kept
        offRouteDetector.reset()
        val progress = if (replacement == null) {
            current
        } else {
            current.copy(
                skippedWaypointIndices = current.skippedWaypointIndices + skipped
            )
        }
        return publishReplacement(progress, replacement, null)
    }

    private suspend fun routeVia(position: GeoPoint, indices: List<Int>): CalculatedRoute? {
        val points = listOf(position) + indices.map { routeWaypoints[it] } + routeWaypoints.last()
        val result = try {
            routingEngine.calculateRoute(points, activeProfile, includeAlternatives = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        return (result as? RoutingOutcome.Success)?.primary
    }

    private fun publishReplacement(
        current: NavigationState,
        route: CalculatedRoute?,
        proposal: WaypointSkipProposal?
    ): NavigationState {
        val next = if (route == null) {
            current.copy(status = NavigationStatus.NAVIGATING, waypointSkipProposal = proposal)
        } else {
            scopedSpeedLimit.clear()
            activeHazards = mergeHazards(RouteHazardExtractor.extract(route), externalHazards)
            val step = route.steps.firstOrNull()
            val following = route.steps.getOrNull(1)
            current.copy(
                status = NavigationStatus.NAVIGATING,
                activeRoute = route,
                snappedPosition = route.polyline.firstOrNull(),
                routeSegmentIndex = null,
                currentStepIndex = 0,
                currentStreetName = step?.streetName.orEmpty(),
                distanceToNextTurnMeters = step?.distanceMeters ?: 0.0,
                remainingDistanceMeters = route.distanceMeters,
                remainingDurationSeconds = route.durationSeconds,
                originalSpeedLimitKmh = step?.maxSpeedKmh,
                activeSpeedLimitKmh = step?.maxSpeedKmh,
                speedLimitConflict = null,
                currentManeuver = step?.maneuver ?: TurnManeuver.STRAIGHT,
                nextManeuver = following?.maneuver,
                nextStreetName = following?.streetName.orEmpty(),
                rerouteCount = current.rerouteCount + 1,
                waypointSkipProposal = proposal,
                activeBridgeGuidance = BridgeSegmentExtractor.evaluateActiveBridge(route.bridgeSegments, 0.0)
            )
        }
        _state.value = next
        return next
    }

    private suspend fun performUnifiedIncrementalReroute(
        tick: GpsTick,
        current: NavigationState,
        existingRoute: CalculatedRoute
    ): NavigationState {
        val version = sessionVersion
        _state.value = current.copy(status = NavigationStatus.REROUTING)
        val anchor = IncrementalRerouteHelper.findRejoinAnchor(tick.point, existingRoute.polyline)
        val targetPoint = anchor?.anchorPoint ?: existingRoute.polyline.last()
        val outcome = try {
            routingEngine.calculateRoute(
                waypoints = listOf(tick.point, targetPoint),
                profile = activeProfile,
                includeAlternatives = false
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

        if (version != sessionVersion) return _state.value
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

        if (updatedRoute !== existingRoute) scopedSpeedLimit.clear()
        val next = current.copy(
            status = NavigationStatus.NAVIGATING,
            activeRoute = updatedRoute,
            routeSegmentIndex = if (updatedRoute === existingRoute) current.routeSegmentIndex else null,
            snappedPosition = if (updatedRoute === existingRoute) current.snappedPosition else tick.point,
            remainingDistanceMeters = updatedRoute.distanceMeters,
            activeSpeedLimitKmh = current.activeSpeedLimitKmh.takeIf { updatedRoute === existingRoute },
            originalSpeedLimitKmh = current.originalSpeedLimitKmh.takeIf { updatedRoute === existingRoute },
            speedLimitConflict = current.speedLimitConflict.takeIf { updatedRoute === existingRoute },
            rerouteCount = current.rerouteCount + 1,
            activeBridgeGuidance = BridgeSegmentExtractor.evaluateActiveBridge(updatedRoute.bridgeSegments, 0.0)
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

    private fun evaluateSpeedAlert(
        tick: GpsTick,
        activeLimit: Int?,
        route: CalculatedRoute,
        turn: TurnProgress,
        speedAlertsEnabled: Boolean
    ) = speedAlertEvaluator.evaluate(
        SpeedAlertInput(
            currentSpeedKmh = tick.speedKmh,
            activeLimitKmh = activeLimit,
            upcomingLimitKmh = route.steps.getOrNull(turn.stepIndex + 1)?.maxSpeedKmh,
            distanceToUpcomingMeters = turn.distanceToNextTurnMeters,
            nowMs = tick.timestampMs,
            alertsEnabled = speedAlertsEnabled
        )
    )

    private fun bridgeAt(route: CalculatedRoute, alongMeters: Double) = BridgeSegmentExtractor.evaluateActiveBridge(
        route.bridgeSegments,
        alongMeters
    )

    private fun evaluateLanes(
        route: CalculatedRoute,
        alongMeters: Double,
        headingDeg: Double?,
        turn: TurnProgress
    ): ActiveLaneGuidance? {
        val isMoto = activeProfile == VehicleProfile.MOTORCYCLE
        val nextManeuver = turn.nextManeuver ?: turn.currentManeuver
        val tier1 = LaneHintRouteMatcher.matchAhead(
            LaneMatchInput(
                routePolyline = route.polyline,
                userAlongTrackMeters = alongMeters,
                userHeadingDeg = headingDeg,
                bridgeSegments = route.bridgeSegments,
                hints = activeLaneHints,
                nextManeuver = nextManeuver,
                isMotorcycle = isMoto
            )
        )
        val roadClass = route.roadClassBySegment.getOrElse(turn.stepIndex) { RoadClassKind.OTHER }
        val bridge: ActiveBridgeGuidance? = bridgeAt(route, alongMeters)
        val advisory = LaneHeuristicEvaluator.evaluate(
            isMotorcycle = isMoto,
            roadClass = roadClass,
            nextManeuver = nextManeuver,
            distanceToNextTurnMeters = turn.distanceToNextTurnMeters,
            bridgeGuidance = bridge
        )
        val targetName = bridge?.bridgeName?.ifBlank { turn.nextStreetName }.orEmpty()
        return when {
            tier1 != null -> tier1.copy(advisory = advisory, targetName = targetName)
            advisory != LaneAdvisoryKind.NONE -> ActiveLaneGuidance(
                aheadMeters = bridge?.distanceToBridgeMeters ?: turn.distanceToNextTurnMeters,
                advisory = advisory,
                targetName = targetName
            )
            else -> null
        }
    }

    companion object {
        const val ARRIVAL_THRESHOLD_METERS: Double = 20.0
    }
}
