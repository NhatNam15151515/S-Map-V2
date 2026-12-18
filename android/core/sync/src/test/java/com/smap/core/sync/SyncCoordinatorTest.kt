@file:Suppress("MagicNumber")

package com.smap.core.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.smap.core.database.db.SMapDatabase
import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.database.entity.TripEntity
import com.smap.core.sync.di.SyncClientFactory
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncCoordinatorTest {
    private lateinit var context: Context
    private lateinit var db: SMapDatabase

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
    fun syncsAllFiveGroupsWithExactGoContractAndConfirmedIds() = runTest {
        seedAllFiveGroups()
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"synced_client_ids":["t1"],"count":1}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"synced_keys":["fav-1"],"count":1}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"synced_client_ids":["r1"],"count":1}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"synced_client_ids":["s1"],"count":1}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"synced_client_ids":["p1"],"count":1}"""))
        server.start()
        try {
            val client = OkHttpSyncApiClient(server.url("/").toString())
            val outcome = SyncCoordinator(db, client).syncAll("jwt-token-123")
            assertEquals(SyncOutcome.SUCCESS, outcome)
            assertTrue(db.tripDao().getUnsynced().isEmpty())
            assertTrue(db.favoriteDao().getUnsynced().isEmpty())
            assertTrue(db.customRouteDao().getUnsynced().isEmpty())
            assertTrue(db.speedLimitContributionDao().getUnsynced().isEmpty())
            assertTrue(db.poiContributionDao().getUnsynced().isEmpty())
            assertGoPayloadContracts(server)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun marksOnlyServerConfirmedIdsAndReturnsRetryWhenPartial() = runTest {
        db.tripDao().upsert(TripEntity("t1", 1_000L, 2_000L, 1200.0, 100L, 25.0, 35.0, "A", "B", "[]"))
        db.tripDao().upsert(TripEntity("t2", 3_000L, 4_000L, 1500.0, 120L, 28.0, 40.0, "B", "C", "[]"))

        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"synced_client_ids":["t1"],"count":1}"""))
        server.start()
        try {
            val client = OkHttpSyncApiClient(server.url("/").toString())
            val outcome = SyncCoordinator(db, client).syncAll("jwt-token-123")
            assertEquals(SyncOutcome.RETRY, outcome)
            assertEquals(listOf("t2"), db.tripDao().getUnsynced().map { it.clientId })
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun authSyncManagerPersistsSessionEnqueuesWorkAndRefreshesOn401() = runTest {
        db.tripDao().upsert(TripEntity("t9", 1_000L, 2_000L, 1000.0, 90L, 20.0, 30.0, "A", "B", "[]"))
        val server = MockWebServer()
        val firstAuth = """{"access_token":"old-jwt","refresh_token":"ref-1","user":{"id":"u1"}}"""
        val refreshedAuth = """{"access_token":"new-jwt","refresh_token":"ref-2","user":{"id":"u1"}}"""
        server.enqueue(MockResponse().setResponseCode(200).setBody(firstAuth))
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(200).setBody(refreshedAuth))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"synced_client_ids":["t9"],"count":1}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        server.start()
        try {
            val store = SharedPrefsAuthSessionStore(context)
            store.clearSession()
            var enqueuedCount = 0
            var cancelledCount = 0
            val manager = AuthSyncManager(
                database = db,
                sessionStore = store,
                clientFactory = SyncClientFactory(db),
                enqueueWork = { enqueuedCount++ },
                cancelWork = { cancelledCount++ }
            )

            val signIn = manager.signInWithGoogle(server.url("/").toString(), "google-id-token")
            assertTrue(signIn.isSuccess)
            assertEquals(1, enqueuedCount)
            assertNotNull(store.currentSession())

            assertEquals(SyncOutcome.SUCCESS, manager.syncNow())
            assertEquals("new-jwt", store.currentSession()?.accessToken)
            assertTrue(db.tripDao().getUnsynced().isEmpty())

            manager.signOut()
            assertNull(store.currentSession())
            assertEquals(1, cancelledCount)
        } finally {
            server.shutdown()
        }
    }

    private suspend fun seedAllFiveGroups() {
        db.tripDao().upsert(
            TripEntity(
                clientId = "t1",
                startTimeMs = 1_700_000_000_000L,
                endTimeMs = 1_700_000_200_000L,
                distanceMeters = 2500.0,
                durationSeconds = 200L,
                averageSpeedKmh = 30.0,
                maxSpeedKmh = 45.0,
                originName = "A",
                destinationName = "B",
                legsJson = """[{"streetName":"Lê Lợi","distanceMeters":2500.0}]""",
                polylineJson = """[[10.77,106.70],[10.78,106.71]]"""
            )
        )
        db.favoriteDao().upsert(
            FavoritePlaceEntity("fav-1", "Chợ Bến Thành", "Q1", "market", 10.77, 106.69, 100L)
        )
        db.customRouteDao().upsert(
            CustomRouteEntity("r1", "Đi làm", """[[10.77,106.70],[10.78,106.71]]""", 1200.0, 90L, 100L, 200L)
        )
        db.speedLimitContributionDao().upsert(
            SpeedLimitContributionEntity("s1", 10.78, 106.65, 50, 90.0, "USER_MANUAL", 1.0, 1_700_000_000_000L)
        )
        db.poiContributionDao().upsert(
            PoiContributionEntity(
                "p1", "CREATE", null, "Phở", "pho", 10.78, 106.66, "food",
                "10 Âu Cơ", "Âu Cơ", "10", "", "", 1_700_000_000_000L, note = "Ngon"
            )
        )
    }

    private fun assertGoPayloadContracts(server: MockWebServer) {
        val tripObj = JSONObject(server.takeRequest().body.readUtf8()).getJSONArray("trips").getJSONObject(0)
        assertTrue(tripObj.getString("start_time").endsWith("Z"))
        assertEquals(200_000L, tripObj.getLong("duration_ms"))
        assertEquals(30.0, tripObj.getDouble("avg_speed_kmh"), 0.01)
        assertEquals(45.0, tripObj.getDouble("top_speed_kmh"), 0.01)
        assertEquals(2, tripObj.getJSONArray("polyline").length())
        assertEquals(1, tripObj.getJSONArray("legs").length())

        val favObj = JSONObject(server.takeRequest().body.readUtf8()).getJSONArray("favorites").getJSONObject(0)
        assertEquals("fav-1", favObj.getString("poi_key"))

        val routeObj = JSONObject(server.takeRequest().body.readUtf8()).getJSONArray("custom_routes").getJSONObject(0)
        assertEquals(90_000L, routeObj.getLong("duration_ms"))
        assertEquals(2, routeObj.getJSONArray("waypoints").length())

        val speedObj = JSONObject(server.takeRequest().body.readUtf8()).getJSONArray("speed_limits").getJSONObject(0)
        assertEquals("user_manual", speedObj.getString("source"))
        assertTrue(speedObj.getString("updated_at").endsWith("Z"))

        val poiObj = JSONObject(server.takeRequest().body.readUtf8()).getJSONArray("pois").getJSONObject(0)
        assertEquals("create", poiObj.getString("action_type"))
        assertEquals("Ngon", poiObj.getString("note"))
    }
}
