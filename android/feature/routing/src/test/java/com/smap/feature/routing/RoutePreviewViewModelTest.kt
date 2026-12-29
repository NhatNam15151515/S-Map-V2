package com.smap.feature.routing

import com.smap.core.data.province.MultiProvinceRoutingManager
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.domain.model.GeoPoint
import com.smap.core.routing.CalculatedRoute
import com.smap.core.routing.GraphHopperAdapter
import com.smap.core.routing.RoutingOutcome
import com.smap.core.routing.SnappedRoadPoint
import com.smap.core.routing.ThreadSafeRoutingEngine
import com.smap.core.routing.VehicleProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class RoutePreviewViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val adapter = TestAdapter()
    private val engine = ThreadSafeRoutingEngine { adapter }
    private lateinit var viewModel: RoutePreviewViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val layout = ProvinceStorageLayout(folder.root)
        viewModel = RoutePreviewViewModel(MultiProvinceRoutingManager(layout, engine))
        val graph = layout.nationalGraphFile()
        assertTrue(graph.mkdirs())
    }

    @After
    fun cleanup() {
        engine.dispose()
        Dispatchers.resetMain()
    }

    @Test
    fun previewIncludesAlternativesUsingMotorcycleProfile() = runTest {
        viewModel.requestRoute(ORIGIN, DESTINATION, DESTINATION_NAME, null)

        val motorcycleRoutes = viewModel.uiState.first { it.status == RoutePreviewStatus.READY }
        assertEquals(VehicleProfile.MOTORCYCLE, motorcycleRoutes.profile)
        assertEquals(ROUTE_OPTION_COUNT, motorcycleRoutes.alternatives.size)
        assertEquals(PRIMARY_DISTANCE_METERS, motorcycleRoutes.selectedRoute?.distanceMeters)

        viewModel.selectAlternative(ALTERNATIVE_INDEX)
        assertEquals(ALTERNATIVE_DISTANCE_METERS, viewModel.uiState.value.selectedRoute?.distanceMeters)

        assertEquals(listOf(VehicleProfile.MOTORCYCLE), adapter.requestedProfiles)
    }

    @Test
    fun exitingNavigationWithNewLocationRecomputesCurrentLocationRoute() = runTest {
        viewModel.requestRoute(ORIGIN, DESTINATION, DESTINATION_NAME, null)
        val before = viewModel.uiState.first { it.status == RoutePreviewStatus.READY }
        viewModel.hideForNavigation()

        viewModel.reopenPreview(latestLocation = VIA)

        val preview = viewModel.uiState.first { it.status == RoutePreviewStatus.READY }
        assertTrue(preview.visible)
        assertEquals(RoutePlace(VIA, isCurrentLocation = true), preview.originPlace)
        assertEquals(before.destinationPlace, preview.destinationPlace)
        assertEquals(listOf(VIA, DESTINATION), preview.selectedRoute?.polyline)
        assertTrue(preview.requestId > before.requestId)
        assertEquals(listOf(VehicleProfile.MOTORCYCLE, VehicleProfile.MOTORCYCLE), adapter.requestedProfiles)
    }

    @Test
    fun exitingNavigationKeepsCustomOriginAndSelectedAlternative() = runTest {
        val origin = RoutePlace(ORIGIN, name = "Home")
        viewModel.requestMultiStopRoute(
            MultiStopRouteRequest(origin, emptyList(), RoutePlace(DESTINATION, DESTINATION_NAME))
        )
        viewModel.uiState.first { it.status == RoutePreviewStatus.READY }
        viewModel.selectAlternative(ALTERNATIVE_INDEX)
        val before = viewModel.uiState.value
        viewModel.hideForNavigation()

        viewModel.reopenPreview(latestLocation = VIA)

        assertEquals(before, viewModel.uiState.value)
        assertEquals(listOf(VehicleProfile.MOTORCYCLE), adapter.requestedProfiles)
    }

    @Test
    fun missingOriginShowsLocalizedLocationStateWithoutCallingEngine() {
        viewModel.requestRoute(null, DESTINATION, DESTINATION_NAME, null)

        assertEquals(RoutePreviewStatus.ERROR, viewModel.uiState.value.status)
        assertEquals(R.string.route_preview_location_required, viewModel.uiState.value.errorMessage)
        assertTrue(viewModel.uiState.value.visible)
        assertNull(viewModel.uiState.value.selectedRoute)
        assertNotNull(viewModel.uiState.value.destination)
        assertTrue(adapter.requestedProfiles.isEmpty())
    }

    private inner class TestAdapter : GraphHopperAdapter {
        val requestedProfiles = mutableListOf<VehicleProfile>()

        override fun load(graphDirectory: java.io.File) = Unit

        override fun route(
            waypoints: List<GeoPoint>,
            profile: VehicleProfile,
            includeAlternatives: Boolean
        ): RoutingOutcome {
            assertTrue(includeAlternatives)
            requestedProfiles += profile
            val primary = CalculatedRoute(waypoints, emptyList(), PRIMARY_DISTANCE_METERS, PRIMARY_DURATION_SECONDS)
            val alternative = CalculatedRoute(
                listOf(ORIGIN, VIA, DESTINATION),
                emptyList(),
                ALTERNATIVE_DISTANCE_METERS,
                ALTERNATIVE_DURATION_SECONDS
            )
            return RoutingOutcome.Success(primary, listOf(alternative))
        }

        override fun snap(point: GeoPoint): SnappedRoadPoint? = null
        override fun close() = Unit
    }

    private companion object {
        const val DESTINATION_NAME = "Market"
        const val ROUTE_OPTION_COUNT = 2
        const val ALTERNATIVE_INDEX = 1
        const val PRIMARY_DISTANCE_METERS = 6_200.0
        const val ALTERNATIVE_DISTANCE_METERS = 7_400.0
        const val PRIMARY_DURATION_SECONDS = 900.0
        const val ALTERNATIVE_DURATION_SECONDS = 1_080.0
        val ORIGIN = GeoPoint(10.0, 106.0)
        val VIA = GeoPoint(10.02, 106.05)
        val DESTINATION = GeoPoint(10.05, 106.1)
    }
}
