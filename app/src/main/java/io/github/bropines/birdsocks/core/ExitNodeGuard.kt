package io.github.bropines.birdsocks.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.models.NbConnState
import io.github.bropines.birdsocks.models.NbFullStatus
import io.github.bropines.birdsocks.models.NbPeer
import io.github.bropines.birdsocks.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * Watches the active exit node's routing peer in the background. If it stays
 * unreachable for 20 s while NetBird is connected, posts an actionable
 * notification: "Go direct until it's back" (pauses the exit node and
 * re-selects it automatically when the peer comes back online) or "Turn off".
 */
object ExitNodeGuard {
    private const val CHANNEL_ID = "exit_guard"
    private const val NOTIF_ID = 43
    private const val GRACE_MS = ExitFailover.FAILURE_SECONDS * 1000L

    private const val ACTION_PAUSE = "io.github.bropines.birdsocks.action.EXIT_GUARD_PAUSE"
    private const val ACTION_DISABLE = "io.github.bropines.birdsocks.action.EXIT_GUARD_DISABLE"

    private sealed interface Event
    private object Status : Event
    private object Refresh : Event
    private class Timeout(val due: Long) : Event
    private data class Action(val account: String, val id: String, val pause: Boolean) : Event
    private val events = MutableSharedFlow<Event>(extraBufferCapacity = 8)

    // A settings change cannot be dropped behind notification events in a full buffer.
    private val changes = MutableStateFlow(0L)
    fun refresh() { changes.update { it + 1 } }

    fun clearAlert(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
    }

    /**
     * One consumer for status, notification actions and timers. Read the networks
     * before judging the new revision. A failed RPC leaves the saved choice intact.
     */
    internal suspend fun watch(context: Context, link: (Boolean) -> NetworkLink?) = coroutineScope {
        val app = context.applicationContext
        val failover = ExitFailover()
        val grace = ExitAlertGrace()
        var profiles = NetworkProfiles()
        var appliedGeneration = -1L
        var underlay: NetworkLink? = null
        var policy: ExitGuardPolicy? = null
        var loaded: Pair<String, Long>? = null
        var retry: Pair<String, Long>? = null
        var timer: Job? = null
        var pending: Timeout? = null
        var timing: Pair<String, String>? = null
        var alerted = false

        fun dismiss() {
            grace.reset()
            timer?.cancel()
            timer = null
            pending = null
            retry = null
            timing = null
            if (alerted) clearAlert(app)
            alerted = false
        }

        fun schedule(after: Long = GRACE_MS) {
            val due = SystemClock.elapsedRealtime() + after
            if (pending?.due == due) return
            timer?.cancel()
            val timeout = Timeout(due)
            pending = timeout
            timer = launch {
                delay(after)
                events.emit(timeout)
            }
        }

        clearAlert(app)
        try {
            merge(
                NetbirdState.status.map { Status },
                combine(NetbirdState.profile, NetbirdState.network, NetbirdState.daemon, changes) { _, _, _, _ -> Refresh },
                events,
            ).collect { event ->
                RouteState.lock.withLock {
                    if (event is Timeout) {
                        if (pending !== event) return@collect
                        pending = null
                    }
                    val generation = changes.value
                    val profile = NetbirdState.profile.value
                    val action = event as? Action
                    val status = NetbirdState.status.value
                    if (status == null || status.state != NbConnState.Connected || !NetbirdState.isRunning) {
                        loaded = null
                        policy = null
                        failover.reset()
                        NetworkProfiles.active.value = null
                        RouteState.clear()
                        dismiss()
                        return@collect
                    }
                    var full = status.fullStatus
                    val account = full.localPeerState.pubKey
                    val revision = account to full.networksRevision
                    try {
                        if (account != policy?.account || profile != policy?.profile || event == Refresh ||
                            generation != appliedGeneration || NetworkProfiles.active.value?.second != policy?.rule?.id
                        ) {
                            profiles = NetworkProfiles.load(app, account)
                            val auto = profiles.enabled && profiles.pinned == null
                            underlay = if (auto || profiles.preventsAutoDirect) {
                                link(auto && profiles.entries.any { it.ssid.isNotEmpty() })
                            } else null
                            val matched = profiles.match(underlay)
                            val updated = ExitGuardPolicy(account, profile, matched, profiles.preventsAutoDirect)
                            if (updated != policy) {
                                failover.reset()
                                dismiss()
                            }
                            policy = updated
                            appliedGeneration = generation
                            NetworkProfiles.active.value = matched?.let { account to it.id }
                        }
                        if (retry == revision && pending != null && event !is Action && event != Refresh) return@collect
                        val key = "exit_guard_watch_$account"
                        val stored = GlobalSettings.getString(app, key, "")
                        val previous = if (stored.isEmpty()) null else runCatching {
                            AppJson.decodeFromString<ExitWatch>(stored)
                        }.getOrNull()
                        // Recheck manual choices before restoring, even if a revision update is in flight.
                        val restoring = previous?.paused == true && previous.online(full.eligibleExitPeers())
                        val freshRoutes = loaded != revision || event == Refresh || event is Timeout || action != null || restoring
                        if (freshRoutes) {
                            RouteState.readLocked() ?: return@collect
                            val latest = NetbirdState.status.value ?: return@collect
                            if (latest.state != NbConnState.Connected || latest.fullStatus.localPeerState.pubKey != account ||
                                latest.fullStatus.networksRevision != revision.second || !NetbirdState.isRunning
                            ) return@collect
                            full = latest.fullStatus
                            loaded = revision
                            retry = null
                        }
                        if (account.isEmpty() || !full.managementState.connected || !NetbirdState.network.value) {
                            failover.reset()
                            dismiss()
                            return@collect
                        }
                        fun save(next: ExitWatch?) {
                            GlobalSettings.setString(app, key, next?.let { AppJson.encodeToString(ExitWatch.serializer(), it) }.orEmpty())
                        }
                        val networks = NetbirdState.networks.value
                        val activePolicy = requireNotNull(policy)
                        val activeRule = activePolicy.rule
                        val reserveEnabled = activeRule != null && profiles.failover
                        // Waiting for a protected session cannot authorize switching to direct.
                        val guarded = full.localPeerState.pqSelection.rosenpassGuard
                        val eligible = full.eligibleExitPeers()
                        val guard = GlobalSettings.isExitNodeGuardEnabled(app)
                        // Android may briefly lose the SSID or underlay during a handover.
                        // Keep the saved identity, but never restore it under an unresolved rule.
                        if (activePolicy.preventsAutoDirect && activeRule == null && networks.none { it.isExitNode && it.selected }) {
                            dismiss()
                            return@collect
                        }
                        val current = ExitWatch.forProfile(previous, networks, full.peers, activeRule, reserveEnabled)

                        fun stillCurrent(): Boolean {
                            val latest = NetbirdState.status.value ?: return false
                            return generation == changes.value && profile == NetbirdState.profile.value &&
                                NetbirdState.isRunning && NetbirdState.network.value &&
                                latest.state == NbConnState.Connected && latest.fullStatus.managementState.connected &&
                                latest.fullStatus.localPeerState.pubKey == account &&
                                latest.fullStatus.localPeerState.pqSelection.rosenpassGuard == guarded &&
                                latest.fullStatus.networksRevision == revision.second
                        }

                        fun observe(peers: List<NbPeer>) =
                            failover.observe(account, profile, requireNotNull(activeRule), current,
                                networks, peers, full.lazyConnectionEnabled, SystemClock.elapsedRealtime(),
                                link = underlay, freshRoutes = freshRoutes)

                        val plan = if (reserveEnabled) observe(eligible) else {
                            failover.reset()
                            val choice = if (current?.paused == true) null
                                else activeRule?.choose(networks, eligible, full.lazyConnectionEnabled)
                            ExitFailover.Plan(choice, ExitDecisionReason.SELECTED)
                        }
                        if (!stillCurrent()) return@collect
                        if (plan.reason == ExitDecisionReason.NO_BACKUP) {
                            ExitDecisionLog.record(app, account, plan.reason)
                        }
                        val choice = plan.select
                        if (choice != null && networks.none { it.id == choice && it.selected }) {
                            if (reserveEnabled) {
                                // A second local daemon read confirms the result independently of
                                // the stream. Never replace a newer manual or changed profile choice.
                                val check = Netbird.status()
                                val confirmed = check.state == NbConnState.Connected &&
                                    check.fullStatus.managementState.connected &&
                                    check.fullStatus.localPeerState.pubKey == account &&
                                    check.fullStatus.networksRevision == revision.second &&
                                    check.fullStatus.lazyConnectionEnabled == full.lazyConnectionEnabled &&
                                    sameExitRoutes(networks, RouteState.readLocked()) &&
                                    observe(check.fullStatus.eligibleExitPeers()).select == choice
                                if (!confirmed) {
                                    failover.interrupted()
                                    dismiss()
                                    schedule()
                                    return@collect
                                }
                            }
                            if (!stillCurrent() || profiles != NetworkProfiles.load(app, account)) return@collect
                            // A single SelectNetworks RPC replaces the old exit, never a
                            // deselect/select pair with a direct interval between them.
                            try {
                                Netbird.selectNetworks(listOf(choice))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                // The outer retry invalidates loaded. A successful fresh
                                // ListNetworks must disprove this choice before we try another.
                                if (reserveEnabled) failover.selectionFailed(plan)
                                throw e
                            }
                            val selected = ExitWatch.selected(choice, networks)
                            save(selected)
                            ExitDecisionLog.record(app, account, requireNotNull(plan.reason))
                            failover.reset()
                            dismiss()
                            loaded = null
                            RouteState.readLocked()?.let { fresh ->
                                val installed = ExitWatch.forProfile(selected, fresh, full.peers, activeRule, reserveEnabled)
                                if (installed != null && installed != selected) save(installed)
                            }
                            return@collect
                        }
                        if ((reserveEnabled || guard) && current != previous) save(current)
                        if (plan.checkAfterMs != null) {
                            val target = account to current?.id.orEmpty()
                            if (target != timing || alerted) dismiss()
                            timing = target
                            if (current != null && !current.paused && !current.online(eligible, full.lazyConnectionEnabled)) {
                                grace.remaining(activePolicy, current.id, SystemClock.elapsedRealtime())
                            } else grace.reset()
                            schedule(plan.checkAfterMs)
                            return@collect
                        }
                        if (!guard) {
                            dismiss()
                            return@collect
                        }
                        if (current == null) {
                            dismiss()
                            return@collect
                        }
                        val target = account to current.id
                        if (target != timing) dismiss()
                        if (current.paused) {
                            if (reserveEnabled) {
                                dismiss()
                                return@collect
                            }
                            val restored = current.restoreIfOnline(eligible) { Netbird.selectNetworks(listOf(it)) }
                            if (restored.paused) return@collect
                            save(restored)
                            ExitDecisionLog.record(app, account, ExitDecisionReason.RESTORED)
                        } else {
                            if (current.online(eligible, full.lazyConnectionEnabled)) {
                                dismiss()
                                return@collect
                            }
                            timing = target
                            val remaining = grace.remaining(activePolicy, current.id, SystemClock.elapsedRealtime())
                            if (remaining > 0) {
                                if (pending == null) schedule(remaining)
                                return@collect
                            }
                            if (pending != null) return@collect
                            if (alerted && action == null) return@collect
                            // Preferences can be ahead of the running daemon while it restarts.
                            val route = EgressProbe().localRoute()
                            if (!stillCurrent()) return@collect
                            val killSwitch = guarded || GlobalSettings.isExitKillSwitchEnabled(app) ||
                                !route.Available || route.Locked
                            val canPause = !killSwitch && current.peers.isNotEmpty()
                            val explicit = action != null && alerted && action.account == account && action.id == current.id
                            if (action != null && !explicit) return@collect
                            val pause = when {
                                !killSwitch && action != null && explicit -> action.pause
                                alerted -> return@collect
                                canPause && mayGoDirect(killSwitch, activePolicy.preventsAutoDirect, automatic = true) &&
                                    GlobalSettings.isExitNodeGuardAutoDirect(app) -> true
                                else -> {
                                    val name = full.peers.firstOrNull { it.pubKey in current.peers }?.shortName
                                    val message = when {
                                        !route.Available -> R.string.exit_route_alert_unknown
                                        route.Locked -> R.string.exit_route_alert_locked
                                        else -> R.string.exit_route_alert_direct
                                    }
                                    postAlert(app, account, current.id, app.getString(message, name ?: current.id), canPause, killSwitch)
                                    alerted = true
                                    return@collect
                                }
                            }
                            if (pause && !canPause) return@collect
                            val latestProfiles = NetworkProfiles.load(app, account)
                            if (latestProfiles != profiles || !activePolicy.permitsDeselect(
                                    latestProfiles, GlobalSettings.isExitNodeGuardEnabled(app),
                                    GlobalSettings.isExitKillSwitchEnabled(app),
                                    GlobalSettings.isExitNodeGuardAutoDirect(app), explicit,
                                ) || !stillCurrent()
                            ) return@collect
                            Netbird.deselectNetworks(listOf(current.id))
                            if (!pause && activeRule != null) {
                                NetworkProfiles.load(app, account).copy(enabled = false, pinned = null).save(app, account)
                                NetworkProfiles.active.value = null
                            }
                            ExitDecisionLog.record(app, account, if (pause) ExitDecisionReason.PAUSED else ExitDecisionReason.DISABLED)
                            failover.reset()
                            save(if (pause) current.copy(paused = true) else null)
                        }
                        dismiss()
                        loaded = null
                        RouteState.readLocked()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failover.interrupted()
                        ExitDecisionLog.record(app, account, ExitDecisionReason.FAILED)
                        Log.w("ExitNodeGuard", "Could not update exit node, will retry")
                        loaded = null
                        if (alerted) dismiss()
                        retry = revision
                        schedule()
                    }
                }
            }
        } finally {
            NetworkProfiles.active.value = null
            dismiss()
        }
    }

    private fun postAlert(context: Context, account: String, exitId: String, message: String, canPause: Boolean, killSwitch: Boolean) {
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
            Intent(context, ActionReceiver::class.java).setAction(ACTION_PAUSE).putExtra("id", exitId).putExtra("account", account),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val disable = PendingIntent.getBroadcast(
            context, 4302,
            Intent(context, ActionReceiver::class.java).setAction(ACTION_DISABLE).putExtra("id", exitId).putExtra("account", account),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setContentTitle(context.getString(R.string.nb_exit_guard_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(open)
            .apply { if (canPause) addAction(0, context.getString(R.string.exit_route_pause), pause) }
            .apply { if (!killSwitch) addAction(0, context.getString(R.string.nb_exit_guard_disable), disable) }
            .build()
        nm.notify(NOTIF_ID, n)
    }

    class ActionReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getStringExtra("id") ?: return
            val account = intent.getStringExtra("account") ?: return
            val pause = when (intent.action) {
                ACTION_PAUSE -> true
                ACTION_DISABLE -> false
                else -> return
            }
            events.tryEmit(Action(account, id, pause))
        }
    }
}

// Keep the full routing table for peer identity and route ownership. Only
// use admitted sessions when evaluating automatic selections or backups.
internal fun NbFullStatus.eligibleExitPeers(): List<NbPeer> =
    if (!localPeerState.pqSelection.rosenpassGuard) peers
    else peers.filter { it.connected && it.rosenpassReady }
