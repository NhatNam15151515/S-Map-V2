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
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.dao.TripDao
import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.database.entity.FavoritePlaceEntity
import com.smap.core.database.entity.LaneContributionEntity
import com.smap.core.database.entity.PoiContributionEntity
import com.smap.core.database.entity.RecentSearchEntity
import com.smap.core.database.entity.SpeedLimitContributionEntity
import com.smap.core.database.entity.TripEntity

@Database(
    entities = [
        TripEntity::class,
        FavoritePlaceEntity::class,
        RecentSearchEntity::class,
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

        fun create(context: Context): SMapDatabase = Room.databaseBuilder(
            context.applicationContext,
            SMapDatabase::class.java,
            DatabaseSchema.DATABASE_NAME
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()

        fun createInMemory(context: Context): SMapDatabase = Room.inMemoryDatabaseBuilder(
            context.applicationContext,
            SMapDatabase::class.java
        ).allowMainThreadQueries().build()
    }
}
