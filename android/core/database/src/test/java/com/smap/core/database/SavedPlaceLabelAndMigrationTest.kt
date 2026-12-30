@file:Suppress("MagicNumber")

package com.smap.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.smap.core.database.dao.completeSync
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.db.SMapDatabase
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.domain.poi.SavedPlaceLabel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SavedPlaceLabelAndMigrationTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun migration8To9PreservesSavedPlaceAndSuppliesLegacyDefaults() = runTest {
        val name = DatabaseSchema.DATABASE_NAME
        context.deleteDatabase(name)
        try {
            SMapDatabase.create(context).also { db -> db.openHelper.writableDatabase }.close()
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE)
                .use { oldDb ->
                    oldDb.replaceFavoriteTableWithV8()
                    oldDb.execSQL(
                        "INSERT INTO ${DatabaseSchema.TABLE_FAVORITES} " +
                            "VALUES ('node/1', 'Quán quen', '11 Đường Số 7', 'cafe', " +
                            "10.75, 106.62, 4000, 1, 5000, 'SYNCED')"
                    )
                    oldDb.execSQL("DROP TABLE room_master_table")
                    oldDb.version = 8
                }
            val expected = place("node/1", SavedPlaceLabel.WANT_TO_GO, "").copy(
                savedAtMs = 4000L,
                updatedAtMs = 5000L,
                isSynced = true,
                syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED
            )
            val migrated = SMapDatabase.create(context)
            try {
                assertEquals(expected, migrated.favoriteDao().observeAll().first().single())
                assertEquals(DatabaseSchema.DATABASE_VERSION, migrated.openHelper.writableDatabase.version)
            } finally {
                migrated.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun replacingHomeAndWorkMovesPreviousOwnersToWantToGoAndKeepsNotes() = runTest {
        val db = SMapDatabase.createInMemory(context)
        try {
            val dao = db.favoriteDao()
            val oldHome = place("home-old", SavedPlaceLabel.HOME, "Gửi xe trong hẻm")
            val oldWork = place("work-old", SavedPlaceLabel.WORK, "Đi cửa sau")
            dao.save(oldHome)
            dao.save(oldWork)
            dao.save(place("home-new", SavedPlaceLabel.HOME, "Cổng phía Bắc"))
            dao.save(place("work-new", SavedPlaceLabel.WORK, "Tầng hai"))
            dao.save(place("favorite", SavedPlaceLabel.FAVORITE, "Cuối tuần"))

            val byLabel = dao.observeAll().first().groupBy(FavoritePlaceEntity::labelType)
            assertEquals("home-new", byLabel.getValue(DatabaseSchema.SAVED_LABEL_HOME).single().poiKey)
            assertEquals("work-new", byLabel.getValue(DatabaseSchema.SAVED_LABEL_WORK).single().poiKey)
            assertEquals("favorite", byLabel.getValue(DatabaseSchema.SAVED_LABEL_FAVORITE).single().poiKey)
            assertEquals(
                mapOf(oldHome.poiKey to oldHome.note, oldWork.poiKey to oldWork.note),
                byLabel.getValue(DatabaseSchema.SAVED_LABEL_WANT_TO_GO).associate { it.poiKey to it.note }
            )
            val pendingDemotions = dao.getUnsynced()
                .filter { it.labelType == DatabaseSchema.SAVED_LABEL_WANT_TO_GO }
                .map(FavoritePlaceEntity::poiKey)
                .toSet()
            assertEquals(setOf(oldHome.poiKey, oldWork.poiKey), pendingDemotions)
        } finally {
            db.close()
        }
    }

    @Test
    fun mergingRemoteFavoritesKeepsNewestExclusiveLabelAndRepublishesOnlyTheLoser() = runTest {
        val db = SMapDatabase.createInMemory(context)
        try {
            val dao = db.favoriteDao()
            val older = place("a", SavedPlaceLabel.HOME, "Ghi chú cũ").asSynced(4000L)
            val newer = place("b", SavedPlaceLabel.HOME, "Ghi chú mới").asSynced(5000L)
            assertFalse(dao.save(newer))
            assertTrue(dao.save(older))
            assertFalse(dao.save(older))

            assertEquals(newer, dao.findByKey(newer.poiKey))
            val repaired = dao.getUnsynced().single()
            assertEquals(older.poiKey, repaired.poiKey)
            assertEquals(DatabaseSchema.SAVED_LABEL_WANT_TO_GO, repaired.labelType)
            assertEquals(older.note, repaired.note)
            assertTrue(repaired.updatedAtMs > newer.updatedAtMs)
        } finally {
            db.close()
        }
    }

    @Test
    fun acknowledgingAnOlderSyncLeavesNewerSamePlaceEditsPending() = runTest {
        val db = SMapDatabase.createInMemory(context)
        try {
            val dao = db.favoriteDao()
            val place = place("a", SavedPlaceLabel.WORK, "Sau lưng tòa nhà")
            dao.save(place)
            val outgoing = dao.getUnsynced().single()
            dao.save(place.copy(note = "Sảnh chính"))
            dao.completeSync(outgoing)
            assertEquals("Sảnh chính", dao.getUnsynced().single().note)

            dao.markDeletedPending(place.poiKey, 1000L)
            val deleted = dao.getUnsynced().single()
            dao.save(place)
            dao.completeSync(deleted)
            assertEquals(place.note, dao.getUnsynced().single().note)
        } finally {
            db.close()
        }
    }

    private fun place(key: String, label: SavedPlaceLabel, note: String) = FavoritePlaceEntity(
        poiKey = key,
        name = "Quán quen",
        address = "11 Đường Số 7",
        category = "cafe",
        lat = 10.75,
        lon = 106.62,
        savedAtMs = 1000L,
        note = note,
        labelType = label.storageKey
    )

    private fun FavoritePlaceEntity.asSynced(updatedAtMs: Long) = copy(
        isSynced = true,
        syncStatus = DatabaseSchema.SYNC_STATUS_SYNCED,
        updatedAtMs = updatedAtMs
    )
}

internal fun SQLiteDatabase.replaceFavoriteTableWithV8() {
    val table = DatabaseSchema.TABLE_FAVORITES
    execSQL("DROP TABLE $table")
    execSQL(
        """
        CREATE TABLE `$table` (
            `poiKey` TEXT NOT NULL PRIMARY KEY, `name` TEXT NOT NULL, `address` TEXT NOT NULL,
            `category` TEXT NOT NULL, `lat` REAL NOT NULL, `lon` REAL NOT NULL,
            `savedAtMs` INTEGER NOT NULL, `isSynced` INTEGER NOT NULL,
            `updatedAtMs` INTEGER NOT NULL, `syncStatus` TEXT NOT NULL
        )
        """.trimIndent()
    )
}
