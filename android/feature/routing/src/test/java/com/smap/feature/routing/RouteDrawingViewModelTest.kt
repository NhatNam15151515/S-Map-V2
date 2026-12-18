package com.smap.feature.routing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.smap.core.database.db.SMapDatabase
import com.smap.core.domain.model.GeoPoint
import com.smap.core.navigation.NavigationSessionController
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.GraphHopperAdapter
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.ThreadSafeRoutingEngine
import com.smap.core.routing.VehicleProfile
import java.io.File
import java.util.Optional
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

    private fun model() = RouteDrawingViewModel(
        RouteStorage(db.customRouteDao()),
        Optional.empty(),
        Optional.empty()
    )

    @Test
    fun saveReopenReorderAndDelete() = runTest {
        val editor = model()
        editor.begin(points.first())
        points.forEach(editor::append)
        assertEquals(points, editor.ui.value.points)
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
    fun startSavedRouteThroughController() = runTest {
        val engine = ThreadSafeRoutingEngine { TestAdapter() }
        assertTrue(engine.initialize(context.filesDir))
        val controller = NavigationSessionController(engine)
        val storage = RouteStorage(db.customRouteDao())
        storage.save("A", points, null, null)
        val row = storage.routes.first().single()
        val editor = RouteDrawingViewModel(storage, Optional.of(engine), Optional.of(controller))
        editor.change(row.points, row, start = true)
        val started = editor.ui.first { it.navigating || it.message != null }
        assertTrue(started.navigating)
        assertEquals(points, controller.state.value.activeRoute?.polyline)
        editor.exit()
        assertEquals(null, controller.state.value.activeRoute)
        engine.dispose()
    }

    private class TestAdapter : GraphHopperAdapter {
        override fun load(graphDirectory: File) = Unit
        override fun close() = Unit
        override fun snap(point: GeoPoint) = null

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
    }
}
