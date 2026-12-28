package io.github.bropines.birdsocks.core

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetAddrTest {
    @Test fun localSocksDialUsesOnlyNumericLoopback() {
        for ((input, expected) in listOf(
            "127.0.0.0:1" to listOf(127, 0, 0, 0),
            "127.255.255.255:65535" to listOf(127, 255, 255, 255),
            "localhost:1080" to listOf(127, 0, 0, 1),
            "LOCALHOST:1080" to listOf(127, 0, 0, 1),
            "0.0.0.0:1080" to listOf(127, 0, 0, 1),
            "[::1]:1080" to List(15) { 0 } + 1,
            "[::]:1080" to List(15) { 0 } + 1,
        )) {
            val endpoint = requireNotNull(NetAddr.localSocksEndpoint(input)) { input }
            assertTrue(input, endpoint.address.isLoopbackAddress)
            assertEquals(input, expected, endpoint.address.address.map { it.toInt() and 0xff })
            assertEquals(input, input.substringAfterLast(':').toInt(), endpoint.port)
        }
    }

    @Test fun localSocksDialRejectsNonLocalAndMalformedEndpoints() {
        for (endpoint in listOf(
            "", ":1080", "127.0.0.1", "127.0.0.1:0", "127.0.0.1:65536", "127.0.0.1:-1", "127.0.0.1:+1080",
            "126.255.255.255:1080", "128.0.0.0:1080", "127.0.0.256:1080", "127.1:1080", "127.0.0.01:1080",
            "127.0.0.1.example:1080", "localhost.example:1080", "localhost.:1080", "[localhost]:1080",
            "[::2]:1080", "::1:1080", "[::ffff:127.0.0.1]:1080", "[::1%lo]:1080", "[::1:1080",
        )) assertNull(endpoint, NetAddr.localSocksEndpoint(endpoint))
    }

    @Test fun editorOnlyAcceptsDialableLoopbackIpv4() {
        assertTrue(GlobalSettings.isLoopbackAddress("127.2.3.4:65535"))
        for (address in listOf("127.0.0.01:1080", "127.0.0.+1:1080", "127.0.0.1:+1", "127.0.0.1:000001",
            "0.0.0.0:1080", "localhost:1080", "[::1]:1080", "127.0.0.1.example:1080")) {
            assertFalse(address, GlobalSettings.isLoopbackAddress(address))
        }
    }

    @Test fun restoreSkipsUnsafeEndpointsButPreservesOtherProxySettings() {
        val json = buildJsonObject {
            put("socks_address", "192.0.2.10:1234")
            put("socks_port", 65536)
            put("socks_user", "test-user")
            put("cp_host", "proxy.example")
            put("dns_upstream", "192.0.2.53:53")
        }
        for (scopes in listOf(setOf(BackupFormat.Scope.SETTING), BackupFormat.Scope.entries.toSet())) {
            val result = BackupFormat.importPrefs(json, scopes)
            assertEquals(listOf("socks_address", "socks_port"), result.skipped)
            val expected = mutableMapOf("cp_host" to "proxy.example", "dns_upstream" to "192.0.2.53:53")
            if (BackupFormat.Scope.SECRET in scopes) expected["socks_user"] = "test-user"
            assertEquals(expected, result.values)
        }
    }

    @Test fun restoreRemovesOnlyExactSocksListenerAssignmentsFromExtraEnvironment() {
        val expected = "NB_FORCE_RELAY=true\n# NB_SOCKS5_LISTENER_ADDRESS=0.0.0.0\nNB_SOCKS5_LISTENER_ADDRESS_OTHER=test\n"
        val json = buildJsonObject {
            put("extra_env", " NB_SOCKS5_LISTENER_PORT=1080\n NB_SOCKS5_LISTENER_ADDRESS=192.0.2.10\r\n$expected\u2003NB_SOCKS5_LISTENER_ADDRESS=::\n")
            put("socks_lan", true)
        }
        for (scopes in listOf(setOf(BackupFormat.Scope.SETTING), BackupFormat.Scope.entries.toSet())) {
            val imported = BackupFormat.importPrefs(json, scopes)
            assertEquals(mapOf("extra_env" to expected, "socks_lan" to true), imported.values)
        }
    }

    @Test fun restoreKeepsLocalEndpointsAndDoesNotTurnWildcardIntoLanConsent() {
        for ((saved, expected) in listOf(
            "127.22.23.24:1080" to "127.22.23.24:1080",
            "localhost:1080" to "127.0.0.1:1080",
            "[::1]:1080" to "[::1]:1080",
            "[::]:1080" to "[::1]:1080",
            "0.0.0.0:1080" to "127.0.0.1:1080",
        )) {
            val imported = BackupFormat.importPrefs(buildJsonObject {
                put("socks_address", saved)
                put("socks_port", 1234)
            }, setOf(BackupFormat.Scope.SETTING))
            assertTrue(imported.skipped.isEmpty())
            assertEquals(mapOf("socks_address" to expected, "socks_port" to 1234), imported.values)
        }
    }
}
