package com.smap.core.sync.di

import com.smap.core.database.db.SMapDatabase
import com.smap.core.sync.AuthApiClient
import com.smap.core.sync.OkHttpAuthApiClient
import com.smap.core.sync.OkHttpSyncApiClient
import com.smap.core.sync.SyncApiClient
import com.smap.core.sync.SyncCoordinator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import okhttp3.OkHttpClient

/**
 * Factory providing [AuthApiClient], [SyncApiClient], and [SyncCoordinator] bound to a flavor's `API_BASE_URL`
 * without requiring mandatory Hilt String bindings in `:app`.
 */
class SyncClientFactory(
    private val database: SMapDatabase,
    private val client: OkHttpClient = OkHttpClient()
) {
    fun createAuthApi(baseUrl: String): AuthApiClient = OkHttpAuthApiClient(baseUrl, client)
    fun createSyncApi(baseUrl: String): SyncApiClient = OkHttpSyncApiClient(baseUrl, client)
    fun createCoordinator(baseUrl: String): SyncCoordinator = SyncCoordinator(database, createSyncApi(baseUrl))
}

@Module
@InstallIn(SingletonComponent::class)
object SyncModule {
    @Provides
    @Singleton
    fun provideSyncClientFactory(database: SMapDatabase): SyncClientFactory = SyncClientFactory(database)
}
