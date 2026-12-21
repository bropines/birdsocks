package io.github.bropines.birdsocks.ui

import io.github.bropines.birdsocks.core.GlobalSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunnelPreferencesTest {
    @Test
    fun rootEditorAlwaysUsesExclusions() {
        assertFalse(useAppAllowlist(root = true, GlobalSettings.TUN_APP_INCLUDE))
        assertFalse(useAppAllowlist(root = true, GlobalSettings.TUN_APP_EXCLUDE))
        assertFalse(useAppAllowlist(root = false, GlobalSettings.TUN_APP_EXCLUDE))
        assertTrue(useAppAllowlist(root = false, GlobalSettings.TUN_APP_INCLUDE))
    }

    @Test
    fun vpnTabRemembersEngineIndependentlyWhileRootIsSelected() {
        val root = GlobalSettings.TUN_ENGINE_ROOT
        val socks = GlobalSettings.TUN_ENGINE_SOCKS
        val native = GlobalSettings.TUN_ENGINE_NATIVE
        assertEquals(socks, vpnTabEngine(root, socks))
        assertEquals(native, vpnTabEngine(root, ""))
        assertEquals(native, vpnTabEngine(root, root))
        assertEquals(socks, vpnTabEngine(socks, native))
        assertEquals(native, vpnTabEngine(native, socks))
    }
}
