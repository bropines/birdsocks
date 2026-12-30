package io.github.bropines.birdsocks.appfunctions

import androidx.appfunctions.AppFunction
import androidx.appfunctions.AppFunctionContext
import androidx.appfunctions.AppFunctionSerializable
import io.github.bropines.birdsocks.core.Automation
import io.github.bropines.birdsocks.core.EgressProbe
import io.github.bropines.birdsocks.core.ExitPath
import io.github.bropines.birdsocks.core.eligibleExitPeers
import io.github.bropines.birdsocks.core.view
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.Netbird
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.models.NbConnState

@AppFunctionSerializable
data class BirdSocksStatus(
    val isRunning: Boolean,
    val isConnected: Boolean,
    val state: String,
    val activeAccount: String,
    val localIp: String,
    val peerCount: Int,
    val connectedPeers: Int,
    val tunnelMode: String,
    val socksAddress: String,
    val activeExitNode: String,
)

@AppFunctionSerializable
data class PeerEntry(
    val name: String,
    val ip: String,
    val connected: Boolean,
    val relayed: Boolean,
    val isExitNode: Boolean,
)

@AppFunctionSerializable
data class PeerListResult(
    val count: Int,
    val peers: List<PeerEntry>,
)

@AppFunctionSerializable
data class ExitNodeEntry(
    val id: String,
    val range: String,
    val selected: Boolean,
    val routedBy: String,
)

@AppFunctionSerializable
data class ExitNodeListResult(
    val count: Int,
    val exitNodes: List<ExitNodeEntry>,
)

@AppFunctionSerializable
data class ActionResult(
    val success: Boolean,
    val message: String,
)

/**
 * On-device agent / assistant API for BirdSocks (Android 16+ AppFunctions).
 *
 * Read-only queries return the current state directly. Mutating actions are
 * gated by Settings -> Automation so no agent can alter the tunnel unless the
 * user explicitly opted into external automation. All mutating commands go
 * through [Automation.run], reusing the exact same allow-listed implementation
 * as Tasker/adb broadcasts.
 */
class BirdSocksFunctions {

    /**
     * Returns the current status of BirdSocks, active account, IP address, peers, tunnel mode, SOCKS5 proxy address, and active exit node.
     */
    @AppFunction(isDescribedByKDoc = true)
    suspend fun getStatus(appFunctionContext: AppFunctionContext): BirdSocksStatus {
        val context = appFunctionContext.context
        val status = NetbirdState.statusFlow.value
        val state = status?.state ?: NbConnState.Idle
        val peers = status?.fullStatus?.peers.orEmpty()
        val activeExit = NetbirdState.networksFlow.value.firstOrNull { it.selected && it.isExitNode }
            ?.takeIf { exit ->
                state == NbConnState.Connected && EgressProbe().localRoute()
                    .view(exit, status?.fullStatus?.eligibleExitPeers().orEmpty()).path == ExitPath.ACTIVE
            }
        val mode = when {
            !GlobalSettings.isTunModeEnabled(context) -> "proxy"
            GlobalSettings.isTunRoot(context) -> "root"
            else -> "vpn"
        }
        return BirdSocksStatus(
            isRunning = NetbirdState.isRunning,
            isConnected = state == NbConnState.Connected,
            state = state.name,
            activeAccount = NetbirdState.profileFlow.value ?: "default",
            localIp = status?.fullStatus?.localPeerState?.address.orEmpty(),
            peerCount = peers.size,
            connectedPeers = peers.count { it.connected },
            tunnelMode = mode,
            socksAddress = GlobalSettings.getSocksAddress(context),
            activeExitNode = activeExit?.range.orEmpty(),
        )
    }

    /**
     * Lists known NetBird peers, their IP addresses, connection status, relay status, and whether they offer an exit node.
     */
    @AppFunction(isDescribedByKDoc = true)
    suspend fun listPeers(appFunctionContext: AppFunctionContext): PeerListResult {
        val peers = NetbirdState.statusFlow.value?.fullStatus?.peers.orEmpty().map {
            PeerEntry(
                name = it.shortName,
                ip = it.address,
                connected = it.connected,
                relayed = it.relayed,
                isExitNode = it.isExitNode,
            )
        }
        return PeerListResult(count = peers.size, peers = peers)
    }

    /**
     * Lists available NetBird exit nodes and which one is currently selected.
     */
    @AppFunction(isDescribedByKDoc = true)
    suspend fun listExitNodes(appFunctionContext: AppFunctionContext): ExitNodeListResult {
        val peers = NetbirdState.statusFlow.value?.fullStatus?.peers.orEmpty()
        val nets = runCatching { Netbird.networks() }.getOrElse { NetbirdState.networksFlow.value }
        val exits = nets.filter { it.isExitNode }.map { net ->
            ExitNodeEntry(
                id = net.id,
                range = net.range,
                selected = net.selected,
                routedBy = net.routingPeer(peers)?.shortName.orEmpty(),
            )
        }
        return ExitNodeListResult(count = exits.size, exitNodes = exits)
    }

    /**
     * Starts BirdSocks and connects to NetBird. Requires Automation to be enabled in BirdSocks settings.
     */
    @AppFunction(isDescribedByKDoc = true)
    suspend fun connect(appFunctionContext: AppFunctionContext): ActionResult =
        runMutating(appFunctionContext, Automation.Command.Connect)

    /**
     * Stops BirdSocks and disconnects from NetBird. Requires Automation to be enabled in BirdSocks settings.
     */
    @AppFunction(isDescribedByKDoc = true)
    suspend fun disconnect(appFunctionContext: AppFunctionContext): ActionResult =
        runMutating(appFunctionContext, Automation.Command.Disconnect)

    /**
     * Toggles BirdSocks on or off. Requires Automation to be enabled in BirdSocks settings.
     */
    @AppFunction(isDescribedByKDoc = true)
    suspend fun toggle(appFunctionContext: AppFunctionContext): ActionResult =
        runMutating(appFunctionContext, Automation.Command.Toggle)

    /**
     * Restarts the NetBird daemon cleanly. Requires Automation to be enabled in BirdSocks settings.
     */
    @AppFunction(isDescribedByKDoc = true)
    suspend fun restart(appFunctionContext: AppFunctionContext): ActionResult =
        runMutating(appFunctionContext, Automation.Command.Restart)

    /**
     * Selects a NetBird exit node by peer name, FQDN, IP, or network ID. Pass an empty string to disable the exit node and go direct. Requires Automation to be enabled in BirdSocks settings.
     */
    @AppFunction(isDescribedByKDoc = true)
    suspend fun selectExitNode(appFunctionContext: AppFunctionContext, target: String): ActionResult {
        val t = target.trim().ifEmpty { null }
        return runMutating(appFunctionContext, Automation.Command.ExitNode(t))
    }

    /**
     * Switches the active NetBird account/profile by name. Requires Automation to be enabled in BirdSocks settings.
     */
    @AppFunction(isDescribedByKDoc = true)
    suspend fun switchAccount(appFunctionContext: AppFunctionContext, accountName: String): ActionResult =
        runMutating(appFunctionContext, Automation.Command.Account(accountName.trim()))

    /**
     * Enables or disables VPN/TUN mode (false switches back to local SOCKS5 proxy mode). Requires Automation to be enabled in BirdSocks settings.
     */
    @AppFunction(isDescribedByKDoc = true)
    suspend fun setVpnMode(appFunctionContext: AppFunctionContext, enabled: Boolean): ActionResult =
        runMutating(appFunctionContext, Automation.Command.Tun(enabled))

    private suspend fun runMutating(appFunctionContext: AppFunctionContext, command: Automation.Command): ActionResult {
        val context = appFunctionContext.context
        if (!Automation.isEnabled(context)) {
            return ActionResult(
                success = false,
                message = "External automation is disabled in BirdSocks settings.",
            )
        }
        val outcome = Automation.run(context, command)
        return ActionResult(success = outcome.ok, message = outcome.message)
    }
}
