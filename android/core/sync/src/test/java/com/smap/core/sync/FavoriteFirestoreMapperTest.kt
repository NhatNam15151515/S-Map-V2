package com.smap.core.sync

import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.domain.poi.SavedPlaceLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class FavoriteFirestoreMapperTest {
    private val saved = FavoritePlaceEntity(
        poiKey = "node/1",
        name = "Quán quen",
        address = "11 Đường Số 7",
        category = "cafe",
        lat = LATITUDE,
        lon = LONGITUDE,
        savedAtMs = SAVED_AT,
        updatedAtMs = UPDATED_AT,
        isSynced = true,
        syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED,
        labelType = DatabaseSchema.SAVED_LABEL_HOME,
        note = "Gửi xe ở hẻm bên cạnh"
    )

    @Test
    fun eachLabelAndPersonalNoteRoundTripThroughFirestorePayload() {
        SavedPlaceLabel.entries.forEach { label ->
            val place = saved.copy(labelType = label.storageKey)
            val payload = place.toFavoritePayload()
            assertEquals(label.storageKey, payload["labelType"])
            assertEquals(place.note, payload["note"])
            assertEquals(place, favoriteFromPayload(payload))
        }
    }

    @Test
    fun legacyDocumentGetsDefaultLabelAndEmptyNote() {
        val legacy = saved.toFavoritePayload() - setOf("labelType", "note", "updatedAtMs")
        assertEquals(
            saved.copy(labelType = DatabaseSchema.SAVED_LABEL_WANT_TO_GO, note = "", updatedAtMs = SAVED_AT),
            favoriteFromPayload(legacy)
        )
    }

    @Test
    fun unknownRemoteLabelFallsBackWithoutDroppingTheNote() {
        val payload = saved.toFavoritePayload() + ("labelType" to "ARCHIVED")
        assertEquals(saved.copy(labelType = DatabaseSchema.SAVED_LABEL_WANT_TO_GO), favoriteFromPayload(payload))
    }

    private companion object {
        const val LATITUDE = 10.75
        const val LONGITUDE = 106.62
        const val SAVED_AT = 1000L
        const val UPDATED_AT = 2000L
    }
}
