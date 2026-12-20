package io.github.bropines.birdsocks.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import appctr.Appctr

/**
 * Sleep / wake policy for keeping the NetBird daemon reachable during Doze:
 * - OFF: no wake lock; relies on screen-on and Doze-exit network nudges.
 * - PERIODIC: Doze-allowed alarm every 10 min holding a partial wake lock for 20 s.
 * - ALWAYS: holds a session-long partial wake lock while the service runs.
 */
object SleepMode {
    private const val TAG = "SleepMode"
    private const val ACTION_WAKE = "io.github.bropines.birdsocks.action.SLEEP_WAKE"
    private const val PERIODIC_INTERVAL_MS = 10 * 60_000L
    private const val PERIODIC_HOLD_MS = 20_000L
    private const val REQUEST_CODE = 4202

    @Volatile private var sessionLock: PowerManager.WakeLock? = null

    fun apply(context: Context) {
        val mode = GlobalSettings.getSleepMode(context)
        if (!GlobalSettings.wasRunning(context)) {
            releaseAll(context)
            return
        }
        when (mode) {
            GlobalSettings.SLEEP_ALWAYS -> {
                cancelAlarm(context)
                acquireSession(context)
            }
            GlobalSettings.SLEEP_PERIODIC -> {
                releaseSession()
                scheduleAlarm(context)
            }
            else -> {
                releaseAll(context)
            }
        }
    }

    fun releaseAll(context: Context) {
        cancelAlarm(context)
        releaseSession()
    }

    fun nudgeDaemon() {
        if (Appctr.isRunning()) {
            runCatching { Appctr.networkChanged() }
        }
    }

    private fun acquireSession(context: Context) {
        val existing = sessionLock
        if (existing?.isHeld == true) return
        val pm = context.getSystemService(PowerManager::class.java) ?: return
        val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "birdsocks:session").apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
        sessionLock = lock
    }

    private fun releaseSession() {
        runCatching { sessionLock?.takeIf { it.isHeld }?.release() }
        sessionLock = null
    }

    private fun scheduleAlarm(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val at = SystemClock.elapsedRealtime() + PERIODIC_INTERVAL_MS
        val pi = pendingIntent(context)
        runCatching {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            }
        }.onFailure { Log.w(TAG, "sleep alarm failed: ${it.message}") }
    }

    private fun cancelAlarm(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(pendingIntent(context)) }
    }

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, REQUEST_CODE,
            Intent(context, WakeReceiver::class.java).setAction(ACTION_WAKE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    class WakeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val app = context.applicationContext
            if (!GlobalSettings.wasRunning(app) || GlobalSettings.getSleepMode(app) != GlobalSettings.SLEEP_PERIODIC) {
                cancelAlarm(app)
                return
            }
            val pm = app.getSystemService(PowerManager::class.java)
            if (pm != null && !pm.isInteractive) {
                val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "birdsocks:periodic").apply {
                    setReferenceCounted(false)
                    runCatching { acquire(PERIODIC_HOLD_MS) }
                }
                if (Appctr.isRunning()) {
                    nudgeDaemon()
                }
                // Wake lock automatically releases after PERIODIC_HOLD_MS.
                Log.d(TAG, "periodic wake acquired=${lock.isHeld}")
            }
            scheduleAlarm(app)
        }
    }
}
