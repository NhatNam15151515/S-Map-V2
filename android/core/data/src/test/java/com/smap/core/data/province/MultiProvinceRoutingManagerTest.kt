@file:Suppress("MagicNumber")

package com.smap.core.data.province

import com.smap.core.domain.model.GeoPoint
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.GraphHopperAdapter
import com.smap.core.routing.RoutingErrorCode
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.SnappedRoadPoint
import com.smap.core.routing.ThreadSafeRoutingEngine
import com.smap.core.routing.VehicleProfile
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiProvinceRoutingManagerTest {
    @Test
    fun `ensureGraphLoaded discovers installed province ghz and caches loaded code`() = runTest {
        val tempRoot = Files.createTempDirectory("mp_routing_test").toFile()
        try {
            val layout = ProvinceStorageLayout(tempRoot)
            val hcmGraph = layout.graphFile("VN-SG")
            writeFakeGhz(hcmGraph)

            var loadCount = 0
            val engine = ThreadSafeRoutingEngine {
                object : GraphHopperAdapter {
                    override fun load(graphDirectory: File) {
                        loadCount++
                    }

                    override fun route(
                        waypoints: List<GeoPoint>,
                        profile: VehicleProfile,
                        includeAlternatives: Boolean
                    ): RoutingOutcome = RoutingOutcome.Success(
                        primary = CalculatedRoute(
                            polyline = waypoints,
                            steps = emptyList(),
                            distanceMeters = 500.0,
                            durationSeconds = 60.0
                        )
                    )

                    override fun snap(point: GeoPoint): SnappedRoadPoint = SnappedRoadPoint(point, 1.0, "Le Loi")

                    override fun close() = Unit
                }
            }

            val manager = MultiProvinceRoutingManager(layout, engine)
            assertFalse(manager.isGraphReady())

            val outcome = manager.calculateRoute(
                waypoints = listOf(GeoPoint(10.77, 106.70), GeoPoint(10.78, 106.71))
            )
            assertTrue(outcome is RoutingOutcome.Success)
            assertEquals("VN-SG", manager.loadedProvinceCode)
            assertEquals(1, loadCount)

            // Second route call reuses already loaded graph
            val second = manager.calculateRoute(
                waypoints = listOf(GeoPoint(10.77, 106.70), GeoPoint(10.78, 106.71))
            )
            assertTrue(second is RoutingOutcome.Success)
            assertEquals(1, loadCount)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `calculateRoute returns NOT_INITIALIZED when no graph pack is installed`() = runTest {
        val tempRoot = Files.createTempDirectory("mp_routing_empty").toFile()
        try {
            val layout = ProvinceStorageLayout(tempRoot)
            val engine = ThreadSafeRoutingEngine { error("Should not instantiate adapter when no graph exists") }
            val manager = MultiProvinceRoutingManager(layout, engine)

            val outcome = manager.calculateRoute(
                waypoints = listOf(GeoPoint(10.77, 106.70), GeoPoint(10.78, 106.71))
            )
            assertTrue(outcome is RoutingOutcome.Failure)
            assertEquals(RoutingErrorCode.NOT_INITIALIZED, (outcome as RoutingOutcome.Failure).code)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    private fun writeFakeGhz(target: File) {
        target.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(target)).use { zos ->
            zos.putNextEntry(ZipEntry("properties"))
            zos.write("graph.version=8".toByteArray())
            zos.closeEntry()
        }
    }
}
