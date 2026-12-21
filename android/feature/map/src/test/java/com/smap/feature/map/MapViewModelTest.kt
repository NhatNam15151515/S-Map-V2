package com.smap.feature.map

import com.smap.core.domain.model.GeoPoint
import com.smap.core.location.LocationSource
import com.smap.core.navigation.GpsTick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Test

class MapViewModelTest {
    @Test
    fun recenterUsesStreetZoomAndPreservesCloserZoom() {
        assertEquals(STREET, followZoom(COUNTRY), 0.0)
        assertEquals(CLOSE_UP, followZoom(CLOSE_UP), 0.0)
    }

    @Test
    fun browseZoomPreservesExistingCityZoomAndDefaultsWhenTooFarOut() {
        assertEquals(CITY_ZOOM, browseZoom(CITY_ZOOM), 0.0)
        assertEquals(HOME_DEFAULT, browseZoom(COUNTRY), 0.0)
    }

    @Test
    fun saveCameraUpdatesInMemoryCacheImmediately() {
        val viewModel = MapViewModel(FakeLocationSource())
        val cached = SavedCameraState(GeoPoint(TEST_LATITUDE, TEST_LONGITUDE), zoom = CITY_ZOOM, bearing = 12.0)

        viewModel.saveCamera(cached)

        assertEquals(cached, viewModel.uiState.value.savedCamera)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `location updates populate map location and heading`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val source = FakeLocationSource()
            val viewModel = MapViewModel(source)
            viewModel.startLocationUpdates()
            runCurrent()

            val point = GeoPoint(lat = TEST_LATITUDE, lon = TEST_LONGITUDE)
            source.emit(
                GpsTick(
                    point,
                    speedMps = TEST_SPEED_MPS,
                    bearingDeg = TEST_HEADING_DEGREES,
                    accuracyMeters = TEST_ACCURACY_METERS,
                    timestampMs = TEST_TIMESTAMP_MS
                )
            )
            runCurrent()

            assertEquals(point, viewModel.uiState.value.location)
            assertEquals(TEST_HEADING_DEGREES, viewModel.uiState.value.headingDegrees)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class FakeLocationSource : LocationSource {
        private val mutableTicks = MutableSharedFlow<GpsTick>(extraBufferCapacity = 1)
        override val ticks: Flow<GpsTick> = mutableTicks

        suspend fun emit(tick: GpsTick) {
            mutableTicks.emit(tick)
        }
    }

    private companion object {
        const val COUNTRY = 5.6
        const val CITY_ZOOM = 12.5
        const val HOME_DEFAULT = 14.0
        const val STREET = 16.0
        const val CLOSE_UP = 18.0
        const val TEST_LATITUDE = 10.0
        const val TEST_LONGITUDE = 106.0
        const val TEST_SPEED_MPS = 2.0
        const val TEST_HEADING_DEGREES = 45.0
        const val TEST_ACCURACY_METERS = 5.0
        const val TEST_TIMESTAMP_MS = 100L
    }
}
