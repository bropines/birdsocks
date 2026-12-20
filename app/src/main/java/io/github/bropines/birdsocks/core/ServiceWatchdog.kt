package io.github.bropines.birdsocks.core

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import appctr.Appctr
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.ui.MainActivity

/**
 * Periodic AlarmManager watchdog that notices when an aggressive OEM skin
 * killed BirdSocks' process while the user wanted it running (wasRunning).
 * If Android refuses the background foreground-service start, it posts a
 * single latched "Tap to reconnect" notification instead of failing silently.
 */
object ServiceWatchdog {
    private const val TAG = "ServiceWatchdog"
    private const val ACTION_TICK = "io.github.bropines.birdsocks.action.WATCHDOG_TICK"
    private const val INTERVAL_MS = 15 * 60_000L
    private const val REQUEST_CODE = 4201
    private const val CHANNEL_ID = "watchdog"
    private const val NOTIF_ID = 42

    fun schedule(context: Context) {
        if (!GlobalSettings.isServiceWatchdogEnabled(context) || !GlobalSettings.wasRunning(context)) {
            cancel(context)
            return
        }
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(context)
        val at = SystemClock.elapsedRealtime() + INTERVAL_MS
        runCatching {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            }
        }.onFailure { Log.w(TAG, "schedule failed: ${it.message}") }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(pendingIntent(context)) }
    }

    fun clearRevivalNotice(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
    }

    fun noteRevivalRefused(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.nb_watchdog_channel),
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
        val open = PendingIntent.getActivity(
            context, REQUEST_CODE,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setContentTitle(context.getString(R.string.nb_watchdog_notif_title))
            .setContentText(context.getString(R.string.nb_watchdog_notif_body))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        nm.notify(NOTIF_ID, n)
    }

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, REQUEST_CODE,
            Intent(context, WatchdogReceiver::class.java).setAction(ACTION_TICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    class WatchdogReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val app = context.applicationContext
            if (!GlobalSettings.isServiceWatchdogEnabled(app) || !GlobalSettings.wasRunning(app)) {
                cancel(app)
                return
            }
            if (Appctr.isRunning()) {
                clearRevivalNotice(app)
                schedule(app)
                return
            }
            val started = runCatching {
                ContextCompat.startForegroundService(
                    app,
                    Intent(app, NetbirdService::class.java).setAction(NetbirdService.ACTION_START)
                )
                true
            }.getOrElse { e ->
                Log.w(TAG, "background revival refused: ${e.message}")
                false
            }
            if (!started) noteRevivalRefused(app)
            schedule(app)
        }
    }
}
