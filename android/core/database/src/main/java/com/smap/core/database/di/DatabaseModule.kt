package com.smap.core.database.di

import android.content.Context
import com.smap.core.database.dao.CustomRouteDao
import com.smap.core.database.dao.FavoriteDao
import com.smap.core.database.dao.LaneContributionDao
import com.smap.core.database.dao.PoiContributionDao
import com.smap.core.database.dao.RecentSearchDao
import com.smap.core.database.dao.RecentlyViewedPlaceDao
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.database.dao.TripDao
import com.smap.core.database.datastore.UserPreferencesDataStore
import com.smap.core.database.db.SMapDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideSMapDatabase(@ApplicationContext context: Context): SMapDatabase = SMapDatabase.create(context)

    @Provides
    fun provideTripDao(db: SMapDatabase): TripDao = db.tripDao()

    @Provides
    fun provideFavoriteDao(db: SMapDatabase): FavoriteDao = db.favoriteDao()

    @Provides
    fun provideRecentSearchDao(db: SMapDatabase): RecentSearchDao = db.recentSearchDao()

    @Provides
    fun provideRecentlyViewedPlaceDao(db: SMapDatabase): RecentlyViewedPlaceDao = db.recentlyViewedPlaceDao()

    @Provides
    fun provideCustomRouteDao(db: SMapDatabase): CustomRouteDao = db.customRouteDao()

    @Provides
    fun provideSpeedLimitContributionDao(db: SMapDatabase): SpeedLimitContributionDao = db.speedLimitContributionDao()

    @Provides
    fun providePoiContributionDao(db: SMapDatabase): PoiContributionDao = db.poiContributionDao()

    @Provides
    fun provideLaneContributionDao(db: SMapDatabase): LaneContributionDao = db.laneContributionDao()

    @Provides
    @Singleton
    fun provideUserPreferencesDataStore(
        @ApplicationContext context: Context
    ): UserPreferencesDataStore = UserPreferencesDataStore(context)
}
