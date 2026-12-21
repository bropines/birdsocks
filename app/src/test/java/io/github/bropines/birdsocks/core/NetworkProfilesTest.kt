package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer
import org.junit.Assert.*
import org.junit.Test

class NetworkProfilesTest {
    private val any = NetworkProfile("any")
    private val wifi = NetworkProfile("wifi", transport = ProfileTransport.WIFI)
    private val office = wifi.copy(id = "office", ssid = "Work", exits = listOf("west", "east"))
    private val mobile = NetworkProfile("cellular", transport = ProfileTransport.MOBILE)
    private val rules = NetworkProfiles(true, entries = listOf(any, wifi, office, mobile))

    private val west = NbNetwork(id = "west", range = "0.0.0.0/0", routingPeers = listOf("W"))
    private val east = NbNetwork(id = "east", range = "0.0.0.0/0", routingPeers = listOf("E"))
    private val routes = listOf(east, west)
    private fun peer(id: String, latency: String? = null, status: String = "Connected") =
        NbPeer(pubKey = id, connStatus = status, latency = latency, networks = listOf("0.0.0.0/0"))

    @Test fun exactNameThenTransportThenAny() {
        assertEquals(office, rules.match(NetworkLink(ProfileTransport.WIFI, "Work")))
        assertEquals(wifi, rules.match(NetworkLink(ProfileTransport.WIFI, "work")))
        assertEquals(wifi, rules.match(NetworkLink(ProfileTransport.WIFI)))
        assertEquals(mobile, rules.match(NetworkLink(ProfileTransport.MOBILE)))
        assertEquals(any, rules.match(NetworkLink(ProfileTransport.ETHERNET)))
        assertNull(rules.match(null))
        assertNull(rules.copy(entries = listOf(office)).match(NetworkLink(ProfileTransport.WIFI)))
    }

    @Test fun pinOverridesNetworkAndDeletingPinDisablesAutomaticSelection() {
        val pinned = rules.copy(pinned = office.id)
        assertEquals(office, pinned.match(null))
        assertEquals(office, pinned.match(NetworkLink(ProfileTransport.MOBILE)))
        assertNull(pinned.copy(enabled = false).match(NetworkLink(ProfileTransport.WIFI, "Work")))
        assertFalse(pinned.without(office.id).enabled)
        assertEquals(office, pinned.without(wifi.id).match(null))
        assertFalse(rules.copy(entries = listOf(any)).without(any.id).enabled)
    }

    @Test fun preferencesRoundTripIncludingPinAndPriorityOrder() {
        val source = rules.copy(pinned = office.id)
        val json = AppJson.encodeToString(NetworkProfiles.serializer(), source)
        assertEquals(source, AppJson.decodeFromString<NetworkProfiles>(json))
    }

    @Test fun wifiNamesAreNeverInPortableBackups() {
        val key = "network_profiles_abc/def+123="
        val prefs = mapOf(key to "Work", "exit_kill_switch" to true)
        val portable = BackupFormat.exportPrefs(prefs, setOf(BackupFormat.Scope.SETTING))
        assertTrue("exit_kill_switch" in portable)
        assertFalse(key in portable)
        assertTrue(key in BackupFormat.exportPrefs(prefs, setOf(BackupFormat.Scope.DEVICE)))
    }

    @Test fun priorityFollowsTrustedListAndSkipsOfflinePeers() {
        val peers = listOf(peer("E", "0.001s"), peer("W", "0.100s"))
        assertEquals("west", office.choose(routes, peers))
        assertEquals("east", office.choose(routes, listOf(peer("W", status = "Idle"), peer("E"))))
        assertNull(office.choose(routes, listOf(peer("E", status = "Connecting"))))
        assertNull(office.choose(listOf(west.copy(range = "10.0.0.0/8"), east.copy(id = "other")), peers))
        assertNull(office.choose(listOf(west.copy(routingPeers = emptyList())), peers))
    }

    @Test fun onlyLazyConnectionsCanUseAnIdlePeerWhenNoOneIsConnected() {
        val idle = listOf(peer("W", status = "Idle"))
        assertNull(office.choose(routes, idle))
        assertEquals("west", office.choose(routes, idle, lazyConnections = true))
        assertEquals("east", office.choose(routes, idle + peer("E"), lazyConnections = true))
        val watch = ExitWatch("west", setOf("W"))
        assertFalse(watch.online(idle))
        assertTrue(watch.online(idle, lazyConnections = true))
    }

    @Test fun latencyUsesBestConnectedMemberAndKnownSamples() {
        val fastest = office.copy(fastest = true)
        val candidates = listOf(west, east.copy(routingPeers = listOf("E", "E2")))
        val peers = listOf(peer("W", "0.040s"), peer("E", "0.100s"), peer("E2", "0.005s"))
        assertEquals("east", fastest.choose(candidates, peers))
        assertEquals("west", fastest.choose(candidates, peers.take(2)))
        assertEquals("east", fastest.choose(routes, listOf(peer("E", "0.100s"), peer("W", "0s"))))
        assertEquals("west", fastest.choose(routes, listOf(peer("E"), peer("W"))))
    }

    @Test fun healthyCurrentExitResistsSmallLatencyChanges() {
        val fastest = office.copy(fastest = true)
        val candidates = listOf(west, east.copy(selected = true))
        fun choose(now: String?, proposed: String?) =
            fastest.choose(candidates, listOf(peer("W", proposed), peer("E", now)))
        assertEquals("east", choose("0.020s", "0.015s"))
        assertEquals("east", choose("0.200s", "0.180s"))
        assertEquals("west", choose("0.050s", "0.040s"))
        assertEquals("east", choose(null, null))
        assertEquals("west", choose(null, "0.100s"))
        assertEquals("west", fastest.choose(candidates, listOf(peer("W"))))
    }

    @Test fun listNetworksCandidatesPreferTheConnectedPeerCarryingTheRoute() {
        val route = AppJson.decodeFromString<NbNetwork>(
            """{"ID":"east","range":"0.0.0.0/0, ::/0","routingPeers":["E","E2","E3"]}"""
        )
        val idle = peer("E", status = "Idle")
        val online = peer("E2").copy(networks = emptyList())
        val active = peer("E3")
        assertEquals(online, route.routingPeer(listOf(idle, online)))
        assertEquals(active, route.routingPeer(listOf(peer("W"), idle, online, active)))
    }

    @Test fun identicalDefaultPrefixesCannotRestoreTheWrongExit() {
        assertFalse(east.routedBy(peer("W")))
        assertTrue(east.routedBy(peer("E")))
        val old = ExitWatch("east", setOf("W"), paused = true)
        val updated = requireNotNull(ExitWatch.reconcile(old, routes, listOf(peer("W"))))
        assertFalse(updated.online(listOf(peer("W"))))
        assertTrue(updated.online(listOf(peer("E"))))
    }

    @Test fun killSwitchAlwaysCapturesBothFamiliesEvenWithNoExit() {
        for (networks in listOf(routes, emptyList(), listOf(west.copy(selected = true)))) {
            val result = TunRoutes.compute("", "", emptyList(), networks, false, false, killSwitch = true)
            assertTrue(result.defaultV4)
            assertTrue(result.defaultV6)
            assertEquals("kill switch", result.defaultReason)
        }
    }
}
