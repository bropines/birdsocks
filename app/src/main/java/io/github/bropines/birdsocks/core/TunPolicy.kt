package io.github.bropines.birdsocks.core

import io.github.bropines.birdsocks.models.NbDnsTable

/** Immutable per-interface settings. Compare the same snapshot that goes into Builder. */
internal data class TunPolicy(
    val includeOnly: Boolean,
    val included: Set<String>,
    val excluded: Set<String>,
    val lockdownDefault: Boolean,
    val searchDomains: List<String>,
) {
    /** Android accepts one list kind. An empty allowlist would capture the daemon too. */
    fun applyApps(own: Set<String>, allow: (String) -> Boolean, exclude: (String) -> Unit) {
        if (includeOnly) {
            var added = false
            for (pkg in included) {
                if (pkg !in own && allow(pkg)) added = true
            }
            if (added) return
        }
        (own + excluded).forEach(exclude)
    }
}

internal fun NbDnsTable.searchDomains(): List<String> =
    (zones.filter { it.search }.map { it.domain } +
        nameservers.filter { it.search }.flatMap { it.domains })
        .map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }.distinct()
