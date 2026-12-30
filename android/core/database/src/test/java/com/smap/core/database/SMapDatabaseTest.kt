@file:Suppress("MagicNumber")

package com.smap.core.database

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.smap.core.database.datastore.AppThemeMode
import com.smap.core.database.datastore.UserPreferencesDataStore
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.db.SMapDatabase
import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.RecentSearchEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.database.entity.TripEntity
import com.smap.core.domain.poi.ContributionTimelineCodec
import com.smap.core.domain.poi.ContributionTimelineEvent
import com.smap.core.domain.poi.ContributionTimelineEventType
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SMapDatabaseTest {
    private lateinit var db: SMapDatabase
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = SMapDatabase.createInMemory(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun tripDaoUpsertAndMarkSynced() = runTest {
        val dao = db.tripDao()
        dao.upsert(
            TripEntity(
                clientId = "trip-1",
                startTimeMs = 1_000L,
                endTimeMs = 2_000L,
                distanceMeters = 3600.0,
                durationSeconds = 300L,
                averageSpeedKmh = 25.0,
                maxSpeedKmh = 42.0,
                originName = "Hồng Lạc",
                destinationName = "Độc Lập",
                legsJson = "[]"
            )
        )
        assertEquals(1, dao.getUnsynced().size)
        dao.markSynced(listOf("trip-1"))
        assertTrue(dao.getUnsynced().isEmpty())
        assertEquals(1, dao.observeAll().first().size)
    }

    @Test
    fun favoriteRecentAndCustomRouteDaosWorkEndToEnd() = runTest {
        db.favoriteDao().upsert(
            FavoritePlaceEntity("node/1", "Nhà", "123 Âu Cơ", "home", 10.78, 106.64, 100L)
        )
        assertEquals(1, db.favoriteDao().observeAll().first().size)
        db.favoriteDao().deleteByKey("node/1")
        assertTrue(db.favoriteDao().observeAll().first().isEmpty())

        db.recentSearchDao().upsert(
            RecentSearchEntity("au-co", "Âu Cơ", null, 10.78, 106.64, 200L)
        )
        assertEquals(1, db.recentSearchDao().observeRecent(10).first().size)
        db.recentSearchDao().clearAll()
        assertTrue(db.recentSearchDao().observeRecent(10).first().isEmpty())

        db.customRouteDao().upsert(
            CustomRouteEntity("rt-1", "Đi làm", "[]", 5200.0, 600L, 100L, 100L)
        )
        assertEquals(1, db.customRouteDao().observeAll().first().size)
        db.customRouteDao().markSynced(listOf("rt-1"))
        assertTrue(db.customRouteDao().getUnsynced().isEmpty())
    }

    @Test
    fun speedLimitDaoDeduplicatesWithin25mAnd45Deg() = runTest {
        val dao = db.speedLimitContributionDao()
        dao.upsertDeduplicated(
            SpeedLimitContributionEntity("s1", 10.7800, 106.6500, 50, 90.0, "user_manual", 1.0, 100L)
        )
        dao.upsertDeduplicated(
            SpeedLimitContributionEntity("s2", 10.78005, 106.65002, 60, 95.0, "user_manual", 1.0, 200L)
        )
        // Opposite direction -> kept as separate entry
        dao.upsertDeduplicated(
            SpeedLimitContributionEntity("s3", 10.7800, 106.6500, 40, 270.0, "user_manual", 1.0, 300L)
        )
        val all = dao.getAll()
        assertEquals(2, all.size)
        assertTrue(all.any { it.speedLimitKmh == 60 })
        assertTrue(all.any { it.speedLimitKmh == 40 })
    }

    @Test
    fun speedLimitDaoDedupPreservesSegmentAndTimelineOnQuickSave() = runTest {
        val dao = db.speedLimitContributionDao()
        val initialTimeline = ContributionTimelineCodec.encode(
            listOf(ContributionTimelineEvent(ContributionTimelineEventType.CREATED, 100L, "70 km/h"))
        )
        dao.upsert(
            SpeedLimitContributionEntity(
                clientId = "seg-1",
                lat = 10.7800,
                lon = 106.6500,
                endLat = 10.7810,
                endLon = 106.6510,
                speedLimitKmh = 70,
                headingDeg = 60.0,
                source = "user_manual",
                confidence = 1.0,
                createdAtMs = 100L,
                vehicleType = DatabaseSchema.VEHICLE_CAR,
                isBridge = true,
                timelineJson = initialTimeline
            )
        )
        val quickSaveTimeline = ContributionTimelineCodec.encode(
            listOf(ContributionTimelineEvent(ContributionTimelineEventType.CREATED, 200L, "60 km/h"))
        )
        dao.upsertDeduplicated(
            SpeedLimitContributionEntity(
                clientId = "quick-2",
                lat = 10.78005,
                lon = 106.65002,
                speedLimitKmh = 60,
                headingDeg = 65.0,
                source = "user_manual",
                confidence = 1.0,
                createdAtMs = 200L,
                timelineJson = quickSaveTimeline
            )
        )
        val saved = dao.getAll().single()
        assertEquals("seg-1", saved.clientId)
        assertEquals(100L, saved.createdAtMs)
        assertEquals(60, saved.speedLimitKmh)
        assertEquals(10.7810, saved.endLat)
        assertEquals(106.6510, saved.endLon)
        assertEquals(DatabaseSchema.VEHICLE_CAR, saved.vehicleType)
        assertTrue(saved.isBridge)
        val timeline = ContributionTimelineCodec.decode(saved.timelineJson)
        assertEquals(2, timeline.size)
        assertEquals(ContributionTimelineEventType.CREATED, timeline[0].type)
        assertEquals(ContributionTimelineEventType.EDITED, timeline[1].type)
        assertEquals("60 km/h", timeline[1].note)
    }

    @Test
    fun speedLimitDaoDedupAllowsExplicitSegmentEdit() = runTest {
        val dao = db.speedLimitContributionDao()
        dao.upsert(
            SpeedLimitContributionEntity(
                clientId = "seg-1",
                lat = 10.7800,
                lon = 106.6500,
                endLat = 10.7810,
                endLon = 106.6510,
                speedLimitKmh = 70,
                headingDeg = 60.0,
                source = "user_manual",
                confidence = 1.0,
                createdAtMs = 100L,
                vehicleType = DatabaseSchema.VEHICLE_CAR,
                isBridge = true
            )
        )
        dao.upsertDeduplicated(
            SpeedLimitContributionEntity(
                clientId = "edit-3",
                lat = 10.7800,
                lon = 106.6500,
                endLat = 10.7820,
                endLon = 106.6520,
                speedLimitKmh = 50,
                headingDeg = 60.0,
                source = "user_manual",
                confidence = 1.0,
                createdAtMs = 300L,
                vehicleType = DatabaseSchema.VEHICLE_MOTORCYCLE,
                isBridge = false
            )
        )
        val edited = dao.getAll().single()
        assertEquals(10.7820, edited.endLat)
        assertEquals(DatabaseSchema.VEHICLE_MOTORCYCLE, edited.vehicleType)
        assertFalse(edited.isBridge)
    }

    @Test
    fun poiContributionDaoUpsertsByTargetPoiKey() = runTest {
        val dao = db.poiContributionDao()
        dao.upsertByTargetKey(
            PoiContributionEntity(
                clientId = "p1",
                actionType = "update",
                targetPoiKey = "node/99",
                name = "Quán A",
                nameAscii = "quan a",
                lat = 10.78,
                lon = 106.68,
                category = "food",
                address = "A",
                street = "Âu Cơ",
                houseNumber = "10",
                phone = "",
                openingHours = "",
                updatedAtMs = 100L
            )
        )
        dao.upsertByTargetKey(
            PoiContributionEntity(
                clientId = "p2",
                actionType = "update",
                targetPoiKey = "node/99",
                name = "Quán A Mới",
                nameAscii = "quan a moi",
                lat = 10.78,
                lon = 106.68,
                category = "food",
                address = "A Mới",
                street = "Âu Cơ",
                houseNumber = "10",
                phone = "0901234567",
                openingHours = "07:00-22:00",
                updatedAtMs = 200L
            )
        )
        val all = dao.observeAll().first()
        assertEquals(1, all.size)
        assertEquals("Quán A Mới", all.first().name)
    }

    @Test
    fun userPreferencesDataStoreDefaultsAndUpdates() = runTest {
        val prefsFile = File(context.cacheDir, "test_prefs_${System.nanoTime()}.preferences_pb")
        val ds = PreferenceDataStoreFactory.create(scope = backgroundScope) { prefsFile }
        val store = UserPreferencesDataStore(ds)

        val initial = store.preferencesFlow.first()
        assertTrue(initial.speedAlertVoiceEnabled)
        assertTrue(initial.speedAlerts.vibrationEnabled)
        assertTrue(initial.speedAlerts.flashEnabled)
        assertEquals(5, initial.speedAlerts.nearMinutes)
        assertFalse(initial.aiSpeedSignCameraEnabled)
        assertFalse(initial.onboardingCompleted)

        store.setThemeMode(AppThemeMode.DARK)
        store.setAiSpeedSignCameraEnabled(true)
        store.setSpeedAlertVoiceEnabled(false)
        store.setSpeedAlertVibrationEnabled(false)
        store.setSpeedAlertFlashEnabled(false)
        store.setSpeedAlertTiming(com.smap.core.database.datastore.SpeedAlertTiming.OVERSPEED_REPEAT, 10)
        store.setActiveTripSnapshot("{\"id\":\"trip-9\"}")

        val updated = store.preferencesFlow.first()
        assertEquals(AppThemeMode.DARK, updated.themeMode)
        assertTrue(updated.aiSpeedSignCameraEnabled)
        assertFalse(updated.speedAlertVoiceEnabled)
        assertFalse(updated.speedAlerts.vibrationEnabled)
        assertFalse(updated.speedAlerts.flashEnabled)
        assertEquals(10, updated.speedAlerts.repeatSeconds)
        assertEquals("{\"id\":\"trip-9\"}", updated.activeTripSnapshotJson)
    }
}
