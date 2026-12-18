package com.smap.core.routing

import com.graphhopper.GHRequest
import com.graphhopper.GraphHopper
import com.graphhopper.GraphHopperConfig
import com.graphhopper.ResponsePath
import com.graphhopper.config.CHProfile
import com.graphhopper.config.Profile
import com.graphhopper.jackson.Jackson
import com.graphhopper.routing.ch.CHPreparationHandler
import com.graphhopper.routing.ev.MaxSpeed
import com.graphhopper.routing.ev.RoadEnvironment as GhRoadEnvironment
import com.graphhopper.routing.ev.VehicleAccess
import com.graphhopper.routing.ev.VehicleSpeed
import com.graphhopper.routing.util.AccessFilter
import com.graphhopper.routing.weighting.FastestWeighting
import com.graphhopper.routing.weighting.TurnCostProvider
import com.graphhopper.storage.CHConfig
import com.graphhopper.storage.RoutingCHGraph
import com.graphhopper.util.CustomModel
import com.graphhopper.util.Instruction
import com.graphhopper.util.Parameters
import com.graphhopper.util.shapes.GHPoint
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.model.TurnManeuver
import java.io.File
import kotlin.math.roundToInt

/**
 * Production GraphHopper 8.0 JVM/Android [GraphHopperAdapter] using Vietnam `moped_vn` CH profile.
 * Automatically falls back to Janino-free reflection loading on Android ART where Janino custom
 * model compilation is unavailable, reusing the precomputed CH shortcuts in the graph files.
 */
class GraphHopperJvmAdapter : GraphHopperAdapter {
    private var hopper: GraphHopper? = null

    override fun load(graphDirectory: File) {
        close()
        require(graphDirectory.isDirectory) {
            "GraphHopper directory does not exist: ${graphDirectory.absolutePath}"
        }
        val config = buildConfig(graphDirectory)
        val instance = GraphHopper().init(config)
        val loaded = loadWithAndroidReflectionFallback(instance)
        if (!loaded) {
            runCatching { instance.close() }
            error("GraphHopper failed to load graph at ${graphDirectory.absolutePath}")
        }
        hopper = instance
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
                SnappedRoadPoint(
                    snappedPoint = GeoPoint(snapped.lat, snapped.lon),
                    distanceMeters = snap.queryDistance,
                    streetName = snap.closestEdge?.name.orEmpty()
                )
            }
        }.getOrNull()
    }

    override fun close() {
        runCatching { hopper?.close() }
        hopper = null
    }

    private fun buildConfig(graphDirectory: File): GraphHopperConfig = GraphHopperConfig().apply {
        putObject(CONFIG_DATAACCESS, STORAGE_MMAP)
        putObject(CONFIG_GRAPH_LOCATION, graphDirectory.absolutePath)
        putObject(CONFIG_DATAREADER_FILE, "")
        putObject(CONFIG_IGNORED_HIGHWAYS, "")
        putObject(CONFIG_ENCODED_VALUES, ENCODED_VALUES)
        val customModel = Jackson.newObjectMapper().readValue(MOPED_VN_CUSTOM_MODEL_JSON, CustomModel::class.java)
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

    private fun loadWithAndroidReflectionFallback(instance: GraphHopper): Boolean = try {
        instance.load()
    } catch (e: IllegalArgumentException) {
        val msg = e.message.orEmpty()
        if (msg.contains(JANINO_CLASS_ERROR) || msg.contains(JANINO_COMPILE_ERROR)) {
            loadGraphViaReflection(instance)
        } else {
            runCatching { instance.close() }
            throw e
        }
    }

    private fun loadGraphViaReflection(instance: GraphHopper): Boolean = runCatching {
        GraphHopper::class.java.getDeclaredMethod("initLocationIndex").apply {
            isAccessible = true
            invoke(instance)
        }
        val baseGraph = checkNotNull(instance.baseGraph) { "GraphHopper baseGraph is null" }
        val encodingManager = instance.encodingManager
        val vehicleSpeed = encodingManager.getDecimalEncodedValue(VehicleSpeed.key(BASE_VEHICLE))
        val vehicleAccess = encodingManager.getBooleanEncodedValue(VehicleAccess.key(BASE_VEHICLE))
        val fastestWeighting = FastestWeighting(vehicleAccess, vehicleSpeed, TurnCostProvider.NO_TURN_COST_PROVIDER)
        val chConfig = CHConfig.nodeBased(PROFILE_MOPED_VN, fastestWeighting)

        val chHandlerField = GraphHopper::class.java.getDeclaredField("chPreparationHandler").apply {
            isAccessible = true
        }
        val chHandler = chHandlerField.get(instance) as CHPreparationHandler
        val existingChGraphs = chHandler.load(baseGraph.baseGraph, listOf(chConfig))
        val chGraphsMap = LinkedHashMap<String, RoutingCHGraph>(existingChGraphs)
        GraphHopper::class.java.getDeclaredField("chGraphs").apply {
            isAccessible = true
            set(instance, chGraphsMap)
        }

        val directory = baseGraph.directory
        runCatching { directory.javaClass.getMethod("loadMMap").invoke(directory) }
        GraphHopper::class.java.getDeclaredMethod("setFullyLoaded").apply {
            isAccessible = true
            invoke(instance)
        }
        true
    }.getOrDefault(false)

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
        private const val JANINO_CLASS_ERROR = "can't load this type of class file"
        private const val JANINO_COMPILE_ERROR = "Cannot compile expression"
        private const val MIN_WAYPOINTS = 2

        private val MOPED_VN_CUSTOM_MODEL_JSON = """
            {
              "priority": [
                {
                  "if": "road_class == MOTORWAY || road_class == STEPS || road_class == FOOTWAY || road_class == PEDESTRIAN || road_class == CYCLEWAY",
                  "multiply_by": 0.0
                },
                { "else_if": "road_class == TRUNK && max_speed > 60", "multiply_by": 0.0 },
                { "else_if": "road_class == TRUNK", "multiply_by": 0.35 },
                { "else_if": "road_class == PRIMARY", "multiply_by": 0.65 },
                { "else_if": "road_class == SECONDARY", "multiply_by": 0.85 },
                { "else_if": "road_class == TERTIARY || road_class == RESIDENTIAL", "multiply_by": 1.0 },
                { "else_if": "road_class == LIVING_STREET || road_class == SERVICE", "multiply_by": 0.95 },
                { "else_if": "road_class == UNCLASSIFIED", "multiply_by": 0.7 },
                { "else_if": "road_class == TRACK", "multiply_by": 0.35 },
                { "if": "road_access == PRIVATE || road_access == NO", "multiply_by": 0.0 },
                { "if": "road_access == DESTINATION || road_access == DELIVERY", "multiply_by": 0.1 },
                { "if": "road_environment == FERRY", "multiply_by": 0.0 },
                { "if": "road_environment == TUNNEL", "multiply_by": 0.2 }
              ],
              "speed": [
                { "if": "road_class == TRUNK", "limit_to": 40 },
                { "else_if": "road_class == PRIMARY", "limit_to": 45 },
                { "else_if": "road_class == SECONDARY", "limit_to": 42 },
                { "else_if": "road_class == TERTIARY", "limit_to": 38 },
                { "else_if": "road_class == RESIDENTIAL", "limit_to": 32 },
                { "else_if": "road_class == LIVING_STREET || road_class == SERVICE", "limit_to": 22 },
                { "else_if": "road_class == UNCLASSIFIED", "limit_to": 28 },
                { "else_if": "road_class == TRACK", "limit_to": 18 }
              ],
              "distance_influence": 40
            }
        """.trimIndent()
    }
}

private object GraphHopperPathMapper {
    private const val MS_PER_SECOND = 1000.0
    private const val MAX_VALID_SPEED_KMH = 999.0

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
        return CalculatedRoute(
            polyline = polyline,
            steps = steps,
            distanceMeters = path.distance,
            durationSeconds = path.time / MS_PER_SECOND,
            maxSpeedBySegmentKmh = speeds,
            roadEnvironmentBySegment = environments
        )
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

        return instructions.map { ins ->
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
                        val raw = edge.get(enc)
                        if (raw.isFinite() && raw > 0.0 && raw < MAX_VALID_SPEED_KMH) raw.roundToInt() else null
                    }
                    val env = roadEnvEnc?.let { enc -> mapRoadEnvironment(edge.get(enc)) } ?: RoadEnvironment.ROAD
                    Pair(speedKmh, env)
                }
            }
        }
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
