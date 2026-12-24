package com.smap.core.ai.di

import android.content.Context
import com.smap.core.ai.nlu.AssetQueryNluModelSource
import com.smap.core.ai.nlu.OnnxQueryNluEngine
import com.smap.core.domain.nlu.QueryNluEngine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AiModule {
    @Provides
    @Singleton
    fun provideQueryNluEngine(
        @ApplicationContext context: Context
    ): QueryNluEngine = OnnxQueryNluEngine(AssetQueryNluModelSource(context.assets))
}
