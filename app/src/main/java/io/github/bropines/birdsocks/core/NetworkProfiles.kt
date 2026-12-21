package io.github.bropines.birdsocks.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal enum class ProfileTransport { ANY, WIFI, MOBILE, ETHERNET }

internal data class NetworkLink(val transport: ProfileTransport, val ssid: String? = null)

/** Exit IDs belong to one NetBird account. Their order is the user's preference. */
@Serializable
internal data class NetworkProfile(
    val id: String,
    val name: String = "",
    val transport: ProfileTransport = ProfileTransport.ANY,
    val ssid: String = "",
    val exits: List<String> = emptyList(),
    val fastest: Boolean = false,
) {
    /** Restrict selection to explicitly trusted exits. Stay on a healthy exit for small RTT changes. */
    fun choose(networks: List<NbNetwork>, peers: List<NbPeer>, lazyConnections: Boolean = false): String? {
        val byId = networks.filter { it.isExitNode && it.id.isNotBlank() }.groupBy { it.id }
            .mapValues { (_, rows) -> rows.singleOrNull() }
        val online = peers.filter { it.connected && it.pubKey.isNotBlank() }.associateBy { it.pubKey }
        val candidates = exits.mapNotNull { id ->
            val route = byId[id] ?: return@mapNotNull null
            val connected = route.routingPeers.mapNotNull(online::get)
            if (connected.isEmpty()) return@mapNotNull null
            route to (connected.mapNotNull { it.latencyMs }.minOrNull() ?: Double.POSITIVE_INFINITY)
        }
        if (candidates.isEmpty() && lazyConnections) {
            // NetBird programs Idle peers so the first packet can wake them.
            // They never beat a connected peer, regardless of remembered RTT.
            val idle = peers.filter { it.connStatus == "Idle" && it.pubKey.isNotBlank() }.mapTo(hashSetOf()) { it.pubKey }
            return exits.firstOrNull { id -> byId[id]?.routingPeers?.any { it in idle } == true }
        }
        if (!fastest) return candidates.firstOrNull()?.first?.id
        val best = candidates.minByOrNull { it.second } ?: return null
        val current = candidates.firstOrNull { it.first.selected } ?: return best.first.id
        val threshold = maxOf(10.0, current.second * 0.20)
        return if (!current.second.isFinite() && best.second.isFinite() ||
            current.second - best.second >= threshold
        ) best.first.id else current.first.id
    }
}

@Serializable
internal data class NetworkProfiles(
    val enabled: Boolean = false,
    val pinned: String? = null,
    val entries: List<NetworkProfile> = emptyList(),
    /** Opt in per account. Old settings keep their existing immediate profile selection. */
    val failover: Boolean = false,
) {
    /** Fail closed even while Android temporarily cannot identify the current network. */
    val preventsAutoDirect: Boolean get() = enabled && failover

    /** An unavailable SSID never matches an SSID rule. Ties follow the order shown. */
    fun match(link: NetworkLink?): NetworkProfile? {
        if (!enabled) return null
        if (pinned != null) return entries.firstOrNull { it.id == pinned }
        if (link == null) return null
        if (link.transport == ProfileTransport.WIFI && !link.ssid.isNullOrEmpty()) {
            entries.firstOrNull { it.transport == ProfileTransport.WIFI && it.ssid == link.ssid }?.let { return it }
        }
        return entries.firstOrNull { it.transport == link.transport && it.ssid.isEmpty() }
            ?: entries.firstOrNull { it.transport == ProfileTransport.ANY }
    }

    fun without(id: String): NetworkProfiles {
        val rest = entries.filterNot { it.id == id }
        return copy(entries = rest, pinned = pinned?.takeUnless { it == id },
            enabled = enabled && rest.isNotEmpty() && pinned != id)
    }

    fun save(context: Context, account: String) {
        if (account.isEmpty()) return
        GlobalSettings.setString(context, "network_profiles_$account", AppJson.encodeToString(serializer(), this))
        ExitNodeGuard.refresh()
    }

    companion object {
        // Only the active rule's ID is shared with the UI. Never log the network name.
        val active = MutableStateFlow<Pair<String, String>?>(null)

        // A transport from a newer build must never silently become ANY.
        private val profileJson = Json(AppJson) { coerceInputValues = false; isLenient = false }

        fun decode(value: String): NetworkProfiles {
            if (value.isEmpty()) return NetworkProfiles()
            return runCatching { profileJson.decodeFromString<NetworkProfiles>(value) }.getOrDefault(NetworkProfiles())
        }

        fun load(context: Context, account: String): NetworkProfiles =
            decode(GlobalSettings.getString(context, "network_profiles_$account", ""))

        fun link(context: Context, caps: NetworkCapabilities?, needSsid: Boolean): NetworkLink? {
            caps ?: return null
            return when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
                    NetworkLink(ProfileTransport.WIFI, if (needSsid) wifiName(context) else null)
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkLink(ProfileTransport.MOBILE)
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkLink(ProfileTransport.ETHERNET)
                else -> NetworkLink(ProfileTransport.ANY)
            }
        }

        @Suppress("DEPRECATION")
        fun wifiName(context: Context): String? {
            if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
            val manager = context.applicationContext.getSystemService(WifiManager::class.java) ?: return null
            return runCatching { manager.connectionInfo?.ssid }.getOrNull()
                ?.removeSurrounding("\"")?.takeUnless { it.isEmpty() || it == WifiManager.UNKNOWN_SSID }
        }
    }
}
