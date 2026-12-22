package com.smap.core.location.di

import android.content.Context
import android.location.LocationManager
import com.google.android.gms.location.LocationServices
import com.smap.core.database.dao.TripDao
import com.smap.core.database.datastore.UserPreferencesDataStore
import com.smap.core.location.AndroidFusedLocationSource
import com.smap.core.location.AndroidNavigationServiceLauncher
import com.smap.core.location.AndroidNavigationVoiceAlertFormatter
import com.smap.core.location.AndroidSpeechRecognizerService
import com.smap.core.location.AndroidVietnameseTtsSpeaker
import com.smap.core.location.GpsNoiseFilter
import com.smap.core.location.LiveNavigationRunner
import com.smap.core.location.LocationSource
import com.smap.core.location.NavigationServiceLauncher
import com.smap.core.location.NavigationVoiceAlertFormatter
import com.smap.core.location.SimulatedLocationSource
import com.smap.core.location.VoiceAlertSpeaker
import com.smap.core.location.VoiceSearchRecognizer
import com.smap.core.navigation.NavigationSafetyDataProvider
import com.smap.core.navigation.NavigationSessionController
import com.smap.core.routing.OfflineRoutingEngine
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.Optional
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
interface OptionalLocationBindingsModule {
    @BindsOptionalOf
    fun bindSimulatedLocationSource(): SimulatedLocationSource

    @BindsOptionalOf
    fun bindNavigationSafetyDataProvider(): NavigationSafetyDataProvider
}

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
        noiseFilter = noiseFilter,
        locationManager = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager,
        permissionChecker = { AndroidFusedLocationSource.hasLocationPermission(context.applicationContext) }
    )

    @Provides
    @Singleton
    fun provideVoiceAlertSpeaker(
        @ApplicationContext context: Context
    ): VoiceAlertSpeaker = AndroidVietnameseTtsSpeaker(context)

    @Provides
    @Singleton
    fun provideNavigationVoiceAlertFormatter(
        @ApplicationContext context: Context
    ): NavigationVoiceAlertFormatter = AndroidNavigationVoiceAlertFormatter(context.applicationContext)

    @Provides
    @Singleton
    fun provideVoiceSearchRecognizer(
        @ApplicationContext context: Context
    ): VoiceSearchRecognizer = AndroidSpeechRecognizerService(context)

    @Provides
    @Singleton
    fun provideNavigationSessionController(
        routingEngine: OfflineRoutingEngine
    ): NavigationSessionController = NavigationSessionController(routingEngine)

    @Provides
    @Singleton
    fun provideNavigationServiceLauncher(
        @ApplicationContext context: Context
    ): NavigationServiceLauncher = AndroidNavigationServiceLauncher(context.applicationContext)

    @Suppress("LongParameterList")
    @Provides
    @Singleton
    fun provideLiveNavigationRunner(
        sessionController: NavigationSessionController,
        locationSource: LocationSource,
        simulatedLocationSource: Optional<SimulatedLocationSource>,
        preferencesDataStore: UserPreferencesDataStore,
        serviceLauncher: NavigationServiceLauncher,
        voiceAlertSpeaker: VoiceAlertSpeaker,
        voiceFormatter: NavigationVoiceAlertFormatter,
        safetyDataProvider: Optional<NavigationSafetyDataProvider>,
        tripDao: TripDao
    ): LiveNavigationRunner = LiveNavigationRunner(
        sessionController = sessionController,
        locationSource = locationSource,
        simulatedLocationSource = simulatedLocationSource.orElse(null),
        preferencesDataStore = preferencesDataStore,
        serviceLauncher = serviceLauncher,
        voiceAlertSpeaker = voiceAlertSpeaker,
        voiceFormatter = voiceFormatter,
        safetyDataProvider = safetyDataProvider.orElse(null),
        tripDao = tripDao
    )
}
