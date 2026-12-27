package com.smap.core.data.di

import com.smap.core.data.poi.MapPointResolver
import com.smap.core.data.poi.OfflineMapPointResolver
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.province.MultiProvinceRoutingManager
import com.smap.core.data.province.MultiProvinceSafetyDataProvider
import com.smap.core.data.province.MultiProvinceTileSource
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.dao.LaneContributionDao
import com.smap.core.database.dao.SpeedLimitContributionDao
import com.smap.core.navigation.NavigationSafetyDataProvider
import com.smap.core.routing.GraphHopperJvmAdapter
import com.smap.core.routing.OfflineRoutingEngine
import com.smap.core.routing.ThreadSafeRoutingEngine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object RoutingDataModule {
    @Provides
    @Singleton
    fun provideOfflineRoutingEngine(): OfflineRoutingEngine = ThreadSafeRoutingEngine {
        GraphHopperJvmAdapter()
    }

    @Provides
    @Singleton
    fun provideMultiProvinceRoutingManager(
        layout: ProvinceStorageLayout,
        routingEngine: OfflineRoutingEngine
    ): MultiProvinceRoutingManager = MultiProvinceRoutingManager(layout, routingEngine)

    @Provides
    @Singleton
    fun provideNavigationSafetyDataProvider(
        poiRepository: MultiProvincePoiRepository,
        speedLimitDao: SpeedLimitContributionDao,
        laneContributionDao: LaneContributionDao
    ): NavigationSafetyDataProvider = MultiProvinceSafetyDataProvider(
        poiRepository,
        speedLimitDao,
        laneContributionDao
    )

    @Provides
    @Singleton
    fun provideMapPointResolver(
        searchService: OfflineSearchService,
        routingManager: MultiProvinceRoutingManager
    ): MapPointResolver = OfflineMapPointResolver(searchService, routingManager)

    @Provides
    @Singleton
    fun provideMultiProvinceTileSource(
        layout: ProvinceStorageLayout
    ): MultiProvinceTileSource = MultiProvinceTileSource(layout)
}
