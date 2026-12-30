package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbFullStatus
import io.github.bropines.birdsocks.models.NbNsGroup
import io.github.bropines.birdsocks.models.NbStatus
import io.github.bropines.birdsocks.ui.settings.missingExitDns
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountAndDnsTest {
    @Test fun loginReloadsAccountEvenWhenProfileNameIsUnchanged() = runBlocking {
        val profile = NetbirdState.profileFlow
        val daemon = NetbirdState.daemonFlow
        val oldProfile = profile.value
        val oldDaemon = daemon.value
        try {
            profile.value = "default"
            daemon.value = NetbirdState.Daemon.Running
            val names = mutableListOf<String?>()
            withTimeout(3000) {
                NetbirdState.accountChanges.take(2).collect {
                    names.add(it)
                    if (names.size == 1) NetbirdState.accountChanged()
                }
            }
            assertEquals(listOf("default", "default"), names)
        } finally {
            daemon.value = oldDaemon
            profile.value = oldProfile
        }
    }

    @Test fun dnsWarningRequiresLiveStatusAndAccountsForSplitDns() {
        val global = NbNsGroup(servers = listOf("100.64.0.5:53"), enabled = true)
        val split = global.copy(domains = listOf("internal.example"))
        fun connected(vararg groups: NbNsGroup) =
            NbStatus("Connected", NbFullStatus(dnsServers = groups.toList()))
        assertFalse(null.missingExitDns())
        assertFalse(NbStatus("Connecting").missingExitDns())
        assertTrue(connected().missingExitDns())
        assertTrue(connected(split, global.copy(enabled = false)).missingExitDns())
        assertTrue(connected(global.copy(servers = listOf(" "))).missingExitDns())
        assertFalse(connected(split, global).missingExitDns())
        assertFalse(connected(global.copy(domains = listOf("."))).missingExitDns())
    }
}
