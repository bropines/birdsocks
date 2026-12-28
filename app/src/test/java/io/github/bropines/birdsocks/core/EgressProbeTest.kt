package io.github.bropines.birdsocks.core

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class EgressProbeTest {
    @Test fun disabledProbeDoesNotOpenAnyConnection() = kotlinx.coroutines.runBlocking {
        val context = RuntimeEnvironment.getApplication()
        assertTrue(GlobalSettings.isExitCardProbeEnabled(context))
        GlobalSettings.setExitCardProbeEnabled(context, false)
        assertNull(EgressProbe.internetThroughProxy(context))
    }

    @Test fun invalidStoredEndpointDoesNotConnectToFallbackWithRetainedCredentials() = kotlinx.coroutines.runBlocking {
        val context = RuntimeEnvironment.getApplication()
        GlobalSettings.setSocksAddress(context, "192.0.2.1:1234")
        GlobalSettings.setSocksUser(context, "test-user")
        GlobalSettings.setSocksPass(context, "test-password")
        assertEquals(GlobalSettings.DEFAULT_SOCKS_ADDRESS, GlobalSettings.getSocksAddress(context))
        assertNull(GlobalSettings.getSocksDialEndpoint(context))
        assertNull(EgressProbe.internetThroughProxy(context))
    }
}
