package com.smap.core.database.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.smap.core.database.dao.CustomRouteDao
import com.smap.core.database.dao.FavoriteDao
import com.smap.core.database.dao.PoiContributionDao
import com.smap.core.database.dao.RecentSearchDao
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.dao.TripDao
import com.smap.core.database.entity.CustomRouteEntity
import com.smap.core.database.entity.FavoritePlaceEntity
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
        PoiContributionEntity::class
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

    companion object {
        fun create(context: Context): SMapDatabase = Room.databaseBuilder(
            context.applicationContext,
            SMapDatabase::class.java,
            DatabaseSchema.DATABASE_NAME
        ).build()

        fun createInMemory(context: Context): SMapDatabase = Room.inMemoryDatabaseBuilder(
            context.applicationContext,
            SMapDatabase::class.java
        ).allowMainThreadQueries().build()
    }
}
