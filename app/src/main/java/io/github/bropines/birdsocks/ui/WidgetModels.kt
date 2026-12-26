package io.github.bropines.birdsocks.ui

import io.github.bropines.birdsocks.core.AppJson
import io.github.bropines.birdsocks.core.Exposure
import io.github.bropines.birdsocks.core.NetAddr
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.models.NbFullStatus
import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer
import io.github.bropines.birdsocks.models.NbProfile
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

// What the widgets draw, decided outside their composition. Each widget renders one model,
// stored as a string in its Glance state: every word already in the app's language, every
// decision taken. The serialized model is also the fingerprint: a refresh repaints an
// instance only when the string changed. The functions here are pure, for the unit tests.

/** Bumped whenever a model's shape changes: a model stored by another build is then rebuilt, not misread. */
internal const val WIDGET_SCHEMA = 3

/** How a status reads at a glance: the colour of its dot and of the round toggle. */
enum class WidgetTone { ON, OFF, BUSY, WARN }

/** What the switch says about the connection; the words are those of the tile and the main card. */
enum class WidgetStatus(val tone: WidgetTone) {
    STOPPED(WidgetTone.OFF),
    STARTING(WidgetTone.BUSY),
    STOPPING(WidgetTone.BUSY),
    CONNECTING(WidgetTone.BUSY),
    CONNECTED(WidgetTone.ON),
    NEEDS_LOGIN(WidgetTone.WARN),
    IDLE(WidgetTone.WARN),
    OFFLINE(WidgetTone.WARN),
}

/** The status line from the daemon's state and, while it runs, the connection's (NbConnState by name). */
internal fun widgetStatus(daemon: NetbirdState.Daemon, state: String?, online: Boolean = true): WidgetStatus = when (daemon) {
    NetbirdState.Daemon.Stopped -> WidgetStatus.STOPPED
    NetbirdState.Daemon.Starting -> WidgetStatus.STARTING
    NetbirdState.Daemon.Stopping -> WidgetStatus.STOPPING
    NetbirdState.Daemon.Running -> when (state) {
        "NeedsLogin", "LoginFailed", "SessionExpired" -> WidgetStatus.NEEDS_LOGIN
        else -> when {
            !online -> WidgetStatus.OFFLINE
            state == "Connected" -> WidgetStatus.CONNECTED
            state == "Idle" || state == "Unknown" -> WidgetStatus.IDLE
            else -> WidgetStatus.CONNECTING
        }
    }
}

/** One exit node on the widget. [via] is the routing peer's short name; [online] null when no peer is known. */
@Serializable
data class ExitRow(val id: String, val via: String = "", val selected: Boolean = false, val online: Boolean? = null)

/** How many rows a model keeps; the widget scrolls through them. */
internal const val EXIT_ROWS_MAX = 30

/**
 * The exit-node rows: selected first, then those whose routing peer is connected, then by
 * name; at most [limit]. Only exit nodes (0.0.0.0/0 or ::/0) are listed.
 */
internal fun exitRows(networks: List<NbNetwork>, peers: List<NbPeer>, limit: Int = EXIT_ROWS_MAX): List<ExitRow> =
    networks.filter { it.isExitNode && it.id.isNotEmpty() }
        .distinctBy { it.id }
        .map { n ->
            val peer = n.routingPeer(peers)
            ExitRow(n.id, peer?.shortName.orEmpty(), n.selected, peer?.connected)
        }
        .sortedWith(
            compareByDescending<ExitRow> { it.selected }
                .thenByDescending { it.online == true }
                .thenBy { it.id.lowercase() }
        )
        .take(limit)

/** The switch, everything it draws. */
@Serializable
data class ServiceWidgetModel(
    val schema: Int = WIDGET_SCHEMA,
    /** Whether the toggle shows the service as on: starting and running count. */
    val on: Boolean = false,
    val status: WidgetStatus = WidgetStatus.STOPPED,
    val statusText: String = "",
    val shortStatus: String = "",
    /** This device's NetBird name, or the account, when known; otherwise "". */
    val name: String = "",
    /** "Exit: <name>" while an exit node is selected, otherwise "". */
    val exitLabel: String = "",
    /** This device's NetBird IPv4 while connected, otherwise "". */
    val address: String = "",
    val toggleLabel: String = "",
    val refreshLabel: String = "",
    val copyLabel: String = "",
    val locale: String = "",
    val scalePct: Int = 100,
)

/** The exit-node widget, everything it draws. */
@Serializable
data class ExitWidgetModel(
    val schema: Int = WIDGET_SCHEMA,
    val account: String = "",
    val title: String = "",
    /** "Exit: <name>" or "Not active". */
    val subtitle: String = "",
    val active: Boolean = false,
    /** Whether the daemon runs: without it nothing can be chosen, and [emptyText] says so. */
    val running: Boolean = false,
    val directLabel: String = "",
    val emptyText: String = "",
    val refreshLabel: String = "",
    /** The words after the routing peer of an exit node whose peer is not connected. */
    val offlineLabel: String = "",
    val rows: List<ExitRow> = emptyList(),
    val locale: String = "",
    val scalePct: Int = 100,
)

internal fun encodeModel(model: ServiceWidgetModel): String = AppJson.encodeToString(ServiceWidgetModel.serializer(), model)
internal fun encodeModel(model: ExitWidgetModel): String = AppJson.encodeToString(ExitWidgetModel.serializer(), model)

/** Address mode shown by [ProxyInfoWidget]. */
@Serializable
enum class ProxyWidgetMode { LOCAL, LAN }

/** Per-instance configuration for [ProxyInfoWidget], stored in its Glance preferences. */
@Serializable
data class ProxyWidgetConfig(
    val mode: ProxyWidgetMode = ProxyWidgetMode.LOCAL,
    val showPower: Boolean = false,
)

internal fun encodeProxyConfig(config: ProxyWidgetConfig): String =
    AppJson.encodeToString(ProxyWidgetConfig.serializer(), config)

internal fun decodeProxyConfig(encoded: String?): ProxyWidgetConfig =
    encoded?.let { runCatching { AppJson.decodeFromString(ProxyWidgetConfig.serializer(), it) }.getOrNull() }
        ?: ProxyWidgetConfig()

/** Resolves the displayable (ip, port) pair for [ProxyInfoWidget] in [mode]. */
internal fun resolveProxyInfo(listenAddress: String, mode: ProxyWidgetMode, lanIp: String?): Pair<String, String> {
    val port = NetAddr.port(listenAddress)?.takeIf { it in 1..65535 }?.toString().orEmpty()
    val ip = when (mode) {
        ProxyWidgetMode.LOCAL -> NetAddr.dialableHost(listenAddress)
        ProxyWidgetMode.LAN -> lanIp?.takeIf { it.isNotBlank() }.orEmpty()
    }
    return ip to port
}

/** Only a stopped service can advertise the configuration for the next start. */
internal fun appliedWidgetAddress(
    address: String,
    lanShared: Boolean,
    authenticated: Boolean,
    daemon: NetbirdState.Daemon,
    startup: Exposure.Startup?,
    credentialsChanged: Boolean = false,
): String {
    val endpoint = localEndpoint(address) ?: return ""
    if (daemon == NetbirdState.Daemon.Stopped) return endpoint
    if (daemon != NetbirdState.Daemon.Running || startup == null) return ""
    if (credentialsChanged || startup.socksAuth != authenticated) return ""
    val bind = if (lanShared) "${NetAddr.WILDCARD_V4}:${NetAddr.port(endpoint)}" else address
    return if (startup.socksAddress == bind) endpoint else ""
}

/** A pending widget tap must never silently select a new endpoint or share an obsolete one. */
internal fun verifiedWidgetEndpoint(
    expectedIp: String?,
    expectedPort: String?,
    listenAddress: String,
    mode: ProxyWidgetMode,
    lanIp: String?,
): String? {
    val endpoint = localEndpoint(listenAddress) ?: return null
    val (ip, port) = resolveProxyInfo(endpoint, mode, lanIp)
    if (ip.isBlank() || port.isEmpty() || ip != expectedIp || port != expectedPort) return null
    return "${copyUriHost(ip)}:$port"
}

/** The proxy info widget, everything it draws. */
@Serializable
data class ProxyWidgetModel(
    val schema: Int = WIDGET_SCHEMA,
    val on: Boolean = false,
    val status: WidgetStatus = WidgetStatus.STOPPED,
    val statusText: String = "",
    val mode: ProxyWidgetMode = ProxyWidgetMode.LOCAL,
    val showPower: Boolean = false,
    val title: String = "",
    val modeLabel: String = "",
    val ip: String = "",
    val port: String = "",
    val address: String = "",
    val available: Boolean = false,
    val unavailableText: String = "",
    val copyIpLabel: String = "",
    val copyPortLabel: String = "",
    val copyAllLabel: String = "",
    val copyIpDesc: String = "",
    val copyPortDesc: String = "",
    val copyAllDesc: String = "",
    val copySagerDesc: String = "",
    val qrDesc: String = "",
    val sagerLabel: String = "",
    val refreshLabel: String = "",
    val toggleLabel: String = "",
    val locale: String = "",
    val scalePct: Int = 100,
)

internal fun encodeModel(model: ProxyWidgetModel): String = AppJson.encodeToString(ProxyWidgetModel.serializer(), model)

// ----------------------------------------------------------------
// Mesh pulse widget
// ----------------------------------------------------------------

data class MeshPulseStats(
    val onlinePeers: Int,
    val totalPeers: Int,
    val directPeers: Int,
    val relayedPeers: Int,
    val mgmtConnected: Boolean,
    val signalConnected: Boolean,
)

/** Counts online, direct, and relayed peers plus server states from [fullStatus]. */
internal fun computeMeshPulse(fullStatus: NbFullStatus?): MeshPulseStats {
    if (fullStatus == null) return MeshPulseStats(0, 0, 0, 0, false, false)
    val peers = fullStatus.peers
    val online = peers.filter { it.connected }
    val relayed = online.count { it.relayed }
    val direct = online.size - relayed
    return MeshPulseStats(
        onlinePeers = online.size,
        totalPeers = peers.size,
        directPeers = direct,
        relayedPeers = relayed,
        mgmtConnected = fullStatus.managementState.connected,
        signalConnected = fullStatus.signalState.connected,
    )
}

@Serializable
data class MeshPulseWidgetModel(
    val schema: Int = WIDGET_SCHEMA,
    val on: Boolean = false,
    val status: WidgetStatus = WidgetStatus.STOPPED,
    val statusText: String = "",
    val title: String = "",
    val onlinePeers: Int = 0,
    val totalPeers: Int = 0,
    val directPeers: Int = 0,
    val relayedPeers: Int = 0,
    val mgmtConnected: Boolean = false,
    val signalConnected: Boolean = false,
    val address: String = "",
    val peersText: String = "",
    val detailText: String = "",
    val detailShortText: String = "",
    val mgmtLabel: String = "",
    val signalLabel: String = "",
    val copyLabel: String = "",
    val refreshLabel: String = "",
    val locale: String = "",
    val scalePct: Int = 100,
)

internal fun encodeModel(model: MeshPulseWidgetModel): String =
    AppJson.encodeToString(MeshPulseWidgetModel.serializer(), model)

internal fun decodePulseModel(encoded: String?): MeshPulseWidgetModel? =
    encoded?.let { runCatching { AppJson.decodeFromString(MeshPulseWidgetModel.serializer(), it) }.getOrNull() }
        ?.takeIf { it.schema == WIDGET_SCHEMA }

// ----------------------------------------------------------------
// Account switcher widget
// ----------------------------------------------------------------

@Serializable
data class AccountWidgetRow(
    val id: String = "",
    val name: String = "",
    val displayName: String = "",
    val active: Boolean = false,
)

/** Formats a profile name for compact widget display (strips long domain suffix after '@'). */
internal fun shortProfileName(name: String): String {
    val trimmed = name.trim()
    if ('@' in trimmed) {
        val local = trimmed.substringBefore('@')
        val domain = trimmed.substringAfter('@').substringBefore('.')
        return if (local.isNotEmpty() && domain.isNotEmpty()) "$local@$domain" else local.ifEmpty { trimmed }
    }
    return trimmed
}

/** Never pass arbitrary extras from the exported launcher activity to the daemon. */
internal fun knownWidgetAccount(name: String, profiles: List<NbProfile>): Boolean =
    name.isNotBlank() && profiles.any { it.name == name }

/** Builds ordered widget rows from daemon [profiles], marking [activeName] (or `isActive`). */
internal fun accountRows(profiles: List<NbProfile>, activeName: String?): List<AccountWidgetRow> =
    profiles.filter { it.name.isNotBlank() }
        .distinctBy { it.name }
        .map { p ->
            val isActive = if (!activeName.isNullOrBlank()) p.name == activeName else p.isActive
            AccountWidgetRow(
                id = p.id.ifEmpty { p.name },
                name = p.name,
                displayName = shortProfileName(p.name),
                active = isActive,
            )
        }
        .sortedWith(compareByDescending<AccountWidgetRow> { it.active }.thenBy { it.name.lowercase() })

@Serializable
data class AccountSwitcherWidgetModel(
    val schema: Int = WIDGET_SCHEMA,
    val status: WidgetStatus = WidgetStatus.STOPPED,
    val canSwitch: Boolean = false,
    val title: String = "",
    val emptyText: String = "",
    val runningHint: String = "",
    val refreshLabel: String = "",
    val rows: List<AccountWidgetRow> = emptyList(),
    val locale: String = "",
    val scalePct: Int = 100,
)

internal fun encodeModel(model: AccountSwitcherWidgetModel): String =
    AppJson.encodeToString(AccountSwitcherWidgetModel.serializer(), model)

internal fun decodeAccountModel(encoded: String?): AccountSwitcherWidgetModel? =
    encoded?.let { runCatching { AppJson.decodeFromString(AccountSwitcherWidgetModel.serializer(), it) }.getOrNull() }
        ?.takeIf { it.schema == WIDGET_SCHEMA }

// ----------------------------------------------------------------
// Pinned peers widget
// ----------------------------------------------------------------

internal const val PINNED_PEERS_MAX = 20

@Serializable
data class PinnedPeersWidgetConfig(
    val pinnedIds: List<String> = emptyList(),
)

internal fun encodePinnedPeersConfig(config: PinnedPeersWidgetConfig): String =
    AppJson.encodeToString(PinnedPeersWidgetConfig.serializer(), config)

internal fun decodePinnedPeersConfig(encoded: String?): PinnedPeersWidgetConfig =
    encoded?.let { runCatching { AppJson.decodeFromString(PinnedPeersWidgetConfig.serializer(), it) }.getOrNull() }
        ?: PinnedPeersWidgetConfig()

@Serializable
data class PinnedPeerRow(
    val id: String = "",
    val name: String = "",
    val ip: String = "",
    val online: Boolean = false,
    val relayed: Boolean = false,
    val latencyMs: Int? = null,
)

/** Used by both the status observer and widget renderer. Ignore traffic counters and sub-ms RTT noise. */
internal fun widgetPeerRow(peer: NbPeer) = PinnedPeerRow(
    id = peer.pubKey.ifEmpty { peer.shortName },
    name = peer.shortName,
    ip = peer.address,
    online = peer.connected,
    relayed = peer.connected && peer.relayed,
    latencyMs = if (peer.connected) peer.latencyMs?.roundToInt() else null,
)

internal fun currentWidgetAddress(full: NbFullStatus?, peerId: String?): String? =
    if (peerId == null) full?.localPeerState?.address
    else full?.peers?.firstOrNull { it.pubKey.ifEmpty { it.shortName } == peerId }?.address

/**
 * Selects peers for [PinnedPeersWidget]. When [pinnedIds] is non-empty, keeps matching peers
 * (by `pubKey` or `shortName`, in online-first order); otherwise picks top online peers up to [limit].
 */
internal fun pinnedPeerRows(
    peers: List<NbPeer>,
    pinnedIds: List<String>,
    limit: Int = PINNED_PEERS_MAX,
): List<PinnedPeerRow> {
    val cleanPins = pinnedIds.filter { it.isNotBlank() }.toSet()
    val filtered = if (cleanPins.isNotEmpty()) {
        peers.filter { it.pubKey in cleanPins || it.shortName in cleanPins }
    } else {
        peers.filter { it.connected }.ifEmpty { peers }
    }
    return filtered
        .distinctBy { it.pubKey.ifEmpty { it.shortName.ifEmpty { it.address } } }
        .map(::widgetPeerRow)
        .sortedWith(compareByDescending<PinnedPeerRow> { it.online }.thenBy { it.name.lowercase() })
        .take(limit)
}

@Serializable
data class PinnedPeersWidgetModel(
    val schema: Int = WIDGET_SCHEMA,
    val running: Boolean = false,
    val title: String = "",
    val emptyText: String = "",
    val relayedLabel: String = "",
    val copyLabel: String = "",
    val refreshLabel: String = "",
    val rows: List<PinnedPeerRow> = emptyList(),
    val locale: String = "",
    val scalePct: Int = 100,
)

internal fun encodeModel(model: PinnedPeersWidgetModel): String =
    AppJson.encodeToString(PinnedPeersWidgetModel.serializer(), model)

internal fun decodePinnedPeersModel(encoded: String?): PinnedPeersWidgetModel? =
    encoded?.let { runCatching { AppJson.decodeFromString(PinnedPeersWidgetModel.serializer(), it) }.getOrNull() }
        ?.takeIf { it.schema == WIDGET_SCHEMA }

/** The stored switch model, or null when there is none or another build stored it. */
internal fun decodeServiceModel(encoded: String?): ServiceWidgetModel? =
    encoded?.let { runCatching { AppJson.decodeFromString(ServiceWidgetModel.serializer(), it) }.getOrNull() }
        ?.takeIf { it.schema == WIDGET_SCHEMA }

/** The stored exit-node model, or null when there is none or another build stored it. */
internal fun decodeExitModel(encoded: String?): ExitWidgetModel? =
    encoded?.let { runCatching { AppJson.decodeFromString(ExitWidgetModel.serializer(), it) }.getOrNull() }
        ?.takeIf { it.schema == WIDGET_SCHEMA }

/** The stored proxy info model, or null when there is none or another build stored it. */
internal fun decodeProxyModel(encoded: String?): ProxyWidgetModel? =
    encoded?.let { runCatching { AppJson.decodeFromString(ProxyWidgetModel.serializer(), it) }.getOrNull() }
        ?.takeIf { it.schema == WIDGET_SCHEMA }
