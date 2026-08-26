package com.peaks.tracker.data.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.peaks.tracker.MainActivity
import com.peaks.tracker.PeaksApplication
import com.peaks.tracker.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** 
 * Foreground location service while a hike track is being recorded.
 *
 * Keeps the process eligible for continuous multi-provider location under Doze / OEM limits.
 * Uses the shared [LocationService] from [AppContainer] (same stack as the map).
 * Waypoint appends still flow through [com.peaks.tracker.ui.map.MapViewModel]
 * (the single writer). This service must not append to the active track while
 * recording — it only holds the location stream and finalizes on notification Stop.
 * Stop prefers [com.peaks.tracker.di.AppContainer.liveActiveTrack] (in-memory,
 * every GPS append) over Room (throttled ~5s), then falls back to Room if the
 * holder is empty (process death / ViewModel never published).
 */
class TrackingLocationService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO)
    private var locationJob: Job? = null

    private val _isTracking = AtomicBoolean(false)
    private val _trackingId = AtomicReference<String?>(null)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (ACTION_STOP == intent?.action) {
            // Finalize the active track before stopping, so "Stop" in the shade truly
            // ends recording (saves the completed track + clears the active one) even
            // when the map ViewModel is not alive. Runs on the service scope, which is
            // only cancelled in onDestroy (i.e. after stopSelfSafely() here completes).
            scope.launch {
                try {
                    finalizeActiveTrackFromNotification()
                } finally {
                    stopSelfSafely()
                }
            }
            return START_NOT_STICKY
        }
        ensureChannel()
        startForeground(NOTIF_ID, buildNotification("GPS warming up…"))
        locationJob = scope.launch {
            try {
                val container = PeaksApplication.from(this@TrackingLocationService).container
                val locService = container.locationService
                val statusFlow = locService.statusFlow

                _isTracking.set(true)

                // Stay subscribed to the shared multi-provider stream so the location
                // stack keeps running under Doze / OEM limits even while the map UI
                // is gone. Waypoint recording is owned by MapViewModel — the single
                // writer for the active track. Appending here as well caused lost
                // updates: both components did read-modify-write on the same Room row
                // (INSERT .. REPLACE), so one writer's points were silently dropped.
                statusFlow.collect { }
            } catch (e: Exception) {
                Log.w(TAG, "location hold failed: ${e.message}")
            }
        }

        return START_STICKY
    }

    /**
     * Complete + clear active track so "Stop" in the shade really ends recording.
     * Reads the ViewModel's live snapshot first (covers the unsaved ~5s window),
     * then Room. Optionally appends a last GPS fix onto that snapshot.
     */
    private suspend fun finalizeActiveTrackFromNotification() {
        try {
            val container = PeaksApplication.from(this).container
            val repo = container.trackRepository
            val locService = container.locationService
            val active = selectTrackToFinalize(
                liveActive = container.liveActiveTrack.value,
                roomActive = repo.getActiveTrack()
            )
            if (active != null) {
                // Last-known fix must NOT abort finalization if missing.
                val lastLoc = locService.getLastStatus()
                val withLastFix = if (lastLoc != null && lastLoc.hasFix) {
                    appendNewerFix(
                        track = active,
                        lat = lastLoc.lat,
                        lon = lastLoc.lon,
                        elevation = lastLoc.altitude,
                        source = lastLoc.provider,
                        timeMs = lastLoc.timeMs
                    )
                } else {
                    active
                }
                val fallbackName =
                    "Track ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(withLastFix.startTime))}"
                val completed = withLastFix.copy(
                    endTime = System.currentTimeMillis(),
                    name = withLastFix.peakName?.takeIf { it.isNotBlank() }
                        ?: withLastFix.name.takeIf { it.isNotBlank() }
                        ?: fallbackName
                )
                repo.saveTrack(completed)
                repo.saveActiveTrack(null)
                container.liveActiveTrack.value = null
                Log.i(TAG, "notification stop finalized track ${completed.id}")
            } else {
                repo.saveActiveTrack(null)
                container.liveActiveTrack.value = null
            }
            container.notifyTrackingStopped()
        } catch (e: Exception) {
            Log.e(TAG, "finalizeActiveTrack failed", e)
        }
    }

    override fun onDestroy() {
        locationJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun stopSelfSafely() {
        locationJob?.cancel()
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.tracking_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.tracking_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, TrackingLocationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.tracking_notif_title))
            .setContentText(text)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.tracking_action_stop), stop)
            .build()
    }

    companion object {
        private const val TAG = "TrackingLocationSvc"
        private const val CHANNEL_ID = "peaks_tracking"
        /** Foreground notification id — public so instrumented tests can assert it. */
        const val NOTIF_ID = 4202
        const val ACTION_STOP = "com.peaks.tracker.tracking.STOP"

        fun start(context: Context) {
            val intent = Intent(context, TrackingLocationService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.e(TAG, "start failed", e)
            }
        }

        /**
         * Stop FGS after the caller already finalized the track (MapViewModel.stopTracking).
         * Does **not** re-finalize — use notification [ACTION_STOP] for shade "Stop".
         */
        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, TrackingLocationService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "stop failed", e)
            }
        }
    }
}