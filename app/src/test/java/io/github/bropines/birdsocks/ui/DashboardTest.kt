package io.github.bropines.birdsocks.ui

import io.github.bropines.birdsocks.core.NetbirdState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class DashboardTest {
    @Test fun widgetShowsIdleAndOfflineWhilePreservingLoginPrompt() {
        val running = NetbirdState.Daemon.Running
        assertEquals(WidgetStatus.IDLE, widgetStatus(running, "Idle"))
        assertEquals(WidgetStatus.OFFLINE, widgetStatus(running, "Connected", false))
        assertEquals(WidgetStatus.NEEDS_LOGIN, widgetStatus(running, "LoginFailed", false))
    }

    @Test fun lookupsRunTogetherAndKeepPartialFailureInFamilyOrder() = runBlocking {
        val v6 = CompletableDeferred<Unit>()
        val answers = withTimeout(3_000) {
            queryFamilies { type ->
                when (type) {
                    1 -> { v6.await(); "192.0.2.1 / 8ms" }
                    28 -> { v6.complete(Unit); "SERVFAIL / 3ms" }
                    else -> error("unexpected question")
                }
            }
        }
        assertEquals(listOf("A" to "192.0.2.1 / 8ms", "AAAA" to "SERVFAIL / 3ms"), answers)
    }

    @Test fun localReadinessUsesValidTcpPortsOnly() {
        assertTrue(canProbeLocalPort(443, "EXPOSE_HTTPS"))
        assertFalse(canProbeLocalPort(53, "EXPOSE_UDP"))
        assertFalse(canProbeLocalPort(null, "EXPOSE_TCP"))
        assertFalse(canProbeLocalPort(65536, "EXPOSE_TCP"))
        assertFalse(canProbeLocalPort(0, "EXPOSE_HTTP"))
    }
}
