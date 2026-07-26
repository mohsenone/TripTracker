package com.peaks.tracker.data.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.peaks.tracker.MainActivity
import com.peaks.tracker.PeaksApplication
import com.peaks.tracker.R
import com.peaks.tracker.data.model.Waypoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Foreground location service while a hike track is being recorded.
 *
 * Keeps the process eligible for continuous multi-provider location under Doze / OEM limits.
 * Uses the shared [LocationService] from [AppContainer] (same stack as the map).
 * Waypoint appends still flow through [com.peaks.tracker.ui.map.MapViewModel];
 * this service's job is process priority + user-visible recording state.
 *
 * Notification "Stop" finalizes the active track in the DB so recording truly ends
 * even if the map ViewModel is not alive.
 */
class TrackingLocationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var locationJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                finalizeActiveTrackFromNotification()
                stopSelfSafely()
                return START_NOT_STICKY
            }
        }

        val notification = buildNotification(getString(R.string.tracking_notif_body))
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIF_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
            try {
                startForeground(NOTIF_ID, notification)
            } catch (e2: Exception) {
                Log.e(TAG, "startForeground fallback failed", e2)
            }
        }

        // Hold a collector on the *shared* LocationService so FGS is linked to the
        // same provider stack as the map (no second multi-provider subscription).
        locationJob?.cancel()
        locationJob = scope.launch(Dispatchers.IO) {
            try {
                val ls = PeaksApplication.from(this@TrackingLocationService).container.locationService
                val repo = PeaksApplication.from(this@TrackingLocationService).container.trackRepository
                ls.getLocationUpdates(2_000L).collect { status ->
                    if (status.hasFix) {
                        // Also update active track so that if UI is dead, we still track
                        val active = repo.getActiveTrack()
                        if (active != null) {
                            val wp = Waypoint(
                                lat = status.lat,
                                lon = status.lon,
                                elevation = status.altitude ?: 0.0,
                                source = "gps",
                                timestamp = status.timeMs
                            )
                            val updated = active.copy(waypoints = active.waypoints + wp)
                            repo.saveActiveTrack(updated)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "location hold failed: ${e.message}")
            }
        }

        return START_STICKY
    }

    /**
     * Complete + clear active track so "Stop" in the shade really ends recording.
     * Also adds a final waypoint from the latest location if available to avoid losing
     * the last few seconds of GPS data that might only be in memory.
     */
    private fun finalizeActiveTrackFromNotification() {
        try {
            val container = PeaksApplication.from(this).container
            val repo = container.trackRepository
            val locService = container.locationService
            val active = repo.getActiveTrack()
            if (active != null) {
                // Optionally add a fresh waypoint from the latest location
                val lastLoc = locService.getLastStatus() ?: return
                if (lastLoc.hasFix) {
                    val lastWpTime = active.waypoints.lastOrNull()?.timestamp ?: 0L
                    if (lastLoc.timeMs > lastWpTime) {
                        val wp = Waypoint(
                            lat = lastLoc.lat,
                            lon = lastLoc.lon,
                            elevation = lastLoc.altitude ?: 0.0,
                            source = lastLoc.provider,
                            timestamp = lastLoc.timeMs
                        )
                        val updated = active.copy(waypoints = active.waypoints + wp)
                        repo.saveActiveTrack(updated) // update in-memory active track
                    }
                }
                val fallbackName =
                    "Track ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(active.startTime))}"
                val completed = active.copy(
                    endTime = System.currentTimeMillis(),
                    name = active.peakName?.takeIf { it.isNotBlank() }
                        ?: active.name.takeIf { it.isNotBlank() }
                        ?: fallbackName
                )
                repo.saveTrack(completed)
                repo.saveActiveTrack(null)
                Log.i(TAG, "notification stop finalized track ${completed.id}")
            } else {
                repo.saveActiveTrack(null)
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
        private const val NOTIF_ID = 4202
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
