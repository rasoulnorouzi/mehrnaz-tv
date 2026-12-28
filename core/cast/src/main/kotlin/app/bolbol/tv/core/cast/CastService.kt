package app.bolbol.tv.core.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The Application implements this so the service reaches the one [CastManager]. */
interface CastManagerOwner {
    val castManager: CastManager
}

/**
 * Keeps the phone working while a TV plays: the TV may be reading the film through it. Foreground (notification with
 * pause and stop), holding a wake lock and a Wi-Fi lock. Ends itself with the session.
 */
class CastService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var watching = false
    private var lastStartId = 0
    private val manager get() = (application as CastManagerOwner).castManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // Always first: a service started with startForegroundService must do this even if it is about to stop.
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(manager.session.value), type)
        } catch (e: RuntimeException) {
            Log.i("MehrnazCast", "not foreground: ${e.message}")
        }
        when (intent?.action) {
            ACTION_TOGGLE -> manager.togglePlayPause()
            ACTION_STOP -> manager.stop()
        }
        if (!watching) {
            watching = true
            acquireLocks()
            scope.launch {
                manager.session.map { s -> s?.copy(positionMs = 0) }.distinctUntilChanged().collect { s ->
                    if (s == null) {
                        ServiceCompat.stopForeground(this@CastService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf(lastStartId) // a newer start (casting again at once) keeps it
                    } else {
                        try {
                            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(s))
                        } catch (_: SecurityException) {
                            // API 33+ without the notification permission: casting works, only without the notification.
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(s: CastSession?): Notification {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(NotificationChannel(CHANNEL, "پخش روی تلویزیون", NotificationManager.IMPORTANCE_LOW))
        }
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_cast_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(s?.request?.title?.let { it.faTitle.ifBlank { it.title } } ?: "پخش روی تلویزیون")
        if (s != null) {
            builder.setContentText(listOfNotNull(s.request.subtitleLine, s.target.name).joinToString(" · "))
            builder.addAction(0, if (s.isPlaying) "توقف" else "پخش", command(ACTION_TOGGLE, 1))
            builder.addAction(0, "پایان پخش روی تلویزیون", command(ACTION_STOP, 2))
        }
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            builder.setContentIntent(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        return builder.build()
    }

    private fun command(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, CastService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun acquireLocks() {
        try {
            wakeLock = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mehrnaz:cast")
                ?.apply { setReferenceCounted(false); acquire(MAX_HOLD_MS) }
            @Suppress("DEPRECATION")
            wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "mehrnaz:cast")?.apply { setReferenceCounted(false); acquire() }
        } catch (e: RuntimeException) {
            Log.i("MehrnazCast", "locks: ${e.message}")
        }
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 4_501
        private const val CHANNEL = "cast"
        private const val ACTION_TOGGLE = "app.mehrnaz.cast.TOGGLE"
        private const val ACTION_STOP = "app.mehrnaz.cast.STOP"
        private const val MAX_HOLD_MS = 6L * 60 * 60 * 1000

        internal fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, CastService::class.java))
            } catch (e: RuntimeException) {
                // API 31+ refuses a start from the background (next episode with the screen off): it is already running then.
                Log.i("MehrnazCast", "service: ${e.message}")
            }
        }
    }
}
