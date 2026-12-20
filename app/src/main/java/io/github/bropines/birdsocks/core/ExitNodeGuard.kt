package io.github.bropines.birdsocks.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.models.NbConnState
import io.github.bropines.birdsocks.models.NbStatus
import io.github.bropines.birdsocks.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Watches the active exit node's routing peer in the background. If it stays
 * unreachable for 20 s while NetBird is connected, posts an actionable
 * notification: "Go direct until it's back" (pauses the exit node and
 * re-selects it automatically when the peer comes back online) or "Turn off".
 */
object ExitNodeGuard {
    private const val CHANNEL_ID = "exit_guard"
    private const val NOTIF_ID = 43
    private const val GRACE_MS = 20_000L

    private const val ACTION_PAUSE = "io.github.bropines.birdsocks.action.EXIT_GUARD_PAUSE"
    private const val ACTION_DISABLE = "io.github.bropines.birdsocks.action.EXIT_GUARD_DISABLE"

    private const val KEY_PAUSED_ID = "exit_guard_paused_id"

    private var graceJob: Job? = null
    @Volatile private var alertedExitId: String? = null

    fun pausedExitId(context: Context): String = GlobalSettings.getString(context, KEY_PAUSED_ID, "")
    private fun setPausedExitId(context: Context, id: String) = GlobalSettings.setString(context, KEY_PAUSED_ID, id)

    fun clearAlert(context: Context) {
        graceJob?.cancel()
        graceJob = null
        alertedExitId = null
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
    }

    fun onStatus(context: Context, status: NbStatus) {
        val app = context.applicationContext
        if (!GlobalSettings.isExitNodeGuardEnabled(app) || status.state != NbConnState.Connected) {
            clearAlert(app)
            return
        }
        val networks = NetbirdState.networksFlow.value
        val pausedId = pausedExitId(app)

        // If we paused an exit node earlier, re-enable it once its routing peer is online again.
        if (pausedId.isNotEmpty()) {
            val net = networks.firstOrNull { it.id == pausedId }
            val backOnline = net != null && status.fullStatus.peers.any { it.connected && net.routedBy(it) }
            if (backOnline) {
                setPausedExitId(app, "")
                clearAlert(app)
                BirdSocksApp.scope.launch {
                    runCatching { Netbird.selectNetworks(listOf(pausedId), append = true) }
                        .onSuccess {
                            AppctrLog.info("ExitNodeGuard: exit node back online, re-enabled")
                            runCatching { NetbirdState.networksFlow.value = Netbird.networks() }
                        }
                }
            }
            return
        }

        val activeExit = networks.firstOrNull { it.selected && it.isExitNode }
        if (activeExit == null) {
            clearAlert(app)
            return
        }
        val routingPeers = status.fullStatus.peers.filter { activeExit.routedBy(it) }
        val online = routingPeers.any { it.connected }
        if (online) {
            clearAlert(app)
            return
        }

        if (alertedExitId == activeExit.id || graceJob?.isActive == true) return
        graceJob = BirdSocksApp.scope.launch {
            delay(GRACE_MS)
            val latestStatus = NetbirdState.statusFlow.value ?: return@launch
            val latestExit = NetbirdState.networksFlow.value.firstOrNull { it.id == activeExit.id && it.selected } ?: return@launch
            if (latestStatus.state != NbConnState.Connected) return@launch
            if (latestStatus.fullStatus.peers.any { it.connected && latestExit.routedBy(it) }) return@launch

            if (GlobalSettings.isExitNodeGuardAutoDirect(app)) {
                setPausedExitId(app, latestExit.id)
                runCatching { Netbird.deselectNetworks(listOf(latestExit.id)) }
                runCatching { NetbirdState.networksFlow.value = Netbird.networks() }
                AppctrLog.info("ExitNodeGuard: auto-switched to direct while exit node is offline")
                return@launch
            }

            alertedExitId = latestExit.id
            val peerName = routingPeers.firstOrNull()?.shortName ?: latestExit.range
            postAlert(app, latestExit.id, peerName)
        }
    }

    private fun postAlert(context: Context, exitId: String, name: String) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.nb_exit_guard_channel),
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
        val open = PendingIntent.getActivity(
            context, 4300,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pause = PendingIntent.getBroadcast(
            context, 4301,
            Intent(context, ActionReceiver::class.java).setAction(ACTION_PAUSE).putExtra("id", exitId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val disable = PendingIntent.getBroadcast(
            context, 4302,
            Intent(context, ActionReceiver::class.java).setAction(ACTION_DISABLE).putExtra("id", exitId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setContentTitle(context.getString(R.string.nb_exit_guard_title))
            .setContentText(context.getString(R.string.nb_exit_guard_body, name))
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.nb_exit_guard_pause), pause)
            .addAction(0, context.getString(R.string.nb_exit_guard_disable), disable)
            .build()
        nm.notify(NOTIF_ID, n)
    }

    class ActionReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val app = context.applicationContext
            val id = intent.getStringExtra("id") ?: return
            clearAlert(app)
            when (intent.action) {
                ACTION_PAUSE -> {
                    setPausedExitId(app, id)
                    BirdSocksApp.scope.launch {
                        runCatching { Netbird.deselectNetworks(listOf(id)) }
                        runCatching { NetbirdState.networksFlow.value = Netbird.networks() }
                    }
                }
                ACTION_DISABLE -> {
                    setPausedExitId(app, "")
                    BirdSocksApp.scope.launch {
                        runCatching { Netbird.deselectNetworks(listOf(id)) }
                        runCatching { NetbirdState.networksFlow.value = Netbird.networks() }
                    }
                }
            }
        }
    }
}

private object AppctrLog {
    fun info(msg: String) = runCatching { appctr.Appctr.logAndroid("INFO", "CORE", msg) }
}
