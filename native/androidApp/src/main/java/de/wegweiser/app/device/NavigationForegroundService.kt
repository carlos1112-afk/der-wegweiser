package de.wegweiser.app.device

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
import androidx.core.app.NotificationCompat
import de.wegweiser.app.MainActivity
import de.wegweiser.app.R

/**
 * Foreground service for navigation/tracking. Visible notification is mandatory
 * (Android 14+ FGS type location requires permission + declaration).
 */
class NavigationForegroundService : Service() {

    private var locationHandle: de.wegweiser.core.device.CloseablePort? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                startInForeground()
                startLocationIfPermitted()
            }
        }
        return START_STICKY
    }

    private fun startInForeground() {
        val channelId = ensureChannel()
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, NavigationForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Der Wegweiser – Navigation")
            .setContentText(
                if (AndroidLocationPort.hasLocationPermission(this)) {
                    "Warte auf Standort"
                } else {
                    "Keine Standortberechtigung — kein Tracking"
                },
            )
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .addAction(android.R.drawable.ic_media_pause, "Beenden", stopIntent)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Navigation",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Navigation und Tracking"
            }
            manager.createNotificationChannel(channel)
        }
        return CHANNEL_ID
    }

    private fun startLocationIfPermitted() {
        if (!AndroidLocationPort.hasLocationPermission(this)) return
        locationHandle?.close()
        // B2: Fixes in den Ride-Controller (NavigationTracker + SharedState), nicht verwerfen.
        locationHandle = AndroidLocationPort(this).requestUpdates { fix ->
            de.wegweiser.app.RideState.onFix(fix)
        }
    }

    override fun onDestroy() {
        locationHandle?.close()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "wegweiser_navigation"
        const val NOTIFICATION_ID = 4211
        const val ACTION_STOP = "de.wegweiser.app.action.STOP_NAVIGATION"

        fun start(context: Context) {
            val intent = Intent(context, NavigationForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, NavigationForegroundService::class.java).setAction(ACTION_STOP),
            )
        }
    }
}
