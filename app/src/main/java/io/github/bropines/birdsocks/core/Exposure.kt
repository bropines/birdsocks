package io.github.bropines.birdsocks.core

import android.content.Context

/**
 * Pure audit model describing every surface this device currently exposes:
 * Internet (reverse proxy), NetBird mesh (inbound forwarding), LAN (shared
 * SOCKS5), or local device (proxies & automation).
 */
object Exposure {
    enum class Scope { INTERNET, MESH, LAN, DEVICE }

    data class Item(
        val id: String,
        val scope: Scope,
        val active: Boolean,
        val label: String,
        val detail: String,
        val authenticated: Boolean = false,
        val settingsSection: String = "",
    )

    /** Only non-secret facts passed to the daemon. Preferences can change before restart. */
    data class Startup(
        val socksAddress: String,
        val socksAuth: Boolean,
        val inbound: Boolean,
        val dnsAddress: String,
        val upstream: String,
        val noFallback: Boolean,
        val keepOrder: Boolean,
    )

    fun read(context: Context): List<Item> = surfaces(
        NetbirdState.startup.value,
        Automation.isEnabled(context) && Automation.isTokenUsable(Automation.token(context)),
        (ExposeFlow.state.value as? ExposeFlow.State.Live)?.ready?.serviceUrl,
    )

    internal fun surfaces(startup: Startup?, automation: Boolean, publishedUrl: String?): List<Item> {
        val lanShared = startup != null && NetAddr.isWildcard(startup.socksAddress)
        val socksAuth = startup?.socksAuth == true
        val dnsAddr = startup?.dnsAddress.orEmpty()
        val dnsOn = dnsAddr.isNotBlank()
        val inbound = startup?.inbound == true
        val publishActive = publishedUrl != null

        return listOf(
            Item(
                id = "publish",
                scope = Scope.INTERNET,
                active = publishActive,
                label = "Publish (reverse proxy)",
                detail = publishedUrl ?: "No port exposed",
                authenticated = false,
                settingsSection = "",
            ),
            Item(
                id = "inbound",
                scope = Scope.MESH,
                active = inbound,
                label = "Inbound peer access",
                detail = if (inbound) "Peers can reach local services on this device (proxy ports blocked)" else "Off",
                authenticated = true,
                settingsSection = "access",
            ),
            Item(
                id = "socks_lan",
                scope = Scope.LAN,
                active = lanShared,
                label = "SOCKS5 on LAN",
                detail = when {
                    startup == null -> "Off"
                    !lanShared -> "Loopback only"
                    socksAuth -> "${startup.socksAddress} (authenticated)"
                    else -> "${startup.socksAddress} (NO PASSWORD)"
                },
                authenticated = socksAuth,
                settingsSection = "proxies",
            ),
            Item(
                id = "socks_local",
                scope = Scope.DEVICE,
                active = startup != null,
                label = "Local SOCKS5 proxy",
                detail = startup?.let { NetAddr.dialable(it.socksAddress) + if (socksAuth) " (authenticated)" else "" } ?: "Off",
                authenticated = socksAuth,
                settingsSection = "proxies",
            ),
            Item(
                id = "dns_local",
                scope = Scope.DEVICE,
                active = dnsOn,
                label = "Local DNS proxy",
                detail = if (dnsOn) dnsAddr else "Off",
                authenticated = false,
                settingsSection = "dns",
            ),
            Item(
                id = "automation",
                scope = Scope.DEVICE,
                active = automation,
                label = "Automation broadcasts",
                detail = if (automation) "Enabled (token required)" else "Off",
                authenticated = automation,
                settingsSection = "automation",
            ),
        )
    }

    fun summaryText(context: Context): String = read(context)
        .filter { it.active }
        .joinToString("\n") { "- [${it.scope}] ${it.label}: ${it.detail}" }
        .ifEmpty { "None" }
}
