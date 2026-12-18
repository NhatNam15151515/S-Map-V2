@file:Suppress("MagicNumber")

package com.smap.core.database.codec

import com.smap.core.database.entity.TripEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.TripLeg
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TripPayloadCodecTest {
    @Test
    fun `TripPayloadCodec round-trips GPS polyline and Vietnamese street legs`() {
        val polyline = listOf(
            GeoPoint(10.7700, 106.7000),
            GeoPoint(10.7715, 106.7012)
        )
        val legs = listOf(
            TripLeg("Đường Hồng Lạc", 310.0, 45.0, 24.8, 32.0),
            TripLeg("Đường Âu Cơ", 650.0, 90.0, 26.0, 38.0)
        )

        val entity = TripEntity(
            clientId = "trip-1",
            startTimeMs = 1_000L,
            endTimeMs = 136_000L,
            distanceMeters = 960.0,
            durationSeconds = 135L,
            averageSpeedKmh = 25.6,
            maxSpeedKmh = 38.0,
            originName = "Đường Hồng Lạc",
            destinationName = "Đường Âu Cơ",
            legsJson = TripPayloadCodec.encodeLegs(legs),
            polylineJson = TripPayloadCodec.encodePolyline(polyline)
        )

        assertEquals(polyline, entity.recordedPolyline())
        assertEquals(legs, entity.recordedLegs())
    }
}
