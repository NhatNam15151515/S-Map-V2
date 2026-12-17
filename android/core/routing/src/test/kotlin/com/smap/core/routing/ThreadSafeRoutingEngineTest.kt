@file:Suppress("MagicNumber")

package com.smap.core.routing

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ThreadSafeRoutingEngineTest {
    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    @Test
    fun returnsNotInitializedBeforeLoadAndRoutesAfterLoad() = runTest {
        val engine = ThreadSafeRoutingEngine { StubGraphHopperAdapter() }
        assertFalse(engine.isInitialized())

        val beforeInit = engine.calculateRoute(
            listOf(GeoPoint(10.77, 106.65), GeoPoint(10.78, 106.66))
        )
        assertTrue(beforeInit is RoutingOutcome.Failure)
        assertEquals(RoutingErrorCode.NOT_INITIALIZED, (beforeInit as RoutingOutcome.Failure).code)

        assertTrue(engine.initialize(tempFolder.root))
        assertTrue(engine.isInitialized())

        val afterInit = engine.calculateRoute(
            listOf(GeoPoint(10.77, 106.65), GeoPoint(10.78, 106.66)),
            profile = VehicleProfile.MOTORCYCLE
        )
        assertTrue(afterInit is RoutingOutcome.Success)
        val success = afterInit as RoutingOutcome.Success
        assertEquals(2, success.primary.polyline.size)
        assertEquals(1, success.alternatives.size)

        engine.dispose()
        assertFalse(engine.isInitialized())
    }
}

private class StubGraphHopperAdapter : GraphHopperAdapter {
    override fun load(graphDirectory: File) = Unit

    override fun route(
        waypoints: List<GeoPoint>,
        profile: VehicleProfile,
        includeAlternatives: Boolean
    ): RoutingOutcome {
        val primary = CalculatedRoute(
            polyline = waypoints,
            steps = listOf(RouteStep("Âu Cơ", 1200.0, 180.0, 0, waypoints.lastIndex, 50)),
            distanceMeters = 1200.0,
            durationSeconds = 180.0
        )
        val alts = if (includeAlternatives) listOf(primary.copy(distanceMeters = 1400.0)) else emptyList()
        return RoutingOutcome.Success(primary, alts)
    }

    override fun snap(point: GeoPoint): SnappedRoadPoint = SnappedRoadPoint(point, 1.5, "Âu Cơ")
    override fun close() = Unit
}
