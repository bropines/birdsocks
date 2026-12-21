package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.*
import org.junit.Assert.*
import org.junit.Test

class NetworkInspectorTest {
    @Test fun exitStatusHasNoDestinationOrPeerIdentifier() {
        val response = AppJson.decodeFromString<ExitCheck>("""{"Status":"ok","Millis":18}""")
        assertEquals(ExitCheck("ok", 18), response)
        assertEquals(ExitCheck("no_exit"), AppJson.decodeFromString<ExitCheck>("""{"Status":"no_exit","Millis":0}"""))
    }

    @Test fun anonymousExportDropsIdentifiers() {
        val secret = "sensitive.example"
        val status = NbStatus(fullStatus = NbFullStatus(
            peers = listOf(NbPeer(fqdn = secret, pubKey = secret, connStatus = "Connected"), NbPeer()),
            managementState = NbServerState(url = secret, connected = true),
            dnsServers = listOf(NbNsGroup(error = secret), NbNsGroup())
        ))
        val sample = NetworkSample.from(status, true, 10)
        assertEquals(NetworkSample(10, true, true, false, 1, 1), sample)
        val report = HealthReport("0.7.0", 29, null, listOf(sample))
        assertFalse(report.json().contains(secret))
        assertEquals(report, AppJson.decodeFromString<HealthReport>(report.json()))
    }

    @Test fun flowOwnersUseOriginalEndpoints() {
        assertEquals("192.0.2.1", NetworkInspector.endpoint("192.0.2.1:42").address.hostAddress)
        val v6 = NetworkInspector.endpoint("[::1]:65535")
        assertTrue(v6.address.isLoopbackAddress)
        assertEquals(65535, v6.port)
    }

    @Test fun hopsIgnoreBannerAndMissingReplies() {
        val banner = "PING 192.0.2.10 (192.0.2.10) 56(84) bytes of data.\n"
        assertNull(NetworkInspector.hop(banner + "100% packet loss"))
        assertEquals("192.0.2.1", NetworkInspector.hop(banner + "From 192.0.2.1 icmp_seq=1 Time to live exceeded"))
        assertEquals("192.0.2.10", NetworkInspector.hop(banner + "64 bytes from 192.0.2.10: icmp_seq=1"))
    }

    @Test fun routeReportUsesDaemonKeys() {
        val r = AppJson.decodeFromString<RouteReport>(
            """{"Code":"RCodeSuccess","IP":"192.0.2.1","Peer":"","Prefix":"","Source":"NetBird","Cached":true,"Path":"blocked","Micros":900}"""
        )
        assertTrue(r.Cached)
        assertEquals("blocked", r.Path)
    }
}
