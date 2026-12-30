package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class EgressProbeTest {
    private val exit = NbNetwork(id = "exit", range = "0.0.0.0/0", selected = true, routingPeers = listOf("a", "b"))
    private val peer = NbPeer(pubKey = "a", connStatus = "Connected", fqdn = "one.example")
    private val installed = ExitRoute(Available = true, IPv4 = "a")

    @Test fun noLockForMissingWrongOrOfflineOwnerEvenWithPositiveProbe() {
        val missing = ExitRoute(Available = true, Probe = "ok")
        assertEquals(ExitPath.DIRECT, missing.view(exit, listOf(peer)).path)
        assertEquals(ExitPath.BLOCKED, missing.copy(Locked = true).view(exit, listOf(peer)).path)
        assertEquals(ExitPath.UNKNOWN, ExitRoute().view(exit, listOf(peer)).path)
        assertEquals(ExitPath.UNAVAILABLE, installed.view(exit, listOf(peer.copy(connStatus = "Idle"))).path)
        assertEquals(ExitPath.UNAVAILABLE, installed.view(exit.copy(routingPeers = listOf("b")), listOf(peer)).path)
        assertEquals(ExitPath.UNAVAILABLE, installed.view(exit, emptyList()).path)
        val backup = peer.copy(pubKey = "b", fqdn = "two.example")
        assertEquals(ExitView(ExitPath.ACTIVE, "two"), installed.copy(IPv4 = "b").view(exit, listOf(peer, backup)))
    }

    @Test fun disabledProbeMissingSelectionAndUnusableRoutesNeverOpenConnections() = runBlocking {
        var route = installed
        var reads = 0
        val probe = EgressProbe { external ->
            assertFalse(external)
            reads++
            route
        }
        suspend fun read(selected: NbNetwork = exit, enabled: Boolean = true) =
            probe.read(selected, listOf(peer), enabled, 0).path
        assertEquals(ExitPath.UNKNOWN, read(exit.copy(selected = false)))
        assertEquals(ExitPath.UNKNOWN, read(exit.copy(range = "10.0.0.0/8")))
        assertEquals(0, reads)
        assertEquals(ExitPath.ACTIVE, read(enabled = false))
        route = installed.copy(IPv4 = "", IPv6 = "a")
        assertEquals(ExitPath.DIRECT, read())
        assertEquals(ExitPath.DIRECT, read(exit.copy(range = "0.0.0.0/0, ::/0")))
        assertEquals(ExitPath.ACTIVE, read(exit.copy(range = "::/0")))
        route = installed.copy(IPv4 = "b")
        assertEquals(ExitPath.UNAVAILABLE, read())
    }

    @Test fun pollLocallyAndDropCachedSuccessImmediatelyOnWithdrawal() = runBlocking {
        var route = installed
        var attempts = 0
        val probe = EgressProbe { external ->
            if (external) route.copy(Probe = if (++attempts == 1) "ok" else "failed") else route
        }
        suspend fun read(now: Long) = probe.read(exit, listOf(peer), true, now).path
        assertEquals(ExitPath.ACTIVE, read(0))
        assertEquals(ExitPath.ACTIVE, read(115_000))
        assertEquals(1, attempts)
        route = installed.copy(IPv4 = "")
        assertEquals(ExitPath.DIRECT, read(116_000))
        route = installed
        assertEquals(ExitPath.FAILED, read(117_000))
        assertEquals(ExitPath.FAILED, read(136_999))
        assertEquals(2, attempts)
        assertEquals(ExitPath.FAILED, read(137_000))
        assertEquals(3, attempts)
    }

    @Test fun missingRouteDuringProbeOverridesInitialInstalledRoute() = runBlocking {
        val probe = EgressProbe { if (it) installed.copy(IPv4 = "") else installed }
        assertEquals(ExitPath.DIRECT, probe.read(exit, listOf(peer), true, 0).path)
    }
}
