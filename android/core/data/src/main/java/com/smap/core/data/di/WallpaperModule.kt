package com.smap.core.data.di

import android.content.Context
import com.smap.core.data.wallpaper.AppWallpaperRepository
import com.smap.core.data.wallpaper.FileAppWallpaperRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object WallpaperModule {
    @Provides
    @Singleton
    fun provideAppWallpaperRepository(
        @ApplicationContext context: Context
    ): AppWallpaperRepository = FileAppWallpaperRepository(
        File(context.filesDir, FileAppWallpaperRepository.WALLPAPERS_DIR_NAME)
    )
}
