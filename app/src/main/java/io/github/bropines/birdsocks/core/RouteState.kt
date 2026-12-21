package io.github.bropines.birdsocks.core

import android.content.Context
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.models.NbConnState
import io.github.bropines.birdsocks.models.NbNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class RouteSnapshot(
    val account: String = "",
    val profile: String? = null,
    val revision: Long? = null,
    val routes: List<NbNetwork>? = null,
    val failed: Boolean = false,
) {
    fun forOwner(key: String, name: String?): RouteSnapshot =
        if (key == account && profile == name) this else RouteSnapshot(key, name)
}

/** The guard, widgets and interactive changes share a single ordered stream of route snapshots. */
internal object RouteState {
    val lock = Mutex()
    val snapshot = MutableStateFlow(RouteSnapshot())

    fun clear() = publish(RouteSnapshot())

    private fun publish(next: RouteSnapshot) {
        NetbirdState.networksFlow.value = next.routes.orEmpty()
        snapshot.value = next
    }

    private fun owner(): RouteSnapshot? {
        val status = NetbirdState.status.value ?: return null
        if (!NetbirdState.isRunning || status.state != NbConnState.Connected) return null
        return RouteSnapshot(status.fullStatus.localPeerState.pubKey, NetbirdState.profile.value, status.fullStatus.networksRevision)
    }

    /** Caller holds lock. Discard a response crossing a profile switch or a route update. */
    suspend fun readLocked(): List<NbNetwork>? {
        val key = owner() ?: run { clear(); return null }
        val last = snapshot.value.forOwner(key.account, key.profile)
        if (last != snapshot.value) publish(last)
        val rows = try {
            Netbird.networks()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (owner() == key) publish(last.copy(failed = true))
            throw e
        }
        if (owner() != key) return null
        publish(key.copy(routes = rows))
        return rows
    }

    suspend fun refresh() = lock.withLock {
        try {
            readLocked()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The snapshot carries the failure alongside this account's last good list.
        }
    }

    suspend fun change(context: Context, account: String, update: suspend () -> Unit) {
        lock.withLock {
            check(account.isNotEmpty() && owner()?.account == account) { context.getString(R.string.route_account_changed) }
            // If the user navigates away mid-RPC the profile and snapshot must still be reconciled.
            withContext(NonCancellable) {
                update()
                try {
                    readLocked()
                } catch (_: Exception) {
                    ExitNodeGuard.refresh()
                }
            }
        }
    }

    suspend fun select(context: Context, account: String, id: String, confirmed: Boolean = false) {
        change(context, account) {
            val exits = readLocked()?.filter { it.isExitNode } ?: error(context.getString(R.string.route_account_changed))
            val profiles = NetworkProfiles.load(context, account)
            check(profiles.allowsManualExit(confirmed)) { context.getString(R.string.route_profile_active) }
            applyExit(exits, id,
                select = { Netbird.selectNetworks(listOf(it)) },
                remove = { Netbird.deselectNetworks(it) },
                commit = {
                    if (profiles.enabled && confirmed) {
                        // Keep edits made while the daemon was applying the selection.
                        NetworkProfiles.load(context, account).copy(enabled = false, pinned = null).save(context, account)
                        NetworkProfiles.active.value = null
                    }
                    ExitDecisionLog.record(context, account, ExitDecisionReason.MANUAL)
                    GlobalSettings.setString(context, "exit_guard_watch_$account", "")
                    ExitNodeGuard.refresh()
                },
                unavailable = { context.getString(R.string.route_unavailable) },
            )
        }
    }
}

/** Losing the SSID temporarily clears the matched rule, not the user's preference.
 * Widgets and automation cannot confirm turning off that preference. */
internal fun NetworkProfiles.allowsManualExit(confirmed: Boolean): Boolean = !enabled || confirmed

/** Only commit a manual override after the daemon has accepted it. */
internal suspend fun applyExit(
    exits: List<NbNetwork>, id: String,
    select: suspend (String) -> Unit, remove: suspend (List<String>) -> Unit,
    commit: () -> Unit, unavailable: () -> String,
) {
    if (id.isEmpty()) {
        val ids = exits.filter { it.selected }.map { it.id }
        if (ids.isNotEmpty()) remove(ids)
    } else {
        val target = exits.singleOrNull { it.id == id } ?: error(unavailable())
        if (!target.selected) select(id)
    }
    commit()
}
