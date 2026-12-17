@file:Suppress("MagicNumber")

package com.smap.core.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.smap.core.database.db.SMapDatabase
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.database.entity.TripEntity
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncCoordinatorTest {
    private lateinit var db: SMapDatabase

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = SMapDatabase.createInMemory(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun syncsTripsSpeedLimitsAndPoisAndMarksSyncedOnHttp200() = runTest {
        db.tripDao().upsert(
            TripEntity("t1", 1_000L, 2_000L, 2500.0, 200L, 30.0, 45.0, "A", "B", "[]")
        )
        db.speedLimitContributionDao().upsert(
            SpeedLimitContributionEntity("s1", 10.78, 106.65, 50, 90.0, "user_manual", 1.0, 100L)
        )
        db.poiContributionDao().upsert(
            PoiContributionEntity(
                "p1", "create", null, "Phở", "pho", 10.78, 106.66, "food", "10 Âu Cơ", "Âu Cơ", "10", "", "", 100L
            )
        )

        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"ok\":true}"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"ok\":true}"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{\"ok\":true}"))
        server.start()
        try {
            val client = OkHttpSyncApiClient(server.url("/").toString())
            val outcome = SyncCoordinator(db, client).syncAll("jwt-token-123")
            assertEquals(SyncOutcome.SUCCESS, outcome)
            assertTrue(db.tripDao().getUnsynced().isEmpty())
            assertTrue(db.speedLimitContributionDao().getUnsynced().isEmpty())
            assertTrue(db.poiContributionDao().getUnsynced().isEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun returnsRetryAndKeepsUnsyncedOnServerError() = runTest {
        db.tripDao().upsert(
            TripEntity("t2", 1_000L, 2_000L, 1200.0, 100L, 25.0, 35.0, "A", "B", "[]")
        )

        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(503))
        server.start()
        try {
            val client = OkHttpSyncApiClient(server.url("/").toString())
            val outcome = SyncCoordinator(db, client).syncAll("jwt-token-123")
            assertEquals(SyncOutcome.RETRY, outcome)
            assertEquals(1, db.tripDao().getUnsynced().size)
        } finally {
            server.shutdown()
        }
    }
}
