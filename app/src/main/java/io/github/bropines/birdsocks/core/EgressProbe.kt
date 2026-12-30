package io.github.bropines.birdsocks.core

import appctr.Appctr
import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
internal data class ExitRoute(
    val Available: Boolean = false,
    val Locked: Boolean = false,
    val IPv4: String = "",
    val IPv6: String = "",
    val Probe: String = "",
)

internal enum class ExitPath { ACTIVE, DIRECT, BLOCKED, UNKNOWN, UNAVAILABLE, FAILED }
internal data class ExitView(val path: ExitPath = ExitPath.UNKNOWN, val via: String? = null)

internal fun ExitRoute.view(exit: NbNetwork, peers: List<NbPeer>): ExitView {
    if (!Available || !exit.selected || !exit.isExitNode) return ExitView()
    val ranges = exit.range.split(',').map { it.trim() }
    val owners = buildList {
        if ("0.0.0.0/0" in ranges) add(IPv4)
        if ("::/0" in ranges) add(IPv6)
    }.distinct()
    if (owners.any { it.isEmpty() }) return ExitView(if (Locked) ExitPath.BLOCKED else ExitPath.DIRECT)
    val carrying = owners.map { key ->
        peers.firstOrNull { it.pubKey == key && it.connected && exit.routedBy(it) }
            ?: return ExitView(ExitPath.UNAVAILABLE)
    }
    if (Probe == "failed") return ExitView(ExitPath.FAILED)
    return ExitView(ExitPath.ACTIVE, carrying.singleOrNull()?.shortName?.ifEmpty { null })
}

/** One monitor per selection. Never infer default-route ownership from an ordinary
 * SOCKS connection, which can succeed through the phone's direct connection. */
internal class EgressProbe(
    private val inspect: suspend (Boolean) -> ExitRoute = { probe ->
        withContext(Dispatchers.IO) {
            try {
                AppJson.decodeFromString<ExitRoute>(Appctr.inspect(if (probe) "exit_probe" else "exit_route", ""))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ExitRoute()
            }
        }
    }
) {
    private var last: ExitRoute? = null
    private var nextProbe = 0L

    suspend fun localRoute(): ExitRoute = inspect(false)

    suspend fun read(exit: NbNetwork, peers: List<NbPeer>, enabled: Boolean, now: Long): ExitView {
        if (!exit.selected || !exit.isExitNode) return ExitView()
        val route = localRoute()
        val local = route.view(exit, peers)
        if (!enabled || local.path != ExitPath.ACTIVE || "0.0.0.0/0" !in exit.range.split(',').map { it.trim() }) {
            last = null
            return local
        }
        // Poll local ownership more often than reachability. Drop cached verdicts on handover.
        if (now >= nextProbe || last?.copy(Probe = "") != route) {
            val result = inspect(true)
            last = result
            nextProbe = now + if (result.Probe == "ok") 120_000L else 20_000L
        }
        return last?.view(exit, peers) ?: local
    }
}
