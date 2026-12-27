@file:Suppress("MagicNumber")

package com.smap.core.database

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.smap.core.database.db.DatabaseSchema
import com.smap.core.database.db.SMapDatabase
import com.smap.core.database.entity.LaneContributionEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SMapDatabaseMigrationTest {
    @Test
    fun migration2To3CreatesLaneContributionsWithoutDroppingExistingTables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_2_3_test.db"
        context.deleteDatabase(dbName)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_TRIPS}` " +
                            "(`clientId` TEXT NOT NULL PRIMARY KEY, `originName` TEXT NOT NULL)"
                    )
                    db.execSQL("INSERT INTO `${DatabaseSchema.TABLE_TRIPS}` VALUES ('t1', 'HCM')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val sqliteDb = helper.writableDatabase
        SMapDatabase.MIGRATION_2_3.migrate(sqliteDb)

        sqliteDb.query("SELECT clientId FROM ${DatabaseSchema.TABLE_TRIPS}").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("t1", cursor.getString(0))
        }
        sqliteDb.execSQL(
            "INSERT INTO `${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}` " +
                "(clientId, lat, lon, headingDeg, isBridge, lanesSpec, vehicleFilter, source, createdAtMs, isSynced) " +
                "VALUES ('lane1', 10.75, 106.66, 90.0, 1, 'left|through|right', 'all', 'USER_MANUAL', 1000, 0)"
        )
        sqliteDb.query("SELECT lanesSpec, isBridge FROM ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("left|through|right", cursor.getString(0))
            assertEquals(1, cursor.getInt(1))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun laneContributionDaoDeduplicatesNearbySameBridgeContributions() = runTest {
        val db = SMapDatabase.createInMemory(ApplicationProvider.getApplicationContext())
        try {
            val dao = db.laneContributionDao()
            dao.upsertDeduplicated(
                LaneContributionEntity(
                    clientId = "l1",
                    lat = 10.75000,
                    lon = 106.66000,
                    headingDeg = 90.0,
                    isBridge = true,
                    lanesSpec = "left|through",
                    vehicleFilter = "all",
                    source = "USER_MANUAL",
                    createdAtMs = 1L
                )
            )
            dao.upsertDeduplicated(
                LaneContributionEntity(
                    clientId = "l2",
                    lat = 10.75005,
                    lon = 106.66000,
                    headingDeg = 95.0,
                    isBridge = true,
                    lanesSpec = "left|through|right",
                    vehicleFilter = "all",
                    source = "USER_MANUAL",
                    createdAtMs = 2L
                )
            )
            dao.upsertDeduplicated(
                LaneContributionEntity(
                    clientId = "l3",
                    lat = 10.75005,
                    lon = 106.66000,
                    headingDeg = 95.0,
                    isBridge = false,
                    lanesSpec = "through|right",
                    vehicleFilter = "all",
                    source = "USER_MANUAL",
                    createdAtMs = 3L
                )
            )
            val all = dao.getAll()
            assertEquals(2, all.size)
            assertEquals("left|through|right", all.first { it.isBridge }.lanesSpec)
            assertEquals("through|right", all.first { !it.isBridge }.lanesSpec)
        } finally {
            db.close()
        }
    }
}
