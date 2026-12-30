package com.smap.core.database.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.smap.core.database.dao.CustomRouteDao
import com.smap.core.database.dao.FavoriteDao
import com.smap.core.database.dao.LaneContributionDao
import com.smap.core.database.dao.PoiContributionDao
import com.smap.core.database.dao.RecentSearchDao
import com.smap.core.database.dao.RecentlyViewedPlaceDao
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.dao.TripDao
import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.RecentSearchEntity
import com.smap.core.database.entity.RecentlyViewedPlaceEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.database.entity.TripEntity

@Database(
    entities = [
        TripEntity::class,
        FavoritePlaceEntity::class,
        RecentSearchEntity::class,
        RecentlyViewedPlaceEntity::class,
        CustomRouteEntity::class,
        SpeedLimitContributionEntity::class,
        PoiContributionEntity::class,
        LaneContributionEntity::class
    ],
    version = DatabaseSchema.DATABASE_VERSION,
    exportSchema = false
)
abstract class SMapDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun recentSearchDao(): RecentSearchDao
    abstract fun recentlyViewedPlaceDao(): RecentlyViewedPlaceDao
    abstract fun customRouteDao(): CustomRouteDao
    abstract fun speedLimitContributionDao(): SpeedLimitContributionDao
    abstract fun poiContributionDao(): PoiContributionDao
    abstract fun laneContributionDao(): LaneContributionDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE ${DatabaseSchema.TABLE_TRIPS} " +
                        "ADD COLUMN polylineJson TEXT NOT NULL DEFAULT '[]'"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}` (
                        `clientId` TEXT NOT NULL,
                        `lat` REAL NOT NULL,
                        `lon` REAL NOT NULL,
                        `headingDeg` REAL,
                        `isBridge` INTEGER NOT NULL DEFAULT 0,
                        `lanesSpec` TEXT NOT NULL,
                        `vehicleFilter` TEXT NOT NULL DEFAULT 'all',
                        `source` TEXT NOT NULL DEFAULT 'USER_MANUAL',
                        `createdAtMs` INTEGER NOT NULL,
                        `isSynced` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`clientId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val pending = DatabaseSchema.SYNC_STATUS_PENDING
                db.execSQL(
                    "ALTER TABLE `${DatabaseSchema.TABLE_CUSTOM_ROUTES}` " +
                        "ADD COLUMN `geometryBlob` BLOB NOT NULL DEFAULT X''"
                )
                db.execSQL(
                    "ALTER TABLE `${DatabaseSchema.TABLE_CUSTOM_ROUTES}` " +
                        "ADD COLUMN `searchKeywords` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `${DatabaseSchema.TABLE_CUSTOM_ROUTES}` " +
                        "ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT '$pending'"
                )
                db.execSQL(
                    "ALTER TABLE `${DatabaseSchema.TABLE_FAVORITES}` " +
                        "ADD COLUMN `updatedAtMs` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "UPDATE `${DatabaseSchema.TABLE_FAVORITES}` " +
                        "SET `updatedAtMs` = `savedAtMs` WHERE `updatedAtMs` = 0"
                )
                db.execSQL(
                    "ALTER TABLE `${DatabaseSchema.TABLE_FAVORITES}` " +
                        "ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT '$pending'"
                )
                db.execSQL(
                    "ALTER TABLE `${DatabaseSchema.TABLE_POI_CONTRIBUTIONS}` " +
                        "ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT '$pending'"
                )
                db.execSQL(
                    "ALTER TABLE `${DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS}` " +
                        "ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT '$pending'"
                )
                db.execSQL(
                    "ALTER TABLE `${DatabaseSchema.TABLE_LANE_CONTRIBUTIONS}` " +
                        "ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT '$pending'"
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                migrateSpeedLimitsV5(db)
                migratePoisV5(db)
                migrateLanesV5(db)
            }
        }

        private fun migrateSpeedLimitsV5(db: SupportSQLiteDatabase) {
            val table = DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS
            db.execSQL(
                "ALTER TABLE `$table` ADD COLUMN `actionType` TEXT NOT NULL DEFAULT '${DatabaseSchema.ACTION_ADD}'"
            )
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `targetId` TEXT")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `provinceId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `baseDataVersion` TEXT NOT NULL DEFAULT ''")
            db.execSQL(
                "ALTER TABLE `$table` ADD COLUMN `vehicleType` TEXT NOT NULL DEFAULT '${DatabaseSchema.VEHICLE_ALL}'"
            )
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `isBridge` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `endLat` REAL")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `endLon` REAL")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `uid` TEXT")
            db.execSQL(
                "ALTER TABLE `$table` ADD COLUMN `reviewStatus` TEXT NOT NULL " +
                    "DEFAULT '${DatabaseSchema.REVIEW_STATUS_PENDING}'"
            )
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `updatedAtMs` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE `$table` SET `updatedAtMs` = `createdAtMs` WHERE `updatedAtMs` = 0")
        }

        private fun migratePoisV5(db: SupportSQLiteDatabase) {
            val table = DatabaseSchema.TABLE_POI_CONTRIBUTIONS
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `provinceId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `baseDataVersion` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `streetId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `alleyName` TEXT NOT NULL DEFAULT ''")
            db.execSQL(
                "ALTER TABLE `$table` ADD COLUMN `sourceTier` INTEGER NOT NULL " +
                    "DEFAULT ${DatabaseSchema.SOURCE_TIER_USER_VERIFIED}"
            )
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `uid` TEXT")
            db.execSQL(
                "ALTER TABLE `$table` ADD COLUMN `reviewStatus` TEXT NOT NULL " +
                    "DEFAULT '${DatabaseSchema.REVIEW_STATUS_PENDING}'"
            )
        }

        private fun migrateLanesV5(db: SupportSQLiteDatabase) {
            val table = DatabaseSchema.TABLE_LANE_CONTRIBUTIONS
            db.execSQL(
                "ALTER TABLE `$table` ADD COLUMN `actionType` TEXT NOT NULL DEFAULT '${DatabaseSchema.ACTION_ADD}'"
            )
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `targetId` TEXT")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `provinceId` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `baseDataVersion` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `uid` TEXT")
            db.execSQL(
                "ALTER TABLE `$table` ADD COLUMN `reviewStatus` TEXT NOT NULL " +
                    "DEFAULT '${DatabaseSchema.REVIEW_STATUS_PENDING}'"
            )
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `updatedAtMs` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE `$table` SET `updatedAtMs` = `createdAtMs` WHERE `updatedAtMs` = 0")
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val draft = DatabaseSchema.LIFECYCLE_DRAFT
                for (table in listOf(
                    DatabaseSchema.TABLE_SPEED_LIMIT_CONTRIBUTIONS,
                    DatabaseSchema.TABLE_POI_CONTRIBUTIONS,
                    DatabaseSchema.TABLE_LANE_CONTRIBUTIONS
                )) {
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `lifecycleStatus` TEXT NOT NULL DEFAULT '$draft'")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `rejectionReason` TEXT NOT NULL DEFAULT ''")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `timelineJson` TEXT NOT NULL DEFAULT ''")
                }
                val poiTable = DatabaseSchema.TABLE_POI_CONTRIBUTIONS
                db.execSQL("ALTER TABLE `$poiTable` ADD COLUMN `originalLat` REAL")
                db.execSQL("ALTER TABLE `$poiTable` ADD COLUMN `originalLon` REAL")
                db.execSQL("ALTER TABLE `$poiTable` ADD COLUMN `originalName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `$poiTable` ADD COLUMN `originalAddress` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val lanes = DatabaseSchema.TABLE_LANE_CONTRIBUTIONS
                db.execSQL("ALTER TABLE `$lanes` ADD COLUMN `endLat` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `$lanes` ADD COLUMN `endLon` REAL DEFAULT NULL")
            }
        }

        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val table = DatabaseSchema.TABLE_RECENTLY_VIEWED_PLACES
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `$table` (
                        `poiKey` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `address` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `street` TEXT NOT NULL,
                        `houseNumber` TEXT NOT NULL,
                        `lat` REAL NOT NULL,
                        `lon` REAL NOT NULL,
                        `viewedAtMs` INTEGER NOT NULL,
                        `viewCount` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        PRIMARY KEY(`poiKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_${table}_viewedAtMs` ON `$table` (`viewedAtMs`)")
            }
        }

        val MIGRATION_8_9: Migration = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val favorites = DatabaseSchema.TABLE_FAVORITES
                db.execSQL(
                    "ALTER TABLE `$favorites` ADD COLUMN `labelType` TEXT NOT NULL " +
                        "DEFAULT '${DatabaseSchema.SAVED_LABEL_WANT_TO_GO}'"
                )
                db.execSQL("ALTER TABLE `$favorites` ADD COLUMN `note` TEXT NOT NULL DEFAULT ''")
            }
        }

        fun create(context: Context): SMapDatabase = Room.databaseBuilder(
            context.applicationContext,
            SMapDatabase::class.java,
            DatabaseSchema.DATABASE_NAME
        ).addMigrations(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9
        ).build()

        fun createInMemory(context: Context): SMapDatabase = Room.inMemoryDatabaseBuilder(
            context.applicationContext,
            SMapDatabase::class.java
        ).allowMainThreadQueries().build()
    }
}
