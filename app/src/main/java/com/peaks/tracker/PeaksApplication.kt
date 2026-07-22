package com.peaks.tracker

import android.app.Application
import android.content.Context
import com.peaks.tracker.di.AppContainer
import org.osmdroid.config.Configuration
import java.io.File

class PeaksApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        // Load osmdroid configuration from shared preferences first (required for tile cache I/O).
        val osmPrefs = getSharedPreferences("osmdroid", Context.MODE_PRIVATE)
        Configuration.getInstance().load(this, osmPrefs)

        // Offline cache: store map tiles on disk so they survive app restarts
        // and can be reused without network (after an explicit download).
        val cache = File(getExternalFilesDir(null), "osmdroid")
        if (!cache.exists()) cache.mkdirs()
        Configuration.getInstance().apply {
            osmdroidTileCache = cache
            // Keep tiles cached indefinitely (don't auto-prune).
            expirationOverrideDuration = Long.MAX_VALUE
            // OSM tile usage policy requires an identifying user agent.
            userAgentValue = "PeaksTracker/2.1 (${packageName})"
            tileDownloadThreads = 2
            tileFileSystemThreads = 4
            tileDownloadMaxQueueSize = 40
        }
    }

    companion object {
        fun from(context: android.content.Context): PeaksApplication =
            context.applicationContext as PeaksApplication
    }
}
