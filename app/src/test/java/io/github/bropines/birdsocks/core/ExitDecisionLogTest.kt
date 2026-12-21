package io.github.bropines.birdsocks.core

import android.app.Application
import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ExitDecisionLogTest {
    @Test fun boundedPrivatePerAccountHistorySupportsLiveClearing() {
        val context = RuntimeEnvironment.getApplication()
        val account = "private-account-token"
        val other = "other-account-token"
        val events = ExitDecisionLog.history(context, account)
        val independent = ExitDecisionLog.history(context, other)
        repeat(75) { ExitDecisionLog.record(context, account, ExitDecisionReason.SELECTED) }
        ExitDecisionLog.record(context, account, ExitDecisionReason.FAILOVER)
        ExitDecisionLog.record(context, other, ExitDecisionReason.FAILED)
        ExitDecisionLog.record(context, other, ExitDecisionReason.FAILED)
        assertEquals(50, events.value.size)
        assertEquals(ExitDecisionReason.FAILOVER, events.value.first().reason)
        assertEquals(1, independent.value.size)
        val stored = context.getSharedPreferences("exit_decisions", Context.MODE_PRIVATE).all
        assertEquals(2, stored.size)
        assertFalse(stored.toString().contains(account))
        assertFalse(stored.toString().contains(other))
        assertTrue(GlobalSettings.snapshot(context).isEmpty())
        ExitDecisionLog.clear(context, account)
        assertTrue(events.value.isEmpty())
        assertEquals(ExitDecisionReason.FAILED, independent.value.single().reason)
        ExitDecisionLog.clear(context, other)
        assertTrue(context.getSharedPreferences("exit_decisions", Context.MODE_PRIVATE).all.isEmpty())
    }
}
