@file:Suppress("MagicNumber")

package com.smap.core.navigation

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.RouteStep
import com.smap.core.domain.trip.TripLegExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripLegTimingTest {
    @Test
    fun `tracker records start and end timestamps and extractor merges consecutive streets`() {
        val tracker = TripMetricsTracker()
        tracker.onLocation(tick(10.7700, 106.7000, T0_MS), remainingDistanceMeters = 500.0, streetName = STREET_A)
        tracker.onLocation(tick(10.7705, 106.7000, T1_MS), remainingDistanceMeters = 440.0, streetName = STREET_A)
        tracker.onLocation(tick(10.7710, 106.7000, T2_MS), remainingDistanceMeters = 380.0, streetName = STREET_A)
        tracker.onLocation(tick(10.7715, 106.7000, T3_MS), remainingDistanceMeters = 320.0, streetName = STREET_B)
        tracker.onLocation(tick(10.7720, 106.7000, T4_MS), remainingDistanceMeters = 260.0, streetName = STREET_B)

        val steps = tracker.snapshotRecordedSteps()
        assertEquals(T0_MS, steps.first().startedAtMs)
        assertEquals(T1_MS, steps.first().endedAtMs)

        val legs = TripLegExtractor.extractLegs(steps)
        assertEquals(2, legs.size)
        assertEquals(STREET_A, legs[0].streetName)
        assertEquals(T0_MS, legs[0].startedAtMs)
        assertEquals(T2_MS, legs[0].endedAtMs)
        assertFalse(legs[0].hasPause)
        assertEquals(STREET_B, legs[1].streetName)
        assertEquals(T2_MS, legs[1].startedAtMs)
        assertEquals(T4_MS, legs[1].endedAtMs)
        assertFalse(legs[1].hasPause)
    }

    @Test
    fun `continuous stationary drift for twelve minutes marks previous street leg as paused`() {
        val tracker = TripMetricsTracker()
        tracker.onLocation(tick(10.7700, 106.7000, T0_MS), remainingDistanceMeters = 500.0, streetName = STREET_A)
        tracker.onLocation(tick(10.7705, 106.7000, T1_MS), remainingDistanceMeters = 440.0, streetName = STREET_A)

        for (minute in 1..DWELL_MINUTES) {
            val driftLat = if (minute % 2 == 0) 10.7705 else 10.77052
            val tMs = T1_MS + minute * ONE_MINUTE_MS
            tracker.onLocation(
                tick(driftLat, 106.7000, tMs, speedMps = STATIONARY_SPEED_MPS),
                remainingDistanceMeters = 440.0,
                streetName = STREET_A
            )
        }

        val resumeMs = T1_MS + DWELL_MINUTES * ONE_MINUTE_MS + TEN_SECONDS_MS
        tracker.onLocation(tick(10.7710, 106.7000, resumeMs), remainingDistanceMeters = 380.0, streetName = STREET_B)
        tracker.onLocation(
            tick(10.7715, 106.7000, resumeMs + TEN_SECONDS_MS),
            remainingDistanceMeters = 320.0,
            streetName = STREET_B
        )

        val legs = TripLegExtractor.extractLegs(tracker.snapshotRecordedSteps())
        assertEquals(2, legs.size)
        assertEquals(STREET_A, legs[0].streetName)
        assertTrue(legs[0].hasPause)
        assertEquals(TWELVE_MINUTES_SEC, legs[0].pausedDurationSeconds, EPS)
        assertEquals(STREET_B, legs[1].streetName)
        assertFalse(legs[1].hasPause)
        assertEquals(20.0, legs[1].durationSeconds, EPS)
    }

    @Test
    fun `gps gap pause marks pause without inflating next leg while fast tunnel gap does not`() {
        val pausedTracker = TripMetricsTracker()
        pausedTracker.onLocation(tick(10.7700, 106.7000, T0_MS), remainingDistanceMeters = 500.0, streetName = STREET_A)
        pausedTracker.onLocation(tick(10.7705, 106.7000, T1_MS), remainingDistanceMeters = 440.0, streetName = STREET_A)
        val afterGapMs = T1_MS + DWELL_MINUTES * ONE_MINUTE_MS
        pausedTracker.onLocation(
            tick(10.7708, 106.7000, afterGapMs),
            remainingDistanceMeters = 400.0,
            streetName = STREET_B
        )

        val pausedLegs = TripLegExtractor.extractLegs(pausedTracker.snapshotRecordedSteps())
        assertEquals(2, pausedLegs.size)
        assertTrue(pausedLegs[0].hasPause)
        assertEquals(TWELVE_MINUTES_SEC, pausedLegs[0].pausedDurationSeconds, EPS)
        assertFalse(pausedLegs[1].hasPause)
        assertTrue(pausedLegs[1].durationSeconds < 10.0)

        val tunnelTracker = TripMetricsTracker()
        tunnelTracker.onLocation(
            tick(10.7700, 106.7000, T0_MS, speedMps = TUNNEL_SPEED_MPS),
            remainingDistanceMeters = 12_000.0,
            streetName = STREET_A
        )
        tunnelTracker.onLocation(
            tick(10.7705, 106.7000, T1_MS, speedMps = TUNNEL_SPEED_MPS),
            remainingDistanceMeters = 11_900.0,
            streetName = STREET_A
        )
        tunnelTracker.onLocation(
            tick(10.8605, 106.7000, afterGapMs, speedMps = TUNNEL_SPEED_MPS),
            remainingDistanceMeters = 1_900.0,
            streetName = STREET_B
        )

        val tunnelLegs = TripLegExtractor.extractLegs(tunnelTracker.snapshotRecordedSteps())
        assertEquals(2, tunnelLegs.size)
        assertFalse(tunnelLegs[0].hasPause)
        assertFalse(tunnelLegs[1].hasPause)
        assertEquals(0.0, tunnelLegs[0].pausedDurationSeconds, EPS)
    }

    @Test
    fun `multiple short red-light stops under ten minutes do not accumulate into pause`() {
        val tracker = TripMetricsTracker()
        tracker.onLocation(tick(10.7700, 106.7000, T0_MS), remainingDistanceMeters = 500.0, streetName = STREET_A)
        tracker.onLocation(tick(10.7705, 106.7000, T1_MS), remainingDistanceMeters = 440.0, streetName = STREET_A)
        tracker.onLocation(
            tick(10.77051, 106.7000, T1_MS + SHORT_STOP_MS, speedMps = STATIONARY_SPEED_MPS),
            remainingDistanceMeters = 440.0,
            streetName = STREET_A
        )
        val resume1 = T1_MS + SHORT_STOP_MS + TEN_SECONDS_MS
        tracker.onLocation(tick(10.7710, 106.7000, resume1), remainingDistanceMeters = 380.0, streetName = STREET_A)
        tracker.onLocation(
            tick(10.77101, 106.7000, resume1 + SHORT_STOP_MS, speedMps = STATIONARY_SPEED_MPS),
            remainingDistanceMeters = 380.0,
            streetName = STREET_A
        )
        val resume2 = resume1 + SHORT_STOP_MS + TEN_SECONDS_MS
        tracker.onLocation(tick(10.7715, 106.7000, resume2), remainingDistanceMeters = 320.0, streetName = STREET_A)

        val legs = TripLegExtractor.extractLegs(tracker.snapshotRecordedSteps())
        assertEquals(1, legs.size)
        assertFalse(legs[0].hasPause)
        assertEquals(0.0, legs[0].pausedDurationSeconds, EPS)
    }

    @Test
    fun `trailing dwell at end of trip is reported without mutating tracker state`() {
        val tracker = TripMetricsTracker()
        tracker.onLocation(tick(10.7700, 106.7000, T0_MS), remainingDistanceMeters = 500.0, streetName = STREET_A)
        tracker.onLocation(tick(10.7705, 106.7000, T1_MS), remainingDistanceMeters = 440.0, streetName = STREET_A)
        tracker.onLocation(
            tick(10.77052, 106.7000, T1_MS + TRAILING_DWELL_MS, speedMps = STATIONARY_SPEED_MPS),
            remainingDistanceMeters = 440.0,
            streetName = STREET_A
        )

        val firstSnapshot = TripLegExtractor.extractLegs(tracker.snapshotRecordedSteps())
        val secondSnapshot = TripLegExtractor.extractLegs(tracker.snapshotRecordedSteps())

        assertEquals(1, firstSnapshot.size)
        assertTrue(firstSnapshot[0].hasPause)
        assertEquals(610.0, firstSnapshot[0].pausedDurationSeconds, EPS)
        assertEquals(firstSnapshot[0].pausedDurationSeconds, secondSnapshot[0].pausedDurationSeconds, EPS)
    }

    @Test
    fun `extractor derives timestamps from fallbackStartMs when steps lack explicit timestamps`() {
        val steps = listOf(
            RouteStep(STREET_A, distanceMeters = 100.0, durationSeconds = 12.0, startIndex = 0, endIndex = 1),
            RouteStep(STREET_B, distanceMeters = 200.0, durationSeconds = 25.0, startIndex = 1, endIndex = 2)
        )

        val legs = TripLegExtractor.extractLegs(steps, fallbackStartMs = FALLBACK_START_MS)

        assertEquals(2, legs.size)
        assertEquals(FALLBACK_START_MS, legs[0].startedAtMs)
        assertEquals(FALLBACK_START_MS + TWELVE_SECONDS_MS, legs[0].endedAtMs)
        assertEquals(FALLBACK_START_MS + TWELVE_SECONDS_MS, legs[1].startedAtMs)
        assertEquals(FALLBACK_START_MS + THIRTY_SEVEN_SECONDS_MS, legs[1].endedAtMs)
    }

    @Test
    fun `extractor detects unrecorded timestamp gap between steps without double counting`() {
        val steps = listOf(
            RouteStep(
                STREET_A,
                distanceMeters = 100.0,
                durationSeconds = 12.0,
                startIndex = 0,
                endIndex = 1,
                startedAtMs = T0_MS,
                endedAtMs = T1_MS
            ),
            RouteStep(
                STREET_B,
                distanceMeters = 200.0,
                durationSeconds = 25.0,
                startIndex = 1,
                endIndex = 2,
                startedAtMs = T1_MS + DWELL_MINUTES * ONE_MINUTE_MS,
                endedAtMs = T1_MS + DWELL_MINUTES * ONE_MINUTE_MS + 25_000L
            )
        )

        val legs = TripLegExtractor.extractLegs(steps)
        assertEquals(2, legs.size)
        assertTrue(legs[0].hasPause)
        assertEquals(TWELVE_MINUTES_SEC, legs[0].pausedDurationSeconds, EPS)
        assertFalse(legs[1].hasPause)
    }

    private fun tick(
        lat: Double,
        lon: Double,
        timestampMs: Long,
        speedMps: Double = SPEED_MPS
    ): GpsTick = GpsTick(
        point = GeoPoint(lat, lon),
        speedMps = speedMps,
        bearingDeg = 0.0,
        accuracyMeters = ACCURACY_METERS,
        timestampMs = timestampMs
    )

    private companion object {
        const val STREET_A = "Ni Sư Huỳnh Liên"
        const val STREET_B = "Lạc Long Quân"
        const val T0_MS = 1_700_000_000_000L
        const val T1_MS = T0_MS + 10_000L
        const val T2_MS = T0_MS + 25_000L
        const val T3_MS = T0_MS + 40_000L
        const val T4_MS = T0_MS + 60_000L
        const val TEN_SECONDS_MS = 10_000L
        const val ONE_MINUTE_MS = 60_000L
        const val DWELL_MINUTES = 12
        const val TWELVE_MINUTES_SEC = 720.0
        const val SHORT_STOP_MS = 330_000L
        const val TRAILING_DWELL_MS = 610_000L
        const val FALLBACK_START_MS = 1_700_000_100_000L
        const val TWELVE_SECONDS_MS = 12_000L
        const val THIRTY_SEVEN_SECONDS_MS = 37_000L
        const val SPEED_MPS = 6.0
        const val STATIONARY_SPEED_MPS = 0.2
        const val TUNNEL_SPEED_MPS = 12.0
        const val ACCURACY_METERS = 5.0
        const val EPS = 1e-3
    }
}
