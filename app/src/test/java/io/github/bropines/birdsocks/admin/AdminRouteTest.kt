package io.github.bropines.birdsocks.admin

import android.app.Application
import android.content.Context
import io.github.bropines.birdsocks.admin.api.ProxyRoute
import io.github.bropines.birdsocks.core.GlobalSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class AdminRouteTest {
    @Test fun onlyDirectModeSelectsDirectEvenWhenTheProxyIsIncomplete() {
        val app = RuntimeEnvironment.getApplication()
        assertEquals(ProxyRoute.Direct, AdminSession.controlRoute(app))
        GlobalSettings.setControlMode(app, GlobalSettings.CONTROL_PROXY)
        val rejected = ProxyRoute.Unusable(ProxyRoute.Reason.BAD_URL)
        assertEquals(rejected, AdminSession.controlRoute(app))
        GlobalSettings.setControlProxyHost(app, "proxy.lan/path")
        assertEquals(rejected, AdminSession.controlRoute(app))
        GlobalSettings.setControlProxyHost(app, "proxy.lan")
        assertEquals(ProxyRoute.Socks("proxy.lan", 1080), AdminSession.controlRoute(app))
        app.getSharedPreferences("global_settings", Context.MODE_PRIVATE).edit().putInt("cp_host", 42).commit()
        assertEquals(rejected, AdminSession.controlRoute(app))
        GlobalSettings.setControlMode(app, "unknown")
        assertEquals(rejected, AdminSession.controlRoute(app))
        GlobalSettings.setControlMode(app, GlobalSettings.CONTROL_DIRECT)
        assertEquals(ProxyRoute.Direct, AdminSession.controlRoute(app))
    }
}
