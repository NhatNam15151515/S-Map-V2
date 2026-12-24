package com.smap.core.data.di

import android.content.Context
import com.smap.core.data.download.FileDownloader
import com.smap.core.data.download.OkHttpResumableDownloader
import com.smap.core.data.manifest.MapsManifestApiClient
import com.smap.core.data.manifest.OkHttpMapsManifestApiClient
import com.smap.core.data.poi.PoiContributionRepository
import com.smap.core.data.poi.RoomPoiContributionRepository
import com.smap.core.data.province.MultiProvinceMapManager
import com.smap.core.data.province.MultiProvincePoiRepository
import com.smap.core.data.province.ProvinceStorageLayout
import com.smap.core.data.search.OfflineSearchService
import com.smap.core.database.dao.FavoriteDao
import com.smap.core.database.dao.PoiContributionDao
import com.smap.core.database.sqlite.OfflinePoiDataSource
import com.smap.core.database.sqlite.OverlayDataSource
import com.smap.core.database.sqlite.SqliteOfflinePoiDataSource
import com.smap.core.database.sqlite.SqliteOverlayDataSource
import com.smap.core.domain.nlu.QueryNluEngine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import okhttp3.OkHttpClient

/**
 * Factory allowing `:app` / `:feature:*` to instantiate [MapsManifestApiClient] with flavor `BuildConfig.API_BASE_URL`
 * without requiring a mandatory Hilt String binding from `:app`.
 */
class MapsManifestClientFactory(
    private val client: OkHttpClient
) {
    fun create(baseUrl: String, provinceManifestUrl: String = ""): MapsManifestApiClient = OkHttpMapsManifestApiClient(
        baseUrl,
        client,
        provinceManifestUrl
    )
}

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient()

    @Provides
    @Singleton
    fun provideFileDownloader(client: OkHttpClient): FileDownloader = OkHttpResumableDownloader(client)

    @Provides
    @Singleton
    fun provideMapsManifestClientFactory(
        client: OkHttpClient
    ): MapsManifestClientFactory = MapsManifestClientFactory(client)

    @Provides
    @Singleton
    fun provideProvinceStorageLayout(
        @ApplicationContext context: Context
    ): ProvinceStorageLayout = ProvinceStorageLayout(context.filesDir)

    @Provides
    @Singleton
    fun provideMultiProvinceMapManager(
        @ApplicationContext context: Context,
        layout: ProvinceStorageLayout,
        downloader: FileDownloader
    ): MultiProvinceMapManager = MultiProvinceMapManager(layout, downloader, context.cacheDir)

    @Provides
    @Singleton
    fun provideMultiProvincePoiRepository(
        layout: ProvinceStorageLayout
    ): MultiProvincePoiRepository = MultiProvincePoiRepository(
        poiSourcesProvider = { buildInstalledPoiSources(layout) },
        overlaySourcesProvider = { buildInstalledOverlaySources(layout) }
    )

    @Provides
    @Singleton
    fun providePoiContributionRepository(
        poiContributionDao: PoiContributionDao,
        favoriteDao: FavoriteDao
    ): PoiContributionRepository = RoomPoiContributionRepository(poiContributionDao, favoriteDao)

    @Provides
    @Singleton
    fun provideOfflineSearchService(
        poiRepository: MultiProvincePoiRepository,
        contributionRepository: PoiContributionRepository,
        queryNluEngine: QueryNluEngine
    ): OfflineSearchService = OfflineSearchService(poiRepository, contributionRepository, queryNluEngine)

    private fun buildInstalledPoiSources(layout: ProvinceStorageLayout): List<OfflinePoiDataSource> {
        val sources = mutableListOf<OfflinePoiDataSource>()
        for (code in layout.listInstalledProvinceCodes()) {
            val file = layout.poiDbFile(code)
            if (file.exists()) sources.add(SqliteOfflinePoiDataSource(file))
        }
        val national = layout.nationalPoiDbFile()
        if (national.exists()) sources.add(SqliteOfflinePoiDataSource(national))
        return sources
    }

    private fun buildInstalledOverlaySources(layout: ProvinceStorageLayout): List<OverlayDataSource> {
        val sources = mutableListOf<OverlayDataSource>()
        for (code in layout.listInstalledProvinceCodes()) {
            val file = layout.overlayDbFile(code)
            if (file.exists()) sources.add(SqliteOverlayDataSource(file))
        }
        val national = layout.nationalOverlayDbFile()
        if (national.exists()) sources.add(SqliteOverlayDataSource(national))
        return sources
    }
}
