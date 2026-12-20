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

    fun read(context: Context): List<Item> {
        val lanShared = GlobalSettings.isSocksLanShared(context)
        val socksUser = GlobalSettings.getSocksUser(context)
        val socksPass = GlobalSettings.getSocksPass(context)
        val socksAuth = socksUser.isNotEmpty() && socksPass.isNotEmpty()
        val socksPort = GlobalSettings.getSocksPort(context)
        val dnsOn = GlobalSettings.isDnsProxyEnabled(context)
        val dnsAddr = GlobalSettings.getDnsProxyAddress(context)
        val inbound = GlobalSettings.isInboundAccess(context)
        val automation = Automation.isEnabled(context) && Automation.isTokenUsable(Automation.token(context))
        val exposeState = ExposeFlow.state.value
        val publishActive = exposeState is ExposeFlow.State.Live

        return listOf(
            Item(
                id = "publish",
                scope = Scope.INTERNET,
                active = publishActive,
                label = "Publish (reverse proxy)",
                detail = if (publishActive) (exposeState as ExposeFlow.State.Live).ready.serviceUrl else "No port exposed",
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
                detail = if (lanShared) "0.0.0.0:$socksPort" + if (socksAuth) " (authenticated)" else " (NO PASSWORD)" else "Loopback only",
                authenticated = socksAuth,
                settingsSection = "proxies",
            ),
            Item(
                id = "socks_local",
                scope = Scope.DEVICE,
                active = true,
                label = "Local SOCKS5 proxy",
                detail = "${GlobalSettings.getSocksAddress(context)}" + if (socksAuth) " (authenticated)" else "",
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
