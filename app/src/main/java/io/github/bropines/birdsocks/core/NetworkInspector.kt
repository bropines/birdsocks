package io.github.bropines.birdsocks.core

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import appctr.Appctr
import io.github.bropines.birdsocks.models.NbStatus
import io.github.bropines.birdsocks.models.NbConnState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit

// These names match the daemon's JSON keys. Keep report fields numeric or boolean.
@Serializable
internal data class ProxyStats(
    val Healthy: Boolean, val Locked: Boolean, val Checked: Long, val Active: Long,
    val Total: Long, val Failed: Long, val Timeouts: Long, val Restarts: Long,
    val Up: Long, val Down: Long, val AverageMicros: Long, val CloseWait: Long,
    val Files: Long, val Threads: Long, val Heap: Long, val Limit: Long
)

@Serializable
internal data class ExitCheck(val Status: String, val Millis: Long = 0)

@Serializable
internal data class RouteReport(
    val Source: String, val Cached: Boolean, val IP: String, val Path: String,
    val Peer: String, val Prefix: String, val Code: String, val Micros: Long
)

@Serializable
internal data class NetworkSample(
    val time: Long, val online: Boolean, val management: Boolean, val signal: Boolean,
    val peers: Int, val dnsErrors: Int,
    val mlKemEnabled: Boolean? = null, val mlKemStrict: Boolean = false, val pqProtected: Int = 0,
    val rosenpass: Boolean = false, val rosenpassStrict: Boolean = false,
    val rpInstalled: Int = 0, val rpExpired: Int = 0, val rpFailed: Int = 0,
    val rpRotating: Int = 0,
    val rpAdmitted: Int? = null
) {
    companion object {
        fun from(status: NbStatus?, online: Boolean, time: Long): NetworkSample {
            val state = status?.fullStatus
            val counts = state?.pqStats
            val mode = state?.localPeerState?.mlKemMode?.takeIf { status.state == NbConnState.Connected }
            val rp = mode == MlKemMode.OFF && state?.localPeerState?.rosenpassEnabled == true
            val updates = if (rp) state?.peers.orEmpty().filter { it.connected } else emptyList()
            return NetworkSample(time, online, state?.managementState?.connected == true,
                state?.signalState?.connected == true, counts?.connectedCount ?: 0,
                state?.dnsServers?.count { it.error.isNotBlank() } ?: 0,
                mode?.let { it != MlKemMode.OFF }, mode == MlKemMode.STRICT,
                if (mode == null) 0 else counts?.protectedCount ?: 0,
                rp, rp && state?.localPeerState?.rosenpassPermissive == false,
                updates.count { it.rosenpassStage == "installed" && !it.rosenpassRotating },
                updates.count { it.rosenpassStage == "expired" },
                updates.count { it.rosenpassStage == "failed" },
                updates.count { it.rosenpassRotating },
                if (rp && state?.localPeerState?.pqSelection?.rosenpassGuard == true)
                    updates.count { it.rosenpassReady } else null)
        }
    }
}

internal object NetworkHistory {
    private val samples = MutableStateFlow<List<NetworkSample>>(emptyList())
    val recent = samples.asStateFlow()

    suspend fun watch() {
        // Ownership is in memory only. Neither profile names nor peer keys
        // belong in the diagnostics JSON. Retain outages within one account.
        val journal = NetworkJournal()
        combine(NetbirdState.status, NetbirdState.network, NetbirdState.profile) { status, online, profile ->
            Triple(profile, status?.fullStatus?.localPeerState?.pubKey, NetworkSample.from(status, online, 0))
        }.distinctUntilChanged().collect { (profile, key, sample) ->
            samples.value = journal.record(profile, key, sample.copy(time = System.currentTimeMillis()))
        }
    }
}

internal class NetworkJournal {
    private var profile: String? = null
    private var account: String? = null
    private var entries = emptyList<NetworkSample>()

    fun record(name: String?, key: String?, sample: NetworkSample): List<NetworkSample> {
        val owner = key?.takeIf { it.isNotBlank() }
        if (name != profile || (owner != null && account != null && owner != account)) {
            entries = emptyList()
            account = null
        }
        profile = name
        if (owner != null) account = owner
        if (entries.firstOrNull()?.copy(time = sample.time) != sample) {
            entries = (listOf(sample) + entries).take(60)
        }
        return entries
    }
}

@Serializable
internal data class HealthReport(
    val version: String, val sdk: Int, val proxy: ProxyStats?, val history: List<NetworkSample>
) {
    fun json() = AppJson.encodeToString(serializer(), this)
}

@Serializable
private data class FlowSample(val Proto: Int, val Local: String, val Remote: String, val Up: Long, val Down: Long)

internal data class AppBytes(val sent: Long = 0, val received: Long = 0)

internal object NetworkInspector {
    suspend fun checkExit(): ExitCheck = withContext(Dispatchers.IO) {
        AppJson.decodeFromString(Appctr.inspect("exit_check", ""))
    }

    suspend fun stats(action: String = "stats"): ProxyStats = withContext(Dispatchers.IO) {
        AppJson.decodeFromString(Appctr.inspect(action, ""))
    }

    suspend fun route(host: String, ipv6: Boolean, tunnelOnly: Boolean): RouteReport = withContext(Dispatchers.IO) {
        val action = when {
            tunnelOnly -> if (ipv6) "netbird6" else "netbird4"
            ipv6 -> "aaaa"
            else -> "route"
        }
        AppJson.decodeFromString(Appctr.inspect(action, host.trim()))
    }

    // Only numeric netip.AddrPort values from the TUN packet headers reach this method.
    internal fun endpoint(address: String) = InetSocketAddress(
        address.substringBeforeLast(':').removeSurrounding("[", "]"), address.substringAfterLast(':').toInt()
    )

    suspend fun traffic(context: Context, previous: Map<String, AppBytes>) = withContext(Dispatchers.IO) {
        val totals = previous.toMutableMap()
        if (Build.VERSION.SDK_INT >= 29) {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val flows = AppJson.decodeFromString<List<FlowSample>>(Appctr.inspect("flows", ""))
            val names = mutableMapOf<Int, String>()
            for (flow in flows) {
                ensureActive()
                val uid = runCatching {
                    manager.getConnectionOwnerUid(flow.Proto, endpoint(flow.Local), endpoint(flow.Remote))
                }.getOrDefault(-1)
                val app = names.getOrPut(uid) {
                    if (uid < 0) "" else context.packageManager.getPackagesForUid(uid)?.joinToString() ?: "UID $uid"
                }
                val old = totals[app] ?: AppBytes()
                totals[app] = AppBytes(old.sent + flow.Up, old.received + flow.Down)
            }
        }
        totals.toMap()
    }

    private val ipv4 = Regex("""(?:\d{1,3}\.){3}\d{1,3}""")
    internal fun hop(text: String): String? = text.lineSequence()
        .firstOrNull { it.contains("from ", ignoreCase = true) }
        ?.let { ipv4.find(it)?.value }

    // BirdSocks itself is excluded from VpnService. Never imply OS ping traces the overlay.
    suspend fun directHops(context: Context, report: RouteReport, emit: (String) -> Unit) {
        require(report.Path == "direct" && ipv4.matches(report.IP))
        for (ttl in 1..24) {
            check(NetbirdState.isRunning && !GlobalSettings.isExitKillSwitchEnabled(context) && !stats().Locked)
            val reply = withContext(Dispatchers.IO) {
                val ping = ProcessBuilder("/system/bin/ping", "-n", "-c", "1", "-W", "1", "-t",
                    ttl.toString(), report.IP).redirectErrorStream(true).start()
                try {
                    if (Build.VERSION.SDK_INT >= 26 && ping.waitFor(2, TimeUnit.SECONDS)) hop(ping.inputStream.bufferedReader().use { it.readText() })
                    else null
                } finally {
                    ping.destroy()
                }
            }
            emit("$ttl  ${reply ?: "*"}")
            if (reply == report.IP) break
        }
    }
}
