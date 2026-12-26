package io.github.bropines.birdsocks.core

import org.junit.Assert.*
import org.junit.Test

class MainSurfacesTest {
    private val startup = Exposure.Startup(
        socksAddress = "0.0.0.0:48125", socksAuth = false, inbound = true,
        dnsAddress = "127.0.0.17:48153", upstream = "", noFallback = false, keepOrder = false,
    )

    @Test fun stoppingTheDaemonLeavesOnlyIndependentSurfaces() {
        val stopped = Exposure.surfaces(null, automation = true, publishedUrl = null)
        assertEquals(listOf("automation"), stopped.filter { it.active }.map { it.id })
        assertTrue(Exposure.surfaces(null, false, null).none { it.active })
    }

    @Test fun exposureReflectsTheRunningOptionsAndLivePublishStream() {
        val url = "https://example.test"
        val live = Exposure.surfaces(startup, false, url).associateBy { it.id }
        assertEquals(url, live.getValue("publish").detail)
        assertEquals(startup.dnsAddress, live.getValue("dns_local").detail)
        assertTrue(live.getValue("inbound").active)
        val lan = live.getValue("socks_lan")
        assertTrue(lan.active)
        assertFalse(lan.authenticated)
        assertEquals("proxies", lan.settingsSection)
        assertEquals("127.0.0.1:48125", live.getValue("socks_local").detail)
        val restarted = startup.copy(socksAddress = "127.0.0.5:1080", socksAuth = true, inbound = false, dnsAddress = "")
        val next = Exposure.surfaces(restarted, false, null)
        assertEquals(listOf("socks_local"), next.filter { it.active }.map { it.id })
        assertTrue(next.single { it.active }.authenticated)
    }

    @Test fun settingsBackupIncludesEachIndependentSpacerAndWidgetScale() {
        val scopes = setOf(BackupFormat.Scope.SETTING)
        val settings = buildMap<String, Any> {
            put("widget_scale_pct", 110)
            put("ui_scale", "100")
            put("main_block_gap", 0)
            put(Gestures.KEY_STATUS_HOLD, "none")
            put(Gestures.KEY_PREDICTIVE_BACK, false)
            MainItem.entries.filter { it.isSpacer }.forEachIndexed { index, item ->
                put(GlobalSettings.spacerHeightKey(item.id), 8 + index)
            }
        }
        assertEquals(8, settings.keys.count { it.startsWith("main_spacer_height") })
        val exported = BackupFormat.exportPrefs(settings + ("main_spacer_height_invalid" to 64), scopes)
        assertEquals(settings, BackupFormat.importPrefs(exported, scopes).values)
    }
}
