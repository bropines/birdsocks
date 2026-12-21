package io.github.bropines.birdsocks.ui

import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.ExitDecision
import io.github.bropines.birdsocks.core.ExitDecisionLog
import io.github.bropines.birdsocks.core.ExitDecisionReason
import io.github.bropines.birdsocks.core.ExitFailover
import io.github.bropines.birdsocks.core.NetworkProfile
import io.github.bropines.birdsocks.core.NetworkProfiles
import io.github.bropines.birdsocks.ui.settings.activeFor
import io.github.bropines.birdsocks.ui.settings.decisionKeys
import io.github.bropines.birdsocks.ui.settings.label
import io.github.bropines.birdsocks.ui.settings.saveEntry
import org.junit.Assert.*
import org.junit.Test

class ExitDecisionUiTest {
    @Test
    fun aManualSwitchOrAnotherAccountCannotKeepAnOldRuleActive() {
        val profile = NetworkProfile(id = "same", exits = listOf("a", "b"))
        val profiles = NetworkProfiles(enabled = true, failover = true, entries = listOf(profile))
        val active = "one" to "same"
        assertEquals(profile, profiles.activeFor("one", active))
        assertNull(profiles.activeFor("one", null))
        assertNull(profiles.activeFor("two", active))
        assertNull(profiles.activeFor("", active))
        assertNull(profiles.copy(enabled = false).activeFor("one", active))
        assertNull(profiles.without(profile.id).activeFor("one", active))
    }

    @Test
    fun savingAnOpenEditorAfterManualSelectionDoesNotRestartProfiles() {
        val rule = NetworkProfile(id = "office", name = "Office", exits = listOf("one", "two"))
        val before = NetworkProfiles(enabled = true, pinned = rule.id, entries = listOf(rule), failover = true)
        val manual = before.copy(enabled = false, pinned = null)
        val edited = rule.copy(name = "Work")
        assertEquals(manual.copy(entries = listOf(edited)), manual.saveEntry(edited, isNew = false))
        val added = NetworkProfile("home")
        assertEquals(manual.copy(entries = listOf(rule, added)), manual.saveEntry(added, isNew = true))
        val removed = manual.without(rule.id)
        assertEquals(removed, removed.saveEntry(edited, isNew = false))
    }

    @Test
    fun duplicateMillisecondsDoNotReuseKeysOrMoveFocusOnInsert() {
        val event = ExitDecision(1000L, ExitDecisionReason.FAILOVER)
        val rows = listOf(event, event, event.copy(reason = ExitDecisionReason.RESTORED))
        val keys = decisionKeys(rows)
        assertEquals(rows.size, keys.distinct().size)
        assertEquals(keys, decisionKeys(listOf(event) + rows).drop(1))
        assertTrue(decisionKeys(emptyList()).isEmpty())
    }

    @Test
    fun everyReasonHasItsOwnLocalizedLabelAndNoDynamicData() {
        for (strings in listOf(englishStrings, russianStrings)) {
            val labels = ExitDecisionReason.entries.map { strings.getValue(stringName(it.label())) }
            assertEquals(labels.size, labels.distinct().size)
            assertTrue(labels.all { it.isNotBlank() && '%' !in it })
        }
    }

    @Test
    fun displayedThresholdsAndRetentionComeFromCore() {
        for (strings in listOf(englishStrings, russianStrings)) {
            val get = language(strings)
            val timing = get(R.string.np_failover_timing).format(ExitFailover.FAILURE_SECONDS, ExitFailover.RECOVERY_SECONDS)
            assertTrue(timing.contains(ExitFailover.FAILURE_SECONDS.toString()))
            assertTrue(timing.contains(ExitFailover.RECOVERY_SECONDS.toString()))
            val privacy = get(R.string.np_decisions_private).format(ExitDecisionLog.LIMIT)
            assertTrue(privacy.contains(ExitDecisionLog.LIMIT.toString()))
        }
    }
}
