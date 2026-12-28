package io.github.bropines.birdsocks.core

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface

/**
 * Helpers for the `host:port` listen addresses used by the SOCKS5 proxy, the
 * outbound HTTP proxy, the local DNS proxy and the Taildrive proxy.
 *
 * A listen address and a dial address are not the same thing: a proxy bound to
 * the wildcard address `0.0.0.0` so that other LAN devices can reach it must
 * still be dialed over loopback from inside the app.
 */
object NetAddr {

    const val WILDCARD_V4 = "0.0.0.0"
    const val LOOPBACK_V4 = "127.0.0.1"

    private val LOCAL_V4 = Regex("""127\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})""")
    private val loopbackV4 = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    private val loopbackV6 = InetAddress.getByAddress(ByteArray(16).apply { this[15] = 1 })

    /** The daemon binds to 0.0.0.0 when LAN sharing is enabled. */
    internal fun localSocksEndpoint(address: String, lanShared: Boolean = false): InetSocketAddress? =
        parseLocalSocksAddress(address) { ip, port -> InetSocketAddress(if (lanShared) loopbackV4 else ip, port) }

    /** Normalizes a legacy wildcard without enabling LAN sharing. */
    internal fun localSocksAddress(address: String): String? = parseLocalSocksAddress(address) { ip, port ->
        val host = if (ip is Inet4Address) ip.hostAddress else "[::1]"
        "$host:$port"
    }

    /** Only literal loopback and legacy wildcard binds, with no name resolution. */
    private inline fun <T> parseLocalSocksAddress(address: String, build: (InetAddress, Int) -> T): T? {
        val separator = address.lastIndexOf(':')
        if (separator <= 0) return null
        val portText = address.substring(separator + 1)
        if (portText.length !in 1..5 || portText.any { it !in '0'..'9' }) return null
        val port = portText.toInt()
        if (port !in 1..65535) return null

        val host = address.substring(0, separator)
        val ip = when {
            host == WILDCARD_V4 || host == LOOPBACK_V4 -> loopbackV4
            host == "[::]" || host == "[::1]" -> loopbackV6
            host.length == 9 && host.all { it.code < 128 } && host.equals("localhost", ignoreCase = true) -> loopbackV4
            else -> {
                val match = LOCAL_V4.matchEntire(host) ?: return null
                val octets = ByteArray(4)
                octets[0] = 127
                for (i in 1..3) {
                    val octet = match.groupValues[i].toInt()
                    if (octet > 255) return null
                    octets[i] = octet.toByte()
                }
                InetAddress.getByAddress(octets)
            }
        }
        return build(ip, port)
    }

    /** Host part of a `host:port` pair, or an empty string when malformed. */
    fun host(addr: String): String =
        addr.substringBeforeLast(":", "").trim().removeSurrounding("[", "]")

    /** Port part of a `host:port` pair, or null when malformed. */
    fun port(addr: String): Int? = addr.substringAfterLast(":", "").trim().toIntOrNull()

    /** True when the address is bound to every interface, i.e. reachable from the LAN. */
    fun isWildcard(addr: String): Boolean = when (host(addr)) {
        WILDCARD_V4, "::", "" -> true
        else -> false
    }

    /**
     * Rewrites a listen address into one that can be dialed from this device.
     * Wildcard binds collapse to loopback; everything else is returned as-is.
     */
    fun dialable(addr: String): String {
        val p = port(addr) ?: return addr
        return when (host(addr)) {
            WILDCARD_V4, "" -> "$LOOPBACK_V4:$p"
            "::" -> "[::1]:$p"
            else -> addr
        }
    }

    /** Host of [dialable], suitable for APIs that take host and port separately. */
    fun dialableHost(addr: String): String = host(dialable(addr)).ifEmpty { LOOPBACK_V4 }

    /**
     * Rebinds an address to the wildcard or the loopback interface, keeping the
     * port. A non-loopback, non-wildcard host chosen by the user is preserved.
     */
    fun rebind(addr: String, lanAccess: Boolean): String {
        val p = port(addr) ?: return addr
        val h = host(addr)
        return when {
            lanAccess && (h == LOOPBACK_V4 || h.startsWith("127.") || h.isEmpty()) -> "$WILDCARD_V4:$p"
            !lanAccess && isWildcard(addr) -> "$LOOPBACK_V4:$p"
            else -> addr
        }
    }

    /**
     * The IPv4 address a LAN-exposed proxy can be reached at from other devices
     * on the same network: the Wi-Fi, Ethernet, USB or hotspot address. The
     * first non-loopback address of the enumeration, which this used to be, was
     * the cellular one on a phone (rmnet_data1, a carrier CGNAT 100.64/10
     * address) — reachable by nobody, and easily mistaken for a Tailscale IP.
     * Cellular and tunnel interfaces are never offered; if nothing else has an
     * address, null.
     */
    fun lanIpv4(): String? = try {
        NetworkInterface.getNetworkInterfaces()?.asSequence()
            ?.filter { it.isUp && !it.isLoopback && lanRank(it.name) < Int.MAX_VALUE }
            ?.sortedBy { lanRank(it.name) }
            ?.flatMap { it.inetAddresses.asSequence() }
            ?.filterIsInstance<Inet4Address>()
            ?.firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
    } catch (e: Exception) {
        null
    }

    /** Lower is better; Int.MAX_VALUE means "not a LAN interface at all". */
    private fun lanRank(name: String?): Int {
        val n = name.orEmpty()
        return when {
            n.startsWith("wlan") || n.startsWith("eth") || n.startsWith("en") -> 0
            n.startsWith("usb") || n.startsWith("rndis") || n.startsWith("ncm") -> 1
            n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap") -> 2
            // Cellular (rmnet, ccmni, pdp, clat) and tunnels (tun, ppp, wg, ipsec,
            // tailscale) are not a LAN; dummy and p2p never carry a client.
            n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") || n.startsWith("clat") ||
                n.startsWith("tun") || n.startsWith("ppp") || n.startsWith("wg") || n.startsWith("ipsec") ||
                n.startsWith("tailscale") || n.startsWith("dummy") || n.startsWith("p2p") -> Int.MAX_VALUE
            else -> 3
        }
    }
}
