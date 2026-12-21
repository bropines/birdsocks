package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.*
import org.junit.Assert.*
import org.junit.Test

class GuardedExitTest {
    @Test fun onlyAdmittedSessionsCanServeAsProtectedExits() {
        val active = NbPeer(connStatus = "Connected", rosenpassReady = true, pubKey = "a")
        val pending = active.copy(pubKey = "b", rosenpassReady = false, rosenpassStage = "confirmed")
        val idle = active.copy(pubKey = "c", connStatus = "Idle")
        val local = NbLocalPeer(rosenpassEnabled = true, rosenpassGuard = true, rosenpassPermissive = false)
        val state = NbFullStatus(localPeerState = local, peers = listOf(active, pending, idle))
        assertEquals(listOf(active), state.eligibleExitPeers())
        for (other in listOf(local.copy(rosenpassGuard = false), local.copy(rosenpassPermissive = true),
            local.copy(mlkemEnabled = true))) {
            assertEquals(state.peers, state.copy(localPeerState = other).eligibleExitPeers())
        }
    }
}
