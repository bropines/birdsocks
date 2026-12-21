package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbPeer

/** One observation at a time, using elapsed realtime. No DNS, socket or public egress probes. */
internal class ExitFailover {
    companion object {
        const val FAILURE_SECONDS = 20
        const val RECOVERY_SECONDS = 60
    }

    data class Plan(
        val select: String? = null,
        val reason: ExitDecisionReason? = null,
        val checkAfterMs: Long? = null,
    )

    private data class Scope(
        val account: String, val profile: String?, val rule: NetworkProfile,
        val current: ExitWatch?, val link: NetworkLink?,
    )

    private var scope: Scope? = null
    private var failingSince: Long? = null
    private var preferredSince: Long? = null
    private var preferred: Pair<String, Set<String>>? = null
    private var reported = false

    private val tried = mutableSetOf<String>()
    private var uncertain: String? = null

    /** Only SelectNetworks can make a target uncertain. A status/read failure cannot. */
    fun selectionFailed(plan: Plan) {
        if (plan.reason == ExitDecisionReason.FAILOVER || plan.reason == ExitDecisionReason.SELECTED) {
            uncertain = plan.select
        }
    }

    /** A failed read breaks the evidence window, but must not starve later candidates. */
    fun interrupted() {
        if (uncertain == null) failingSince = null
        preferred = null
        preferredSince = null
    }

    fun reset() {
        scope = null
        uncertain = null
        tried.clear()
        failingSince = null
        preferred = null
        preferredSince = null
        reported = false
    }

    fun observe(
        account: String,
        profile: String?,
        rule: NetworkProfile,
        current: ExitWatch?,
        networks: List<NbNetwork>,
        peers: List<NbPeer>,
        lazy: Boolean,
        now: Long,
        link: NetworkLink? = null,
        freshRoutes: Boolean = false,
    ): Plan {
        val owner = Scope(account, profile, rule, current, link)
        if (scope != owner) {
            reset()
            scope = owner
        }
        uncertain?.let { target ->
            // The daemon may have selected the route and only lost the response.
            // Never rotate on a cache hit, or after losing the current owner.
            if (!freshRoutes) return Plan(checkAfterMs = FAILURE_SECONDS * 1000L)
            uncertain = null
            if (networks.any { it.isExitNode && it.id == target && it.selected }) {
                tried.clear()
                return Plan()
            }
            tried += target
        }
        if (current != null && current.id in rule.exits && current.online(peers, lazy)) tried.clear()

        // Only a connected routing peer demonstrates readiness for a transfer.
        // An existing lazy idle route can wake on demand and is not an outage.
        // Explicit pause means “until this exit is back”. A faster or
        // higher-priority alternative must not end it behind the user's back.
        val initialSelection = current == null || current.id !in rule.exits
        fun best(policy: NetworkProfile) = policy.choose(networks, peers, initialSelection && lazy)
        val choice = if (current?.paused == true) {
            if (current.id !in rule.exits) return Plan()
            rule.copy(exits = listOf(current.id)).choose(networks, peers)
        } else if (tried.isNotEmpty()) {
            // Complete one round before retrying the preferred candidate. Elapsed
            // time alone must never let a slow rejection monopolize the next round.
            best(rule.copy(exits = rule.exits.filterNot(tried::contains))) ?: run {
                tried.clear()
                best(rule)
            }
        } else best(rule)
        if (current == null || current.id !in rule.exits) {
            return if (choice == null) noBackup() else Plan(choice, ExitDecisionReason.SELECTED)
        }
        if (!current.paused && !current.online(peers, lazy)) {
            preferredSince = null
            preferred = null
            val since = failingSince ?: now.also { failingSince = it }
            val left = since + FAILURE_SECONDS * 1000L - now
            if (left > 0) return Plan(checkAfterMs = left)
            return if (choice == null || choice == current.id) noBackup()
            else Plan(choice, ExitDecisionReason.FAILOVER)
        }

        failingSince = null
        reported = false
        if (choice == null || (!current.paused && current.id == choice) ||
            (!current.paused && !current.online(peers) && lazy)
        ) {
            preferred = null
            preferredSince = null
            return Plan()
        }
        val route = networks.singleOrNull { it.id == choice && it.isExitNode } ?: return Plan()
        val candidate = choice to route.routingPeers.toSet()
        if (candidate != preferred) {
            preferred = candidate
            preferredSince = now
        }
        val left = requireNotNull(preferredSince) + RECOVERY_SECONDS * 1000L - now
        return if (left > 0) Plan(checkAfterMs = left) else Plan(choice, ExitDecisionReason.RESTORED)
    }

    private fun noBackup(): Plan {
        val reason = if (reported) null else ExitDecisionReason.NO_BACKUP
        reported = true
        return Plan(reason = reason)
    }
}

/** An enabled failover rule never silently opts into direct routing, even with no backup. */
internal fun mayGoDirect(killSwitch: Boolean, failover: Boolean, automatic: Boolean): Boolean =
    !killSwitch && (!automatic || !failover)

/** Iteration order and unrelated subnet routes may differ across two daemon reads. */
internal fun sameExitRoutes(before: List<NbNetwork>, after: List<NbNetwork>?): Boolean {
    fun exits(rows: List<NbNetwork>) = rows.filter { it.isExitNode }
        .map { it.copy(routingPeers = it.routingPeers.sorted()) }
        .sortedBy { it.id }
    return after != null && exits(before) == exits(after)
}

/** Changes to signal strength or an identical SSID refresh do not restart alert grace. */
internal data class ExitGuardPolicy(
    val account: String,
    val profile: String?,
    val rule: NetworkProfile?,
    val preventsAutoDirect: Boolean,
) {
    fun permitsDeselect(
        latest: NetworkProfiles,
        guardEnabled: Boolean,
        killSwitch: Boolean,
        autoDirect: Boolean,
        explicit: Boolean,
    ): Boolean = guardEnabled && (explicit || autoDirect) &&
        mayGoDirect(killSwitch, preventsAutoDirect || latest.preventsAutoDirect, automatic = !explicit)
}

/** A refresh reuses the deadline for the same outage, including for the classic guard. */
internal class ExitAlertGrace {
    private var policy: ExitGuardPolicy? = null
    private var id: String? = null
    private var deadline = 0L

    fun reset() { policy = null }

    fun remaining(owner: ExitGuardPolicy, exit: String, now: Long): Long {
        if (owner != policy || exit != id) {
            policy = owner
            id = exit
            deadline = now + ExitFailover.FAILURE_SECONDS * 1000L
        }
        return (deadline - now).coerceAtLeast(0L)
    }
}
