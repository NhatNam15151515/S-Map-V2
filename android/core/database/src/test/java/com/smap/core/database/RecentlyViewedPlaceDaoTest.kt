@file:Suppress("MagicNumber")

package com.smap.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.db.SMapDatabase
import com.smap.core.database.entity.RecentSearchEntity
import com.smap.core.database.entity.RecentlyViewedPlaceEntity
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RecentlyViewedPlaceDaoTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun migration7To8PreservesSearchHistoryAndCreatesIndexedTable() = runTest {
        val name = DatabaseSchema.DATABASE_NAME
        val table = DatabaseSchema.TABLE_RECENTLY_VIEWED_PLACES
        context.deleteDatabase(name)
        try {
            SMapDatabase.create(context).useDatabase { db ->
                db.recentSearchDao().upsert(RecentSearchEntity("cafe", "Café", null, null, null, 100L))
            }
            val databasePath = context.getDatabasePath(name).path
            SQLiteDatabase.openDatabase(databasePath, null, SQLiteDatabase.OPEN_READWRITE).use { oldDb ->
                oldDb.execSQL("DROP TABLE $table")
                oldDb.replaceFavoriteTableWithV8()
                oldDb.execSQL("DROP TABLE room_master_table")
                oldDb.version = 7
            }
            SMapDatabase.create(context).useDatabase { db ->
                val recentDao = db.recentlyViewedPlaceDao()
                assertTrue(recentDao.observeRecent().first().isEmpty())
                assertEquals("Café", db.recentSearchDao().observeRecent(1).first().single().queryText)
                recentDao.upsert(place("migrated", 200L))
                assertEquals("migrated", recentDao.observeRecent().first().single().poiKey)
                db.openHelper.readableDatabase.query("PRAGMA index_info(index_${table}_viewedAtMs)").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("viewedAtMs", it.getString(it.getColumnIndexOrThrow("name")))
                }
            }
            SMapDatabase.create(context).useDatabase { db ->
                assertEquals(place("migrated", 200L), db.recentlyViewedPlaceDao().findByKey("migrated"))
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun upsertsPrunesAndDeletesInRecencyOrder() = runTest {
        SMapDatabase.createInMemory(context).useDatabase { db ->
            val dao = db.recentlyViewedPlaceDao()
            repeat(152) { index -> dao.recordView(place("node/$index", index.toLong())) }
            assertEquals(150, dao.observeRecent(200).first().size)
            assertNull(dao.findByKey("node/0"))
            assertNull(dao.findByKey("node/1"))
            val older = place("node/2", 300L)
            dao.upsert(older)
            assertEquals(older, dao.observeRecent(1).first().single())
            dao.pruneKeepingLatest(maxCount = 2)
            assertEquals(listOf("node/2", "node/151"), dao.observeRecent().first().map { it.poiKey })
            dao.deleteByKey("node/2")
            assertNull(dao.findByKey("node/2"))
            dao.clearAll()
            assertTrue(dao.observeRecent().first().isEmpty())
        }
    }

    @Test
    fun concurrentViewsCountOnceEachAndPreserveNewestDetails() = runTest {
        SMapDatabase.createInMemory(context).useDatabase { db ->
            val dao = db.recentlyViewedPlaceDao()
            (1L..12L).reversed().map { timestamp ->
                async { dao.recordView(place("node/1", timestamp).copy(name = "Name $timestamp")) }
            }.awaitAll()
            val saved = dao.findByKey("node/1")
            assertEquals(12, saved?.viewCount)
            assertEquals(12L, saved?.viewedAtMs)
            assertEquals("Name 12", saved?.name)
        }
    }

    private fun place(key: String, timestamp: Long) = RecentlyViewedPlaceEntity(
        poiKey = key,
        name = "Café",
        address = "11 Đường Số 7",
        category = "cafe",
        lat = 10.75,
        lon = 106.62,
        viewedAtMs = timestamp
    )
}

private inline fun SMapDatabase.useDatabase(block: (SMapDatabase) -> Unit) {
    try {
        block(this)
    } finally {
        close()
    }
}
