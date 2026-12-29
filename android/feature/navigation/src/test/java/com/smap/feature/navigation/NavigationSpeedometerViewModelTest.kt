package com.smap.feature.navigation

import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.location.VoiceAlertPriority
import com.smap.core.location.VoiceAlertSpeaker
import com.smap.core.navigation.NavigationState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NavigationSpeedometerViewModelTest {
    private val speedLimitDao = InMemorySpeedLimitContributionDao()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun savesSelectedLimitWithUserManualSourceAndRoadHeading() = runTest {
        val viewModel = NavigationSpeedometerViewModel(speedLimitDao, FakeVoiceAlertSpeaker())
        val point = GeoPoint(TEST_LATITUDE, TEST_LONGITUDE)

        viewModel.saveManualLimit(TEST_LIMIT_KMH, point, TEST_HEADING_DEGREES)

        val saved = speedLimitDao.getAll().single()
        assertEquals(TEST_LIMIT_KMH, saved.speedLimitKmh)
        assertEquals("user_manual", saved.source)
        assertEquals(point.lat, saved.lat, ZERO_TOLERANCE)
        assertEquals(point.lon, saved.lon, ZERO_TOLERANCE)
        assertEquals(TEST_HEADING_DEGREES, saved.headingDeg!!, ZERO_TOLERANCE)
        assertEquals(TEST_LIMIT_KMH, viewModel.uiState.value.lastSavedLimitKmh)
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun rejectsUnsupportedLimitAndMissingPosition() = runTest {
        val viewModel = NavigationSpeedometerViewModel(speedLimitDao, FakeVoiceAlertSpeaker())

        val point = GeoPoint(TEST_LATITUDE, TEST_LONGITUDE)
        viewModel.saveManualLimit(UNSUPPORTED_LIMIT_KMH, point, TEST_HEADING_DEGREES)
        viewModel.saveManualLimit(TEST_LIMIT_KMH, null, TEST_HEADING_DEGREES)

        assertTrue(speedLimitDao.getAll().isEmpty())
        assertTrue(viewModel.uiState.value.saveFailed)
    }

    @Test
    fun savesPersonalLimitWithoutHeading() = runTest {
        val viewModel = NavigationSpeedometerViewModel(speedLimitDao, FakeVoiceAlertSpeaker()).apply {
            activeProvinceId = "vn-sg"
            activeBaseDataVersion = "1.2.2"
        }
        viewModel.saveManualLimit(TEST_LIMIT_KMH, GeoPoint(TEST_LATITUDE, TEST_LONGITUDE), null)

        val saved = speedLimitDao.getAll().single()
        assertEquals(TEST_LIMIT_KMH, saved.speedLimitKmh)
        assertEquals(null, saved.headingDeg)
        assertEquals("vn-sg", saved.provinceId)
        assertEquals("1.2.2", saved.baseDataVersion)
        assertEquals("DRAFT", saved.lifecycleStatus)
        assertFalse(viewModel.uiState.value.saveFailed)
    }

    @Test
    fun effectiveLimitPrefersCurrentRoadLimit() {
        assertEquals(TEST_LIMIT_KMH, resolveEffectiveSpeedLimitKmh(TEST_LIMIT_KMH, MANUAL_LIMIT_KMH))
    }

    @Test
    fun effectiveLimitUsesSavedManualLimitForSignAndSpeedBand() {
        val effectiveLimit = resolveEffectiveSpeedLimitKmh(null, MANUAL_LIMIT_KMH)
        val stoppedState = NavigationState(activeSpeedLimitKmh = effectiveLimit)

        assertEquals(MANUAL_LIMIT_KMH, effectiveLimit)
        assertEquals(0.0, stoppedState.currentSpeedKmh, ZERO_TOLERANCE)
        assertEquals(SpeedBand.BELOW, speedBand(stoppedState))
        assertEquals(SpeedBand.OVER, speedBand(stoppedState.copy(currentSpeedKmh = TEST_LIMIT_KMH.toDouble())))
    }

    @Test
    fun effectiveLimitIgnoresAbsentOrNonPositiveLimits() {
        val invalidLimits = listOf(null, 0, NEGATIVE_LIMIT_KMH)
        invalidLimits.forEach { roadLimit ->
            invalidLimits.forEach { savedLimit ->
                assertNull(resolveEffectiveSpeedLimitKmh(roadLimit, savedLimit))
            }
            assertEquals(MANUAL_LIMIT_KMH, resolveEffectiveSpeedLimitKmh(roadLimit, MANUAL_LIMIT_KMH))
            assertEquals(TEST_LIMIT_KMH, resolveEffectiveSpeedLimitKmh(TEST_LIMIT_KMH, roadLimit))
        }
    }

    @Test
    fun retainsSavedManualLimitAfterSubsequentRejectedSave() = runTest {
        val viewModel = NavigationSpeedometerViewModel(speedLimitDao, FakeVoiceAlertSpeaker())
        val point = GeoPoint(TEST_LATITUDE, TEST_LONGITUDE)
        viewModel.saveManualLimit(MANUAL_LIMIT_KMH, point, TEST_HEADING_DEGREES)

        assertEquals(MANUAL_LIMIT_KMH, viewModel.uiState.value.lastSavedLimitKmh)
        assertFalse(viewModel.uiState.value.isSaving)
        assertFalse(viewModel.uiState.value.saveFailed)

        viewModel.saveManualLimit(UNSUPPORTED_LIMIT_KMH, point, TEST_HEADING_DEGREES)

        assertEquals(MANUAL_LIMIT_KMH, viewModel.uiState.value.lastSavedLimitKmh)
        assertEquals(MANUAL_LIMIT_KMH, speedLimitDao.getAll().single().speedLimitKmh)
        assertTrue(viewModel.uiState.value.saveFailed)
    }

    private companion object {
        const val TEST_LATITUDE = 10.78
        const val TEST_LONGITUDE = 106.65
        const val TEST_LIMIT_KMH = 60
        const val MANUAL_LIMIT_KMH = 50
        const val NEGATIVE_LIMIT_KMH = -1
        const val TEST_HEADING_DEGREES = 90.0
        const val UNSUPPORTED_LIMIT_KMH = 55
        const val ZERO_TOLERANCE = 0.0
    }
}

private class InMemorySpeedLimitContributionDao : SpeedLimitContributionDao {
    private val entities = MutableStateFlow(emptyList<SpeedLimitContributionEntity>())

    override suspend fun upsert(item: SpeedLimitContributionEntity) {
        entities.value = entities.value.filterNot { it.clientId == item.clientId } + item
    }

    override suspend fun findById(clientId: String): SpeedLimitContributionEntity? = entities.value.firstOrNull {
        it.clientId == clientId
    }

    override suspend fun deleteById(clientId: String) {
        entities.value = entities.value.filterNot { it.clientId == clientId }
    }

    override fun observeAll(): Flow<List<SpeedLimitContributionEntity>> = entities

    override suspend fun getAll(): List<SpeedLimitContributionEntity> = entities.value

    override suspend fun getUnsynced(): List<SpeedLimitContributionEntity> = entities.value.filterNot { it.isSynced }

    override suspend fun getRequestedUnsynced(): List<SpeedLimitContributionEntity> = entities.value.filter {
        !it.isSynced && it.lifecycleStatus == "REQUESTED"
    }

    override suspend fun getByLifecycle(
        lifecycleStatus: String
    ): List<SpeedLimitContributionEntity> = entities.value.filter { it.lifecycleStatus == lifecycleStatus }

    override suspend fun markSynced(clientIds: List<String>) {
        entities.value = entities.value.map { row ->
            if (row.clientId in clientIds) row.copy(isSynced = true) else row
        }
    }
}

private class FakeVoiceAlertSpeaker : VoiceAlertSpeaker {
    override fun speak(message: String, priority: VoiceAlertPriority) = Unit

    override fun stop() = Unit

    override fun close() = Unit
}
