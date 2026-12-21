@file:Suppress("MagicNumber")

package com.smap.core.database.codec

import com.smap.core.database.entity.TripEntity
import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.TripLeg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
            TripLeg("Đường Hồng Lạc", 310.0, 45.0, 24.8, 32.0, startedAtMs = 1_000L, endedAtMs = 46_000L),
            TripLeg(
                "Đường Âu Cơ",
                650.0,
                90.0,
                26.0,
                38.0,
                startedAtMs = 46_000L,
                endedAtMs = 856_000L,
                pausedDurationSeconds = 720.0
            )
        )

        val entity = TripEntity(
            clientId = "trip-1",
            startTimeMs = 1_000L,
            endTimeMs = 856_000L,
            distanceMeters = 960.0,
            durationSeconds = 135L,
            averageSpeedKmh = 25.6,
            maxSpeedKmh = 38.0,
            originName = "Đường Hồng Lạc",
            destinationName = "Đường Âu Cơ",
            legsJson = TripPayloadCodec.encodeLegs(legs),
            polylineJson = TripPayloadCodec.encodePolyline(polyline)
        )

        val decoded = entity.recordedLegs()
        assertEquals(polyline, entity.recordedPolyline())
        assertEquals(legs, decoded)
        assertFalse(decoded[0].hasPause)
        assertTrue(decoded[1].hasPause)
    }

    @Test
    fun `TripPayloadCodec decodes legacy legs without timestamps as zero`() {
        val legacyJson = "[" +
            """{"streetName":"Lê Lợi","distanceMeters":200.0,""" +
            """"durationSeconds":30.0,"averageSpeedKmh":24.0,"maxSpeedKmh":30.0}""" +
            "]"

        val decoded = TripPayloadCodec.decodeLegs(legacyJson)

        assertEquals(
            listOf(
                TripLeg(
                    "Lê Lợi",
                    200.0,
                    30.0,
                    24.0,
                    30.0,
                    startedAtMs = 0L,
                    endedAtMs = 0L,
                    pausedDurationSeconds = 0.0
                )
            ),
            decoded
        )
        assertFalse(decoded.first().hasPause)
    }
}
