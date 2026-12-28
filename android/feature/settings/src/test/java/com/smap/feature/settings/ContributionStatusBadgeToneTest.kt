package com.smap.feature.settings

import com.smap.core.designsystem.component.SMapBadgeTone
import com.smap.core.domain.poi.ContributionLifecycleStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ContributionStatusBadgeToneTest {

    @Test
    fun lifecycleStatus_mapsToExpectedBadgeTone() {
        assertEquals(SMapBadgeTone.Warning, contributionStatusBadgeTone(ContributionLifecycleStatus.DRAFT))
        assertEquals(SMapBadgeTone.Info, contributionStatusBadgeTone(ContributionLifecycleStatus.REQUESTED))
        assertEquals(SMapBadgeTone.Success, contributionStatusBadgeTone(ContributionLifecycleStatus.APPROVED))
        assertEquals(SMapBadgeTone.Danger, contributionStatusBadgeTone(ContributionLifecycleStatus.REJECTED))
    }
}
