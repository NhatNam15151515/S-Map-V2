package com.smap.core.routing

import com.smap.core.domain.model.GeoPoint
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface GraphHopperAdapter {
    fun load(graphDirectory: File)
    fun route(
        waypoints: List<GeoPoint>,
        profile: VehicleProfile,
        includeAlternatives: Boolean
    ): RoutingOutcome
    fun snap(point: GeoPoint): SnappedRoadPoint?
    fun close()
}

interface OfflineRoutingEngine {
    suspend fun initialize(graphDirectory: File): Boolean
    fun isInitialized(): Boolean
    suspend fun calculateRoute(
        waypoints: List<GeoPoint>,
        profile: VehicleProfile = VehicleProfile.MOTORCYCLE,
        includeAlternatives: Boolean = true
    ): RoutingOutcome
    suspend fun snapToRoad(point: GeoPoint): SnappedRoadPoint?
    suspend fun trySnapToRoad(point: GeoPoint): SnappedRoadPoint? = snapToRoad(point)
    fun dispose()
}

/**
 * Thread-safe offline GraphHopper routing facade running all graph I/O and pathfinding
 * on [Dispatchers.Default] / [Dispatchers.IO] with read-write locking.
 */
class ThreadSafeRoutingEngine(
    private val adapterFactory: () -> GraphHopperAdapter
) : OfflineRoutingEngine {
    private val rwLock = ReentrantReadWriteLock()

    @Volatile
    private var adapter: GraphHopperAdapter? = null

    @Volatile
    private var initialized: Boolean = false

    override suspend fun initialize(graphDirectory: File): Boolean = withContext(Dispatchers.IO) {
        rwLock.write {
            disposeInternal()
            val resolvedDir = resolveGraphDirectory(graphDirectory)
            if (resolvedDir == null || !resolvedDir.isDirectory) {
                false
            } else {
                val created = adapterFactory()
                created.load(resolvedDir)
                adapter = created
                initialized = true
                true
            }
        }
    }

    private fun resolveGraphDirectory(location: File): File? = when {
        location.isDirectory -> location
        location.isFile && location.name.endsWith(GhzArchiveExtractor.GHZ_EXTENSION, ignoreCase = true) -> {
            val targetDir = GhzArchiveExtractor.defaultExtractDirFor(location)
            GhzArchiveExtractor.extractIfNeeded(location, targetDir, overwrite = false)
        }
        else -> null
    }

    override fun isInitialized(): Boolean = initialized && adapter != null

    override suspend fun calculateRoute(
        waypoints: List<GeoPoint>,
        profile: VehicleProfile,
        includeAlternatives: Boolean
    ): RoutingOutcome = withContext(Dispatchers.Default) {
        if (waypoints.size < 2) {
            return@withContext RoutingOutcome.Failure(RoutingErrorCode.INVALID_WAYPOINTS)
        }
        rwLock.read {
            val current = adapter
            if (!initialized || current == null) {
                RoutingOutcome.Failure(RoutingErrorCode.NOT_INITIALIZED)
            } else {
                current.route(waypoints, profile, includeAlternatives)
            }
        }
    }

    override suspend fun snapToRoad(point: GeoPoint): SnappedRoadPoint? = withContext(Dispatchers.Default) {
        rwLock.read {
            val current = adapter
            if (!initialized || current == null) null else current.snap(point)
        }
    }

    override suspend fun trySnapToRoad(point: GeoPoint): SnappedRoadPoint? = withContext(Dispatchers.Default) {
        val readLock = rwLock.readLock()
        if (!readLock.tryLock()) {
            null
        } else {
            try {
                val current = adapter
                if (!initialized || current == null) null else current.snap(point)
            } finally {
                readLock.unlock()
            }
        }
    }

    override fun dispose() {
        rwLock.write {
            disposeInternal()
        }
    }

    private fun disposeInternal() {
        initialized = false
        adapter?.close()
        adapter = null
    }
}
