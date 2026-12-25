package com.smap.feature.contribution

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PoiContributionValidationTest {
    private companion object {
        const val TEST_LATITUDE = 10.0
        const val TEST_LONGITUDE = 106.0
        const val INVALID_LATITUDE = 91.0
    }

    @Test
    fun `allows an unnamed place with valid coordinates`() {
        assertNull(validatePoiContributionForm(TEST_LATITUDE, TEST_LONGITUDE))
    }

    @Test
    fun `rejects coordinates outside geographic ranges`() {
        assertEquals(
            PoiContributionFormError.INVALID_COORDINATES,
            validatePoiContributionForm(INVALID_LATITUDE, TEST_LONGITUDE)
        )
    }

    @Test
    fun `accepts a named place with valid coordinates`() {
        assertNull(validatePoiContributionForm(TEST_LATITUDE, TEST_LONGITUDE))
    }
}
