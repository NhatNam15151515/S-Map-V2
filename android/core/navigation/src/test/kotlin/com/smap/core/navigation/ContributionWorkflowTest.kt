@file:Suppress("MagicNumber")

package com.smap.core.navigation

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.poi.ContributionLifecycleStatus
import com.smap.core.domain.poi.ContributionStateMachine
import com.smap.core.domain.poi.ContributionTimelineCodec
import com.smap.core.domain.poi.ContributionTimelineEvent
import com.smap.core.domain.poi.ContributionTimelineEventType
import com.smap.core.domain.poi.SegmentBearingCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContributionWorkflowTest {
    @Test
    fun stateMachineTransitionsAndGatesFirestorePush() {
        assertFalse(ContributionStateMachine.shouldPushToFirestore(ContributionLifecycleStatus.DRAFT))
        assertTrue(ContributionStateMachine.shouldPushToFirestore(ContributionLifecycleStatus.REQUESTED))
        assertFalse(ContributionStateMachine.shouldPushToFirestore(ContributionLifecycleStatus.APPROVED))
        assertFalse(ContributionStateMachine.shouldPushToFirestore(ContributionLifecycleStatus.REJECTED))

        assertTrue(ContributionStateMachine.canEdit(ContributionLifecycleStatus.DRAFT))
        assertFalse(ContributionStateMachine.canEdit(ContributionLifecycleStatus.REQUESTED))
        assertFalse(ContributionStateMachine.canEdit(ContributionLifecycleStatus.APPROVED))
        assertTrue(ContributionStateMachine.canEdit(ContributionLifecycleStatus.REJECTED))

        val submitted = ContributionStateMachine.submit(ContributionLifecycleStatus.DRAFT, 1_000L)
        assertNotNull(submitted)
        assertEquals(ContributionLifecycleStatus.REQUESTED, submitted?.first)
        assertEquals(ContributionTimelineEventType.REQUESTED, submitted?.second?.type)

        assertNull(ContributionStateMachine.submit(ContributionLifecycleStatus.REQUESTED, 2_000L))
        assertNull(ContributionStateMachine.submit(ContributionLifecycleStatus.APPROVED, 2_000L))

        val withdrawn = ContributionStateMachine.withdraw(ContributionLifecycleStatus.REQUESTED, 3_000L)
        assertNotNull(withdrawn)
        assertEquals(ContributionLifecycleStatus.DRAFT, withdrawn?.first)
        assertEquals(ContributionTimelineEventType.WITHDRAWN, withdrawn?.second?.type)

        val rejected = ContributionStateMachine.applyRemoteReview(
            remoteReviewStatus = "REJECTED",
            timestampMs = 4_000L,
            rejectionReason = "Cần đặt điểm neo sát nút giao hơn"
        )
        assertNotNull(rejected)
        assertEquals(ContributionLifecycleStatus.REJECTED, rejected?.first)
        assertEquals(ContributionTimelineEventType.REJECTED, rejected?.second?.type)
        assertEquals("Cần đặt điểm neo sát nút giao hơn", rejected?.second?.note)

        val resubmitted = ContributionStateMachine.submit(ContributionLifecycleStatus.REJECTED, 5_000L)
        assertEquals(ContributionLifecycleStatus.REQUESTED, resubmitted?.first)
    }

    @Test
    fun timelineCodecRoundTripsAndAppendsEvents() {
        val first = ContributionTimelineEvent(ContributionTimelineEventType.CREATED, 1_000L, "49 Đường Số 9")
        val second = ContributionTimelineEvent(ContributionTimelineEventType.EDITED, 2_000L, "Dời 45 m")
        val third = ContributionTimelineEvent(ContributionTimelineEventType.REQUESTED, 3_000L)

        var json = ContributionTimelineCodec.append("[]", first)
        json = ContributionTimelineCodec.append(json, second)
        json = ContributionTimelineCodec.append(json, third)

        val decoded = ContributionTimelineCodec.decode(json)
        assertEquals(listOf(first, second, third), decoded)
    }

    @Test
    fun segmentBearingCalculatorComputesCardinalBearingsAnd180Reversal() {
        val origin = GeoPoint(10.7500, 106.6200)
        val north = GeoPoint(10.7600, 106.6200)
        val east = GeoPoint(10.7500, 106.6300)

        val bearingNorth = SegmentBearingCalculator.computeBearingDeg(origin, north)
        val bearingEast = SegmentBearingCalculator.computeBearingDeg(origin, east)
        assertEquals(0.0, bearingNorth, 1.0)
        assertEquals(90.0, bearingEast, 1.0)

        assertEquals(180.0, SegmentBearingCalculator.reverseHeadingDeg(bearingNorth), 1.0)
        assertEquals(270.0, SegmentBearingCalculator.reverseHeadingDeg(bearingEast), 1.0)
        assertEquals(
            SegmentBearingCalculator.reverseHeadingDeg(bearingEast),
            SegmentBearingCalculator.computeBearingDeg(east, origin),
            1.0
        )

        val (revStart, revEnd, revBearing) = SegmentBearingCalculator.reverseSegment(origin, east)
        assertEquals(east, revStart)
        assertEquals(origin, revEnd)
        assertEquals(270.0, revBearing, 1.0)

        // Legacy lane record without endLat/endLon projects ~45m ahead along headingDeg
        val projected = SegmentBearingCalculator.projectEndpoint(origin, headingDeg = 90.0)
        assertEquals(origin.lat, projected.lat, 0.0001)
        assertTrue(projected.lon > origin.lon)
        assertEquals(90.0, SegmentBearingCalculator.computeBearingDeg(origin, projected), 1.0)
    }
}
