@file:Suppress("MagicNumber")

package com.smap.core.routing

import com.graphhopper.util.Instruction
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.TurnManeuver
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GraphHopperJvmAdapterTest {
    @Test
    fun `GhzArchiveExtractor extracts valid ghz archive and skips re-extract when already present`() {
        val tempRoot = Files.createTempDirectory("ghz_test").toFile()
        try {
            val archive = File(tempRoot, "graph.ghz")
            ZipOutputStream(FileOutputStream(archive)).use { zos ->
                zos.putNextEntry(ZipEntry("properties"))
                zos.write("graph.version=8".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("nodes"))
                zos.write(byteArrayOf(1, 2, 3, 4))
                zos.closeEntry()
            }

            val targetDir = GhzArchiveExtractor.defaultExtractDirFor(archive)
            val extracted = GhzArchiveExtractor.extractIfNeeded(archive, targetDir)
            assertEquals(targetDir, extracted)
            assertTrue(GhzArchiveExtractor.isExtractedGraphDirectory(extracted))
            assertTrue(File(extracted, "nodes").isFile)

            // Overwrite sentinel in targetDir to verify second call skips re-extraction
            val sentinel = File(extracted, "sentinel.txt").apply { writeText("keep") }
            GhzArchiveExtractor.extractIfNeeded(archive, targetDir, overwrite = false)
            assertTrue(sentinel.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `GhzArchiveExtractor blocks zip-slip entries`() {
        val tempRoot = Files.createTempDirectory("ghz_slip_test").toFile()
        try {
            val archive = File(tempRoot, "evil.ghz")
            ZipOutputStream(FileOutputStream(archive)).use { zos ->
                zos.putNextEntry(ZipEntry("../outside.txt"))
                zos.write("malicious".toByteArray())
                zos.closeEntry()
            }

            val targetDir = File(tempRoot, "extracted")
            try {
                GhzArchiveExtractor.extractIfNeeded(archive, targetDir)
                fail("Expected SecurityException for zip-slip entry")
            } catch (_: SecurityException) {
                // expected
            }
            assertFalse(File(tempRoot, "outside.txt").exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `GraphHopperJvmAdapter returns NOT_INITIALIZED before load and handles missing directory`() {
        val adapter = GraphHopperJvmAdapter()
        val outcome = adapter.route(
            waypoints = listOf(GeoPoint(10.77, 106.70), GeoPoint(10.78, 106.71)),
            profile = VehicleProfile.MOTORCYCLE,
            includeAlternatives = true
        )
        assertTrue(outcome is RoutingOutcome.Failure)
        assertEquals(RoutingErrorCode.NOT_INITIALIZED, (outcome as RoutingOutcome.Failure).code)
        assertNull(adapter.snap(GeoPoint(10.77, 106.70)))

        val missingDir = File("non_existent_graph_dir_xyz")
        try {
            adapter.load(missingDir)
            fail("Expected IllegalArgumentException for missing directory")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `ThreadSafeRoutingEngine accepts ghz archive and passes extracted directory to adapter`() = runTest {
        val tempRoot = Files.createTempDirectory("engine_ghz_test").toFile()
        try {
            val archive = File(tempRoot, "graph.ghz")
            ZipOutputStream(FileOutputStream(archive)).use { zos ->
                zos.putNextEntry(ZipEntry("properties"))
                zos.write("graph.version=8".toByteArray())
                zos.closeEntry()
            }

            var loadedDir: File? = null
            val engine = ThreadSafeRoutingEngine {
                object : GraphHopperAdapter {
                    override fun load(graphDirectory: File) {
                        loadedDir = graphDirectory
                    }

                    override fun route(
                        waypoints: List<GeoPoint>,
                        profile: VehicleProfile,
                        includeAlternatives: Boolean
                    ): RoutingOutcome = RoutingOutcome.Failure(RoutingErrorCode.NO_ROUTE_FOUND)

                    override fun snap(point: GeoPoint): SnappedRoadPoint? = null

                    override fun close() = Unit
                }
            }

            val initialized = engine.initialize(archive)
            assertTrue(initialized)
            assertTrue(engine.isInitialized())
            assertTrue(loadedDir != null && File(loadedDir, "properties").isFile)
            engine.dispose()
            assertFalse(engine.isInitialized())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `mapGraphHopperSign maps all GraphHopper turn signs accurately`() {
        assertEquals(TurnManeuver.SHARP_LEFT, mapGraphHopperSign(Instruction.TURN_SHARP_LEFT))
        assertEquals(TurnManeuver.TURN_LEFT, mapGraphHopperSign(Instruction.TURN_LEFT))
        assertEquals(TurnManeuver.SLIGHT_LEFT, mapGraphHopperSign(Instruction.TURN_SLIGHT_LEFT))
        assertEquals(TurnManeuver.STRAIGHT, mapGraphHopperSign(Instruction.CONTINUE_ON_STREET))
        assertEquals(TurnManeuver.SLIGHT_RIGHT, mapGraphHopperSign(Instruction.TURN_SLIGHT_RIGHT))
        assertEquals(TurnManeuver.TURN_RIGHT, mapGraphHopperSign(Instruction.TURN_RIGHT))
        assertEquals(TurnManeuver.SHARP_RIGHT, mapGraphHopperSign(Instruction.TURN_SHARP_RIGHT))
        assertEquals(TurnManeuver.U_TURN_LEFT, mapGraphHopperSign(Instruction.U_TURN_LEFT))
        assertEquals(TurnManeuver.U_TURN_RIGHT, mapGraphHopperSign(Instruction.U_TURN_RIGHT))
        assertEquals(TurnManeuver.ROUNDABOUT, mapGraphHopperSign(Instruction.USE_ROUNDABOUT))
        assertEquals(TurnManeuver.KEEP_LEFT, mapGraphHopperSign(Instruction.KEEP_LEFT))
        assertEquals(TurnManeuver.KEEP_RIGHT, mapGraphHopperSign(Instruction.KEEP_RIGHT))
        assertEquals(TurnManeuver.ARRIVE, mapGraphHopperSign(Instruction.FINISH))
    }
}
