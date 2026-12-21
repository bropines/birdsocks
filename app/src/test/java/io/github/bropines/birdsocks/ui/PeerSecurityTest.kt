package io.github.bropines.birdsocks.ui

import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.mlKemMode
import io.github.bropines.birdsocks.core.pqStats
import io.github.bropines.birdsocks.models.NbFullStatus
import io.github.bropines.birdsocks.models.NbLocalPeer
import io.github.bropines.birdsocks.models.NbPeer
import io.github.bropines.birdsocks.models.NbStatus
import org.junit.Assert.*
import org.junit.Test

class PeerSecurityTest {
    private val connected = NbPeer(connStatus = "Connected")

    private val active = NbLocalPeer(mlkemEnabled = true)

    @Test fun connectedMarkerConfirmsPqWithActiveMlKem() {
        val marked = connected.copy(rosenpassEnabled = true)
        assertEquals(PeerProtection.CONFIRMED, marked.protection(active))
        assertEquals(R.string.peer_pq_confirmed, marked.protection(active).label)
        assertEquals(PeerProtection.UNCONFIRMED, connected.protection(active))
        assertEquals(R.string.peer_pq_unconfirmed_detail, connected.protection(active).description)
    }

    @Test fun capabilityAloneNeverConfirmsPqWithoutActiveMlKem() {
        val marked = connected.copy(rosenpassEnabled = true)
        for (local in listOf(null, NbLocalPeer(), NbLocalPeer(mlkemStrict = true))) {
            assertEquals(PeerProtection.UNAVAILABLE, marked.protection(local))
            assertEquals(PeerProtection.UNAVAILABLE, connected.protection(local))
            if (local == null) continue
            val stats = NbFullStatus(localPeerState = local, peers = listOf(marked)).pqStats
            assertEquals(0, stats.protectedCount)
            assertEquals(1, stats.connectedCount)
        }
    }

    @Test fun staleMarkerOnIdleOrConnectingPeerIsNotAConfirmation() {
        for (state in listOf("Idle", "Connecting", "Disconnected", "")) {
            val stale = connected.copy(connStatus = state, rosenpassEnabled = true)
            assertEquals(PeerProtection.DISCONNECTED, stale.protection(active))
            assertEquals(R.string.peer_pq_disconnected, stale.protection(active).label)
        }
    }

    @Test fun effectiveMlKemModeHasPrecedenceOverLegacyLocalFlag() {
        val legacy = NbLocalPeer(rosenpassEnabled = true)
        val permissive = legacy.copy(mlkemEnabled = true)
        val strict = permissive.copy(mlkemStrict = true)
        assertTrue(legacy.showRosenpass)
        assertFalse(permissive.showRosenpass)
        assertFalse(strict.showRosenpass)
        assertEquals(R.string.nb_settings_mlkem_off, legacy.mlKemMode.peerModeLabel)
        assertEquals(R.string.nb_settings_mlkem_permissive, permissive.mlKemMode.peerModeLabel)
        assertEquals(R.string.nb_settings_mlkem_strict, strict.mlKemMode.peerModeLabel)
    }

    @Test fun summaryAgreesWithRowIndicatorsAndNeverCountsSelf() {
        val peers = listOf(connected, connected.copy(rosenpassEnabled = true),
            connected.copy(rosenpassEnabled = true, connStatus = "Idle"),
            connected.copy(rosenpassEnabled = true, connStatus = "Connecting"))
        val status = NbFullStatus(localPeerState = NbLocalPeer(mlkemEnabled = true, mlkemStrict = true), peers = peers)
        assertEquals(peers.count { it.protection(status.localPeerState) == PeerProtection.CONFIRMED }, status.pqStats.protectedCount)
        assertEquals(peers.count { it.protection(status.localPeerState) != PeerProtection.DISCONNECTED }, status.pqStats.connectedCount)
        assertEquals(1, status.pqStats.protectedCount)
        assertEquals(2, status.pqStats.connectedCount)
    }

    @Test fun rosenpassAdvertisementAndInstallationAreNotHandshakeConfirmation() {
        val local = NbLocalPeer(rosenpassEnabled = true)
        val marked = connected.copy(rosenpassEnabled = true)
        assertEquals(PeerProtection.UNCONFIRMED, marked.protection(local))
        for ((stage, expected) in mapOf("installed" to PeerProtection.INSTALLED,
            "expired" to PeerProtection.EXPIRED, "failed" to PeerProtection.FAILED,
            "confirmed" to PeerProtection.CONFIRMED, "unknown" to PeerProtection.UNCONFIRMED)) {
            val p = marked.copy(rosenpassStage = stage, rosenpassInstalledMs = 42L)
            assertEquals(expected, p.protection(local))
            assertEquals(if (expected == PeerProtection.CONFIRMED) 1 else 0,
                NbFullStatus(localPeerState = local, peers = listOf(p)).pqStats.protectedCount)
            assertEquals(PeerProtection.DISCONNECTED, p.copy(connStatus = "Idle").protection(local))
        }
        assertEquals(PeerProtection.UNCONFIRMED, marked.copy(rosenpassStage = "confirmed").protection(local))
    }

    @Test fun previousHandshakeDuringRotationDoesNotConfirmTheNewKey() {
        val local = NbLocalPeer(rosenpassEnabled = true)
        val rotated = connected.copy(rosenpassEnabled = true, rosenpassStage = "installed",
            rosenpassInstalledMs = 2000, rosenpassConfirmedMs = 1200)
        assertEquals(PeerProtection.ROTATING, rotated.protection(local))
        assertEquals(R.string.rp_rotating, rotated.protection(local).label)
        assertEquals(RosenpassTimes(2000, 1200), rotated.rosenpassTimes(local))
        val renewed = rotated.copy(rosenpassStage = "confirmed", rosenpassConfirmedMs = 2300)
        assertEquals(PeerProtection.CONFIRMED, renewed.protection(local))
        assertEquals(RosenpassTimes(2000, 2300), renewed.rosenpassTimes(local))
        val stats = NbFullStatus(localPeerState = local, peers = listOf(rotated, renewed)).pqStats
        assertEquals(1, stats.protectedCount)
        assertEquals(2, stats.connectedCount)
    }

    @Test fun rotationDoesNotSurviveFailureDisconnectionOrSwitchOfMechanism() {
        val local = NbLocalPeer(rosenpassEnabled = true)
        val rotated = connected.copy(rosenpassStage = "installed", rosenpassInstalledMs = 2000, rosenpassConfirmedMs = 1200)
        for (stage in listOf("failed", "expired", "", "unknown")) {
            val p = rotated.copy(rosenpassStage = stage)
            assertNotEquals(PeerProtection.ROTATING, p.protection(local))
            assertNull(p.rosenpassTimes(local))
        }
        for (other in listOf(null, NbLocalPeer(), local.copy(mlkemEnabled = true))) {
            assertNotEquals(PeerProtection.ROTATING, rotated.protection(other))
            assertNull(rotated.rosenpassTimes(other))
        }
        val disconnected = rotated.copy(connStatus = "Idle")
        assertEquals(PeerProtection.DISCONNECTED, disconnected.protection(local))
        assertNull(disconnected.rosenpassTimes(local))
    }

    @Test fun missingOrInconsistentHandshakeIsNotShownAsARotation() {
        val local = NbLocalPeer(rosenpassEnabled = true)
        val installed = connected.copy(rosenpassStage = "installed", rosenpassInstalledMs = 3000)
        for (time in listOf(0L, -1L, 3001L)) {
            val p = installed.copy(rosenpassConfirmedMs = time)
            assertEquals(PeerProtection.INSTALLED, p.protection(local))
            assertEquals(RosenpassTimes(3000, null), p.rosenpassTimes(local))
        }
        assertEquals(PeerProtection.ROTATING, installed.copy(rosenpassConfirmedMs = 3000L).protection(local))
    }

    @Test fun olderPeerStatusDecodesWithoutConfirmationTime() {
        val legacy = io.github.bropines.birdsocks.core.AppJson.decodeFromString<NbPeer>("{}")
        assertEquals(0L, legacy.rosenpassConfirmedMs)
        val status = io.github.bropines.birdsocks.core.AppJson.decodeFromString<NbPeer>(
            """{"rosenpassConfirmedMs":"1760000123456"}"""
        )
        assertEquals(1760000123456L, status.rosenpassConfirmedMs)
    }

    @Test fun admissionIsIndependentOfTheLatestSampledHandshake() {
        val local = NbLocalPeer(rosenpassEnabled = true, rosenpassGuard = true)
        val rotating = connected.copy(rosenpassStage = "installed", rosenpassInstalledMs = 100, rosenpassConfirmedMs = 80)
        for (ready in listOf(false, true)) {
            val p = rotating.copy(rosenpassReady = ready)
            assertEquals(if (ready) PeerTraffic.ALLOWED else PeerTraffic.BLOCKED, p.guardedTraffic(local))
            assertEquals(PeerProtection.ROTATING, p.protection(local))
            assertEquals(RosenpassTimes(100, 80), p.rosenpassTimes(local))
        }
        val recorded = rotating.copy(rosenpassStage = "confirmed", rosenpassConfirmedMs = 110)
        assertEquals(PeerProtection.CONFIRMED, recorded.protection(local))
        assertEquals(PeerTraffic.BLOCKED, recorded.guardedTraffic(local))
    }

    @Test fun onlyLiveStrictRosenpassDisplaysAdmission() {
        val local = NbLocalPeer(rosenpassEnabled = true, rosenpassGuard = true)
        val p = connected.copy(rosenpassReady = true)
        val live = NbStatus("Connected", NbFullStatus(localPeerState = local, peers = listOf(p)))
        assertSame(live, live.forPeerDisplay(true))
        for (inactive in listOf(null, local.copy(rosenpassEnabled = false), local.copy(rosenpassGuard = false),
            local.copy(rosenpassPermissive = true), local.copy(mlkemEnabled = true),
            live.forPeerDisplay(false).fullStatus.localPeerState,
            live.copy(status = "Idle").forPeerDisplay(true).fullStatus.localPeerState)) {
            assertNull(p.guardedTraffic(inactive))
            assertNull(connected.guardedTraffic(inactive))
        }
        assertNull(p.copy(connStatus = "Connecting").guardedTraffic(local))
        assertNull(p.copy(connStatus = "Idle").guardedTraffic(local))
    }
}
