@file:Suppress("MagicNumber")

package com.smap.core.sync

import com.smap.core.database.codec.TripPayloadCodec
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.poi.ContributionLifecycleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TripAndContributionFirestoreTest {
    @Test
    fun tripPolylineCompressesAndCapsHugeRideUnderOneMegabyte() {
        val points = (0 until 10_000).map { i ->
            GeoPoint(10.77 + i * 0.00001, 106.65 + i * 0.00001)
        }
        val rawJson = TripPayloadCodec.encodePolyline(points)
        val compressed = TripFirestoreCodec.compressPolylineJson(rawJson)
        assertTrue(compressed.isNotEmpty())
        assertTrue(compressed.size < 700_000)

        val restored = TripPayloadCodec.decodePolyline(TripFirestoreCodec.decompressToPolylineJson(compressed))
        assertEquals(2_000, restored.size)
        assertEquals(points.first(), restored.first())
        assertEquals(points.last(), restored.last())
    }

    @Test
    fun speedDraftRoundTripAndSkipRulesPreventDuplicates() {
        val entity = SpeedLimitContributionEntity(
            clientId = "spd-1",
            lat = 10.784,
            lon = 106.645,
            endLat = 10.785,
            endLon = 106.646,
            speedLimitKmh = 60,
            headingDeg = 41.0,
            source = "user_manual",
            confidence = 1.0,
            createdAtMs = 1_000L,
            updatedAtMs = 2_000L,
            vehicleType = DatabaseSchema.VEHICLE_MOTORCYCLE,
            isBridge = true,
            provinceId = "sg"
        )
        val payload = ContributionFirestoreMapper.speedToDraftPayload(entity, "uid-1")
        val decoded = ContributionFirestoreMapper.speedFromDraftMap(payload, "uid-1")
        assertNotNull(decoded)
        assertEquals("spd-1", decoded!!.clientId)
        assertEquals(60, decoded.speedLimitKmh)
        assertEquals(10.785, decoded.endLat!!, 0.0)
        assertEquals(DatabaseSchema.VEHICLE_MOTORCYCLE, decoded.vehicleType)
        assertTrue(decoded.isBridge)
        assertEquals(DatabaseSchema.LIFECYCLE_DRAFT, decoded.lifecycleStatus)

        assertTrue(
            ContributionFirestoreMapper.shouldSkipDraftPull(
                DatabaseSchema.LIFECYCLE_REQUESTED,
                DatabaseSchema.SYNC_STATUS_SYNCED
            )
        )
        assertTrue(
            ContributionFirestoreMapper.shouldSkipDraftPull(
                DatabaseSchema.LIFECYCLE_DRAFT,
                DatabaseSchema.SYNC_STATUS_DELETED_PENDING
            )
        )
        assertFalse(
            ContributionFirestoreMapper.shouldSkipDraftPull(
                DatabaseSchema.LIFECYCLE_DRAFT,
                DatabaseSchema.SYNC_STATUS_SYNCED
            )
        )
    }

    @Test
    fun remoteSubmittedSpeedReconstructsApprovedEntityOnFreshInstall() {
        val remote = mapOf(
            "id" to "spd-remote",
            "lat" to 10.78,
            "lon" to 106.65,
            "endLat" to 10.79,
            "endLon" to 106.66,
            "maxSpeed" to 70,
            "headingDeg" to 65.0,
            "vehicleType" to "CAR",
            "isBridge" to false,
            "reviewStatus" to "APPROVED",
            "updatedAt" to 5_000L
        )
        val entity = ContributionFirestoreMapper.speedFromRemoteSubmission("spd-remote", remote, "uid-1")
        assertNotNull(entity)
        assertEquals(70, entity!!.speedLimitKmh)
        assertEquals(ContributionLifecycleStatus.APPROVED.name, entity.lifecycleStatus)
        assertTrue(entity.isSynced)
    }
}
