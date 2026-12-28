package com.smap.feature.settings

import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class MapContributionsTest {
    @Test
    fun groupsSavedRecordsByActionAndRetainsDatabaseOrder() {
        val first = place("recent", "ADD")
        val editedNew = place("edited_new", "EDIT")
        val editedLegacy = place("edited_legacy", "update")
        val olderLegacy = place("older_legacy", "create")
        val unknown = place("unknown", "unknown")
        val speed = SpeedLimitContributionEntity("speed", 0.0, 0.0, TEST_LIMIT, null, "user_manual", 1.0, 0L)

        val result = groupContributions(listOf(speed), listOf(first, editedNew, editedLegacy, olderLegacy, unknown))

        assertEquals(listOf(speed), result.speeds)
        assertEquals(listOf(first, olderLegacy), result.added)
        assertEquals(listOf(editedNew, editedLegacy), result.edited)
    }

    @Test
    fun keepsAllThreeListsEmptyWhenNothingWasSaved() {
        val empty = emptyList<PoiContributionEntity>()
        assertEquals(MapContributionsState.Loaded(emptyList(), empty, empty), groupContributions(emptyList(), empty))
    }

    private fun place(id: String, action: String) = PoiContributionEntity(
        clientId = id,
        actionType = action,
        targetPoiKey = null,
        name = id,
        nameAscii = id,
        lat = 0.0,
        lon = 0.0,
        category = "",
        address = "",
        street = "",
        houseNumber = "",
        phone = "",
        openingHours = "",
        updatedAtMs = 0L
    )

    private companion object {
        const val TEST_LIMIT = 40
    }
}
