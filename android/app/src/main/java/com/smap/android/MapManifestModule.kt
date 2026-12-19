package com.smap.android

import com.smap.core.data.di.MapsManifestClientFactory
import com.smap.core.data.manifest.MapsManifestApiClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object MapManifestModule {
    @Provides
    fun provideManifestApi(factory: MapsManifestClientFactory): MapsManifestApiClient = factory.create(
        BuildConfig.API_BASE_URL,
        BuildConfig.PROVINCE_MANIFEST_URL
    )
}
