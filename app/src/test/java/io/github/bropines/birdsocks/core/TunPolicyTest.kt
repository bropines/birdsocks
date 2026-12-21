package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbDnsNameserver
import io.github.bropines.birdsocks.models.NbDnsTable
import io.github.bropines.birdsocks.models.NbDnsZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TunPolicyTest {
    private val policy = TunPolicy(true, setOf("self", "removed"), setOf("bypass"), false, emptyList())

    @Test
    fun rebuildsForModeListsLockdownAndDomains() {
        assertNotEquals(policy, policy.copy(includeOnly = false))
        assertNotEquals(policy, policy.copy(included = setOf("new")))
        assertNotEquals(policy, policy.copy(excluded = emptySet()))
        assertNotEquals(policy, policy.copy(lockdownDefault = true))
        assertNotEquals(policy, policy.copy(searchDomains = listOf("new.example")))
        assertEquals(policy, policy.copy(included = setOf("removed", "self")))
    }

    @Test
    fun noInstalledAppFallsBackToExclusionsIncludingDaemon() {
        for (p in listOf(policy, policy.copy(included = emptySet()), policy.copy(includeOnly = false))) {
            val excluded = mutableSetOf<String>()
            p.applyApps(setOf("self"), allow = {
                assertEquals("removed", it)
                false
            }, exclude = { excluded.add(it) })
            assertEquals(setOf("self", "bypass"), excluded)
        }
    }

    @Test
    fun oneOrMoreSuccessfulAddsNeverMixAllowAndDeny() {
        val installed = mutableSetOf<String>()
        val withApps = policy.copy(included = setOf("first", "self", "removed", "second"))
        withApps.applyApps(setOf("self"), allow = {
            it != "removed" && installed.add(it)
        }, exclude = { error("must not mix allow and deny") })
        assertEquals(setOf("first", "second"), installed)
    }

    @Test
    fun backupsKeepTheVpnPolicyWithoutRuntimeExitState() {
        val settings = mapOf(
            "tun_engine" to "root",
            "tun_vpn_engine" to "socks",
            "tun_app_mode" to "include",
            "tun_included_apps" to "one,two",
            "tun_excluded_apps" to "bypass",
            "tun_lockdown_auto" to false,
        )
        for (scopes in listOf(setOf(BackupFormat.Scope.SETTING), BackupFormat.Scope.entries.toSet())) {
            val exported = BackupFormat.exportPrefs(settings + ("exit_guard_watch_local" to "paused"), scopes)
            assertEquals(settings, BackupFormat.importPrefs(exported, scopes).values)
        }
    }

    @Test
    fun searchDomainsFollowZoneAndResolverOrder() {
        val table = NbDnsTable(
            zones = listOf(NbDnsZone("example.", search = true), NbDnsZone("private"), NbDnsZone(".", search = true)),
            nameservers = listOf(NbDnsNameserver(domains = listOf("example", "lab.example."), search = true)),
        )
        assertEquals(listOf("example", "lab.example"), table.searchDomains())
    }
}
