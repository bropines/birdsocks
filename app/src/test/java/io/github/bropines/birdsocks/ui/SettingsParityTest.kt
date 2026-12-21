package io.github.bropines.birdsocks.ui

import io.github.bropines.birdsocks.core.ControlProxyDraft
import io.github.bropines.birdsocks.ui.settings.PendingBackupPassword
import io.github.bropines.birdsocks.ui.settings.localBackupFiles
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class SettingsParityTest {
    private val saved = ControlProxyDraft("socks5", "proxy.example.org", "", "alice", " p@ss ")

    @Test
    fun onlyACompleteSavedProxyCanBeActivated() {
        assertTrue(saved.canActivate(saved))
        assertFalse(saved.copy(type = "http").canActivate(saved))
        assertFalse(saved.copy(password = "••••••••").canActivate(saved))
        assertFalse(saved.copy(user = " ").valid)
        assertFalse(saved.copy(type = "unknown").valid)
        assertFalse(saved.toString().contains(saved.password))
        assertEquals(saved.password, saved.copy(host = "localhost").password)
        for (port in listOf("", "1", "65535")) assertTrue(saved.copy(port = port).valid)
        for (port in listOf("0", "65536", "-1", "+1", "foo")) assertFalse(saved.copy(port = port).valid)
    }

    @Test
    fun proxyHostIsNotAUrlOrAnEndpoint() {
        for (host in listOf("localhost", "proxy.example.org", "127.0.0.1", "::1", "[2001:db8::1]")) {
            assertTrue(host, saved.copy(host = host).valid)
        }
        for (host in listOf("", " ", "https://proxy", "localhost:3128", "[::1]:90", "alice@host", "a/b", "a?b", "a#b")) {
            val draft = saved.copy(host = host)
            assertFalse(host, draft.canActivate(draft))
        }
    }

    @Test
    fun onlyCurrentLanAddressCanBeShared() {
        assertTrue(canShareAddress(null, null))
        assertTrue(canShareAddress("192.168.1.7", "192.168.1.7"))
        assertFalse(canShareAddress("192.168.1.7", null))
        assertFalse(canShareAddress("192.168.1.7", "10.0.0.2"))
        assertFalse(canShareAddress("", ""))
    }

    @Test
    fun searchCanInspectASeparateTabForEachEngine() {
        fun tab(id: String, active: Int) = tunnelSearchTab(SettingsCatalog.byId(id)!!, active)
        assertEquals(0, tab("tun_proxy_listeners", 1))
        assertEquals(0, tab("tun_proxy_listeners", 2))
        assertEquals(2, tab("tun_root_lan", 0))
        assertEquals(1, tab("tun_engine", 2))
        assertEquals(1, tab("tun_address", 2))
        assertEquals(1, tab("tun_lockdown_auto", 2))
        assertEquals(2, tab("tun_ipv6", 2))
        assertEquals(1, tab("tun_ipv6", 0))
    }

    @Test
    fun hiddenSystemAppsAreStillInstalledAndSelectedOnesRemainVisible() {
        val system = AppItem("system", "OS", hiddenSystem = true)
        val ordinary = AppItem("client", "Client")
        val selected = setOf("system", "missing")
        val apps = withMissingApps(listOf(system, ordinary), selected)
        assertEquals(listOf("system", "client", "missing"), apps.map { it.packageName })
        assertTrue(apps.first().installed)
        assertFalse(apps.last().installed)
        assertFalse(system.visibleInPicker(false, emptySet()))
        assertTrue(system.visibleInPicker(false, selected))
        assertTrue(system.visibleInPicker(true, emptySet()))
        assertTrue(ordinary.visibleInPicker(false, emptySet()))
    }

    @Test
    fun backupPasswordIsTakenOnceAndWipedOnReplacementOrCancellation() {
        val hold = PendingBackupPassword()
        val previous = "previous".toCharArray()
        val current = "current".toCharArray()
        hold.hold(previous)
        hold.hold(current)
        assertArrayEquals(CharArray(previous.size), previous)
        assertSame(current, hold.take())
        assertNull(hold.take())
        hold.hold(current)
        hold.clearPassword()
        assertArrayEquals(CharArray(current.size), current)
        assertNull(hold.take())
    }

    @Test
    fun localRestoreDoesNotOfferUnrelatedFilesOrDirectories() {
        val root = Files.createTempDirectory("birdsocks-test").toFile()
        try {
            val directory = root.resolve("backups").apply { mkdir() }
            val valid = directory.resolve("birdsocks-settings-test.json").apply { createNewFile() }
            directory.resolve("birdsocks-full-test.backup").mkdir()
            directory.resolve("unrelated.json").createNewFile()
            directory.resolve("birdsocks-fake.txt").createNewFile()
            assertEquals(listOf(valid), localBackupFiles(directory))
        } finally {
            root.deleteRecursively()
        }
    }
}
