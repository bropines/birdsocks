package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbConfig
import io.github.bropines.birdsocks.models.NbFullStatus
import io.github.bropines.birdsocks.models.NbLocalPeer
import io.github.bropines.birdsocks.models.NbPeer

internal enum class MlKemMode {
    OFF, PERMISSIVE, STRICT;

    companion object {
        fun of(enabled: Boolean, strict: Boolean): MlKemMode = when {
            !enabled -> OFF
            strict -> STRICT
            else -> PERMISSIVE
        }
    }
}

// GetConfig exposes profile settings. LocalPeerState reports what the engine
// actually runs after policy, environment and the management floor are applied.
internal val NbConfig.mlKemMode get() = MlKemMode.of(pqMlkemEnabled, pqMlkemStrict)
internal val NbLocalPeer.mlKemMode get() = MlKemMode.of(mlkemEnabled, mlkemStrict)

internal data class PqStats(val protectedCount: Int, val connectedCount: Int)

internal val NbFullStatus.pqStats: PqStats
    get() {
        var connected = 0
        var confirmed = 0
        val mechanism = localPeerState.pqSelection.mechanism
        for (peer in peers) {
            if (!peer.connected) continue
            connected++
            if (peer.pqConfirmed(mechanism)) confirmed++
        }
        return PqStats(confirmed, connected)
    }

internal enum class PqMechanism { OFF, MLKEM, ROSENPASS }
internal data class PqSelection(
    val mechanism: PqMechanism,
    val strict: Boolean = false,
    val rosenpassGuard: Boolean = false,
) {
    val supportsGuard get() = mechanism == PqMechanism.ROSENPASS && strict

    fun changeMode(next: PqMechanism, nextStrict: Boolean): PqSelection {
        val mode = PqSelection(next, next != PqMechanism.OFF && nextStrict)
        return if (mode.supportsGuard && supportsGuard) this else mode
    }
}

private fun selection(mlkem: Boolean, strict: Boolean, rp: Boolean, permissive: Boolean, guard: Boolean) = when {
    mlkem -> PqSelection(PqMechanism.MLKEM, strict)
    rp -> PqSelection(PqMechanism.ROSENPASS, !permissive, guard && !permissive)
    else -> PqSelection(PqMechanism.OFF)
}

internal val NbConfig.pqSelection
    get() = selection(pqMlkemEnabled, pqMlkemStrict, rosenpassEnabled, rosenpassPermissive, rosenpassGuard)
internal val NbLocalPeer.pqSelection
    get() = selection(mlkemEnabled, mlkemStrict, rosenpassEnabled, rosenpassPermissive, rosenpassGuard)

// The upstream boolean alone is a capability advertisement for Rosenpass.
internal fun NbPeer.pqConfirmed(mechanism: PqMechanism): Boolean = connected && when (mechanism) {
    PqMechanism.MLKEM -> rosenpassEnabled && rosenpassStage.isEmpty()
    PqMechanism.ROSENPASS -> rosenpassStage == "confirmed" && rosenpassInstalledMs > 0
    PqMechanism.OFF -> false
}

// A rotation can happen before the UI polls the previous handshake. Never
// attribute that older handshake to the newly installed key.
internal val NbPeer.rosenpassRotating: Boolean
    get() = connected && rosenpassStage == "installed" &&
        rosenpassConfirmedMs in 1L..rosenpassInstalledMs
