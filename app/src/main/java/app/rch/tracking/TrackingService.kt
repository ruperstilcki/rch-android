package app.rch.tracking

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import app.rch.AppLocale
import app.rch.MainActivity
import app.rch.R
import app.rch.RchApp
import app.rch.domain.MainMetric
import app.rch.domain.RecordingStats
import app.rch.domain.Sport
import app.rch.domain.rules
import app.rch.ui.common.label
import app.rch.util.Format

/**
 * Keeps the app alive while recording, with the screen off (SPEC §5.1): a foreground service of
 * type `location` with a notification that shows the time and distance. The recording itself is in
 * [Recorder]; this service only holds the notification and a wake lock.
 */
class TrackingService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val recorder = (application as RchApp).container.recorder
        when (intent?.action) {
            ACTION_PAUSE -> recorder.pause()
            ACTION_RESUME -> recorder.resume()
        }
        val active = recorder.state.value as? RecordingState.Active
        val notification = RecordingNotifications(this).build(active?.sport ?: Sport.RUN, active?.stats ?: RecordingStats())
        try {
            ServiceCompat.startForeground(
                this,
                RecordingNotifications.ID,
                notification,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
            )
        } catch (_: Exception) {
            // Not allowed now (location permission taken away): the recording goes on while the app is open.
            stopSelf()
            return START_NOT_STICKY
        }
        if (active == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rch:recording")
                .apply { acquire(MAX_RECORDING_MS) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PAUSE = "app.rch.action.PAUSE"
        const val ACTION_RESUME = "app.rch.action.RESUME"
        private const val MAX_RECORDING_MS = 24 * 60 * 60 * 1000L
    }
}

/** The recording notification, in the app language. */
class RecordingNotifications(context: Context) {
    private val app = context.applicationContext

    fun build(sport: Sport, stats: RecordingStats): Notification {
        val ctx = AppLocale.wrap(app)
        val locale = ctx.resources.configuration.locales[0]
        ensureChannel(ctx)
        val paused = stats.manualPaused || stats.autoPaused
        val title = ctx.getString(R.string.notification_title, ctx.getString(sport.label), Format.km(stats.distanceM, locale))
        val text = when {
            stats.manualPaused -> ctx.getString(R.string.record_paused)
            stats.autoPaused -> ctx.getString(R.string.record_auto_paused)
            sport.rules.metric == MainMetric.SPEED ->
                ctx.getString(R.string.notification_speed, Format.speed(stats.avgSpeed, locale))
            else -> ctx.getString(R.string.notification_pace, Format.pace(stats.avgSpeed))
        }
        val open = PendingIntent.getActivity(
            app, 0,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val (actionLabel, action) = if (stats.manualPaused) {
            ctx.getString(R.string.record_resume) to TrackingService.ACTION_RESUME
        } else {
            ctx.getString(R.string.record_pause) to TrackingService.ACTION_PAUSE
        }
        val toggle = PendingIntent.getService(
            app, 1,
            Intent(app, TrackingService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rch)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .apply {
                if (paused) {
                    setShowWhen(false)
                } else {
                    // The system counts the seconds, so the notification only changes every few seconds.
                    setShowWhen(true).setUsesChronometer(true).setWhen(System.currentTimeMillis() - stats.timerMs(sport))
                }
            }
            .addAction(0, actionLabel, toggle)
            .build()
    }

    @SuppressLint("MissingPermission") // checked: areNotificationsEnabled is false without it
    fun update(sport: Sport, stats: RecordingStats) {
        val manager = NotificationManagerCompat.from(app)
        if (manager.areNotificationsEnabled()) manager.notify(ID, build(sport, stats))
    }

    private fun ensureChannel(ctx: Context) {
        val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(ctx.getString(R.string.notification_channel))
            .setShowBadge(false)
            .build()
        NotificationManagerCompat.from(app).createNotificationChannel(channel)
    }

    companion object {
        const val ID = 1
        private const val CHANNEL = "recording"
    }
}
