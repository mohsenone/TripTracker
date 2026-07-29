package com.peaks.tracker

import android.app.Application
import android.content.Context
import android.util.Log
import com.adivery.sdk.Adivery
import com.peaks.tracker.data.util.LocaleHelper
import com.peaks.tracker.di.AppContainer
import com.peaks.tracker.ui.ads.AdConfig
import com.peaks.tracker.ui.i18n.AppStrings
import org.osmdroid.config.Configuration
import java.io.File
// BuildConfig is in the same package

class PeaksApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleHelper.wrapWithPrefs(base))
    }

    override fun onCreate() {
        super.onCreate()
        // Must keep configuration-wrapped context (not bare applicationContext).
        AppStrings.init(LocaleHelper.wrapWithPrefs(this))
        container = AppContainer(this)

        // Adivery monetization — configure once at process start (see docs.adivery.com/android).
        try {
            Adivery.setLoggingEnabled(AdConfig.useDemoPlacements || BuildConfig.DEBUG)
            Adivery.configure(this, AdConfig.appId)
            Log.i(
                "Adivery",
                "configured appId=${AdConfig.appId} demo=${AdConfig.useDemoPlacements}"
            )
        } catch (t: Throwable) {
            Log.e("Adivery", "configure failed", t)
        }

        // Load osmdroid configuration from shared preferences first (required for tile cache I/O).
        val osmPrefs = getSharedPreferences("osmdroid", Context.MODE_PRIVATE)
        Configuration.getInstance().load(this, osmPrefs)

        // Required once before any MapsForgeTileSource.createFromFiles() (OpenAndroMaps .map).
        try {
            org.osmdroid.mapsforge.MapsForgeTileSource.createInstance(this)
            Log.i("Mapsforge", "MapsForgeTileSource initialized")
        } catch (t: Throwable) {
            Log.e("Mapsforge", "MapsForgeTileSource.createInstance failed", t)
        }

        // Offline cache: store map tiles on disk so they survive app restarts
        // and can be reused without network (after an explicit download).
        val cache = File(getExternalFilesDir(null), "osmdroid")
        if (!cache.exists()) cache.mkdirs()
        Configuration.getInstance().apply {
            osmdroidTileCache = cache
            // Keep tiles cached indefinitely so offline downloads stay usable.
            expirationOverrideDuration = Long.MAX_VALUE
            // Large enough for full-country offline packs (Iran ~0.5–1.5 GB).
            tileFileSystemCacheMaxBytes = 3L * 1024L * 1024L * 1024L
            tileFileSystemCacheTrimBytes = 2L * 1024L * 1024L * 1024L
            cacheMapTileCount = (18 * 18).toShort()
            cacheMapTileOvershoot = 3.toShort()
            // Identifying user agent (required by many public tile CDNs).
            userAgentValue = "PeaksTracker/${BuildConfig.VERSION_NAME} ($packageName; outdoor hiking)"
            // Higher concurrency is fine for Esri CDN; bulk packs use our own OkHttp pool.
            tileDownloadThreads = 4
            tileFileSystemThreads = 4
            tileDownloadMaxQueueSize = 80
        }
    }

    companion object {
        fun from(context: android.content.Context): PeaksApplication =
            context.applicationContext as PeaksApplication
    }
}
