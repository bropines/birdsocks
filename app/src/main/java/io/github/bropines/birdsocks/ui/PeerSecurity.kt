package io.github.bropines.birdsocks.ui

import android.content.Context
import androidx.annotation.StringRes
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.MlKemMode
import io.github.bropines.birdsocks.core.mlKemMode
import io.github.bropines.birdsocks.core.pqStats
import io.github.bropines.birdsocks.core.pqSelection
import io.github.bropines.birdsocks.core.pqConfirmed
import io.github.bropines.birdsocks.core.rosenpassRotating
import io.github.bropines.birdsocks.core.PqMechanism
import io.github.bropines.birdsocks.models.NbConnState
import io.github.bropines.birdsocks.models.NbStatus
import io.github.bropines.birdsocks.models.NbFullStatus
import io.github.bropines.birdsocks.models.NbLocalPeer
import io.github.bropines.birdsocks.models.NbPeer

// A stale status can still contain the last connected peers after the daemon stops.
internal fun NbStatus.forPeerDisplay(running: Boolean): NbStatus {
    val local = fullStatus.localPeerState
    if (!local.rosenpassGuard || (running && state == NbConnState.Connected)) return this
    return copy(fullStatus = fullStatus.copy(localPeerState = local.copy(rosenpassGuard = false)))
}

internal enum class PeerTraffic(@get:StringRes val label: Int, @get:StringRes val description: Int) {
    ALLOWED(R.string.rp_guard_allowed, R.string.rp_guard_allowed_detail),
    BLOCKED(R.string.rp_guard_blocked, R.string.rp_guard_blocked_detail)
}

// A previous session can still carry traffic while a replacement key awaits confirmation.
internal fun NbPeer.guardedTraffic(local: NbLocalPeer?): PeerTraffic? = when {
    !connected || local?.pqSelection?.rosenpassGuard != true -> null
    rosenpassReady -> PeerTraffic.ALLOWED
    else -> PeerTraffic.BLOCKED
}

internal enum class PeerProtection(@get:StringRes val label: Int, @get:StringRes val description: Int) {
    CONFIRMED(R.string.peer_pq_confirmed, R.string.peer_pq_confirmed_detail),
    UNCONFIRMED(R.string.peer_pq_unconfirmed, R.string.peer_pq_unconfirmed_detail),
    UNAVAILABLE(R.string.peer_pq_unavailable, R.string.peer_pq_unavailable_detail),
    INSTALLED(R.string.rp_installed, R.string.rp_installed_detail),
    ROTATING(R.string.rp_rotating, R.string.rp_rotating_detail),
    EXPIRED(R.string.rp_expired, R.string.rp_expired_detail),
    FAILED(R.string.rp_failed, R.string.rp_failed_detail),
    DISCONNECTED(R.string.peer_pq_disconnected, R.string.peer_pq_disconnected_detail),
}

internal fun NbPeer.protection(local: NbLocalPeer?): PeerProtection {
    if (!connected) return PeerProtection.DISCONNECTED
    val mechanism = local?.pqSelection?.mechanism ?: PqMechanism.OFF
    if (mechanism == PqMechanism.ROSENPASS && rosenpassRotating) return PeerProtection.ROTATING
    if (pqConfirmed(mechanism)) return PeerProtection.CONFIRMED
    return when (mechanism) {
        PqMechanism.OFF -> PeerProtection.UNAVAILABLE
        PqMechanism.MLKEM -> PeerProtection.UNCONFIRMED
        PqMechanism.ROSENPASS -> when (rosenpassStage) {
            "installed" -> PeerProtection.INSTALLED
            "expired" -> PeerProtection.EXPIRED
            "failed" -> PeerProtection.FAILED
            else -> PeerProtection.UNCONFIRMED
        }
    }
}

internal data class RosenpassTimes(val installed: Long, val confirmed: Long?)

internal fun NbPeer.rosenpassTimes(local: NbLocalPeer?): RosenpassTimes? {
    if (local?.showRosenpass != true || !connected || rosenpassInstalledMs <= 0) return null
    val confirmed = when (rosenpassStage) {
        "installed" -> rosenpassConfirmedMs.takeIf { rosenpassRotating }
        "confirmed" -> rosenpassConfirmedMs.takeIf { it >= rosenpassInstalledMs }
        else -> return null
    }
    return RosenpassTimes(rosenpassInstalledMs, confirmed)
}

@get:StringRes
internal val MlKemMode.peerModeLabel: Int
    get() = when (this) {
        MlKemMode.OFF -> R.string.nb_settings_mlkem_off
        MlKemMode.PERMISSIVE -> R.string.nb_settings_mlkem_permissive
        MlKemMode.STRICT -> R.string.nb_settings_mlkem_strict
    }

internal val NbLocalPeer.showRosenpass: Boolean
    get() = mlKemMode == MlKemMode.OFF && rosenpassEnabled

internal fun Context.localProtectionLabel(local: NbLocalPeer): String =
    if (local.pqSelection.rosenpassGuard) getString(R.string.rp_guard_mode)
    else if (local.showRosenpass) getString(R.string.pq_mode_label, "Rosenpass",
        getString(if (local.rosenpassPermissive) R.string.nb_settings_mlkem_permissive else R.string.nb_settings_mlkem_strict))
    else getString(R.string.peer_pq_mlkem_mode, getString(local.mlKemMode.peerModeLabel))

internal fun Context.protectionSummary(status: NbFullStatus): String {
    val stats = status.pqStats
    if (status.localPeerState.showRosenpass) {
        val rotating = status.peers.count { it.rosenpassRotating }
        if (status.localPeerState.pqSelection.rosenpassGuard && stats.connectedCount > 0) {
            val admitted = status.peers.count { it.connected && it.rosenpassReady }
            val summary = getString(R.string.rp_guard_summary, admitted, stats.connectedCount)
            return if (rotating == 0) summary else getString(R.string.rp_guard_rotation, summary, rotating)
        }
        if (rotating > 0) return getString(R.string.rp_rotating_summary, rotating, stats.protectedCount, stats.connectedCount)
    }
    return if (stats.connectedCount == 0) getString(R.string.peer_pq_no_connections)
    else if (status.localPeerState.pqSelection.mechanism == PqMechanism.OFF) getString(R.string.peer_pq_unavailable)
    else getString(R.string.peer_pq_summary, stats.protectedCount, stats.connectedCount)
}
