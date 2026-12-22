package com.smap.android

import android.app.Application
import com.smap.core.data.province.MultiProvinceTileInterceptor
import com.smap.core.data.province.MultiProvinceTileSource
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

@HiltAndroidApp
class SMapApplication : Application() {
    @Inject
    lateinit var multiProvinceTileSource: MultiProvinceTileSource

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        MapLibre.setConnected(true)
        HttpRequestUtil.setOkHttpClient(MultiProvinceTileInterceptor.createHttpClient(multiProvinceTileSource))
    }
}
