@file:Suppress("MagicNumber")

package com.smap.core.navigation

import com.smap.core.domain.model.GeoPoint
import com.smap.core.domain.model.PoiActionType
import com.smap.core.domain.model.PoiContribution
import com.smap.core.domain.model.PoiItem
import com.smap.core.domain.model.SourceTier
import com.smap.core.domain.model.SpeedLimitContribution
import com.smap.core.domain.model.SpeedSource
import com.smap.core.domain.poi.HouseNode
import com.smap.core.domain.poi.LocalHouseReinterpolator
import com.smap.core.domain.poi.PoiContributionOverlayHelper
import com.smap.core.domain.safety.SpeedLimitContributionMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContributionOverrideAndReinterpolationTest {
    @Test
    fun userFirstOverrideHidesBaseRecordOnEditDeleteAndOverlappingAdd() {
        val basePois = sampleBasePois()
        val contributions = listOf(
            PoiContribution(
                clientId = "c-edit",
                actionType = PoiActionType.UPDATE,
                targetPoiKey = "osm:200",
                name = "Quán Mới Đã Sửa",
                point = GeoPoint(10.75255, 106.63105),
                street = "Đường Số 9",
                houseNumber = "51"
            ),
            PoiContribution(
                clientId = "c-delete",
                actionType = PoiActionType.DELETE,
                targetPoiKey = "osm:300",
                name = "Tiệm Bị Xóa",
                point = GeoPoint(10.75300, 106.63200)
            ),
            PoiContribution(
                clientId = "c-add-overlap",
                actionType = PoiActionType.CREATE,
                name = "49 Đường Số 9 (Chính xác)",
                point = GeoPoint(10.75195, 106.63005),
                street = "Đường Số 9",
                houseNumber = "49"
            )
        )

        val merged = PoiContributionOverlayHelper.applyOverlay(basePois, contributions)
        assertEquals(2, merged.size)
        assertTrue(merged.none { it.poiKey == "osm:300" })
        assertTrue(merged.none { it.poiKey == "osm:100" })

        val edited = merged.first { it.poiKey == "osm:200" }
        assertEquals("Quán Mới Đã Sửa", edited.name)
        assertEquals(SourceTier.USER_VERIFIED.level, edited.sourceTier)

        val added = merged.first { it.poiKey == "local:c-add-overlap" }
        assertEquals("49", added.houseNumber)
        assertEquals(SourceTier.USER_VERIFIED.level, added.sourceTier)
    }

    private fun sampleBasePois(): List<PoiItem> = listOf(
        PoiItem(
            poiKey = "osm:100",
            name = "49 Đường Số 9",
            nameAscii = "49 duong so 9",
            point = GeoPoint(10.75190, 106.63000),
            street = "Đường Số 9",
            houseNumber = "49",
            sourceTier = SourceTier.INTERPOLATED.level
        ),
        PoiItem(
            poiKey = "osm:200",
            name = "Quán Cũ",
            nameAscii = "quan cu",
            point = GeoPoint(10.75250, 106.63100),
            street = "Đường Số 9",
            houseNumber = "51",
            sourceTier = SourceTier.OSM_ORIGINAL.level
        ),
        PoiItem(
            poiKey = "osm:300",
            name = "Tiệm Bị Xóa",
            nameAscii = "tiem bi xoa",
            point = GeoPoint(10.75300, 106.63200),
            street = "Đường Số 9",
            houseNumber = "53",
            sourceTier = SourceTier.OSM_ORIGINAL.level
        )
    )

    @Test
    fun localReinterpolationSplitsEvenOddKeepsOutsideNodesAndRecomputesABAndBD() {
        val anchorA = HouseNode("a", "10", "Lê Lợi", GeoPoint(10.7700, 106.7000), SourceTier.OSM_ORIGINAL.level, 0.0)
        val oldC = HouseNode("c", "16", "Lê Lợi", GeoPoint(10.7700, 106.7006), SourceTier.INTERPOLATED.level, 60.0)
        val anchorD = HouseNode("d", "20", "Lê Lợi", GeoPoint(10.7700, 106.7010), SourceTier.OSM_ORIGINAL.level, 100.0)
        val oddNode = HouseNode("odd", "15", "Lê Lợi", GeoPoint(10.7702, 106.7005), SourceTier.INTERPOLATED.level, 50.0)
        val outsideNode = HouseNode(
            "out",
            "24",
            "Lê Lợi",
            GeoPoint(10.7700, 106.7014),
            SourceTier.INTERPOLATED.level,
            140.0
        )

        // User verifies house 12 at along = 40m (shifted right from linear 20m)
        val verifiedB = HouseNode(
            "b",
            "12",
            "Lê Lợi",
            GeoPoint(10.7700, 106.7004),
            SourceTier.USER_VERIFIED.level,
            40.0
        )
        val result = LocalHouseReinterpolator.reinterpolate(
            existingNodes = listOf(anchorA, oldC, anchorD, oddNode, outsideNode),
            updatedNode = verifiedB
        )

        assertTrue(result.reinterpolated)
        assertEquals(setOf("c"), result.suppressedOldIds)

        val updatedC = result.nodes.first { it.id == "c" }
        // Between B(12 at 40m) and D(20 at 100m): 16 is halfway -> 70m, lon = 106.7007
        assertEquals(70.0, updatedC.alongMeters, 0.01)
        assertEquals(106.7007, updatedC.point.lon, 1e-6)

        // Odd side and outside [A, D] nodes remain untouched
        assertEquals(oddNode, result.nodes.first { it.id == "odd" })
        assertEquals(outsideNode, result.nodes.first { it.id == "out" })
    }

    @Test
    fun localReinterpolationGuardsMonotonicityAndAlleyNumbers() {
        val anchorA = HouseNode("a", "10", "Lê Lợi", GeoPoint(10.7700, 106.7000), SourceTier.OSM_ORIGINAL.level, 0.0)
        val oldC = HouseNode("c", "16", "Lê Lợi", GeoPoint(10.7700, 106.7006), SourceTier.INTERPOLATED.level, 60.0)
        val anchorD = HouseNode("d", "20", "Lê Lợi", GeoPoint(10.7700, 106.7010), SourceTier.OSM_ORIGINAL.level, 100.0)
        val base = listOf(anchorA, oldC, anchorD)

        // Case 1: Alley multi-slash number must NOT re-interpolate A-D
        val alleyNode = HouseNode(
            "alley",
            "12/4/5",
            "Lê Lợi",
            GeoPoint(10.7701, 106.7003),
            SourceTier.USER_VERIFIED.level,
            30.0
        )
        val alleyResult = LocalHouseReinterpolator.reinterpolate(base, alleyNode)
        assertFalse(alleyResult.reinterpolated)
        assertTrue(alleyResult.suppressedOldIds.isEmpty())
        assertEquals(oldC, alleyResult.nodes.first { it.id == "c" })

        // Case 2: Monotonicity violation (number 30 between 10 and 20)
        val nonMonotonic = HouseNode(
            "bad",
            "30",
            "Lê Lợi",
            GeoPoint(10.7700, 106.7004),
            SourceTier.USER_VERIFIED.level,
            40.0
        )
        val nonMonoResult = LocalHouseReinterpolator.reinterpolate(base, nonMonotonic)
        assertFalse(nonMonoResult.reinterpolated)
        assertEquals(oldC, nonMonoResult.nodes.first { it.id == "c" })
    }

    @Test
    fun segmentSpeedOverrideAppliesOnlyToMatchingSegmentDirectionAndBridge() {
        val segStart = GeoPoint(10.7700, 106.7000)
        val segEnd = GeoPoint(10.7720, 106.7000) // ~222m heading North (0 deg)
        val localSegment = SpeedLimitContribution(
            id = "room:seg1",
            point = segStart,
            endPoint = segEnd,
            speedLimitKmh = 40,
            headingDeg = 0.0,
            source = SpeedSource.USER_MANUAL,
            isLocal = true,
            isBridge = false,
            vehicleType = "MOTORCYCLE"
        )
        val baseOsm = SpeedLimitContribution(
            id = "osm:road1",
            point = GeoPoint(10.7710, 106.7000),
            speedLimitKmh = 60,
            headingDeg = 0.0,
            source = SpeedSource.OSM,
            isLocal = false,
            isBridge = false,
            vehicleType = "ALL"
        )
        val candidates = listOf(baseOsm, localSegment)

        // Inside segment, same heading (0 deg), motorcycle -> overridden to 40
        val onSegment = SpeedLimitContributionMatcher.resolveBestMatch(
            userPosition = GeoPoint(10.7710, 106.7000),
            userHeadingDeg = 5.0,
            candidates = candidates,
            isOnBridge = false,
            vehicleType = "MOTORCYCLE"
        )
        assertNotNull(onSegment)
        assertEquals(40, onSegment?.speedLimitKmh)

        // Opposite direction (180 deg) -> must NOT override
        val oppositeDir = SpeedLimitContributionMatcher.resolveBestMatch(
            userPosition = GeoPoint(10.7710, 106.7000),
            userHeadingDeg = 180.0,
            candidates = candidates,
            isOnBridge = false,
            vehicleType = "MOTORCYCLE"
        )
        assertNull(oppositeDir)

        // On bridge (isOnBridge = true) -> must NOT apply ground-level speed override
        val onBridge = SpeedLimitContributionMatcher.resolveBestMatch(
            userPosition = GeoPoint(10.7710, 106.7000),
            userHeadingDeg = 0.0,
            candidates = candidates,
            isOnBridge = true,
            vehicleType = "MOTORCYCLE"
        )
        assertNull(onBridge)

        // Different segment far north (10.7750) -> must NOT override
        val otherSegment = SpeedLimitContributionMatcher.resolveBestMatch(
            userPosition = GeoPoint(10.7750, 106.7000),
            userHeadingDeg = 0.0,
            candidates = candidates,
            isOnBridge = false,
            vehicleType = "MOTORCYCLE"
        )
        assertNull(otherSegment)
    }
}
