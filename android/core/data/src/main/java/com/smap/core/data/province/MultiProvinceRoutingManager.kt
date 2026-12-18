package com.smap.core.data.province

import com.smap.core.domain.model.GeoPoint
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.RoutingErrorCode
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.SnappedRoadPoint
import com.smap.core.routing.VehicleProfile
import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    suspend fun ensureGraphLoaded(preferredProvinceCode: String? = null): Boolean = loadMutex.withLock {
        val normalizedPref = preferredProvinceCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (routingEngine.isInitialized() && (normalizedPref == null || loadedProvinceCode == normalizedPref)) {
            return@withLock true
        }

        val candidate = findGraphCandidate(normalizedPref) ?: return@withLock false
        initializeFromFile(candidate.second, candidate.first)
    }

    suspend fun calculateRoute(
        waypoints: List<GeoPoint>,
        profile: VehicleProfile = VehicleProfile.MOTORCYCLE,
        includeAlternatives: Boolean = true,
        preferredProvinceCode: String? = null
    ): RoutingOutcome {
        if (!ensureGraphLoaded(preferredProvinceCode)) {
            return RoutingOutcome.Failure(
                code = RoutingErrorCode.NOT_INITIALIZED,
                detail = "No offline routing graph (.ghz) installed"
            )
        }
        return routingEngine.calculateRoute(waypoints, profile, includeAlternatives)
    }

    suspend fun snapToRoad(
        point: GeoPoint,
        preferredProvinceCode: String? = null
    ): SnappedRoadPoint? {
        if (!ensureGraphLoaded(preferredProvinceCode)) return null
        return routingEngine.snapToRoad(point)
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
    }
}
