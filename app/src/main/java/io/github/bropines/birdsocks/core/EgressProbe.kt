package io.github.bropines.birdsocks.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.InetAddress

/**
 * Whether the internet answers through BirdSocks' own proxy: a SOCKS5 CONNECT
 * to a few well-known addresses, the way an app behind the proxy would make
 * one. An exit node the admin applies can be up as a peer and still forward
 * nothing — then every app behind the proxy hangs, and only peers answer.
 */
object EgressProbe {
    /** By address, so a dead resolver does not read as a dead exit node; one per region. */
    private val TARGETS = listOf("1.1.1.1", "8.8.8.8", "77.88.8.8")
    private const val TIMEOUT_MS = 8_000

    /** True when any target accepts a connection through the proxy. */
    suspend fun internetThroughProxy(context: Context): Boolean? = coroutineScope {
        if (!GlobalSettings.isExitCardProbeEnabled(context)) return@coroutineScope null
        val endpoint = GlobalSettings.getSocksDialEndpoint(context) ?: return@coroutineScope null
        val user = GlobalSettings.getSocksUser(context)
        val pass = GlobalSettings.getSocksPass(context)
        TARGETS.map { target ->
            async(Dispatchers.IO) {
                runCatching {
                    val ip = InetAddress.getByAddress(target.split('.').map { it.toInt().toByte() }.toByteArray())
                    SocksProbe.connect(endpoint, user, pass, ip, 443, TIMEOUT_MS)?.status == 0
                }.getOrDefault(false)
            }
        }.awaitAll().any { it }
    }
}
