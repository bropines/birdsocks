package io.github.bropines.birdsocks.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import java.net.NetworkInterface

/**
 * Reads the physical underlay interface MTU (skipping VPN/TUN interfaces).
 * Flags links below 1340 (IPv4) / 1360 (IPv6) where WireGuard packets can
 * silently blackhole when fragmentation is dropped.
 */
object LinkMtu {
    const val WARN_IPV4 = 1340
    const val WARN_IPV6 = 1360

    data class Report(
        val ifaceName: String,
        val mtu: Int,
        val hasIpv6: Boolean,
        val isLow: Boolean,
    )

    fun read(context: Context): Report? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val net = cm.activeNetwork?.let { n ->
            val caps = cm.getNetworkCapabilities(n)
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) null else n
        } ?: @Suppress("DEPRECATION") cm.allNetworks.firstOrNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@firstOrNull false
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } ?: return null

        val lp = cm.getLinkProperties(net) ?: return null
        val name = lp.interfaceName ?: return null
        val mtu = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) lp.mtu else 0)
            .takeIf { it > 0 }
            ?: runCatching { NetworkInterface.getByName(name)?.mtu ?: 0 }.getOrDefault(0)
        if (mtu <= 0) return null
        val hasV6 = lp.linkAddresses.any { it.address.address.size == 16 && !it.address.isLinkLocalAddress }
        val isLow = mtu < if (hasV6) WARN_IPV6 else WARN_IPV4
        Report(name, mtu, hasV6, isLow)
    }.getOrNull()
}
