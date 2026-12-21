package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExitWatchTest {
    private val route = NbNetwork(id = "office", range = "0.0.0.0/0, ::/0", selected = true)
    private val peer = NbPeer(pubKey = "gateway", connStatus = "Connected", networks = listOf("0.0.0.0/0"))
    private val watch = ExitWatch.reconcile(null, listOf(route), listOf(peer))!!

    @Test
    fun restoresTheSamePeerAfterTheRouteWasRemoved() {
        val offline = peer.copy(connStatus = "Connecting", networks = emptyList())
        val outage = ExitWatch.reconcile(watch, listOf(route), listOf(offline))!!
        assertEquals(setOf("gateway"), outage.peers)
        assertFalse(outage.online(listOf(offline)))

        val stored = AppJson.encodeToString(ExitWatch.serializer(), outage.copy(paused = true))
        val paused = AppJson.decodeFromString<ExitWatch>(stored)
        val returned = peer.copy(networks = emptyList())
        val pending = ExitWatch.reconcile(paused, listOf(route.copy(selected = false)), listOf(returned))!!
        assertTrue(pending.paused)
        assertTrue(pending.online(listOf(returned)))
        assertFalse(pending.online(listOf(peer.copy(pubKey = "different"))))
        assertEquals(paused, ExitWatch.reconcile(pending, listOf(route.copy(selected = false)), listOf(returned)))
    }

    @Test
    fun deletedOrManuallyChangedNetworkSupersedesPause() {
        val paused = watch.copy(paused = true)
        assertNull(ExitWatch.reconcile(paused, emptyList(), listOf(peer)))
        assertNull(ExitWatch.reconcile(paused, listOf(route.copy(range = "10.0.0.0/8")), listOf(peer)))
        val switched = ExitWatch.reconcile(
            paused, listOf(route.copy(selected = false), route.copy(id = "other")), emptyList()
        )!!
        assertFalse(switched.paused)
        assertEquals("other", switched.id)
        assertTrue(switched.peers.isEmpty())
        assertFalse(ExitWatch.reconcile(paused, listOf(route), emptyList())!!.paused)
    }

    @Test
    fun failedRestoreCanRetryWithoutAnotherRouteAnnouncement() = runBlocking {
        var saved = watch.copy(paused = true)
        val returned = listOf(peer.copy(networks = emptyList()))
        val attempt = runCatching { saved = saved.restoreIfOnline(returned) { error("daemon unavailable") } }
        assertTrue(attempt.isFailure)
        assertTrue(saved.paused)
        saved = saved.restoreIfOnline(returned) { assertEquals(route.id, it) }
        assertFalse(saved.paused)
    }

    @Test
    fun manualDeselectDoesNotCreateAnAutomaticRestore() {
        assertNull(ExitWatch.reconcile(watch, listOf(route.copy(selected = false)), listOf(peer)))
    }
}
