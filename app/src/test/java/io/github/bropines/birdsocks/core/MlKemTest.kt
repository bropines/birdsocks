package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.*
import org.junit.Assert.*
import org.junit.Test

class MlKemTest {
    private val status = AppJson.decodeFromString<NbStatus>("""{
        "status":"Connected","fullStatus":{
          "localPeerState":{"pubKey":"private-owner","mlkemEnabled":true,"mlkemStrict":true},
          "peers":[{"connStatus":"Connected","rosenpassEnabled":true,"fqdn":"secret.example"},
                   {"connStatus":"Connected"},{"connStatus":"Idle","rosenpassEnabled":true}]}}
    """)

    @Test fun profilePreferenceDoesNotOverrideRuntime() {
        val config = AppJson.decodeFromString<NbConfig>("""{"pqMlkemEnabled":true,"pqMlkemStrict":false}""")
        assertEquals(MlKemMode.PERMISSIVE, config.mlKemMode)
        assertEquals(MlKemMode.STRICT, status.fullStatus.localPeerState.mlKemMode)
        assertEquals(MlKemMode.OFF, MlKemMode.of(false, true))
        assertEquals(PqStats(1, 2), status.fullStatus.pqStats)
    }

    @Test fun onlyConfirmedMlKemCounts() {
        val legacy = status.fullStatus.copy(localPeerState = NbLocalPeer(rosenpassEnabled = true))
        assertEquals(PqStats(0, 2), legacy.pqStats)
        assertNull(NetworkSample.from(status.copy(status = "Idle"), false, 1).mlKemEnabled)
        assertEquals(0, NetworkSample.from(status.copy(status = "Idle"), false, 1).pqProtected)
    }

    @Test fun rosenpassDiagnosticsCountConnectedPeersAndRespectRuntimePolicy() {
        val rp = AppJson.decodeFromString<NbStatus>("""{
            "status":"Connected","fullStatus":{
              "localPeerState":{"rosenpassEnabled":true,"rosenpassPermissive":false},
              "peers":[{"connStatus":"Connected","rosenpassStage":"installed"},
                       {"connStatus":"Connected","rosenpassStage":"confirmed","rosenpassInstalledMs":"123456789"},
                       {"connStatus":"Connected","rosenpassStage":"failed"},
                       {"connStatus":"Connected","rosenpassStage":"expired"},
                       {"connStatus":"Idle","rosenpassStage":"failed"}]}}
        """)
        val sample = NetworkSample.from(rp, true, 1)
        assertTrue(sample.rosenpass && sample.rosenpassStrict)
        assertEquals(4, sample.peers)
        assertEquals(1, sample.pqProtected)
        assertEquals(listOf(1, 1, 1), listOf(sample.rpInstalled, sample.rpFailed, sample.rpExpired))
        assertFalse(HealthReport("0.7.0", 35, null, listOf(sample)).json().contains("123456789"))
        val forced = rp.copy(fullStatus = rp.fullStatus.copy(
            localPeerState = rp.fullStatus.localPeerState.copy(mlkemEnabled = true)))
        for (inactive in listOf(forced, rp.copy(status = "Idle"))) {
            val current = NetworkSample.from(inactive, true, 2)
            assertFalse(current.rosenpass)
            assertEquals(0, current.rpInstalled + current.rpFailed + current.rpExpired)
        }
    }

    @Test fun rotationKeepsPreviousEvidenceSeparateFromCurrentConfirmation() {
        val installed = NbPeer(connStatus = "Connected", rosenpassStage = "installed",
            rosenpassInstalledMs = 2000, rosenpassConfirmedMs = 1999)
        assertTrue(installed.rosenpassRotating)
        assertTrue(installed.copy(rosenpassConfirmedMs = 2000).rosenpassRotating)
        assertFalse(installed.copy(rosenpassConfirmedMs = 2001).rosenpassRotating)
        assertFalse(installed.copy(rosenpassConfirmedMs = 0).rosenpassRotating)
        assertFalse(installed.copy(connStatus = "Idle").rosenpassRotating)
        assertFalse(installed.pqConfirmed(PqMechanism.ROSENPASS))
        assertFalse(installed.copy(rosenpassEnabled = true).pqConfirmed(PqMechanism.MLKEM))
        val current = status.copy(fullStatus = status.fullStatus.copy(
            localPeerState = NbLocalPeer(rosenpassEnabled = true),
            peers = listOf(installed, installed.copy(rosenpassConfirmedMs = 0),
                installed.copy(rosenpassStage = "expired"), installed.copy(rosenpassStage = "failed"))))
        val sample = NetworkSample.from(current, true, 1)
        assertEquals(0, sample.pqProtected)
        assertEquals(listOf(1, 1, 1, 1), listOf(sample.rpRotating, sample.rpInstalled,
            sample.rpExpired, sample.rpFailed))
        assertEquals(0, NetworkSample.from(current.copy(status = "Idle"), false, 2).rpRotating)
    }

    @Test fun journalRecordsChangesWithoutIdentifiersOrDuplicatePolls() {
        val log = NetworkJournal()
        val sample = NetworkSample.from(status, true, 12)
        assertEquals(1, sample.pqProtected)
        assertEquals(true, sample.mlKemEnabled)
        assertTrue(sample.mlKemStrict)
        log.record("private-profile", "private-owner", sample)
        log.record("private-profile", "private-owner", sample.copy(time = 13))
        val entries = log.record("private-profile", "private-owner", sample.copy(time = 14, pqProtected = 2))
        assertEquals(listOf(14L, 12L), entries.map { it.time })
        val report = HealthReport("0.7.0", 35, null, entries)
        assertFalse(report.json().contains("private"))
        assertFalse(report.json().contains("secret.example"))
        assertEquals(report, AppJson.decodeFromString<HealthReport>(report.json()))
    }

    @Test fun journalLimitsAndResetsAcrossAccountsAndProfiles() {
        val log = NetworkJournal()
        val sample = NetworkSample.from(status, true, 0)
        repeat(72) { log.record("a", "one", sample.copy(time = it.toLong(), peers = it)) }
        assertEquals(60, log.record("a", null, sample).size)
        assertEquals(1, log.record("a", "two", sample.copy(peers = 5)).size)
        assertEquals(1, log.record("b", "two", sample).size)
    }

    @Test fun guardReportsOnlyWireGuardAdmissionForConnectedPeers() {
        assertFalse(AppJson.decodeFromString<NbConfig>("{}").rosenpassGuard)
        assertFalse(AppJson.decodeFromString<NbLocalPeer>("{}").rosenpassGuard)
        assertFalse(AppJson.decodeFromString<NbPeer>("{}").rosenpassReady)
        val config = AppJson.decodeFromString<NbConfig>("""{"rosenpassEnabled":true,"rosenpassGuard":true}""")
        assertTrue(config.pqSelection.rosenpassGuard)
        assertFalse(config.copy(rosenpassPermissive = true).pqSelection.rosenpassGuard)
        assertFalse(config.copy(pqMlkemEnabled = true).pqSelection.rosenpassGuard)
        val live = AppJson.decodeFromString<NbStatus>("""{
            "status":"Connected","fullStatus":{
              "localPeerState":{"rosenpassEnabled":true,"rosenpassGuard":true},
              "peers":[{"connStatus":"Connected","rosenpassReady":true},
                       {"connStatus":"Connected"},{"connStatus":"Idle","rosenpassReady":true}]}}
        """)
        val sample = NetworkSample.from(live, true, 1)
        assertEquals(1, sample.rpAdmitted)
        assertEquals(2, sample.peers)
        assertEquals(0, sample.pqProtected)
        assertNull(NetworkSample.from(live.copy(status = "Idle"), false, 1).rpAdmitted)
        val local = live.fullStatus.localPeerState
        for (inactive in listOf(local.copy(rosenpassGuard = false), local.copy(mlkemEnabled = true),
            local.copy(rosenpassPermissive = true))) {
            val changed = live.copy(fullStatus = live.fullStatus.copy(localPeerState = inactive))
            assertNull(NetworkSample.from(changed, true, 2).rpAdmitted)
        }
    }
}
