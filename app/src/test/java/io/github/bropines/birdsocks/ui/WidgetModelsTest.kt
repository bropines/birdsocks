package io.github.bropines.birdsocks.ui

import io.github.bropines.birdsocks.core.Exposure
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.models.NbFullStatus
import io.github.bropines.birdsocks.models.NbLocalPeer
import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer
import io.github.bropines.birdsocks.models.NbProfile
import io.github.bropines.birdsocks.models.NbServerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetModelsTest {
    @Test
    fun statusFollowsTheDaemonThenTheConnection() {
        assertEquals(WidgetStatus.STOPPED, widgetStatus(NetbirdState.Daemon.Stopped, "Connected"))
        assertEquals(WidgetStatus.STARTING, widgetStatus(NetbirdState.Daemon.Starting, null))
        assertEquals(WidgetStatus.STOPPING, widgetStatus(NetbirdState.Daemon.Stopping, "Connected"))
        assertEquals(WidgetStatus.CONNECTED, widgetStatus(NetbirdState.Daemon.Running, "Connected"))
        assertEquals(WidgetStatus.NEEDS_LOGIN, widgetStatus(NetbirdState.Daemon.Running, "SessionExpired"))
        assertEquals(WidgetStatus.CONNECTING, widgetStatus(NetbirdState.Daemon.Running, null))
    }

    @Test
    fun exitRowsListExitNodesOnlySelectedThenOnline() {
        val networks = listOf(
            NbNetwork(id = "office", range = "10.0.0.0/8"),
            NbNetwork(id = "b-exit", range = "0.0.0.0/0"),
            NbNetwork(id = "a-exit", range = "0.0.0.0/0"),
            NbNetwork(id = "z-exit", range = "0.0.0.0/0,::/0", selected = true),
        )
        val peers = listOf(
            NbPeer(fqdn = "gw-b.netbird.cloud", connStatus = "Connected", networks = listOf("0.0.0.0/0")),
        )
        val rows = exitRows(networks, peers)
        assertEquals(listOf("z-exit", "a-exit", "b-exit").sorted(), rows.map { it.id }.sorted())
        assertEquals("z-exit", rows.first().id)
        // Every 0.0.0.0/0 is routed by the one peer here, so all count as online; ties go by name.
        assertEquals(listOf("z-exit", "a-exit", "b-exit"), rows.map { it.id })
        assertEquals("gw-b", rows[1].via)
    }

    @Test
    fun anExitNodeWithoutAPeerHasNoOnlineState() {
        val rows = exitRows(listOf(NbNetwork(id = "x", range = "::/0")), emptyList())
        assertNull(rows.single().online)
        assertEquals("", rows.single().via)
    }

    @Test
    fun modelsRoundTripAndAnotherSchemaIsRebuilt() {
        val model = ServiceWidgetModel(on = true, status = WidgetStatus.CONNECTED, statusText = "Active")
        assertEquals(model, decodeServiceModel(encodeModel(model)))
        assertNull(decodeServiceModel(encodeModel(model.copy(schema = WIDGET_SCHEMA + 1))))
        val exit = ExitWidgetModel(rows = listOf(ExitRow("x", "gw", selected = true, online = true)))
        assertEquals(exit, decodeExitModel(encodeModel(exit)))
        assertNull(decodeExitModel("not json"))
        val proxy = ProxyWidgetModel(
            on = true,
            status = WidgetStatus.CONNECTED,
            mode = ProxyWidgetMode.LAN,
            showPower = true,
            ip = "192.168.1.42",
            port = "48125",
            address = "192.168.1.42:48125",
            available = true,
        )
        assertEquals(proxy, decodeProxyModel(encodeModel(proxy)))
        assertNull(decodeProxyModel(encodeModel(proxy.copy(schema = WIDGET_SCHEMA + 1))))
        assertNull(decodeProxyModel("not json"))
    }

    @Test
    fun proxyConfigDefaultsAndRoundTrips() {
        assertEquals(ProxyWidgetConfig(ProxyWidgetMode.LOCAL, false), decodeProxyConfig(null))
        assertEquals(ProxyWidgetConfig(ProxyWidgetMode.LOCAL, false), decodeProxyConfig("invalid"))
        val lan = ProxyWidgetConfig(ProxyWidgetMode.LAN, showPower = true)
        assertEquals(lan, decodeProxyConfig(encodeProxyConfig(lan)))
    }

    @Test
    fun resolveProxyInfoHandlesLocalAndLanModes() {
        assertEquals("127.0.0.1" to "48125", resolveProxyInfo("0.0.0.0:48125", ProxyWidgetMode.LOCAL, "192.168.1.10"))
        assertEquals("127.12.34.56" to "1080", resolveProxyInfo("127.12.34.56:1080", ProxyWidgetMode.LOCAL, null))
        assertEquals("192.168.1.10" to "48125", resolveProxyInfo("0.0.0.0:48125", ProxyWidgetMode.LAN, "192.168.1.10"))
        assertEquals("" to "48125", resolveProxyInfo("127.0.0.1:48125", ProxyWidgetMode.LAN, null))
        assertEquals("" to "48125", resolveProxyInfo("127.0.0.1:48125", ProxyWidgetMode.LAN, "  "))
    }

    @Test
    fun pendingRestartDoesNotAdvertiseUnappliedSocksSettings() {
        val startup = Exposure.Startup("0.0.0.0:48125", true, false, "", "", false, false)
        val address = "127.42.0.1:48125"
        val running = NetbirdState.Daemon.Running
        assertEquals(address, appliedWidgetAddress(address, true, true, running, startup))
        assertEquals("", appliedWidgetAddress(address, true, true, running, startup, credentialsChanged = true))
        assertEquals("", appliedWidgetAddress(address, false, true, running, startup))
        assertEquals("", appliedWidgetAddress(address, true, false, running, startup))
        assertEquals("", appliedWidgetAddress("127.42.0.1:8000", true, true, running, startup))
        assertEquals("", appliedWidgetAddress(address, true, true, running, null))
        assertEquals("", appliedWidgetAddress(address, true, true, NetbirdState.Daemon.Starting, null))
        assertEquals(address, appliedWidgetAddress(address, false, false, NetbirdState.Daemon.Stopped, null))
    }

    @Test
    fun copyRequiresTheSameLiveEndpointForEveryButton() {
        val lan = ProxyWidgetMode.LAN
        val local = ProxyWidgetMode.LOCAL
        val listen = "0.0.0.0:48125"
        val ip = "192.168.1.10"
        assertEquals("$ip:48125", verifiedWidgetEndpoint(ip, "48125", listen, lan, ip))
        assertNull(verifiedWidgetEndpoint(ip, "48125", listen, lan, null))
        assertNull(verifiedWidgetEndpoint(ip, "48125", listen, lan, "192.168.1.11"))
        assertNull(verifiedWidgetEndpoint(ip, "1080", listen, lan, ip))
        assertNull(verifiedWidgetEndpoint("127.0.0.2", "48125", listen, local, null))
        assertNull(verifiedWidgetEndpoint("127.0.0.1", "1080", listen, local, null))
        assertNull(verifiedWidgetEndpoint("127.0.0.1", null, listen, local, null))
        assertNull(verifiedWidgetEndpoint("127.0.0.1", "1080", "1080", local, null))
        assertNull(verifiedWidgetEndpoint("127.0.0.1", "0", "127.0.0.1:0", local, null))
        assertEquals("[::1]:1080", verifiedWidgetEndpoint("::1", "1080", "[::]:1080", local, null))
    }

    @Test
    fun peerUpdatesIncludeDisplayDataAndExcludeTrafficCounters() {
        val peer = NbPeer(ip = "100.64.1.2/16", pubKey = "p", fqdn = "pc.example", connStatus = "Connected", latency = "0.010s")
        val row = widgetPeerRow(peer)
        assertEquals(row, widgetPeerRow(peer.copy(bytesTx = 1200, latency = "0.0102s")))
        assertFalse(row == widgetPeerRow(peer.copy(latency = "0.018s")))
        assertFalse(row == widgetPeerRow(peer.copy(ip = "100.64.1.3/16")))
        assertFalse(row == widgetPeerRow(peer.copy(fqdn = "new.example")))
        val full = NbFullStatus(localPeerState = NbLocalPeer(ip = "100.64.1.1/16"), peers = listOf(peer))
        assertEquals("100.64.1.1", currentWidgetAddress(full, null))
        assertEquals("100.64.1.2", currentWidgetAddress(full, "p"))
        assertNull(currentWidgetAddress(full, "pc"))
        assertNull(currentWidgetAddress(full.copy(peers = emptyList()), "p"))
        assertNull(currentWidgetAddress(null, "p"))
    }

    @Test
    fun accountSwitchRequiresExactNameInBothCachedAndLiveProfiles() {
        val cached = listOf(NbProfile(name = "work@example.com"))
        val renamed = listOf(NbProfile(name = "new"))
        assertTrue(knownWidgetAccount("work@example.com", cached))
        assertFalse(knownWidgetAccount("work@example.com", renamed))
        assertFalse(knownWidgetAccount("work@example.com", emptyList()))
        assertFalse(knownWidgetAccount("work@example", cached))
        assertFalse(knownWidgetAccount("", listOf(NbProfile())))
    }

    @Test
    fun meshPulseCountsOnlineDirectAndRelayedPeers() {
        val empty = computeMeshPulse(null)
        assertEquals(MeshPulseStats(0, 0, 0, 0, false, false), empty)

        val full = NbFullStatus(
            managementState = NbServerState(connected = true),
            signalState = NbServerState(connected = false),
            peers = listOf(
                NbPeer(pubKey = "p1", connStatus = "Connected", relayed = false),
                NbPeer(pubKey = "p2", connStatus = "Connected", relayed = true),
                NbPeer(pubKey = "p3", connStatus = "Idle", relayed = true),
                NbPeer(pubKey = "p4", connStatus = "Connected", relayed = false),
            )
        )
        val stats = computeMeshPulse(full)
        assertEquals(3, stats.onlinePeers)
        assertEquals(4, stats.totalPeers)
        assertEquals(2, stats.directPeers)
        assertEquals(1, stats.relayedPeers)
        assertTrue(stats.mgmtConnected)
        assertFalse(stats.signalConnected)
    }

    @Test
    fun pulseModelRoundTripsAndChecksSchema() {
        val model = MeshPulseWidgetModel(
            on = true,
            status = WidgetStatus.CONNECTED,
            onlinePeers = 3,
            totalPeers = 5,
            directPeers = 2,
            relayedPeers = 1,
            mgmtConnected = true,
            signalConnected = true,
            address = "100.92.1.2",
        )
        assertEquals(model, decodePulseModel(encodeModel(model)))
        assertNull(decodePulseModel(encodeModel(model.copy(schema = WIDGET_SCHEMA + 1))))
        assertNull(decodePulseModel("not json"))
    }

    @Test
    fun accountRowsFormatAndOrderActiveFirst() {
        assertEquals("alice@example", shortProfileName("alice@example.com"))
        assertEquals("default", shortProfileName("default"))

        val profiles = listOf(
            NbProfile(name = "work@company.org", isActive = false, id = "2"),
            NbProfile(name = "default", isActive = false, id = "1"),
            NbProfile(name = "home@netbird.io", isActive = true, id = "3"),
            NbProfile(name = " ", isActive = false, id = "4"),
        )
        val rows = accountRows(profiles, activeName = "work@company.org")
        assertEquals(listOf("work@company.org", "default", "home@netbird.io"), rows.map { it.name })
        assertTrue(rows.first().active)
        assertEquals("work@company", rows.first().displayName)
        assertFalse(rows[1].active)

        val fallback = accountRows(profiles, activeName = null)
        assertEquals("home@netbird.io", fallback.first().name)
        assertTrue(fallback.first().active)

        val model = AccountSwitcherWidgetModel(canSwitch = true, rows = rows)
        assertEquals(model, decodeAccountModel(encodeModel(model)))
        assertNull(decodeAccountModel(encodeModel(model.copy(schema = WIDGET_SCHEMA + 1))))
        assertNull(decodeAccountModel("not json"))
    }

    @Test
    fun pinnedPeersConfigAndRowsWork() {
        assertEquals(PinnedPeersWidgetConfig(), decodePinnedPeersConfig(null))
        assertEquals(PinnedPeersWidgetConfig(), decodePinnedPeersConfig("bad json"))
        val cfg = PinnedPeersWidgetConfig(listOf("k1", "nas"))
        assertEquals(cfg, decodePinnedPeersConfig(encodePinnedPeersConfig(cfg)))

        val peers = listOf(
            NbPeer(pubKey = "k1", fqdn = "alpha.netbird.cloud", ip = "100.92.1.1/16", connStatus = "Connected", latency = "0.0124s", relayed = false),
            NbPeer(pubKey = "k2", fqdn = "beta.netbird.cloud", ip = "100.92.1.2/16", connStatus = "Connected", latency = "0.045s", relayed = true),
            NbPeer(pubKey = "k3", fqdn = "nas.netbird.cloud", ip = "100.92.1.3/16", connStatus = "Idle", relayed = true),
        )
        // Explicit pins match by pubKey or shortName, online first.
        val pinned = pinnedPeerRows(peers, listOf("k1", "nas"))
        assertEquals(listOf("alpha", "nas"), pinned.map { it.name })
        assertEquals("100.92.1.1", pinned[0].ip)
        assertEquals(12, pinned[0].latencyMs)
        assertFalse(pinned[0].relayed)
        assertNull(pinned[1].latencyMs)
        assertFalse(pinned[1].relayed)

        // Empty pins fall back to online peers.
        val auto = pinnedPeerRows(peers, emptyList())
        assertEquals(listOf("alpha", "beta"), auto.map { it.name })
        assertTrue(auto[1].relayed)
        assertEquals(45, auto[1].latencyMs)

        val model = PinnedPeersWidgetModel(running = true, rows = pinned)
        assertEquals(model, decodePinnedPeersModel(encodeModel(model)))
        assertNull(decodePinnedPeersModel(encodeModel(model.copy(schema = WIDGET_SCHEMA + 1))))
        assertNull(decodePinnedPeersModel("not json"))
    }
}
