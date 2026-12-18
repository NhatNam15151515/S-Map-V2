package com.smap.core.location.di

import com.smap.core.location.DevGpsSimulatorController
import com.smap.core.location.SimulatedLocationSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Dev-only Hilt module providing [DevGpsSimulatorController] and satisfying the optional
 * [SimulatedLocationSource] binding declared in `:core:location`.
 * Because `:core:location-dev` is only linked via `devImplementation`, this module is absent
 * from `sta` and `pro` builds.
 */
@Module
@InstallIn(SingletonComponent::class)
object DevLocationModule {
    @Provides
    @Singleton
    fun provideDevGpsSimulatorController(): DevGpsSimulatorController = DevGpsSimulatorController()

    @Provides
    @Singleton
    fun provideSimulatedLocationSource(
        controller: DevGpsSimulatorController
    ): SimulatedLocationSource = controller
}
