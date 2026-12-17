package com.smap.core.location.di

import android.content.Context
import com.google.android.gms.location.LocationServices
import com.smap.core.location.AndroidFusedLocationSource
import com.smap.core.location.AndroidSpeechRecognizerService
import com.smap.core.location.AndroidVietnameseTtsSpeaker
import com.smap.core.location.DevGpsSimulatorController
import com.smap.core.location.GpsNoiseFilter
import com.smap.core.location.LocationSource
import com.smap.core.location.VoiceAlertSpeaker
import com.smap.core.location.VoiceSearchRecognizer
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object LocationModule {
    @Provides
    @Singleton
    fun provideGpsNoiseFilter(): GpsNoiseFilter = GpsNoiseFilter()

    @Provides
    @Singleton
    fun provideLocationSource(
        @ApplicationContext context: Context,
        noiseFilter: GpsNoiseFilter
    ): LocationSource = AndroidFusedLocationSource(
        fusedClient = LocationServices.getFusedLocationProviderClient(context.applicationContext),
        noiseFilter = noiseFilter
    )

    @Provides
    @Singleton
    fun provideDevGpsSimulatorController(): DevGpsSimulatorController = DevGpsSimulatorController()

    @Provides
    @Singleton
    fun provideVoiceAlertSpeaker(
        @ApplicationContext context: Context
    ): VoiceAlertSpeaker = AndroidVietnameseTtsSpeaker(context)

    @Provides
    @Singleton
    fun provideVoiceSearchRecognizer(
        @ApplicationContext context: Context
    ): VoiceSearchRecognizer = AndroidSpeechRecognizerService(context)
}
