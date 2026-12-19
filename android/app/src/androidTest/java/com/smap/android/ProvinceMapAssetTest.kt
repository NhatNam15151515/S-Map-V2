package com.smap.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.smap.core.domain.model.GeoPoint
import com.smap.feature.settings.containsPoint
import com.smap.feature.settings.loadProvinceBoundaries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProvinceMapAssetTest {
    @Test
    fun bundledBoundariesContainAllNewProvincesAndSmallHanoi() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val provinces = loadProvinceBoundaries(context).filter { it.downloadable }
        val hanoi = provinces.single { it.code == HANOI_CODE }

        assertEquals(PROVINCE_COUNT, provinces.size)
        assertTrue(hanoi.containsPoint(GeoPoint(HANOI_LATITUDE, HANOI_LONGITUDE)))
    }

    private companion object {
        const val PROVINCE_COUNT = 34
        const val HANOI_CODE = "VN-HN"
        const val HANOI_LATITUDE = 21.028
        const val HANOI_LONGITUDE = 105.835
    }
}
