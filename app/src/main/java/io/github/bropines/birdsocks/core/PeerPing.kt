package io.github.bropines.birdsocks.core

import android.content.Context
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * Measures real round-trip latency to a NetBird peer when the user taps the
 * Connection card in peer details:
 *  - refreshes `Netbird.status()` to pick up the daemon's latest `latencyMs`
 *    and ICE endpoints;
 *  - in Native VPN / Root mode, runs `/system/bin/ping -c 1 -W 2 <ip>` for a
 *    true ICMP echo RTT;
 *  - in Proxy mode (where OS ping cannot reach overlay addresses), times a
 *    SOCKS5 CONNECT round trip through the local proxy with auth if enabled
 *    (both `0x00` succeeded and `0x05` connection refused prove the peer
 *    replied over the mesh).
 */
object PeerPing {
    private val TIME_PATTERN = Pattern.compile("time[=<]([0-9]+(?:\\.[0-9]+)?)\\s*ms")
    private const val SOCKS_PROBE_PORT = 22
    private const val TIMEOUT_MS = 2500

    data class Result(
        val latencyMs: Double?,
        val localEndpoint: String? = null,
        val remoteEndpoint: String? = null,
        val source: Source = Source.NONE,
        val proxyAddressRefused: Boolean = false,
    )

    enum class Source { ICMP, SOCKS_TCP, DAEMON, NONE }

    suspend fun measure(context: Context, peerIpRaw: String): Result = withContext(Dispatchers.IO) {
        val peerIp = peerIpRaw.substringBefore('/').trim()
        val daemonStatus = runCatching { Netbird.status() }.getOrNull()
        val peer = daemonStatus?.fullStatus?.peers?.firstOrNull {
            it.ip.substringBefore('/').trim() == peerIp
        }
        val localEp = peer?.localIceCandidateEndpoint?.takeIf { it.isNotEmpty() }
        val remoteEp = peer?.remoteIceCandidateEndpoint?.takeIf { it.isNotEmpty() }

        // 1. Try real ICMP ping when OS routing can reach the overlay (Root or Native VPN).
        if (peerIp.isNotEmpty() && GlobalSettings.isTunModeEnabled(context) &&
            (GlobalSettings.isTunRoot(context) || GlobalSettings.isTunNative(context))) {
            icmpPing(peerIp)?.let { rtt ->
                return@withContext Result(rtt, localEp, remoteEp, Source.ICMP)
            }
        }

        // 2. In Proxy mode (or if ICMP is filtered), time a SOCKS5 TCP probe over the mesh.
        if (peerIp.isNotEmpty() && NetbirdState.daemon.value == NetbirdState.Daemon.Running) {
            val probe = probeSocks(context, peerIp)
            if (probe.proxyAddressRefused || probe.latencyMs != null) {
                return@withContext probe.copy(localEndpoint = localEp, remoteEndpoint = remoteEp)
            }
        }

        // 3. Fall back to the daemon's freshly polled latency, if any.
        val daemonMs = peer?.latencyMs?.takeIf { peer.connected }
        Result(
            latencyMs = daemonMs,
            localEndpoint = localEp,
            remoteEndpoint = remoteEp,
            source = if (daemonMs != null) Source.DAEMON else Source.NONE,
        )
    }

    private fun icmpPing(ip: String): Double? = runCatching {
        val proc = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "2", ip)
            .redirectErrorStream(true)
            .start()
        val finished = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            proc.waitFor(TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
        } else {
            val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS
            while (SystemClock.elapsedRealtime() < deadline) {
                if (runCatching { proc.exitValue(); true }.getOrDefault(false)) break
                Thread.sleep(50)
            }
            runCatching { proc.exitValue(); true }.getOrDefault(false)
        }
        if (!finished) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) proc.destroyForcibly() else proc.destroy()
            return null
        }
        val out = proc.inputStream.bufferedReader().use { it.readText() }
        val matcher = TIME_PATTERN.matcher(out)
        if (matcher.find()) matcher.group(1)?.toDoubleOrNull() else null
    }.getOrNull()

    internal fun probeSocks(context: Context, peerIp: String): Result {
        val endpoint = GlobalSettings.getSocksDialEndpoint(context)
            ?: return Result(null, proxyAddressRefused = true)
        val rtt = socksRoundTrip(endpoint, peerIp, GlobalSettings.getSocksUser(context), GlobalSettings.getSocksPass(context))
        return Result(rtt, source = if (rtt != null) Source.SOCKS_TCP else Source.NONE)
    }

    private fun socksRoundTrip(endpoint: InetSocketAddress, peerIp: String, user: String, pass: String): Double? = runCatching {
        val useAuth = user.isNotEmpty() && pass.isNotEmpty()
        val method = if (useAuth) 0x02 else 0x00

        val target = InetAddress.getByName(peerIp)
        val addrBytes = when (target) {
            is Inet4Address -> byteArrayOf(0x01) + target.address
            is Inet6Address -> byteArrayOf(0x04) + target.address
            else -> return null
        }

        Socket(Proxy.NO_PROXY).use { socket ->
            socket.connect(endpoint, TIMEOUT_MS)
            socket.soTimeout = TIMEOUT_MS
            val out = socket.getOutputStream()
            val inp = DataInputStream(socket.getInputStream())

            // Greeting
            out.write(byteArrayOf(0x05, 0x01, method.toByte()))
            out.flush()
            val gVer = inp.readUnsignedByte()
            val gMethod = inp.readUnsignedByte()
            if (gVer != 0x05 || gMethod != method) return null

            if (useAuth) {
                val uBytes = user.toByteArray(Charsets.UTF_8)
                val pBytes = pass.toByteArray(Charsets.UTF_8)
                if (uBytes.size > 255 || pBytes.size > 255) return null
                out.write(byteArrayOf(0x01, uBytes.size.toByte()))
                out.write(uBytes)
                out.write(byteArrayOf(pBytes.size.toByte()))
                out.write(pBytes)
                out.flush()
                if (inp.readUnsignedByte() != 0x01 || inp.readUnsignedByte() != 0x00) return null
            }

            // Timed CONNECT to peerIp:22 — 0x00 (open) and 0x05 (RST) both prove peer answered.
            val startNs = SystemClock.elapsedRealtimeNanos()
            val portHi = ((SOCKS_PROBE_PORT shr 8) and 0xFF).toByte()
            val portLo = (SOCKS_PROBE_PORT and 0xFF).toByte()
            out.write(byteArrayOf(0x05, 0x01, 0x00))
            out.write(addrBytes)
            out.write(byteArrayOf(portHi, portLo))
            out.flush()
            val rVer = inp.readUnsignedByte()
            val rep = inp.readUnsignedByte()
            val elapsedMs = (SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000.0
            if (rVer == 0x05 && (rep == 0x00 || rep == 0x05)) elapsedMs else null
        }
    }.getOrNull()
}
