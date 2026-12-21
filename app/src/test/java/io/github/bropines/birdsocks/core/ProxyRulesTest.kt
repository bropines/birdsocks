package io.github.bropines.birdsocks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyRulesTest {
    private val primary = 1080

    @Test fun noAdditionalListenersByDefault() {
        assertEquals("", ProxyRules().toEnvironment(primary))
        assertEquals("", ProxyRules(httpPort = "0").toEnvironment(primary))
    }

    @Test fun multilineEditorCompilesToTheDaemonFormat() {
        val rules = ProxyRules(
            " 8080 ",
            " 01081 : Direct \r\n1082:NETBIRD,65535:auto",
            " EXAMPLE.Org. : netbird\npublic.example.org:auto\nbücher.example:direct",
        )
        assertNull(rules.check(primary).error)
        assertEquals(
            "NB_BIRDSOCKS_HTTP_PORT=8080\nNB_BIRDSOCKS_EXTRA_SOCKS=1081:direct,1082:netbird,65535:auto\n" +
                "NB_BIRDSOCKS_DOMAIN_RULES=example.org:netbird,public.example.org:auto,xn--bcher-kva.example:direct",
            rules.toEnvironment(primary),
        )
        assertTrue(rules.usesPort(1081))
        assertTrue(rules.usesPort(8080))
        assertFalse(rules.usesPort(primary))
    }

    @Test fun portsCannotCollideEvenAfterNormalization() {
        for (rules in listOf(
            ProxyRules(httpPort = "1080"),
            ProxyRules(extraSocks = "1080:netbird"),
            ProxyRules("8080", "08080:auto"),
        )) {
            assertEquals(ProxyRules.Error.PORT_CONFLICT, rules.check(primary).error)
            assertEquals("NB_BIRDSOCKS_DOMAIN_RULES=example.org:netbird", rules.copy(domains = "example.org:netbird").toEnvironment(primary))
        }
        assertEquals(ProxyRules.Error.SOCKS, ProxyRules(extraSocks = "1081:direct,01081:auto").check(primary).error)
    }

    @Test fun unsupportedPortsAndModes() {
        for (port in listOf("1023", "-1", "65536", "1.5", "+1234", "8080\nNB_BIRDSOCKS_KILL_SWITCH=false")) {
            assertEquals(port, ProxyRules.Error.HTTP, ProxyRules(httpPort = port).check(primary).error)
            assertEquals(port, ProxyRules.Error.SOCKS, ProxyRules(extraSocks = "$port:auto").check(primary).error)
        }
        for (entry in listOf("1081", "1081:vpn", "1081:auto:direct", "1081:direct\nEVIL=1")) {
            assertEquals("", ProxyRules(extraSocks = entry).toEnvironment(primary))
        }
        val eight = (1..8).joinToString(",") { (primary + it).toString() + ":netbird" }
        assertNull(ProxyRules(extraSocks = eight).check(primary).error)
        assertEquals(ProxyRules.Error.SOCKS, ProxyRules(extraSocks = "$eight,1089:direct").check(primary).error)
    }

    @Test fun rejectAmbiguousOrMalformedDomainRules() {
        for (text in listOf(
            "example.org:direct,EXAMPLE.ORG.:netbird", "127.0.0.1:auto", "a..b:auto",
            "https://example.org:direct", "*.org:netbird", "a:unknown", "a:direct\nKEY=value",
            "a".repeat(64) + ".org:netbird", (1..257).joinToString(",") { "domain$it.org:auto" },
        )) {
            val rules = ProxyRules(domains = text)
            assertEquals(text, ProxyRules.Error.DOMAIN, rules.check(primary).error)
            assertEquals("", rules.toEnvironment(primary))
        }
    }

    @Test fun backupRoundTripIncludesPortsAndDomains() {
        val prefs = mapOf(
            ProxyRules.HTTP_PORT to "8080",
            ProxyRules.EXTRA_SOCKS to "1081:netbird",
            ProxyRules.DOMAIN_RULES to "example.org:direct",
        )
        val scopes = setOf(BackupFormat.Scope.SETTING)
        assertEquals(prefs, BackupFormat.importPrefs(BackupFormat.exportPrefs(prefs, scopes), scopes).values)
    }
}
