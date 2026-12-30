package com.smap.core.data.province

import com.smap.core.data.util.NANOS_PER_MILLISECOND
import com.smap.core.data.util.logSMapPerf
import com.smap.core.domain.geometry.MapGeometryUtils
import com.smap.core.domain.model.GeoPoint
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoutingErrorCode
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.SnappedRoadPoint
import com.smap.core.routing.VehicleProfile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SegmentPolylineResult(
    val points: List<GeoPoint>,
    val isDirectFallback: Boolean
)

/**
 * Coordinates lazy GraphHopper `.ghz` graph loading across installed 34-province packs
 * (with automatic fallback to the national `vietnam.ghz` pack) and delegates routing/snap queries
 * to the shared [OfflineRoutingEngine].
 */
class MultiProvinceRoutingManager(
    private val layout: ProvinceStorageLayout,
    val routingEngine: OfflineRoutingEngine
) {
    private val loadMutex = Mutex()

    @Volatile
    var loadedProvinceCode: String? = null
        private set

    fun isGraphReady(): Boolean = routingEngine.isInitialized()

    suspend fun loadProvinceGraph(provinceCode: String): Boolean = loadMutex.withLock {
        val normalized = provinceCode.trim().uppercase()
        if (routingEngine.isInitialized() && loadedProvinceCode == normalized) {
            return@withLock true
        }
        val graphFile = layout.graphFile(normalized)
        if (!graphFile.exists()) {
            return@withLock false
        }
        initializeFromFile(graphFile, normalized)
    }

    /**
     * Ensures a GraphHopper graph is loaded in [routingEngine].
     * Priority: [preferredProvinceCode] -> first installed province with `graph.ghz` -> national `vietnam.ghz`.
     */
    suspend fun ensureGraphLoaded(
        preferredProvinceCode: String? = null,
        caller: String = "direct"
    ): Boolean {
        val startNs = System.nanoTime()
        var cacheHit = false
        val ok = loadMutex.withLock {
            val normalizedPref = preferredProvinceCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            if (routingEngine.isInitialized() && (normalizedPref == null || loadedProvinceCode == normalizedPref)) {
                cacheHit = true
                return@withLock true
            }

            val candidate = findGraphCandidate(normalizedPref) ?: return@withLock false
            initializeFromFile(candidate.second, candidate.first)
        }
        val elapsedMs = (System.nanoTime() - startNs) / NANOS_PER_MILLISECOND
        if (!cacheHit || elapsedMs >= SLOW_LOCK_WAIT_MS) {
            logSMapPerf {
                "ensureGraphLoaded caller=$caller pref=${preferredProvinceCode ?: "auto"} " +
                    "loaded=${loadedProvinceCode ?: "none"} hit=$cacheHit ok=$ok ms=$elapsedMs"
            }
        }
        return ok
    }

    suspend fun calculateRoute(
        waypoints: List<GeoPoint>,
        profile: VehicleProfile = VehicleProfile.MOTORCYCLE,
        includeAlternatives: Boolean = true,
        preferredProvinceCode: String? = null
    ): RoutingOutcome {
        if (!ensureGraphLoaded(preferredProvinceCode, caller = "calculateRoute(alt=$includeAlternatives)")) {
            return RoutingOutcome.Failure(
                code = RoutingErrorCode.NOT_INITIALIZED,
                detail = "No offline routing graph (.ghz) installed"
            )
        }
        val startNs = System.nanoTime()
        val outcome = routingEngine.calculateRoute(waypoints, profile, includeAlternatives)
        val elapsedMs = (System.nanoTime() - startNs) / NANOS_PER_MILLISECOND
        logSMapPerf {
            "route(alt=$includeAlternatives) province=${loadedProvinceCode ?: "none"} " +
                "waypoints=${waypoints.size} ok=${outcome is RoutingOutcome.Success} ms=$elapsedMs"
        }
        return outcome
    }

    suspend fun snapToRoad(
        point: GeoPoint,
        preferredProvinceCode: String? = null
    ): SnappedRoadPoint? {
        if (!ensureGraphLoaded(preferredProvinceCode, caller = "snapToRoad")) return null
        return routingEngine.snapToRoad(point)
    }

    suspend fun snapToRoadIfLoaded(
        point: GeoPoint,
        preferredProvinceCode: String? = null
    ): SnappedRoadPoint? {
        val normalizedPref = preferredProvinceCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val loaded = loadedProvinceCode
        val provinceMatches = normalizedPref == null || loaded == normalizedPref || loaded == NATIONAL_GRAPH_CODE
        return if (loadMutex.isLocked || !routingEngine.isInitialized() || !provinceMatches) {
            null
        } else {
            routingEngine.trySnapToRoad(point)
        }
    }

    suspend fun resolveSegmentPolyline(
        start: GeoPoint,
        end: GeoPoint,
        preferredProvinceCode: String? = null
    ): SegmentPolylineResult = withContext(Dispatchers.IO) {
        val direct = listOf(start, end)
        val straightMeters = MapGeometryUtils.haversineMeters(start, end)
        if (straightMeters < MIN_SEGMENT_ROUTE_METERS) {
            SegmentPolylineResult(points = direct, isDirectFallback = false)
        } else {
            val outcome = calculateRoute(
                waypoints = direct,
                profile = VehicleProfile.MOTORCYCLE,
                includeAlternatives = false,
                preferredProvinceCode = preferredProvinceCode
            )
            val route = (outcome as? RoutingOutcome.Success)?.primary
            val maxAllowedMeters = maxOf(straightMeters * SEGMENT_UTURN_RATIO, SEGMENT_UTURN_MIN_METERS)
            if (route != null && route.polyline.size >= 2 && route.distanceMeters <= maxAllowedMeters) {
                SegmentPolylineResult(points = route.polyline, isDirectFallback = false)
            } else {
                SegmentPolylineResult(points = direct, isDirectFallback = true)
            }
        }
    }

    fun dispose() {
        loadedProvinceCode = null
        routingEngine.dispose()
    }

    private fun findGraphCandidate(preferredProvinceCode: String?): Pair<String, File>? {
        val preferred = preferredProvinceCode
            ?.let { code -> layout.graphFile(code).takeIf { it.exists() }?.let { code to it } }
        val installed = layout.listInstalledProvinceCodes()
            .sorted()
            .firstNotNullOfOrNull { code -> layout.graphFile(code).takeIf { it.exists() }?.let { code to it } }
        val national = layout.nationalGraphFile()
            .takeIf { it.exists() }
            ?.let { NATIONAL_GRAPH_CODE to it }
        return preferred ?: installed ?: national
    }

    private suspend fun initializeFromFile(graphFile: File, code: String): Boolean {
        val ok = runCatching { routingEngine.initialize(graphFile) }.getOrDefault(false)
        if (ok) {
            loadedProvinceCode = code
        }
        return ok
    }

    companion object {
        const val NATIONAL_GRAPH_CODE: String = "NATIONAL"
        private const val SLOW_LOCK_WAIT_MS: Long = 5L
        private const val MIN_SEGMENT_ROUTE_METERS = 5.0
        private const val SEGMENT_UTURN_RATIO = 2.5
        private const val SEGMENT_UTURN_MIN_METERS = 300.0
    }
}
