package com.smap.core.data.di

import com.smap.core.data.province.MultiProvinceRoutingManager
import com.smap.core.data.province.ProvinceStorageLayout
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
}
