package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer
import org.junit.Assert.*
import org.junit.Test

class ExitFailoverTest {
    private val rule = NetworkProfile("office", exits = listOf("west", "east", "south"))
    private val west = NbNetwork(id = "west", range = "0.0.0.0/0", routingPeers = listOf("W"))
    private val east = west.copy(id = "east", routingPeers = listOf("E"))
    private val south = west.copy(id = "south", routingPeers = listOf("S"))
    private val routes = listOf(west, east, south)
    private val selector = ExitFailover()
    private fun peer(id: String, state: String = "Connected", latency: String? = null) =
        NbPeer(pubKey = id, connStatus = state, latency = latency)
    private fun observe(
        now: Long, peers: List<NbPeer>, selected: String = "west",
        rows: List<NbNetwork> = routes, lazy: Boolean = false, account: String = "account",
        profile: String = "profile", policy: NetworkProfile = rule, paused: Boolean = false,
        link: NetworkLink? = null, fresh: Boolean = false,
    ): ExitFailover.Plan {
        val installed = rows.map { it.copy(selected = !paused && it.id == selected) }
        val watched = if (selected.isEmpty()) null else ExitWatch(selected,
            installed.firstOrNull { it.id == selected }?.routingPeers.orEmpty().toSet(), paused)
        return selector.observe(account, profile, policy, watched, installed, peers, lazy, now, link, fresh)
    }

    @Test fun oldProfilesKeepTheirSettingAndRequireExplicitOptIn() {
        val legacy = NetworkProfiles.decode(
            """{"enabled":true,"pinned":"office","entries":[{"id":"office","exits":["west","east"]}]}"""
        )
        assertFalse(legacy.failover)
        assertEquals(listOf("west", "east"), legacy.match(null)?.exits)
        val enabled = legacy.copy(failover = true)
        val restored = AppJson.decodeFromString<NetworkProfiles>(AppJson.encodeToString(NetworkProfiles.serializer(), enabled))
        assertEquals(enabled, restored)
        assertTrue(restored.copy(enabled = false, pinned = null).failover)
    }

    @Test fun aBriefOutageResetsTheClockAndOrderBeatsDaemonOrder() {
        val backup = listOf(peer("S"), peer("E"))
        assertEquals(20_000L, observe(0, backup).checkAfterMs)
        assertNull(observe(19_999, backup + peer("W")).checkAfterMs)
        assertEquals(20_000L, observe(20_000, backup).checkAfterMs)
        assertNull(observe(39_999, backup).select)
        val plan = observe(40_000, backup, rows = routes.reversed())
        assertEquals("east", plan.select)
        assertEquals(ExitDecisionReason.FAILOVER, plan.reason)
    }

    @Test fun stableRecoveryIsBoundToOneCandidateAndItsRoutingPeers() {
        val peers = listOf(peer("S"), peer("E"))
        assertEquals(60_000L, observe(0, peers, "south").checkAfterMs)
        val better = peers + peer("W")
        assertEquals(60_000L, observe(50_000, better, "south").checkAfterMs)
        assertNull(observe(60_000, better, "south").select)
        val changed = listOf(west.copy(routingPeers = listOf("W2")), east, south)
        val newPeer = peers + peer("W2")
        assertEquals(60_000L, observe(61_000, newPeer, "south", changed).checkAfterMs)
        assertNull(observe(120_999, newPeer, "south", changed).select)
        val plan = observe(121_000, newPeer, "south", changed)
        assertEquals("west", plan.select)
        assertEquals(ExitDecisionReason.RESTORED, plan.reason)
    }

    @Test fun recoveryBlipAndPauseNeverSkipTheStabilityWindow() {
        val all = listOf(peer("W"), peer("E"))
        observe(0, all, "east")
        assertNull(observe(59_999, listOf(peer("E")), "east").checkAfterMs)
        assertEquals(60_000L, observe(60_000, all, "east").checkAfterMs)
        assertEquals(60_000L, observe(120_000, all, "east", paused = true).checkAfterMs)
        assertEquals("east", observe(180_000, all, "east", paused = true).select)
    }

    @Test fun accountProfileRuleAndDisconnectInvalidateAnOutage() {
        val peers = listOf(peer("E"))
        observe(0, peers)
        assertNull(observe(20_000, peers, account = "other").select)
        assertNull(observe(40_000, peers, account = "other", profile = "another").select)
        assertNull(observe(60_000, peers, account = "other", profile = "another", policy = rule.copy(id = "new")).select)
        selector.reset()
        assertNull(observe(80_000, peers, account = "other", profile = "another", policy = rule.copy(id = "new")).select)
    }

    @Test fun noUntrustedUnknownOrAmbiguousRouteMayBeUsed() {
        val rows = listOf(west, east, east.copy(routingPeers = listOf("E2")), south.copy(routingPeers = listOf("")),
            west.copy(id = "untrusted", routingPeers = listOf("other")))
        val peers = listOf(peer("other"), peer("E"), peer("E2"), peer(""))
        observe(0, peers, rows = rows)
        val missing = observe(20_000, peers, rows = rows)
        assertNull(missing.select)
        assertEquals(ExitDecisionReason.NO_BACKUP, missing.reason)
        assertNull(observe(21_000, peers, rows = rows).reason)
        assertEquals("east", observe(22_000, peers).select)
    }

    @Test fun lazyIdleIsNotAnOutageAndNotProofOfRecovery() {
        val idle = listOf(peer("W", "Idle"), peer("E"))
        assertNull(observe(0, idle, lazy = true).checkAfterMs)
        assertNull(observe(90_000, idle, lazy = true).select)
        assertNull(observe(120_000, idle, "east", lazy = true).checkAfterMs)
        assertNull(observe(200_000, idle, "east", lazy = true).select)
        assertEquals("east", observe(210_000, idle, selected = "", lazy = true).select)
    }

    @Test fun multiPeerExitOnlyFailsWhenAllAreDown() {
        val rows = listOf(west.copy(routingPeers = listOf("W", "W2")), east)
        assertNull(observe(0, listOf(peer("W2"), peer("E")), rows = rows).checkAfterMs)
        val down = listOf(peer("W2", "Connecting"), peer("E"))
        assertEquals(20_000L, observe(1_000, down, rows = rows).checkAfterMs)
        assertEquals("east", observe(21_000, down, rows = rows).select)
    }

    @Test fun fastestRespectsHysteresisAndStillRequiresStableImprovement() {
        val policy = rule.copy(fastest = true)
        val active = peer("W", latency = "0.030s")
        val small = listOf(active, peer("E", latency = "0.025s"))
        val large = listOf(active, peer("E", latency = "0.010s"))
        assertNull(observe(0, small, policy = policy).checkAfterMs)
        assertEquals(60_000L, observe(1_000, large, policy = policy).checkAfterMs)
        assertNull(observe(60_999, large, policy = policy).select)
        assertEquals("east", observe(61_000, large, policy = policy).select)
    }

    @Test fun withdrawnExitStillRequiresAnOutage() {
        val routes = listOf(east)
        assertNull(observe(0, listOf(peer("E")), rows = routes).select)
        assertEquals("east", observe(20_000, listOf(peer("E")), rows = routes).select)
    }

    @Test fun killSwitchAlwaysVetoesDirectAndFailoverNeverSilentlyGoesDirect() {
        for (auto in listOf(false, true)) for (reserve in listOf(false, true)) {
            assertFalse(mayGoDirect(killSwitch = true, failover = reserve, automatic = auto))
        }
        assertFalse(mayGoDirect(killSwitch = false, failover = true, automatic = true))
        assertTrue(mayGoDirect(killSwitch = false, failover = false, automatic = true))
    }

    @Test fun staleRouteReadCannotOverrideManualChoice() {
        val old = listOf(west.copy(selected = true), east)
        assertTrue(sameExitRoutes(old, old.reversed() + NbNetwork(id = "subnet", range = "10.0.0.0/8")))
        assertFalse(sameExitRoutes(old, null))
        assertFalse(sameExitRoutes(old, listOf(west, east.copy(selected = true))))
        assertFalse(sameExitRoutes(old, listOf(old.first(), east.copy(routingPeers = listOf("new")))))
    }

    @Test fun unknownTransportCanNeverSilentlyBecomeAny() {
        val unknown = NetworkProfiles.decode(
            """{"enabled":true,"entries":[{"id":"office","transport":"SATELLITE","exits":["west"]}]}"""
        )
        assertFalse(unknown.enabled)
        assertNull(unknown.match(NetworkLink(ProfileTransport.MOBILE)))
        assertNull(unknown.match(NetworkLink(ProfileTransport.WIFI, "Work")))
    }

    @Test fun manualPauseWaitsForThisExactExitUnlessANewProfileExcludesIt() {
        val paused = ExitWatch("east", setOf("E"), paused = true)
        val online = listOf(peer("W"))
        assertNull(observe(0, online, "east", paused = true).select)
        assertNull(observe(100_000, online, "east", paused = true).select)
        val missing = ExitWatch.forProfile(paused, listOf(west), online, rule, true)
        assertTrue(requireNotNull(missing).paused)
        val newRule = rule.copy(exits = listOf("west"))
        assertNull(ExitWatch.forProfile(paused, routes, online, newRule, true))
        assertEquals("west", observe(110_000, online, "", policy = newRule).select)
        val manual = ExitWatch.forProfile(paused, listOf(west.copy(selected = true)), online, rule, true)
        assertEquals(ExitWatch("west", setOf("W")), manual)
    }

    @Test fun savedSuccessfulSelectionSurvivesImmediateWithdrawal() {
        val watch = ExitWatch.selected("east", routes)
        assertEquals(setOf("E"), watch.peers)
        val persisted = AppJson.decodeFromString<ExitWatch>(AppJson.encodeToString(ExitWatch.serializer(), watch))
        val current = ExitWatch.forProfile(persisted, listOf(west), listOf(peer("W")), rule, true)
        assertEquals(ExitWatch("east", emptySet()), current)
        assertEquals(20_000L, selector.observe("account", "profile", rule, current, listOf(west),
            listOf(peer("W")), false, 1_000).checkAfterMs)
    }

    @Test fun aRefreshAtNineteenSecondsKeepsTheOriginalGraceForClassicAndProtectedPolicies() {
        for (failover in listOf(false, true)) {
            val original = ExitGuardPolicy("account", "profile", rule, failover)
            val refreshed = original.copy(rule = rule.copy())
            val grace = ExitAlertGrace()
            assertEquals(20_000L, grace.remaining(original, "west", 0))
            assertEquals(1_000L, grace.remaining(refreshed, "west", 19_000))
            assertEquals(0L, grace.remaining(refreshed, "west", 20_000))
            assertEquals(20_000L, grace.remaining(refreshed, "east", 20_001))
            assertEquals(20_000L, grace.remaining(refreshed.copy(account = "other"), "east", 21_000))
            grace.reset()
            assertEquals(20_000L, grace.remaining(refreshed.copy(account = "other"), "east", 22_000))
            if (failover) {
                val peers = listOf(peer("E"))
                observe(0, peers)
                assertEquals(1_000L, observe(19_000, peers, policy = requireNotNull(refreshed.rule)).checkAfterMs)
                assertEquals("east", observe(20_000, peers).select)
            }
        }
        val ordinary = ExitGuardPolicy("account", "profile", null, false)
        assertEquals(ordinary, ordinary.copy())
        assertNotEquals(ordinary, ordinary.copy(account = "other"))
        assertNotEquals(ordinary, ordinary.copy(profile = "another"))
    }

    @Test fun queuedTimeoutRechecksAllSafetySettingsEvenWhenSsidIsUnavailable() {
        val ordinary = ExitGuardPolicy("account", "profile", null, false)
        val original = NetworkProfiles()
        val updated = NetworkProfiles(enabled = true, entries = listOf(rule), failover = true)
        assertNull(updated.match(null))
        assertTrue(ordinary.permitsDeselect(original, true, false, true, false))
        assertFalse(ordinary.permitsDeselect(original, true, false, false, false))
        assertFalse(ordinary.permitsDeselect(original, false, false, true, true))
        assertFalse(ordinary.permitsDeselect(updated, true, false, true, false))
        assertFalse(ordinary.permitsDeselect(updated, true, true, true, true))
        assertTrue(ordinary.permitsDeselect(updated, true, false, false, true))
    }

    @Test fun slowSelectionFailuresCannotStarveTheLastWorkingBackup() {
        val candidates = routes + west.copy(id = "last", routingPeers = listOf("L"))
        val policy = rule.copy(exits = rule.exits + "last")
        fun poll(t: Long, fresh: Boolean = true) = observe(t, listOf(peer("E"), peer("S"), peer("L")),
            rows = candidates, policy = policy, fresh = fresh)
        poll(0)
        val first = poll(20_000)
        assertEquals("east", first.select)
        selector.selectionFailed(first)
        selector.interrupted()
        assertNull(poll(30_000, fresh = false).select)
        selector.interrupted() // The first follow-up ListNetworks also failed.
        val second = poll(120_000)
        assertEquals("south", second.select)
        selector.selectionFailed(second)
        selector.interrupted()
        val last = poll(240_000)
        assertEquals("last", last.select)
        selector.selectionFailed(last)
        assertEquals("east", poll(360_000).select)
    }

    @Test fun lostReplyWithACommittedSelectionDoesNotRotate() {
        val peers = listOf(peer("S"), peer("E"))
        observe(0, peers)
        selector.selectionFailed(observe(20_000, peers))
        selector.interrupted()
        assertNull(observe(40_000, peers, selected = "east", fresh = true).select)
        assertNull(observe(80_000, peers, selected = "east", fresh = true).select)
    }

    @Test fun readErrorsDoNotRotateAndChangingUnderlayStartsANewRound() {
        val peers = listOf(peer("S"), peer("E"))
        val wifi = NetworkLink(ProfileTransport.WIFI)
        val cell = NetworkLink(ProfileTransport.MOBILE)
        observe(0, peers, link = wifi)
        assertEquals("east", observe(20_000, peers, link = wifi).select)
        selector.interrupted()
        assertNull(observe(40_000, peers, link = wifi, fresh = true).select)
        val next = observe(60_000, peers, link = wifi, fresh = true)
        assertEquals("east", next.select)
        selector.selectionFailed(next)
        assertNull(observe(80_000, peers, link = cell, fresh = true).select)
        assertEquals("east", observe(100_000, peers, link = cell, fresh = true).select)
    }
}
