package io.github.bropines.birdsocks.ui

import io.github.bropines.birdsocks.core.PqMechanism
import io.github.bropines.birdsocks.core.PqSelection
import io.github.bropines.birdsocks.models.NbConfig
import io.github.bropines.birdsocks.models.NbFullStatus
import io.github.bropines.birdsocks.models.NbLocalPeer
import io.github.bropines.birdsocks.models.NbStatus
import io.github.bropines.birdsocks.ui.settings.PqAction
import io.github.bropines.birdsocks.ui.settings.pqSettingsState
import io.github.bropines.birdsocks.ui.settings.profileKeyReplacement
import io.github.bropines.birdsocks.ui.settings.putPqSelection
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.*
import org.junit.Test

class MlKemSettingsTest {
    private val off = PqSelection(PqMechanism.OFF)
    private val mlKem = PqSelection(PqMechanism.MLKEM)
    private val rosenpass = PqSelection(PqMechanism.ROSENPASS)
    private val mlStrict = mlKem.copy(strict = true)
    private val rpStrict = rosenpass.copy(strict = true)
    private val compatible = NbConfig(pqMlkemEnabled = true)
    private val local = NbLocalPeer(pubKey = "local", mlkemEnabled = true, mlkemStrict = true)
    private fun connected(peer: NbLocalPeer) = NbStatus("Connected", NbFullStatus(localPeerState = peer))

    @Test fun selectingStrictRequiresConfirmationEvenIfPolicyAlreadyEnforcesIt() {
        val state = pqSettingsState(true, compatible, connected(local))
        assertEquals(mlKem, state.saved)
        assertEquals(mlStrict, state.effective)
        assertEquals(PqAction.IGNORE, state.action(mlKem))
        assertEquals(PqAction.CONFIRM, state.action(mlStrict))
        assertEquals(PqAction.APPLY, state.action(mlStrict, confirmed = true))
    }

    @Test fun switchingMechanismsOrTurningOffCannotSkipConfirmation() {
        val rp = NbConfig(rosenpassEnabled = true, rosenpassPermissive = true)
        val state = pqSettingsState(true, rp, connected(local))
        assertEquals(rosenpass, state.saved)
        assertEquals(mlStrict, state.effective)
        for (next in listOf(off, mlKem, mlStrict, rpStrict)) {
            assertEquals(PqAction.CONFIRM, state.action(next))
            assertEquals(PqAction.APPLY, state.action(next, confirmed = true))
        }
        val reverse = pqSettingsState(true, compatible, null)
        assertEquals(PqAction.CONFIRM, reverse.action(rosenpass))
        assertEquals(PqAction.CONFIRM, reverse.action(rpStrict))
    }

    @Test fun rosenpassReportsItsOwnEffectiveStrictnessWithoutChangingTheProfile() {
        val peer = NbLocalPeer(pubKey = "sample", rosenpassEnabled = true)
        val state = pqSettingsState(true, NbConfig(), connected(peer))
        assertEquals(off, state.saved)
        assertEquals(rpStrict, state.effective)
        assertEquals(rosenpass, pqSettingsState(true, null, connected(peer.copy(rosenpassPermissive = true))).effective)
        assertEquals(PqAction.CONFIRM, state.action(mlKem))
    }

    @Test fun conflictIsNotSilentlyRewrittenWhenTheEnginePrefersMlKem() {
        val both = compatible.copy(rosenpassEnabled = true)
        val state = pqSettingsState(true, both, connected(local.copy(rosenpassEnabled = true)))
        assertTrue(state.conflict)
        assertEquals(mlStrict, state.effective)
        for (target in listOf(off, mlKem, mlStrict, rosenpass, rpStrict)) {
            assertEquals(PqAction.CONFIRM, state.action(target))
            assertEquals(PqAction.APPLY, state.action(target, confirmed = true))
        }
    }

    @Test fun aMissingOrStaleStatusIsNotReportedAsAnEffectiveMode() {
        assertNull(pqSettingsState(false, compatible, connected(local)).effective)
        assertNull(pqSettingsState(true, compatible, connected(local).copy(status = "Idle")).effective)
        assertNull(pqSettingsState(true, compatible, connected(NbLocalPeer())).effective)
        val missing = pqSettingsState(true, null, connected(local))
        assertNull(missing.saved)
        assertEquals(mlStrict, missing.effective)
        for (mode in listOf(off, mlKem, mlStrict, rosenpass, rpStrict)) {
            assertEquals(PqAction.IGNORE, missing.action(mode, confirmed = true))
        }
    }

    @Test fun guardIsOptInAndCannotSurviveLeavingStrictRosenpass() {
        val guarded = rpStrict.copy(rosenpassGuard = true)
        val profile = NbConfig(rosenpassEnabled = true)
        val effective = NbLocalPeer(pubKey = "owner", rosenpassEnabled = true, rosenpassGuard = true)
        val original = pqSettingsState(true, profile, connected(effective))
        assertEquals(rpStrict, original.saved)
        assertEquals(guarded, original.effective)
        assertEquals(PqAction.CONFIRM, original.action(guarded))
        val enabled = pqSettingsState(true, profile.copy(rosenpassGuard = true), connected(effective))
        assertEquals(PqAction.IGNORE, enabled.action(guarded))
        assertEquals(PqAction.CONFIRM, enabled.action(rpStrict))
        assertEquals(guarded, guarded.changeMode(PqMechanism.ROSENPASS, true))
        for (next in listOf(off, mlKem, mlStrict, rosenpass)) {
            assertFalse(next.supportsGuard)
            val changed = guarded.changeMode(next.mechanism, next.strict)
            assertEquals(next, changed)
            assertEquals(rpStrict, changed.changeMode(PqMechanism.ROSENPASS, true))
            assertEquals(PqAction.CONFIRM, enabled.action(changed))
            val stale = buildJsonObject { putPqSelection(next.copy(rosenpassGuard = true)) }
            assertEquals(JsonPrimitive(false), stale["rosenpassGuard"])
        }
    }

    @Test fun oneWriteSetsAllFiveFlagsWithoutEnablingBothMechanisms() {
        val fields = listOf("pqMlkemEnabled", "pqMlkemStrict", "rosenpassEnabled", "rosenpassPermissive", "rosenpassGuard")
        for ((target, values) in listOf(
            off to listOf(false, false, false, false, false),
            mlKem to listOf(true, false, false, false, false),
            mlStrict to listOf(true, true, false, false, false),
            rosenpass to listOf(false, false, true, true, false),
            rpStrict to listOf(false, false, true, false, false),
            rpStrict.copy(rosenpassGuard = true) to listOf(false, false, true, false, true),
        )) {
            val request = buildJsonObject { putPqSelection(target) }
            assertEquals(fields.toSet(), request.keys)
            fields.zip(values).forEach { (key, value) ->
                assertEquals("$target / $key", JsonPrimitive(value), request[key])
            }
        }
    }

    @Test fun theKeyEditorNeverSubmitsAnUntouchedMaskOrClearsByAccident() {
        assertNull(profileKeyReplacement(null))
        assertNull(profileKeyReplacement(""))
        assertNull(profileKeyReplacement("  "))
        assertEquals("••••••••", profileKeyReplacement("••••••••"))
        assertEquals("........", profileKeyReplacement("........"))
        assertEquals("replacement", profileKeyReplacement(" replacement "))
    }
}
