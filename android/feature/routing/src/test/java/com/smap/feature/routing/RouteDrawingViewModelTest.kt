package com.smap.feature.routing

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.smap.core.data.province.MultiProvinceRoutingManager
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.database.db.SMapDatabase
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiItem
import com.smap.core.location.LiveNavigationRunner
import com.smap.core.location.LocationSource
import com.smap.core.location.SimulatedLocationSource
import com.smap.core.navigation.GpsTick
import com.smap.core.navigation.NavigationSessionController
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.GraphHopperAdapter
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.SnappedRoadPoint
import com.smap.core.routing.ThreadSafeRoutingEngine
import com.smap.core.routing.VehicleProfile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class RouteDrawingViewModelTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: SMapDatabase
    private val points = List(MAX_TEST_POINTS) { GeoPoint(it.toDouble(), 1.0) }

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = SMapDatabase.create(context)
    }

    @After
    fun cleanup() {
        db.close()
        Dispatchers.resetMain()
    }

    private val engine = ThreadSafeRoutingEngine { TestAdapter() }
    private val gpsTicks = MutableSharedFlow<GpsTick>(replay = 1, extraBufferCapacity = 4)
    private val locationSource = object : LocationSource {
        override val ticks: Flow<GpsTick> = kotlinx.coroutines.flow.emptyFlow()
    }
    private val simulatedSource = object : SimulatedLocationSource {
        override val ticks: Flow<GpsTick> = gpsTicks
        override fun attachRoute(polyline: List<GeoPoint>) = Unit
    }
    private val runner = LiveNavigationRunner(NavigationSessionController(engine), locationSource, simulatedSource)

    private fun model() = RouteDrawingViewModel(
        RouteStorage(db.customRouteDao()),
        MultiProvinceRoutingManager(ProvinceStorageLayout(context.filesDir), engine),
        runner,
        context
    )

    @Test
    fun missingGraphKeepsWaypointsButNeverInventsARoute() = runTest {
        val editor = model()
        editor.change(points)
        val state = editor.ui.first { !it.calculating }
        assertTrue(state.line.isEmpty())
        assertEquals(points, state.points)
        assertFalse(state.routable)
        assertTrue(state.isDraft)
    }

    @Test
    fun searchAppendsNamedStopAndKeepsAddressAfterReverseAndReload() = runTest {
        val editor = model()
        val stop = PoiItem("market", "Market", "market", points[1], address = "12 Main Street")
        editor.append(points.first())
        editor.addPlace(stop)
        editor.addPlace(stop)
        assertEquals(points.take(2), editor.ui.value.points)
        assertEquals(stop.point, editor.ui.value.focus)
        editor.change(editor.ui.value.points.reversed())
        editor.ui.first { !it.calculating }
        editor.save("Market trip")
        editor.ui.first { !it.busy }
        val saved = editor.saved.first().single()
        assertEquals(stop.point, saved.points.first())
        assertEquals("Market\n12 Main Street", saved.labels[stop.point])
        editor.change(saved.points.drop(1))
        assertFalse(editor.ui.value.labels.containsKey(stop.point))
    }

    @Test
    fun saveReopenReorderAndDelete() = runTest {
        val editor = model()
        editor.change(listOf(points.first()))
        points.forEach(editor::append)
        assertEquals(points, editor.ui.value.points)
        editor.ui.first { !it.calculating }
        editor.save(" A ")
        val original = editor.ui.first { !it.busy }.current!!
        db.close()
        db = SMapDatabase.create(context)
        val reopened = model()
        val stored = reopened.saved.first().single()
        assertEquals(original, stored)
        assertEquals("A", stored.name)
        val reversed = stored.points.reversed()
        reopened.change(reversed, stored)
        reopened.ui.first { !it.calculating }
        reopened.save("B")
        reopened.ui.first { !it.busy }
        val changed = reopened.saved.first().single()
        assertEquals(original.id, changed.id)
        assertEquals(points.reversed(), changed.points)
        reopened.delete(changed.id)
        reopened.ui.first { !it.busy }
        assertTrue(reopened.saved.first().isEmpty())
    }

    @Test
    fun reorderAndGuardUnsavedRoute() {
        val editor = model()
        val moved = points.movePoint(0, points.size)
        assertEquals(points.first(), moved.last())
        editor.change(moved)
        editor.requestExit()
        assertEquals(RoutePanel.EXIT, editor.ui.value.panel)
        editor.startNavigation()
        assertFalse(editor.ui.value.navigating)
        editor.exit()
        assertTrue(editor.ui.value.points.isEmpty())
    }

    @Test
    fun deniedLocationKeepsRouteOpenWithoutStartingGps() = runTest {
        shadowOf(context as Application).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(engine.initialize(context.filesDir))
        val editor = model()
        editor.change(points, start = true)
        val denied = editor.ui.first { it.message != null }
        assertEquals(R.string.route_permission, denied.message)
        assertTrue(denied.routable)
        assertFalse(runner.isRunning())
        editor.exit()
        engine.dispose()
    }

    @Test
    fun startSavedRouteThroughController() = runTest {
        shadowOf(context as Application).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val graph = ProvinceStorageLayout(context.filesDir).graphFile("HN")
        assertTrue(graph.mkdirs())
        val controller = runner.sessionController
        val storage = RouteStorage(db.customRouteDao())
        storage.save("A", points, null, null)
        val row = storage.routes.first().single()
        val editor = model()
        editor.simulatedLocation = true
        editor.provinceCode = "HN"
        editor.change(row.points, row, start = true)
        val started = editor.ui.first { it.navigating || it.message != null }
        assertTrue(started.navigating)
        assertTrue(runner.isRunning())
        assertEquals(points.reversed(), started.markers)
        assertEquals("Main Street", started.labels[points.first()])
        assertEquals(points, controller.state.value.activeRoute?.polyline)
        gpsTicks.tryEmit(GpsTick(points[1], TEST_SPEED_MPS, 0.0, TEST_ACCURACY_METERS, TEST_TIMESTAMP_MS))
        val moved = editor.ui.first { it.position == points[1] }
        assertEquals(points[1], moved.position)
        assertTrue(moved.bearing != null)
        editor.exit()
        assertFalse(runner.isRunning())
        assertEquals(null, controller.state.value.activeRoute)
        engine.dispose()
    }

    private inner class TestAdapter : GraphHopperAdapter {
        override fun load(graphDirectory: File) = Unit
        override fun close() = Unit
        override fun snap(point: GeoPoint) = SnappedRoadPoint(
            points.reversed()[points.indexOf(point)],
            1.0,
            "Main Street"
        )

        override fun route(
            waypoints: List<GeoPoint>,
            profile: VehicleProfile,
            includeAlternatives: Boolean
        ): RoutingOutcome {
            assertFalse(includeAlternatives)
            return RoutingOutcome.Success(CalculatedRoute(waypoints, emptyList(), 1.0, 1.0))
        }
    }

    private companion object {
        const val MAX_TEST_POINTS = 9
        const val TEST_SPEED_MPS = 10.0
        const val TEST_ACCURACY_METERS = 5.0
        const val TEST_TIMESTAMP_MS = 1_000L
    }
}
