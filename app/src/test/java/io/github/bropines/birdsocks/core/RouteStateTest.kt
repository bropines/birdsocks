package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbFullStatus
import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer
import io.github.bropines.birdsocks.models.NbStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RouteStateTest {
    private val exit = NbNetwork(id = "primary", range = "::/0", routingPeers = listOf("key"))
    private val status = NbStatus(fullStatus = NbFullStatus(peers = listOf(NbPeer(pubKey = "key", fqdn = "gw.mesh."))))

    @Test fun manualExitStillNeedsConfirmationWhenWifiNameTemporarilyDisappears() {
        val wifi = NetworkProfile(id = "office", transport = ProfileTransport.WIFI, ssid = "Work")
        val profiles = NetworkProfiles(enabled = true, entries = listOf(wifi))
        assertEquals(wifi, profiles.match(NetworkLink(ProfileTransport.WIFI, "Work")))
        assertNull(profiles.match(NetworkLink(ProfileTransport.WIFI)))
        assertFalse(profiles.allowsManualExit(confirmed = false))
        assertFalse(profiles.copy(failover = true).allowsManualExit(confirmed = false))
        assertTrue(profiles.allowsManualExit(confirmed = true))
        assertTrue(profiles.copy(enabled = false).allowsManualExit(confirmed = false))
    }

    @Test fun failedOrUnavailableExitDoesNotChangeTheProfile() = runBlocking {
        val actions = mutableListOf<String>()
        for (target in listOf("primary", "removed", "")) {
            val result = runCatching {
                applyExit(listOf(exit.copy(selected = target.isEmpty())), target,
                    select = { actions += "select"; error("RPC") },
                    remove = { actions += "remove"; error("RPC") },
                    commit = { actions += "commit" }, unavailable = { "gone" })
            }
            assertTrue(result.isFailure)
        }
        assertEquals(listOf("select", "remove"), actions)
    }

    @Test fun exitChangesAreAtomicAndCommitLast() = runBlocking {
        val actions = mutableListOf<String>()
        val exits = listOf(exit, exit.copy(id = "old", selected = true))
        applyExit(exits, "primary", { actions += it }, { error("must not disconnect first") },
            { actions += "commit" }, { "gone" })
        assertEquals(listOf("primary", "commit"), actions)
    }

    @Test fun staleRoutesAreNeverReusedAcrossAccountsOrProfiles() {
        val old = RouteSnapshot("alice", "office", 42, listOf(exit), failed = true)
        assertSame(old, old.forOwner("alice", "office"))
        assertNull(old.forOwner("bob", "office").routes)
        assertNull(old.forOwner("alice", "home").routes)
        assertFalse(old.forOwner("alice", "home").failed)
    }

    @Test fun peerLookupUsesExactKeysAndRejectsAmbiguousNames() {
        val decoy = exit.copy(id = "exit-gw", routingPeers = listOf("other"))
        assertEquals(exit, Automation.findExitNode(listOf(decoy, exit), "gw", status))
        assertEquals(exit, Automation.findExitNode(listOf(exit), "GW.MESH.", status))
        assertNull(Automation.findExitNode(listOf(decoy), "gw", status))
        assertNull(Automation.findExitNode(listOf(exit, exit.copy(id = "second")), "gw", status))
    }

    @Test fun commandLogKeepsNoAccountPeerOrToken() {
        assertEquals("SWITCH_ACCOUNT", Automation.describe(Automation.Command.Account("secret@example.com")))
        assertEquals("SET_EXIT_NODE", Automation.describe(Automation.Command.ExitNode("gw.internal")))
        assertEquals("GET_STATUS", Automation.describe(Automation.Command.Status("private.package")))
    }

    @Test fun backgroundTunRequiresVpnModeAndExplicitConsent() {
        assertNull(Automation.tunAutomationRefusal(false, root = true, consent = null))
        assertNull(Automation.tunAutomationRefusal(true, root = false, consent = true))
        assertNotNull(Automation.tunAutomationRefusal(true, root = true, consent = true))
        assertNotNull(Automation.tunAutomationRefusal(true, root = false, consent = null))
        assertNotNull(Automation.tunAutomationRefusal(true, root = false, consent = false))
    }

    @Test fun onlyValidSavedProxyCanBeActivated() {
        val valid = ControlProxyDraft("http", "proxy.example.com", "3128", "", "")
        assertTrue(Automation.serverModeAllowed(GlobalSettings.CONTROL_PROXY, valid))
        for (invalid in listOf(valid.copy(host = ""), valid.copy(port = "65536"),
            valid.copy(type = "unsupported"), valid.copy(password = "private"))) {
            assertFalse(Automation.serverModeAllowed(GlobalSettings.CONTROL_PROXY, invalid))
            assertTrue(Automation.serverModeAllowed(GlobalSettings.CONTROL_DIRECT, invalid))
        }
    }
}
