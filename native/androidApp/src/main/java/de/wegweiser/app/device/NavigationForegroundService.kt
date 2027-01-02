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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import de.wegweiser.app.AppConfig
import de.wegweiser.app.MainActivity
import de.wegweiser.app.R
import de.wegweiser.app.RideState
import de.wegweiser.app.planning.RideHint
import de.wegweiser.app.planning.RideVoice
import de.wegweiser.app.planning.rideHint
import de.wegweiser.app.planning.rideNotice
import de.wegweiser.app.planning.spoken
import de.wegweiser.app.rideLog
import der.wegweiser.georouter.navigation.NavigationSessionController
import der.wegweiser.georouter.navigation.ProgressTracker
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Foreground service for navigation/tracking. Visible notification is mandatory
 * (Android 14+ FGS type location requires permission + declaration).
 */
class NavigationForegroundService : Service() {

    private var locationHandle: de.wegweiser.core.device.CloseablePort? = null
    private val handler = Handler(Looper.getMainLooper())
    private var shown: Pair<String, String>? = null

    /** Ohne neuen Standort wäre die letzte Ansage veraltet. */
    private val signalLost = Runnable { tell(stale = true) }

    private val scope = MainScope()
    private val speech by lazy { AndroidSpeechPort(this) { RideState.voiceFailed = true } }
    private var voice = RideVoice()
    private var voiceOf: NavigationSessionController? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                // Auch der „Beenden“-Knopf der Benachrichtigung beendet Session und Aufzeichnung.
                RideState.stopSession()
                locationHandle?.close()
                locationHandle = null
                handler.removeCallbacks(signalLost)
                speech.silence()
                scope.launch {
                    // Erst speichern: Ohne Dienst darf Android den Prozess jederzeit beenden.
                    withTimeoutOrNull(MAX_SAVING_MS) { rideLog.saving?.join() }
                    if (RideState.isNavigating) return@launch
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            else -> {
                startInForeground()
                startLocationIfPermitted()
            }
        }
        // Die Session lebt nur im Prozess: ein Neustart ohne sie wäre Tracking ohne Navigation.
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        ensureChannel()
        val notice = currentNotice(stale = false)
        shown = notice
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification(notice), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIFICATION_ID, notification(notice))
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Ausgeschaltet heißt sofort still, auch mitten im Satz.
        scope.launch { snapshotFlow { AppConfig.voice }.collect { on -> if (on) speech.warmUp() else speech.silence() } }
    }

    private fun currentHint(stale: Boolean): RideHint =
        rideHint(RideState.progress, RideState.offRoute, stale, rejoinTaken = RideState.rejoinGeometry != null)

    private fun currentNotice(stale: Boolean): Pair<String, String> {
        if (!AndroidLocationPort.hasLocationPermission(this)) return "Standort nicht erlaubt" to "Ohne Standort gibt es keine Ansagen"
        return rideNotice(currentHint(stale), RideState.remainingSentence())
    }

    /** Neuer Stand der Fahrt: in der Benachrichtigung zeigen und, wenn es etwas zu sagen gibt, ansagen. */
    private fun tell(stale: Boolean) {
        show(currentNotice(stale))
        val session = RideState.session ?: return
        if (session !== voiceOf) {
            voiceOf = session
            voice = RideVoice()
        }
        // Auch stumm mitzählen: Nach dem Einschalten wird nichts Überholtes nachgeholt.
        val line = voice.next(currentHint(stale).spoken(RideState.progress), onWayBack = RideState.rejoinGeometry != null) ?: return
        if (AppConfig.voice) scope.launch { RideState.voiceFailed = !speech.speak(line.text, queue = line.after) }
    }

    /** Nur bei geändertem Text, sonst arbeitet das System bei jedem Standort umsonst. */
    private fun show(notice: Pair<String, String>) {
        if (notice == shown || !RideState.isNavigating) return
        shown = notice
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(notice))
    }

    private fun notification(notice: Pair<String, String>): Notification {
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, NavigationForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Die laufende App nach vorn holen, statt eine zweite darüber zu öffnen.
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(getColor(R.color.volt))
            .setContentTitle(notice.first)
            .setContentText(notice.second)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .addAction(0, "Beenden", stop)
            .build()
    }

    private fun ensureChannel() {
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
    }

    private fun startLocationIfPermitted() {
        if (!AndroidLocationPort.hasLocationPermission(this)) return
        locationHandle?.close()
        // B2: Fixes in den Ride-Controller (NavigationTracker + SharedState), nicht verwerfen.
        locationHandle = AndroidLocationPort(this).requestUpdates { fix ->
            RideState.onFix(fix)
            tell(stale = false)
            handler.removeCallbacks(signalLost)
            handler.postDelayed(signalLost, ProgressTracker.MAX_FIX_AGE_MS)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(signalLost)
        locationHandle?.close()
        scope.cancel()
        speech.shutdown()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "wegweiser_navigation"
        const val NOTIFICATION_ID = 4211
        private const val MAX_SAVING_MS = 10_000L
        const val ACTION_STOP = "de.wegweiser.app.action.STOP_NAVIGATION"

        /**
         * Startet den Dienst nur mit Standortberechtigung: ab Android 14 wirft startForeground()
         * mit Typ location sonst eine SecurityException. false = nicht gestartet.
         */
        fun start(context: Context): Boolean {
            if (!AndroidLocationPort.hasLocationPermission(context)) return false
            val intent = Intent(context, NavigationForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            return true
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, NavigationForegroundService::class.java).setAction(ACTION_STOP),
            )
        }
    }
}
