package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer
import kotlinx.serialization.Serializable

/**
 * NetBird reports a peer's ranges only while the route is installed. Preserve
 * the actual routing peers before the outage, scoped to this device/account.
 * A default prefix by itself cannot identify the peer after deselection.
 */
@Serializable
internal data class ExitWatch(
    val id: String,
    val peers: Set<String>,
    val paused: Boolean = false,
) {
    fun online(current: List<NbPeer>, lazyConnections: Boolean = false): Boolean = current.any {
        it.pubKey.isNotBlank() && it.pubKey in peers && (it.connected || (lazyConnections && it.connStatus == "Idle"))
    }

    /** Return a new choice only after a successful RPC. Failures leave this pause retryable. */
    suspend fun restoreIfOnline(current: List<NbPeer>, select: suspend (String) -> Unit): ExitWatch {
        if (!paused || !online(current)) return this
        select(id)
        return copy(paused = false)
    }

    companion object {
        /** Save this immediately after SelectNetworks succeeds. A follow-up read can
         * fail or the selected route may already have been withdrawn by then. */
        fun selected(id: String, networks: List<NbNetwork>): ExitWatch =
            ExitWatch(id, networks.firstOrNull { it.isExitNode && it.id == id }?.routingPeers.orEmpty()
                .filter(String::isNotBlank).toSet())

        /** A withdrawn trusted route still needs its outage grace. A change to a
         * profile excluding a paused ID cancels the pause instead of reviving an
         * exit that is no longer trusted. A manual selection wins in all cases. */
        fun forProfile(
            previous: ExitWatch?, networks: List<NbNetwork>, peers: List<NbPeer>,
            rule: NetworkProfile?, reserveEnabled: Boolean,
        ): ExitWatch? {
            val prior = previous?.takeUnless { it.paused && rule != null && it.id !in rule.exits }
            return reconcile(prior, networks, peers) ?: prior?.takeIf { old ->
                reserveEnabled && old.id in rule?.exits.orEmpty() &&
                    networks.none { it.isExitNode && it.id == old.id }
            }?.copy(peers = emptySet())
        }

        /** A new manual selection supersedes a pause. A removed network cannot be restored. */
        fun reconcile(previous: ExitWatch?, networks: List<NbNetwork>, peers: List<NbPeer>): ExitWatch? {
            val active = networks.firstOrNull { it.isExitNode && it.selected }
                ?: return previous?.takeIf { it.paused }?.let { old ->
                    val route = networks.firstOrNull { it.id == old.id && it.isExitNode } ?: return null
                    old.copy(peers = route.routingPeers.filter(String::isNotBlank).toSet().ifEmpty { old.peers })
                }
            val keys = active.routingPeers.filter(String::isNotBlank).toSet().ifEmpty {
                peers.filter { active.routedBy(it) && it.pubKey.isNotEmpty() }.map { it.pubKey }.toSet()
            }
            return ExitWatch(active.id, keys.ifEmpty { previous?.takeIf { it.id == active.id }?.peers.orEmpty() })
        }
    }
}
