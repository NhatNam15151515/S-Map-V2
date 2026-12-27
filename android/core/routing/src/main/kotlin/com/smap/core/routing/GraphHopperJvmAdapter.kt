package com.smap.core.routing

import com.graphhopper.GHRequest
import com.graphhopper.GraphHopper
import com.graphhopper.GraphHopperConfig
import com.graphhopper.ResponsePath
import com.graphhopper.config.CHProfile
import com.graphhopper.config.Profile
import com.graphhopper.jackson.Jackson
import com.graphhopper.routing.WeightingFactory
import com.graphhopper.routing.ev.DecimalEncodedValue
import com.graphhopper.routing.ev.MaxSpeed
import com.graphhopper.routing.ev.RoadClass as GhRoadClass
import com.graphhopper.routing.ev.RoadEnvironment as GhRoadEnvironment
import com.graphhopper.routing.ev.VehicleAccess
import com.graphhopper.routing.ev.VehicleSpeed
import com.graphhopper.routing.util.AccessFilter
import com.graphhopper.routing.weighting.TurnCostProvider
import com.graphhopper.routing.weighting.custom.CustomWeighting
import com.graphhopper.routing.weighting.custom.MopedWeighting
import com.graphhopper.util.CustomModel
import com.graphhopper.util.EdgeIteratorState
import com.graphhopper.util.FetchMode
import com.graphhopper.util.Instruction
import com.graphhopper.util.Parameters
import com.graphhopper.util.shapes.GHPoint
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RoadClassKind
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TurnManeuver
import com.smap.core.domain.navigation.BridgeSegmentExtractor
import java.io.File
import kotlin.math.roundToInt

/**
 * Production GraphHopper 8.0 JVM/Android [GraphHopperAdapter] using Vietnam `moped_vn` CH profile.
 * Uses the same build-time GraphHopper model on ART and the JVM.
 */
class GraphHopperJvmAdapter : GraphHopperAdapter {
    private var hopper: GraphHopper? = null
    private var graphGeneration = 0L

    override fun load(graphDirectory: File) {
        close()
        require(graphDirectory.isDirectory) {
            "GraphHopper directory does not exist: ${graphDirectory.absolutePath}"
        }
        val config = buildConfig(graphDirectory)
        val instance = OfflineGraphHopper().init(config)
        val loaded = instance.load()
        if (!loaded) {
            runCatching { instance.close() }
            error("GraphHopper failed to load graph at ${graphDirectory.absolutePath}")
        }
        hopper = instance
        graphGeneration++
    }

    override fun route(
        waypoints: List<GeoPoint>,
        profile: VehicleProfile,
        includeAlternatives: Boolean
    ): RoutingOutcome {
        val engine = hopper ?: return RoutingOutcome.Failure(RoutingErrorCode.NOT_INITIALIZED)
        if (waypoints.size < MIN_WAYPOINTS) {
            return RoutingOutcome.Failure(RoutingErrorCode.INVALID_WAYPOINTS)
        }
        return runCatching {
            val request = GHRequest(waypoints.map { GHPoint(it.lat, it.lon) }).apply {
                this.profile = resolveProfileName(engine, profile)
                pathDetails = listOf(GhRoadEnvironment.KEY, GhRoadClass.KEY, Parameters.Details.STREET_NAME)
                if (includeAlternatives && waypoints.size == MIN_WAYPOINTS) {
                    algorithm = Parameters.Algorithms.ALT_ROUTE
                }
            }
            val response = engine.route(request)
            when {
                response.hasErrors() -> {
                    val detail = response.errors.joinToString("; ") { it.message ?: it.javaClass.simpleName }
                    RoutingOutcome.Failure(RoutingErrorCode.NO_ROUTE_FOUND, detail)
                }
                response.all.isEmpty() -> RoutingOutcome.Failure(RoutingErrorCode.NO_ROUTE_FOUND)
                else -> {
                    val mapped = response.all.map { path -> GraphHopperPathMapper.map(path, engine) }
                    RoutingOutcome.Success(primary = mapped.first(), alternatives = mapped.drop(1))
                }
            }
        }.getOrElse { error ->
            RoutingOutcome.Failure(RoutingErrorCode.ENGINE_FAILURE, error.message.orEmpty())
        }
    }

    override fun snap(point: GeoPoint): SnappedRoadPoint? {
        val engine = hopper ?: return null
        val locationIndex = engine.locationIndex ?: return null
        return runCatching {
            val vehicleAccess = engine.encodingManager.getBooleanEncodedValue(VehicleAccess.key(BASE_VEHICLE))
            val snap = locationIndex.findClosest(point.lat, point.lon, AccessFilter.allEdges(vehicleAccess))
            if (!snap.isValid) {
                null
            } else {
                val snapped = snap.snappedPoint
                val pointOnRoad = GeoPoint(snapped.lat, snapped.lon)
                val edge = snap.closestEdge
                val maxSpeed = runCatching {
                    engine.encodingManager.getDecimalEncodedValue(MaxSpeed.KEY)
                }.getOrNull()
                SnappedRoadPoint(
                    snappedPoint = pointOnRoad,
                    distanceMeters = snap.queryDistance,
                    streetName = edge?.name.orEmpty(),
                    forwardLimitKmh = maxSpeed?.let { edge?.get(it)?.let(::validSpeedLimit) },
                    reverseLimitKmh = maxSpeed?.let { edge?.getReverse(it)?.let(::validSpeedLimit) },
                    forwardBearingDeg = edge?.forwardBearingAt(pointOnRoad),
                    edgeKey = edge?.let { RoadEdgeKey(graphGeneration, it.edge) }
                )
            }
        }.getOrNull()
    }

    override fun close() {
        runCatching { hopper?.close() }
        hopper = null
    }

    internal fun buildConfig(graphDirectory: File): GraphHopperConfig = GraphHopperConfig().apply {
        putObject(CONFIG_DATAACCESS, STORAGE_MMAP)
        putObject(CONFIG_GRAPH_LOCATION, graphDirectory.absolutePath)
        putObject(CONFIG_DATAREADER_FILE, "")
        putObject(CONFIG_IGNORED_HIGHWAYS, "")
        putObject(CONFIG_ENCODED_VALUES, ENCODED_VALUES)
        val stream = GraphHopperJvmAdapter::class.java.getResourceAsStream("/custom_model_moped.json")
        val customModel = checkNotNull(stream).use { Jackson.newObjectMapper().readValue(it, CustomModel::class.java) }
        setProfiles(
            listOf(
                Profile(PROFILE_MOPED_VN)
                    .setVehicle(BASE_VEHICLE)
                    .setWeighting(WEIGHTING_CUSTOM)
                    .setCustomModel(customModel)
            )
        )
        setCHProfiles(listOf(CHProfile(PROFILE_MOPED_VN)))
    }

    private class OfflineGraphHopper : GraphHopper() {
        override fun createWeightingFactory(): WeightingFactory = WeightingFactory { profile, _, _ ->
            require(profile.name == PROFILE_MOPED_VN)
            val model = checkNotNull(profile.customModel)
            val access = encodingManager.getBooleanEncodedValue(VehicleAccess.key(BASE_VEHICLE))
            val speed = encodingManager.getDecimalEncodedValue(VehicleSpeed.key(BASE_VEHICLE))
            val helper = MopedWeighting().apply { init(encodingManager, speed, null, emptyMap()) }
            val parameters = CustomWeighting.Parameters(
                helper::getSpeed,
                helper::getPriority,
                helper.maxSpeed,
                helper.maxPriority,
                model.distanceInfluence,
                model.headingPenalty ?: Parameters.Routing.DEFAULT_HEADING_PENALTY
            )
            CustomWeighting(access, speed, TurnCostProvider.NO_TURN_COST_PROVIDER, parameters)
        }
    }

    private fun resolveProfileName(engine: GraphHopper, requested: VehicleProfile): String {
        val available = engine.profiles.map { it.name }
        return when {
            requested.graphHopperProfile in available -> requested.graphHopperProfile
            PROFILE_MOPED_VN in available -> PROFILE_MOPED_VN
            else -> available.firstOrNull() ?: PROFILE_MOPED_VN
        }
    }

    companion object {
        const val PROFILE_MOPED_VN: String = "moped_vn"
        internal const val BASE_VEHICLE = "car"
        private const val WEIGHTING_CUSTOM = "custom"
        private const val STORAGE_MMAP = "MMAP"
        private const val CONFIG_DATAACCESS = "graph.dataaccess.default_type"
        private const val CONFIG_GRAPH_LOCATION = "graph.location"
        private const val CONFIG_DATAREADER_FILE = "datareader.file"
        private const val CONFIG_IGNORED_HIGHWAYS = "import.osm.ignored_highways"
        private const val CONFIG_ENCODED_VALUES = "graph.encoded_values"
        private const val ENCODED_VALUES = "road_class,road_environment,road_access,max_speed"
        private const val MIN_WAYPOINTS = 2
    }
}

private const val MAX_VALID_SPEED_KMH = 999.0

private fun validSpeedLimit(raw: Double): Int? = raw.takeIf {
    it.isFinite() && it > 0.0 && it < MAX_VALID_SPEED_KMH
}?.roundToInt()

private fun EdgeIteratorState.forwardBearingAt(point: GeoPoint): Double? {
    val geometry = fetchWayGeometry(FetchMode.ALL)
    val line = List(geometry.size()) { GeoPoint(geometry.getLat(it), geometry.getLon(it)) }
    val segment = MapGeometryUtils.projectPointOntoPolyline(point, line)?.segmentIndex ?: return null
    return if (segment < line.lastIndex) MapGeometryUtils.bearingDegrees(line[segment], line[segment + 1]) else null
}

private object GraphHopperPathMapper {
    private const val MS_PER_SECOND = 1000.0

    fun map(path: ResponsePath, engine: GraphHopper): CalculatedRoute {
        val pointList = path.points
        val polyline = List(pointList.size()) { idx ->
            GeoPoint(pointList.getLat(idx), pointList.getLon(idx))
        }
        val instructions = path.instructions ?: emptyList()
        val edgeMeta = extractEdgeMetaPerInstruction(path, engine)

        val steps = ArrayList<RouteStep>(instructions.size)
        val speeds = ArrayList<Int?>(instructions.size)
        val environments = ArrayList<RoadEnvironment>(instructions.size)
        var cursor = 0
        for ((idx, ins) in instructions.withIndex()) {
            val count = ins.points.size()
            val maxIdx = (polyline.size - 1).coerceAtLeast(0)
            val endIndex = (cursor + count - 1).coerceAtLeast(cursor).coerceAtMost(maxIdx)
            val meta = edgeMeta.getOrNull(idx)
            steps.add(
                RouteStep(
                    streetName = ins.name.orEmpty(),
                    distanceMeters = ins.distance,
                    durationSeconds = ins.time / MS_PER_SECOND,
                    startIndex = cursor,
                    endIndex = endIndex,
                    maxSpeedKmh = meta?.first,
                    maneuver = mapGraphHopperSign(ins.sign)
                )
            )
            speeds.add(meta?.first)
            environments.add(meta?.second ?: RoadEnvironment.ROAD)
            cursor = (cursor + count).coerceAtMost(maxIdx)
        }
        val bridgeSpans = extractBridgeSpans(path, steps, environments)
        val streetNameSpans = extractStreetNameSpans(path)
        val roadClasses = extractRoadClassByStep(path, steps)
        val bridgeSegments = BridgeSegmentExtractor.extract(
            polyline = polyline,
            steps = steps,
            bridgeSpans = bridgeSpans,
            streetNameSpans = streetNameSpans
        )
        return CalculatedRoute(
            polyline = polyline,
            steps = steps,
            distanceMeters = path.distance,
            durationSeconds = path.time / MS_PER_SECOND,
            maxSpeedBySegmentKmh = speeds,
            roadEnvironmentBySegment = environments,
            roadClassBySegment = roadClasses,
            bridgeSegments = bridgeSegments
        )
    }

    private fun extractBridgeSpans(
        path: ResponsePath,
        steps: List<RouteStep>,
        environments: List<RoadEnvironment>
    ): List<Pair<Int, Int>> {
        val details = runCatching { path.pathDetails[GhRoadEnvironment.KEY] }.getOrNull().orEmpty()
        val fromDetails = details.mapNotNull { detail ->
            val raw = detail.value
            val isBridge = raw == GhRoadEnvironment.BRIDGE ||
                raw?.toString().equals(GhRoadEnvironment.BRIDGE.toString(), ignoreCase = true)
            if (isBridge && detail.last > detail.first) detail.first to detail.last else null
        }
        if (fromDetails.isNotEmpty()) return fromDetails
        return steps.mapIndexedNotNull { index, step ->
            if (environments.getOrNull(index) == RoadEnvironment.BRIDGE && step.endIndex > step.startIndex) {
                step.startIndex to step.endIndex
            } else {
                null
            }
        }
    }

    private fun extractStreetNameSpans(path: ResponsePath): List<Triple<Int, Int, String>> {
        val details = runCatching { path.pathDetails[Parameters.Details.STREET_NAME] }.getOrNull().orEmpty()
        return details.mapNotNull { detail ->
            val label = detail.value?.toString()?.trim().orEmpty()
            if (label.isNotBlank() && detail.last > detail.first) {
                Triple(detail.first, detail.last, label)
            } else {
                null
            }
        }
    }

    private fun extractRoadClassByStep(path: ResponsePath, steps: List<RouteStep>): List<RoadClassKind> {
        val details = runCatching { path.pathDetails[GhRoadClass.KEY] }.getOrNull().orEmpty()
        if (details.isEmpty()) return List(steps.size) { RoadClassKind.OTHER }
        return steps.map { step ->
            val matched = details.firstOrNull { detail ->
                detail.last > step.startIndex && detail.first <= step.endIndex
            }?.value?.toString()?.lowercase().orEmpty()
            mapRoadClass(matched)
        }
    }

    private fun mapRoadClass(raw: String): RoadClassKind = when (raw) {
        "motorway" -> RoadClassKind.MOTORWAY
        "trunk" -> RoadClassKind.TRUNK
        "primary" -> RoadClassKind.PRIMARY
        "secondary" -> RoadClassKind.SECONDARY
        "tertiary" -> RoadClassKind.TERTIARY
        "residential", "unclassified", "living_street" -> RoadClassKind.RESIDENTIAL
        "service" -> RoadClassKind.SERVICE
        else -> RoadClassKind.OTHER
    }

    private fun extractEdgeMetaPerInstruction(
        path: ResponsePath,
        engine: GraphHopper
    ): List<Pair<Int?, RoadEnvironment>> {
        val instructions = path.instructions.orEmpty()
        val locationIndex = engine.locationIndex
        val vehicleAccess = runCatching {
            engine.encodingManager.getBooleanEncodedValue(VehicleAccess.key(GraphHopperJvmAdapter.BASE_VEHICLE))
        }.getOrNull()
        if (instructions.isEmpty() || locationIndex == null || vehicleAccess == null) {
            return List(instructions.size) { Pair(null, RoadEnvironment.ROAD) }
        }
        val maxSpeedEnc = runCatching { engine.encodingManager.getDecimalEncodedValue(MaxSpeed.KEY) }.getOrNull()
        val roadEnvEnc = runCatching {
            engine.encodingManager.getEnumEncodedValue(GhRoadEnvironment.KEY, GhRoadEnvironment::class.java)
        }.getOrNull()
        val edgeFilter = AccessFilter.allEdges(vehicleAccess)

        return instructions.mapIndexed { index, ins ->
            if (ins.points.size() == 0) {
                Pair(null, RoadEnvironment.ROAD)
            } else {
                val snap = runCatching {
                    locationIndex.findClosest(ins.points.getLat(0), ins.points.getLon(0), edgeFilter)
                }.getOrNull()
                if (snap == null || !snap.isValid) {
                    Pair(null, RoadEnvironment.ROAD)
                } else {
                    val edge = snap.closestEdge
                    val speedKmh = maxSpeedEnc?.let { enc ->
                        instructionSpeedLimit(edge, enc, ins, instructions.getOrNull(index + 1))
                    }
                    val env = roadEnvEnc?.let { enc -> mapRoadEnvironment(edge.get(enc)) } ?: RoadEnvironment.ROAD
                    Pair(speedKmh, env)
                }
            }
        }
    }

    private fun instructionSpeedLimit(
        edge: EdgeIteratorState,
        encodedSpeed: DecimalEncodedValue,
        instruction: Instruction,
        following: Instruction?
    ): Int? {
        val forward = validSpeedLimit(edge.get(encodedSpeed))
        val reverse = validSpeedLimit(edge.getReverse(encodedSpeed))
        if (forward == null || reverse == null || forward == reverse) return forward ?: reverse
        val points = instruction.points
        val start = GeoPoint(points.getLat(0), points.getLon(0))
        val next = if (points.size() > 1) {
            GeoPoint(points.getLat(1), points.getLon(1))
        } else {
            following?.points?.takeIf { it.size() > 0 }?.let { GeoPoint(it.getLat(0), it.getLon(0)) }
        }
        val heading = next?.takeUnless { it == start }?.let { MapGeometryUtils.bearingDegrees(start, it) }
        return SnappedRoadPoint(
            snappedPoint = start,
            distanceMeters = 0.0,
            forwardLimitKmh = forward,
            reverseLimitKmh = reverse,
            forwardBearingDeg = edge.forwardBearingAt(start)
        ).speedLimitForHeading(heading)
    }

    private fun mapRoadEnvironment(ghEnv: GhRoadEnvironment?): RoadEnvironment = when (ghEnv) {
        GhRoadEnvironment.TUNNEL -> RoadEnvironment.TUNNEL
        GhRoadEnvironment.BRIDGE -> RoadEnvironment.BRIDGE
        GhRoadEnvironment.FERRY -> RoadEnvironment.FERRY
        else -> RoadEnvironment.ROAD
    }
}

internal fun mapGraphHopperSign(sign: Int): TurnManeuver = when (sign) {
    Instruction.TURN_SHARP_LEFT -> TurnManeuver.SHARP_LEFT
    Instruction.TURN_LEFT -> TurnManeuver.TURN_LEFT
    Instruction.TURN_SLIGHT_LEFT -> TurnManeuver.SLIGHT_LEFT
    Instruction.TURN_SLIGHT_RIGHT -> TurnManeuver.SLIGHT_RIGHT
    Instruction.TURN_RIGHT -> TurnManeuver.TURN_RIGHT
    Instruction.TURN_SHARP_RIGHT -> TurnManeuver.SHARP_RIGHT
    Instruction.U_TURN_LEFT -> TurnManeuver.U_TURN_LEFT
    Instruction.U_TURN_RIGHT, Instruction.U_TURN_UNKNOWN -> TurnManeuver.U_TURN_RIGHT
    Instruction.USE_ROUNDABOUT, Instruction.LEAVE_ROUNDABOUT -> TurnManeuver.ROUNDABOUT
    Instruction.KEEP_LEFT -> TurnManeuver.KEEP_LEFT
    Instruction.KEEP_RIGHT -> TurnManeuver.KEEP_RIGHT
    Instruction.FINISH, Instruction.REACHED_VIA -> TurnManeuver.ARRIVE
    else -> TurnManeuver.STRAIGHT
}
