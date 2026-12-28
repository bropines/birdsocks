package io.github.bropines.birdsocks.core

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import java.net.InetSocketAddress

/**
 * The app's own settings, in one SharedPreferences file. NetBird's settings —
 * the management server, Rosenpass, routes, DNS — are not here: they live in
 * the daemon's profile and go through GetConfig/SetConfig.
 *
 * A backup carries a key only once BackupFormat lists it.
 */
object GlobalSettings {
    private const val PREFS_NAME = "global_settings"

    const val DEFAULT_SOCKS_PORT = 48125
    const val CLOUD_MANAGEMENT_URL = "https://api.netbird.io:443"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getString(context: Context, key: String, default: String): String = prefs(context).getString(key, default) ?: default
    fun setString(context: Context, key: String, value: String) = prefs(context).edit().putString(key, value).apply()
    fun getBoolean(context: Context, key: String, default: Boolean): Boolean = prefs(context).getBoolean(key, default)
    fun setBoolean(context: Context, key: String, value: Boolean) = prefs(context).edit().putBoolean(key, value).apply()
    fun getLong(context: Context, key: String, default: Long): Long = prefs(context).getLong(key, default)
    fun setLong(context: Context, key: String, value: Long) = prefs(context).edit().putLong(key, value).apply()

    /** Every stored entry as it is, for a backup to pick from (core/Backup.kt). */
    fun snapshot(context: Context): Map<String, *> = prefs(context).all
    /** Several changes in one write that is on disk when this returns: a restore. */
    fun commit(context: Context, changes: SharedPreferences.Editor.() -> Unit): Boolean = prefs(context).edit().apply(changes).commit()

    // --- Appearance ---
    fun getAppTheme(context: Context): String = getString(context, "app_theme", "system")
    fun setAppTheme(context: Context, theme: String) = setString(context, "app_theme", theme)
    fun getThemePreset(context: Context): String = getString(context, "theme_preset", "default")
    fun setThemePreset(context: Context, preset: String) = setString(context, "theme_preset", preset)
    fun isDynamicColorEnabled(context: Context): Boolean = getBoolean(context, "dynamic_color", true)
    fun setDynamicColorEnabled(context: Context, enabled: Boolean) = setBoolean(context, "dynamic_color", enabled)

    // --- The SOCKS5 proxy the daemon serves ---
    const val DEFAULT_SOCKS_ADDRESS = "127.0.0.1:$DEFAULT_SOCKS_PORT"

    /** The local SOCKS listener; LAN sharing is a separate, explicit setting. */
    fun getSocksAddress(context: Context): String =
        storedSocksAddress(prefs(context))?.let(NetAddr::localSocksAddress) ?: DEFAULT_SOCKS_ADDRESS

    /** Probes refuse invalid stored addresses rather than silently dialing another listener. */
    internal fun getSocksDialEndpoint(context: Context): InetSocketAddress? =
        storedSocksAddress(prefs(context))?.let { NetAddr.localSocksEndpoint(it, isSocksLanShared(context)) }

    private fun storedSocksAddress(prefs: SharedPreferences): String? = try {
        prefs.getString("socks_address", null)?.takeIf { it.isNotBlank() }
            // Before addresses there was only a port.
            ?: "127.0.0.1:${prefs.getInt("socks_port", DEFAULT_SOCKS_PORT)}"
    } catch (_: ClassCastException) {
        null // A mistyped stored address or legacy port is not a dial target.
    }
    fun setSocksAddress(context: Context, address: String) = setString(context, "socks_address", address.trim())
    fun getSocksPort(context: Context): Int = getSocksAddress(context).substringAfterLast(':').toIntOrNull() ?: DEFAULT_SOCKS_PORT
    /** Where apps on this device reach the proxy: the loopback host, also with LAN sharing on. */
    fun getSocksHost(context: Context): String = getSocksAddress(context).substringBeforeLast(':').removeSurrounding("[", "]")

    /** The SOCKS and DNS editors offer only IPv4 loopback, not legacy wildcard binds. */
    fun isLoopbackAddress(address: String): Boolean =
        address.startsWith("127.") && NetAddr.localSocksAddress(address) != null

    /** A random 127.x.y.z on [port]: a proxy other apps do not find on 127.0.0.1. */
    fun randomLoopback(port: Int): String = "127.${(1..254).random()}.${(1..254).random()}.${(1..254).random()}:$port"
    fun getSocksUser(context: Context): String = getString(context, "socks_user", "")
    fun setSocksUser(context: Context, user: String) = setString(context, "socks_user", user)
    fun getSocksPass(context: Context): String = getString(context, "socks_pass", "")
    fun setSocksPass(context: Context, pass: String) = setString(context, "socks_pass", pass)
    /** Listen on every interface instead of loopback, so other devices on the LAN can use it. */
    fun isSocksLanShared(context: Context): Boolean = getBoolean(context, "socks_lan", false)
    fun setSocksLanShared(context: Context, shared: Boolean) = setBoolean(context, "socks_lan", shared)

    // --- The DNS proxy: NetBird's resolver first, the network's after ---
    const val DEFAULT_DNS_PROXY = "127.0.0.1:48153"
    fun isDnsProxyEnabled(context: Context): Boolean = getBoolean(context, "dns_proxy_enabled", true)
    fun setDnsProxyEnabled(context: Context, enabled: Boolean) = setBoolean(context, "dns_proxy_enabled", enabled)
    fun getDnsProxyAddress(context: Context): String = getString(context, "dns_proxy", DEFAULT_DNS_PROXY).ifBlank { DEFAULT_DNS_PROXY }
    fun setDnsProxyAddress(context: Context, address: String) = setString(context, "dns_proxy", address.trim())
    /** host:port, comma-separated, for names NetBird does not answer; empty for the network's resolvers. */
    fun getDnsUpstream(context: Context): String = getString(context, "dns_upstream", "")
    fun setDnsUpstream(context: Context, upstream: String) = setString(context, "dns_upstream", upstream.trim())
    /** Never fall back to network/public resolvers when NetBird DNS fails or refuses. */
    fun isDnsNoFallback(context: Context): Boolean = getBoolean(context, "dns_no_fallback", false)
    fun setDnsNoFallback(context: Context, on: Boolean) = setBoolean(context, "dns_no_fallback", on)
    /** Preserve the configured DNS upstream order (NetBird v0.85.2+ NB_DNS_KEEP_UPSTREAM_ORDER). */
    fun isDnsKeepOrder(context: Context): Boolean = getBoolean(context, "dns_keep_order", false)
    fun setDnsKeepOrder(context: Context, on: Boolean) = setBoolean(context, "dns_keep_order", on)

    // --- The daemon ---
    fun getLogLevel(context: Context): String = getString(context, "log_level", "info")
    fun setLogLevel(context: Context, level: String) = setString(context, "log_level", level)
    /** NB_FORCE_RELAY: every peer through a relay, never direct. An environment knob, read at start. */
    fun isForceRelay(context: Context): Boolean = getBoolean(context, "force_relay", false)
    fun setForceRelay(context: Context, enabled: Boolean) = setBoolean(context, "force_relay", enabled)
    /** The relay may race QUIC against WebSocket; off by default, QUIC is throttled on many networks. */
    fun isRelayQuic(context: Context): Boolean = getBoolean(context, "relay_quic", false)
    fun setRelayQuic(context: Context, enabled: Boolean) = setBoolean(context, "relay_quic", enabled)

    // The control plane's way to the server: direct, a proxy of the user's, or ByeDPI.
    const val CONTROL_DIRECT = "direct"
    const val CONTROL_PROXY = "proxy"
    const val CONTROL_BYEDPI = "byedpi"
    fun getControlMode(context: Context): String = getString(context, "cp_mode", CONTROL_DIRECT)
    fun setControlMode(context: Context, mode: String) = setString(context, "cp_mode", mode)
    /** "socks5" or "http". */
    fun getControlProxyType(context: Context): String = getString(context, "cp_type", "socks5")
    fun setControlProxyType(context: Context, type: String) = setString(context, "cp_type", type)
    fun getControlProxyHost(context: Context): String = getString(context, "cp_host", "")
    fun setControlProxyHost(context: Context, host: String) = setString(context, "cp_host", host.trim())
    fun getControlProxyPort(context: Context): String = getString(context, "cp_port", "")
    fun setControlProxyPort(context: Context, port: String) = setString(context, "cp_port", port.trim())
    fun getControlProxyUser(context: Context): String = getString(context, "cp_user", "")
    fun setControlProxyUser(context: Context, user: String) = setString(context, "cp_user", user)
    fun getControlProxyPass(context: Context): String = getString(context, "cp_pass", "")
    fun setControlProxyPass(context: Context, pass: String) = setString(context, "cp_pass", pass)
    /** The daemon must never see a partially edited combination of host and credentials. */
    internal fun saveControlProxy(context: Context, proxy: ControlProxyDraft) {
        require(proxy.valid)
        prefs(context).edit()
            .putString("cp_type", proxy.type)
            .putString("cp_host", proxy.host.trim())
            .putString("cp_port", proxy.port.trim())
            .putString("cp_user", proxy.user.trim())
            .putString("cp_pass", proxy.password)
            .apply()
    }

    fun getByeDpiFlags(context: Context): String = getString(context, "byedpi_flags", ByeDpiProxy.DEFAULT_FLAGS)
    fun setByeDpiFlags(context: Context, flags: String) = setString(context, "byedpi_flags", flags.trim())
    fun isByeDpiIpv4Only(context: Context): Boolean = getBoolean(context, "byedpi_ipv4", false)
    fun setByeDpiIpv4Only(context: Context, on: Boolean) = setBoolean(context, "byedpi_ipv4", on)

    /**
     * The user's own control proxy as a URL (socks5h:// or http://), or ""
     * when it is not the chosen way or has no host. ByeDPI's URL comes from
     * NetbirdService, which runs it.
     */
    fun getControlProxyUrl(context: Context): String {
        if (getControlMode(context) != CONTROL_PROXY) return ""
        val host = getControlProxyHost(context).ifEmpty { return "" }
        val http = getControlProxyType(context) == "http"
        val port = getControlProxyPort(context).ifEmpty { if (http) "8080" else "1080" }
        val user = getControlProxyUser(context)
        val auth = if (user.isNotEmpty()) "${pctEncodeUserInfo(user)}:${pctEncodeUserInfo(getControlProxyPass(context))}@" else ""
        // An IPv6 literal needs its brackets in a URL.
        val h = if (':' in host && !host.startsWith("[")) "[$host]" else host
        return "${if (http) "http" else "socks5h"}://$auth$h:$port"
    }

    /**
     * Percent-encodes a URL userinfo component: RFC 3986 unreserved characters
     * stay, everything else becomes %XX of its UTF-8 bytes. A `/`, `?`, `#`,
     * `@` or `%` in a password would otherwise break the URL the daemon parses.
     */
    fun pctEncodeUserInfo(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (b in value.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '.' || ch == '_' || ch == '~') {
                sb.append(ch)
            } else {
                sb.append('%').append(Character.forDigit(c shr 4, 16).uppercaseChar()).append(Character.forDigit(c and 0xF, 16).uppercaseChar())
            }
        }
        return sb.toString()
    }
    /** Lazy connections: "" follows the server, "on" or "off" overrides it. */
    fun getLazyConn(context: Context): String = getString(context, "lazy_conn", "")
    fun setLazyConn(context: Context, value: String) = setString(context, "lazy_conn", value)

    /** Peers may reach this device's own services through its NetBird address (adb, sshd, a web server). */
    fun isInboundAccess(context: Context): Boolean = getBoolean(context, "inbound_access", false)
    fun setInboundAccess(context: Context, on: Boolean) = setBoolean(context, "inbound_access", on)

    /** Warnings and errors NetBird reports become notifications. */
    fun isEventNotifications(context: Context): Boolean = getBoolean(context, "event_notifications", true)
    fun setEventNotifications(context: Context, on: Boolean) = setBoolean(context, "event_notifications", on)

    /**
     * Extra DNS names asked for this device, comma-separated. The daemon
     * takes them but cannot say them back (GetConfig has no field), so the
     * app keeps the copy it shows.
     */
    /** Who signed in to [profile] through the browser, as the server said. */
    fun getAccountEmail(context: Context, profile: String): String = getString(context, "account_email_$profile", "")
    fun setAccountEmail(context: Context, profile: String, email: String) = setString(context, "account_email_$profile", email)

    fun getDnsLabels(context: Context, profile: String): String = getString(context, "dns_labels_$profile", "")
    fun setDnsLabels(context: Context, profile: String, value: String) = setString(context, "dns_labels_$profile", value)

    /** What the app keeps per profile follows a rename. */
    fun renameProfileKeys(context: Context, from: String, to: String) {
        for (key in listOf("account_email_", "dns_labels_", "tun_overlay_", "tun_self_")) {
            val v = getString(context, key + from, "")
            prefs(context).edit().remove(key + from).apply()
            if (v.isNotEmpty()) setString(context, key + to, v)
        }
    }

    /** ...and goes with the profile. */
    fun removeProfileKeys(context: Context, profile: String) {
        prefs(context).edit().remove("account_email_$profile").remove("dns_labels_$profile").remove("tun_overlay_$profile")
            .remove("tun_self_$profile").apply()
    }
    /** NAME=value lines; the primary SOCKS bind is governed by its own settings. */
    fun getExtraEnv(context: Context): String = withoutSocksListenerOverride(getString(context, "extra_env", ""))
    fun setExtraEnv(context: Context, env: String) = setString(context, "extra_env", env)

    internal fun withoutSocksListenerOverride(env: String): String {
        val address = "NB_SOCKS5_LISTENER_ADDRESS="
        val port = "NB_SOCKS5_LISTENER_PORT="
        if (address !in env && port !in env) return env
        // Match the daemon bridge's Split("\n") and TrimSpace, including Go's Unicode whitespace.
        return env.splitToSequence('\n').filterNot { line ->
            val start = line.indexOfFirst {
                it !in '\t'..'\r' && it != ' ' && it != '\u0085' && it != '\u00A0' &&
                    it != '\u1680' && it !in '\u2000'..'\u200A' &&
                    it != '\u2028' && it != '\u2029' && it != '\u202F' && it != '\u205F' && it != '\u3000'
            }
            start >= 0 && (line.startsWith(address, start) || line.startsWith(port, start))
        }.joinToString("\n")
    }

    /** The name this device registers under: the user's, or the one Android shows. */
    fun getDeviceName(context: Context): String =
        getString(context, "device_name", "").ifBlank { systemDeviceName(context) }
    fun setDeviceName(context: Context, name: String) = setString(context, "device_name", name.trim())

    fun systemDeviceName(context: Context): String =
        runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    // --- Lifecycle ---
    fun isAutoStartEnabled(context: Context): Boolean = getBoolean(context, "auto_start", false)
    fun setAutoStartEnabled(context: Context, enabled: Boolean) = setBoolean(context, "auto_start", enabled)
    fun isHideFromRecents(context: Context): Boolean = getBoolean(context, "hide_from_recents", false)
    fun setHideFromRecents(context: Context, hidden: Boolean) {
        setBoolean(context, "hide_from_recents", hidden)
        TaskRecents.apply(context)
    }
    /** The user wanted it on: the boot receiver and a restarted service bring it back. */
    fun wasRunning(context: Context): Boolean = getBoolean(context, "was_running", false)
    fun setWasRunning(context: Context, running: Boolean) = setBoolean(context, "was_running", running)

    // --- Background reliability ---
    const val SLEEP_OFF = "off"
    const val SLEEP_PERIODIC = "periodic"
    const val SLEEP_ALWAYS = "always"
    fun getSleepMode(context: Context): String = when (getString(context, "sleep_mode", SLEEP_OFF)) {
        SLEEP_PERIODIC -> SLEEP_PERIODIC
        SLEEP_ALWAYS -> SLEEP_ALWAYS
        else -> SLEEP_OFF
    }
    fun setSleepMode(context: Context, mode: String) = setString(context, "sleep_mode", mode)

    fun isServiceWatchdogEnabled(context: Context): Boolean = getBoolean(context, "service_watchdog", true)
    fun setServiceWatchdogEnabled(context: Context, on: Boolean) = setBoolean(context, "service_watchdog", on)

    fun isExitKillSwitchEnabled(context: Context): Boolean = getBoolean(context, "exit_kill_switch", false)
    fun setExitKillSwitchEnabled(context: Context, on: Boolean) = setBoolean(context, "exit_kill_switch", on)
    fun isExitCardProbeEnabled(context: Context) = getBoolean(context, "exit_card_probe", true)
    fun setExitCardProbeEnabled(context: Context, on: Boolean) = setBoolean(context, "exit_card_probe", on)

    fun isExitNodeGuardEnabled(context: Context): Boolean = getBoolean(context, "exit_node_guard", true)
    fun setExitNodeGuardEnabled(context: Context, on: Boolean) = setBoolean(context, "exit_node_guard", on)
    fun isExitNodeGuardAutoDirect(context: Context): Boolean = getBoolean(context, "exit_node_guard_auto_direct", false)
    fun setExitNodeGuardAutoDirect(context: Context, on: Boolean) = setBoolean(context, "exit_node_guard_auto_direct", on)

    fun isBatteryNoticeDismissed(context: Context): Boolean = getBoolean(context, "battery_notice_dismissed", false)
    fun setBatteryNoticeDismissed(context: Context, dismissed: Boolean) = setBoolean(context, "battery_notice_dismissed", dismissed)

    // --- Updates (core/Updater.kt) ---
    /**
     * Ask GitHub for a newer release when the app opens. Never where the
     * updater is off (UpdateChannel): a store installed the app, or the build
     * has no updater. The default is the build's (-PupdateCheckDefault).
     */
    fun isUpdateCheckOnLaunch(context: Context): Boolean =
        UpdateChannel.selfUpdate(context) &&
            getBoolean(context, "update_check_on_launch", io.github.bropines.birdsocks.BuildConfig.UPDATE_CHECK_DEFAULT)
    fun setUpdateCheckOnLaunch(context: Context, enabled: Boolean) = setBoolean(context, "update_check_on_launch", enabled)

    /** The version whose "What's new" was last shown or skipped (Changelog.seenKey). */
    fun getLastSeenChangelogVersion(context: Context): String = getString(context, "last_seen_changelog_version", "")
    fun setLastSeenChangelogVersion(context: Context, version: String) = setString(context, "last_seen_changelog_version", version)

    // --- VPN (TUN) mode: Android's VPN fed into the SOCKS5 proxy (TunVpnService) ---
    /** The VPN comes up with the daemon and goes down with it. */
    fun isTunModeEnabled(context: Context): Boolean = getBoolean(context, "tun_mode_enabled", false)
    fun setTunModeEnabled(context: Context, enabled: Boolean) = setBoolean(context, "tun_mode_enabled", enabled)
    /** The default route into the VPN even with no exit node or domain route selected. */
    fun isTunRouteAll(context: Context): Boolean = getBoolean(context, "tun_route_all", false)
    fun setTunRouteAll(context: Context, on: Boolean) = setBoolean(context, "tun_route_all", on)
    /** ::/0 into the VPN beside 0.0.0.0/0; NetBird's own IPv6 goes in regardless. */
    fun isTunIpv6Enabled(context: Context): Boolean = getBoolean(context, "tun_ipv6_enabled", false)
    fun setTunIpv6Enabled(context: Context, on: Boolean) = setBoolean(context, "tun_ipv6_enabled", on)

    /** The VPN on the device's NetBird address, its packets handed to the daemon as they are. */
    const val TUN_ENGINE_NATIVE = "native"
    /** The VPN on its own address, fed into the SOCKS5 proxy by hev-socks5-tunnel. */
    const val TUN_ENGINE_SOCKS = "socks"
    /** Root: a real TUN interface on the NetBird address with policy routing, no VPN slot (RootTun). */
    const val TUN_ENGINE_ROOT = "root"
    fun getTunEngine(context: Context): String = when (getString(context, "tun_engine", TUN_ENGINE_NATIVE)) {
        TUN_ENGINE_SOCKS -> TUN_ENGINE_SOCKS
        TUN_ENGINE_ROOT -> TUN_ENGINE_ROOT
        else -> TUN_ENGINE_NATIVE
    }
    fun setTunEngine(context: Context, engine: String) = setString(context, "tun_engine", engine)
    fun isTunNative(context: Context): Boolean = getTunEngine(context) == TUN_ENGINE_NATIVE
    fun isTunRoot(context: Context): Boolean = getTunEngine(context) == TUN_ENGINE_ROOT
    /** Root: the networks this device sits on stay local while the tunnel takes the default route. */
    fun isTunRootKeepLan(context: Context): Boolean = getBoolean(context, "tun_root_keep_lan", true)
    fun setTunRootKeepLan(context: Context, on: Boolean) = setBoolean(context, "tun_root_keep_lan", on)
    /**
     * Root: the default route and DNS device-wide even while another VPN holds
     * the slot, taking its apps from it. Consent about this phone's other VPN,
     * so never in a backup.
     */
    fun isTunRootTakeDevice(context: Context): Boolean = getBoolean(context, "tun_root_take_device", false)
    fun setTunRootTakeDevice(context: Context, on: Boolean) = setBoolean(context, "tun_root_take_device", on)
    /** The device's NetBird addresses last seen under [profile], "ip,ipv6": the native VPN comes up on them before the first status. */
    fun getTunSelf(context: Context, profile: String): String = getString(context, "tun_self_$profile", "")
    fun setTunSelf(context: Context, profile: String, addrs: String) = setString(context, "tun_self_$profile", addrs)

    /**
     * Apps that bypass the VPN unless the user changed the list: banks and
     * stores that refuse a VPN, and TailSocks, a mesh client of its own whose
     * traffic must not loop through another tunnel.
     */
    val DEFAULT_TUN_EXCLUDED_APPS = setOf(
        "io.github.bropines.tailscaled",
        "io.github.bropines.tailscaled.dev",
        "ru.oneme.app",
        "com.vkontakte.android",
        "ru.vk.store.tv",
        "ru.nspk.mirpay",
        "ru.rostel",
        "com.avito.android",
    )
    fun getTunExcludedApps(context: Context): Set<String> {
        if (!prefs(context).contains("tun_excluded_apps")) return DEFAULT_TUN_EXCLUDED_APPS
        return getString(context, "tun_excluded_apps", "").split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }
    fun setTunExcludedApps(context: Context, apps: Set<String>) = setString(context, "tun_excluded_apps", apps.sorted().joinToString(","))

    /** VPN per-app routing mode: "exclude" (denylist) or "include" (allowlist). */
    const val TUN_APP_EXCLUDE = "exclude"
    const val TUN_APP_INCLUDE = "include"
    fun getTunAppMode(context: Context): String =
        if (getString(context, "tun_app_mode", TUN_APP_EXCLUDE) == TUN_APP_INCLUDE) TUN_APP_INCLUDE else TUN_APP_EXCLUDE
    fun setTunAppMode(context: Context, mode: String) = setString(context, "tun_app_mode", mode)
    fun getTunIncludedApps(context: Context): Set<String> =
        getString(context, "tun_included_apps", "").split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    fun setTunIncludedApps(context: Context, apps: Set<String>) = setString(context, "tun_included_apps", apps.sorted().joinToString(","))

    /** Auto-enable default-route transparent egress when Android Lockdown VPN is active. */
    fun isTunLockdownAuto(context: Context): Boolean = getBoolean(context, "tun_lockdown_auto", true)
    fun setTunLockdownAuto(context: Context, on: Boolean) = setBoolean(context, "tun_lockdown_auto", on)
    /** Comma-separated CIDRs carved out of the default route (Android 13+); empty, the proxy already sends the LAN direct. */
    fun getTunExcludedCIDRs(context: Context): String = getString(context, "tun_excluded_cidrs", "")
    fun setTunExcludedCIDRs(context: Context, cidrs: String) = setString(context, "tun_excluded_cidrs", cidrs.trim())
    const val DEFAULT_TUN_ADDRESS = "198.18.0.1/32"
    /** The VPN interface's IPv4 address with its prefix; a /32 drags no connected route over NetBird's. */
    fun getTunAddress(context: Context): String = getString(context, "tun_address", DEFAULT_TUN_ADDRESS).ifBlank { DEFAULT_TUN_ADDRESS }
    fun setTunAddress(context: Context, address: String) = setString(context, "tun_address", address.trim())
    /** The NetBird network's prefixes last seen under [profile], so the VPN can come up before the first status. */
    fun getTunOverlay(context: Context, profile: String): String = getString(context, "tun_overlay_$profile", "")
    fun setTunOverlay(context: Context, profile: String, prefixes: String) = setString(context, "tun_overlay_$profile", prefixes)
    val UI_SCALES = listOf(80, 90, 100, 110, 120)
    fun getUiScale(context: Context): Int =
        getString(context, "ui_scale", "100").toIntOrNull()?.takeIf { it in UI_SCALES } ?: 100
    fun setUiScale(context: Context, percent: Int) = setString(context, "ui_scale", percent.toString())

    // --- Main screen spacing ---
    const val MAIN_BLOCK_GAP_MIN = 0
    const val MAIN_BLOCK_GAP_MAX = 24
    val MAIN_BLOCK_GAPS = listOf(0, 4, 8, 12, 16, 20, 24)
    fun getMainBlockGap(context: Context): Int =
        prefs(context).getInt("main_block_gap", 16).coerceIn(MAIN_BLOCK_GAP_MIN, MAIN_BLOCK_GAP_MAX)
    fun setMainBlockGap(context: Context, dp: Int) =
        prefs(context).edit().putInt("main_block_gap", dp.coerceIn(MAIN_BLOCK_GAP_MIN, MAIN_BLOCK_GAP_MAX)).apply()

    const val MAIN_SPACER_HEIGHT_MIN = 8
    const val MAIN_SPACER_HEIGHT_MAX = 120
    val MAIN_SPACER_HEIGHTS = listOf(8, 16, 24, 40, 64, 96, 120)
    internal fun spacerHeightKey(id: String): String =
        if (id == "spacer") "main_spacer_height" else "main_spacer_height_$id"
    fun getMainSpacerHeight(context: Context, id: String = "spacer"): Int =
        prefs(context).getInt(spacerHeightKey(id), 24).coerceIn(MAIN_SPACER_HEIGHT_MIN, MAIN_SPACER_HEIGHT_MAX)
    fun setMainSpacerHeight(context: Context, dp: Int, id: String = "spacer") =
        prefs(context).edit().putInt(spacerHeightKey(id), dp.coerceIn(MAIN_SPACER_HEIGHT_MIN, MAIN_SPACER_HEIGHT_MAX)).apply()

    fun resetMainSpacing(context: Context) {
        prefs(context).edit().apply {
            remove("main_block_gap")
            MainItem.entries.filter { it.isSpacer }.forEach { remove(spacerHeightKey(it.id)) }
        }.apply()
    }

    // --- Launcher widgets ---
    const val WIDGET_SCALE_MIN = 80
    const val WIDGET_SCALE_MAX = 125
    const val WIDGET_SCALE_DEFAULT = 100
    fun getWidgetScale(context: Context): Int =
        prefs(context).getInt("widget_scale_pct", WIDGET_SCALE_DEFAULT).coerceIn(WIDGET_SCALE_MIN, WIDGET_SCALE_MAX)
    fun setWidgetScale(context: Context, pct: Int) =
        prefs(context).edit().putInt("widget_scale_pct", pct.coerceIn(WIDGET_SCALE_MIN, WIDGET_SCALE_MAX)).apply()

    /** A unique-local IPv6 address for the VPN, made once: it keeps IPv6 working for apps inside it. */
    fun getTunUla(context: Context): String {
        getString(context, "tun_ula", "").takeIf { it.isNotEmpty() }?.let { return it }
        val r = java.security.SecureRandom()
        val ula = "fd%02x:%04x:%04x::1".format(r.nextInt(256), r.nextInt(65536), r.nextInt(65536))
        setString(context, "tun_ula", ula)
        return ula
    }
}
