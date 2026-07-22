package com.peaks.tracker.di

import android.content.Context
import com.peaks.tracker.data.location.LocationService
import com.peaks.tracker.data.map.OfflineMapManager
import com.peaks.tracker.data.network.NetworkMonitor
import com.peaks.tracker.data.repository.PeakRepository
import com.peaks.tracker.data.repository.TrackRepository
import com.peaks.tracker.data.sensors.CompassSensor
import com.peaks.tracker.data.util.PrefsManager

/**
 * Lightweight service locator for shared dependencies.
 * NetworkMonitor is created before OfflineMapManager so download online-checks work.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val prefs: PrefsManager by lazy { PrefsManager(appContext) }
    val peakRepository: PeakRepository by lazy { PeakRepository(appContext) }
    val trackRepository: TrackRepository by lazy { TrackRepository(appContext) }
    val locationService: LocationService by lazy { LocationService(appContext) }
    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(appContext) }
    val offlineMapManager: OfflineMapManager by lazy {
        OfflineMapManager(appContext, networkMonitor)
    }
    val compassSensor: CompassSensor by lazy { CompassSensor(appContext) }
}