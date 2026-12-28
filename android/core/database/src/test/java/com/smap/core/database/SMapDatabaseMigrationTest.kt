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

    @Test
    fun migration3To4AddsSyncStatusAndCompactGeometryColumnsSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_3_4_test.db"
        context.deleteDatabase(dbName)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_CUSTOM_ROUTES}` (" +
                            "`clientId` TEXT NOT NULL PRIMARY KEY, " +
                            "`name` TEXT NOT NULL, " +
                            "`pointsJson` TEXT NOT NULL, " +
                            "`distanceMeters` REAL NOT NULL, " +
                            "`durationSeconds` REAL NOT NULL, " +
                            "`updatedAtMs` INTEGER NOT NULL, " +
                            "`isSynced` INTEGER NOT NULL DEFAULT 0)"
                    )
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_FAVORITES}` (" +
                            "`poiKey` TEXT NOT NULL PRIMARY KEY, " +
                            "`name` TEXT NOT NULL, " +
                            "`category` TEXT NOT NULL, " +
                            "`address` TEXT NOT NULL, " +
                            "`lat` REAL NOT NULL, " +
                            "`lon` REAL NOT NULL, " +
                            "`savedAtMs` INTEGER NOT NULL, " +
                            "`isSynced` INTEGER NOT NULL DEFAULT 0)"
                    )
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS}` " +
                            "(`clientId` TEXT NOT NULL PRIMARY KEY, `isSynced` INTEGER NOT NULL DEFAULT 0)"
                    )
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_POI_CONTRIBUTIONS}` " +
                            "(`clientId` TEXT NOT NULL PRIMARY KEY, `isSynced` INTEGER NOT NULL DEFAULT 0)"
                    )
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}` " +
                            "(`clientId` TEXT NOT NULL PRIMARY KEY, `isSynced` INTEGER NOT NULL DEFAULT 0)"
                    )
                    db.execSQL(
                        "INSERT INTO `${DatabaseSchema.TABLE_CUSTOM_ROUTES}` " +
                            "VALUES ('r1', 'Lo trinh cu', '[]', 1200.0, 180.0, 5000, 0)"
                    )
                    db.execSQL(
                        "INSERT INTO `${DatabaseSchema.TABLE_FAVORITES}` " +
                            "VALUES ('p1', 'Quan quen', 'cafe', 'HCM', 10.77, 106.69, 4000, 0)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val sqliteDb = helper.writableDatabase
        SMapDatabase.MIGRATION_3_4.migrate(sqliteDb)

        sqliteDb.query(
            "SELECT name, syncStatus, searchKeywords, length(geometryBlob) " +
                "FROM ${DatabaseSchema.TABLE_CUSTOM_ROUTES} WHERE clientId = 'r1'"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Lo trinh cu", cursor.getString(0))
            assertEquals(DatabaseSchema.SYNC_STATUS_PENDING, cursor.getString(1))
            assertEquals("", cursor.getString(2))
            assertEquals(0, cursor.getInt(3))
        }
        sqliteDb.query(
            "SELECT name, syncStatus, updatedAtMs FROM ${DatabaseSchema.TABLE_FAVORITES} WHERE poiKey = 'p1'"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Quan quen", cursor.getString(0))
            assertEquals(DatabaseSchema.SYNC_STATUS_PENDING, cursor.getString(1))
            assertEquals(4000L, cursor.getLong(2))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun migration4To5AddsStandardizedContributionEnvelopeColumnsSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_4_5_test.db"
        context.deleteDatabase(dbName)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS}` (" +
                            "`clientId` TEXT NOT NULL PRIMARY KEY, `createdAtMs` INTEGER NOT NULL DEFAULT 0)"
                    )
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_POI_CONTRIBUTIONS}` (" +
                            "`clientId` TEXT NOT NULL PRIMARY KEY)"
                    )
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}` (" +
                            "`clientId` TEXT NOT NULL PRIMARY KEY, `createdAtMs` INTEGER NOT NULL DEFAULT 0)"
                    )
                    db.execSQL("INSERT INTO `${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS}` VALUES ('s1', 9000)")
                    db.execSQL("INSERT INTO `${DatabaseSchema.TABLE_POI_CONTRIBUTIONS}` VALUES ('p1')")
                    db.execSQL("INSERT INTO `${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}` VALUES ('l1', 8000)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val sqliteDb = helper.writableDatabase
        SMapDatabase.MIGRATION_4_5.migrate(sqliteDb)

        sqliteDb.query(
            "SELECT actionType, vehicleType, reviewStatus, updatedAtMs " +
                "FROM ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS} WHERE clientId = 's1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(DatabaseSchema.ACTION_ADD, c.getString(0))
            assertEquals(DatabaseSchema.VEHICLE_ALL, c.getString(1))
            assertEquals(DatabaseSchema.REVIEW_STATUS_PENDING, c.getString(2))
            assertEquals(9000L, c.getLong(3))
        }
        sqliteDb.query(
            "SELECT sourceTier, reviewStatus FROM ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} WHERE clientId = 'p1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(DatabaseSchema.SOURCE_TIER_USER_VERIFIED, c.getInt(0))
            assertEquals(DatabaseSchema.REVIEW_STATUS_PENDING, c.getString(1))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun migration5To6AddsLifecycleTimelineAndOriginalSnapshotColumnsSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_5_6_test.db"
        context.deleteDatabase(dbName)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS}` (" +
                            "`clientId` TEXT NOT NULL PRIMARY KEY)"
                    )
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_POI_CONTRIBUTIONS}` (" +
                            "`clientId` TEXT NOT NULL PRIMARY KEY)"
                    )
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}` (" +
                            "`clientId` TEXT NOT NULL PRIMARY KEY)"
                    )
                    db.execSQL("INSERT INTO `${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS}` VALUES ('s1')")
                    db.execSQL("INSERT INTO `${DatabaseSchema.TABLE_POI_CONTRIBUTIONS}` VALUES ('p1')")
                    db.execSQL("INSERT INTO `${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}` VALUES ('l1')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val sqliteDb = helper.writableDatabase
        SMapDatabase.MIGRATION_5_6.migrate(sqliteDb)

        sqliteDb.query(
            "SELECT lifecycleStatus, rejectionReason, timelineJson, originalName, originalAddress " +
                "FROM ${DatabaseSchema.TABLE_POI_CONTRIBUTIONS} WHERE clientId = 'p1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(DatabaseSchema.LIFECYCLE_DRAFT, c.getString(0))
            assertEquals("", c.getString(1))
            assertEquals("", c.getString(2))
            assertEquals("", c.getString(3))
            assertEquals("", c.getString(4))
        }
        sqliteDb.query(
            "SELECT lifecycleStatus, timelineJson FROM ${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS} " +
                "WHERE clientId = 's1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(DatabaseSchema.LIFECYCLE_DRAFT, c.getString(0))
            assertEquals("", c.getString(1))
        }
        sqliteDb.query(
            "SELECT lifecycleStatus, timelineJson FROM ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS} " +
                "WHERE clientId = 'l1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(DatabaseSchema.LIFECYCLE_DRAFT, c.getString(0))
            assertEquals("", c.getString(1))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun migration6To7AddsNullableEndLatEndLonToLaneContributionsSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_6_7_test.db"
        context.deleteDatabase(dbName)
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}` (" +
                            "`clientId` TEXT NOT NULL PRIMARY KEY, " +
                            "`lat` REAL NOT NULL, " +
                            "`lon` REAL NOT NULL, " +
                            "`lanesSpec` TEXT NOT NULL)"
                    )
                    db.execSQL(
                        "INSERT INTO `${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}` " +
                            "VALUES ('lane_old', 10.75, 106.62, 'left;through|through|through;right')"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val sqliteDb = helper.writableDatabase
        SMapDatabase.MIGRATION_6_7.migrate(sqliteDb)

        sqliteDb.query(
            "SELECT lanesSpec, endLat, endLon FROM ${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS} " +
                "WHERE clientId = 'lane_old'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("left;through|through|through;right", c.getString(0))
            assertTrue(c.isNull(1))
            assertTrue(c.isNull(2))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }
}
