@file:Suppress("MagicNumber")

package com.smap.android

import com.smap.core.data.province.ProvinceCoverage
import com.smap.core.domain.model.GeoBounds
import com.smap.core.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstalledTilesSelectionTest {
    private val hcmc = InstalledProvincePack(
        code = "SG",
        uri = "file:///sg/tiles.pmtiles",
        coverage = ProvinceCoverage(
            bounds = GeoBounds(minLat = 10.3, maxLat = 11.2, minLon = 106.3, maxLon = 107.1),
            center = GeoPoint(10.77, 106.70)
        )
    )
    private val lamDong = InstalledProvincePack(
        code = "LD",
        uri = "file:///ld/tiles.pmtiles",
        coverage = ProvinceCoverage(
            bounds = GeoBounds(minLat = 11.1, maxLat = 12.2, minLon = 107.0, maxLon = 108.8),
            center = GeoPoint(11.94, 108.44)
        )
    )
    private val installed = InstalledTiles(
        province = "LD",
        uri = "https://smap-offline-tiles.invalid/tilejson.json?v=abc",
        coverage = lamDong.coverage,
        provinces = listOf(lamDong, hcmc)
    )

    @Test
    fun provinceForSelectsContainingProvinceOverNewerDefault() {
        val inHcmc = GeoPoint(10.75, 106.66)
        val inLamDong = GeoPoint(11.95, 108.45)

        assertEquals("SG", installed.provinceFor(inHcmc))
        assertEquals("LD", installed.provinceFor(inLamDong))
    }

    @Test
    fun provinceForPrefersClosestCenterInsideBorderOverlap() {
        val overlapNearHcmc = GeoPoint(11.15, 107.05)
        assertEquals("SG", installed.provinceFor(overlapNearHcmc))
        assertEquals("LD", installed.provinceFor(overlapNearHcmc, preferred = "LD"))
    }

    @Test
    fun initialFocusKeepsUserInsideAnyInstalledProvinceUnlessExplicit() {
        val inHcmc = GeoPoint(10.75, 106.66)
        val outside = GeoPoint(21.02, 105.85)

        assertNull(installed.initialFocus(inHcmc))
        assertEquals(lamDong.coverage?.center, installed.initialFocus(inHcmc, explicitProvince = "LD"))
        assertEquals(lamDong.coverage?.center, installed.initialFocus(outside))
    }
}
