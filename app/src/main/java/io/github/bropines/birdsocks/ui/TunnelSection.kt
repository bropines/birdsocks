package io.github.bropines.birdsocks.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.NetAddr
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.core.RootTun
import io.github.bropines.birdsocks.core.SlidingSegmentedChips
import io.github.bropines.birdsocks.core.TunRoutes
import io.github.bropines.birdsocks.core.TunVpnService

/**
 * Settings → Tunnel mode. The Settings hub shows this section only while
 * [AVAILABLE] is true and draws [TunnelSettings] inside it; the TUN work
 * owns this file.
 */
object TunnelSection {
    const val AVAILABLE = true
}

/**
 * Proxy, VPN or Root, and the VPN's own settings. Turning the VPN on or off needs
 * no daemon restart: the daemon always answers the VPN's resolver, and the
 * tunnel follows the running daemon (TunVpnService). Its settings apply at
 * once — a changed route set or exclusion list rebuilds the VPN.
 */
@Composable
fun ColumnScope.TunnelSettings() {
    val context = LocalContext.current
    // The preview renderer has no VPN service and no native library; a demo draws the VPN it hands in.
    val inPreview = LocalInspectionMode.current
    val demo = LocalDemo.current
    var tunOn by remember { mutableStateOf(GlobalSettings.isTunModeEnabled(context)) }
    var askSlot by remember { mutableStateOf(false) }
    var askTake by remember { mutableStateOf(false) }
    val rootState by RootTun.state.collectAsState()
    val running by TunVpnService.running.collectAsStateOr { it.vpn }
    val routes by TunVpnService.routes.collectAsStateOr { it.vpnRoutes }
    val daemon by NetbirdState.daemon.collectAsStateOr { it.daemon }
    // Re-read what other screens change (the excluded apps) on the way back.
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()

    var engine by remember { mutableStateOf(GlobalSettings.getTunEngine(context)) }
    val rootMode = tunOn && engine == GlobalSettings.TUN_ENGINE_ROOT
    val scope = rememberCoroutineScope()

    fun enable() {
        GlobalSettings.setTunModeEnabled(context, true)
        tunOn = true
        TunVpnService.clearConsentNotice(context)
        TunVpnService.start(context)
    }
    fun disable() {
        GlobalSettings.setTunModeEnabled(context, false)
        tunOn = false
        TunVpnService.stop(waitMs = 0)
    }
    /** VPN through Android's slot, once the slot warning and the consent are through; from Root, the native engine. */
    fun enableVpn() {
        if (engine == GlobalSettings.TUN_ENGINE_ROOT) {
            GlobalSettings.setTunEngine(context, GlobalSettings.TUN_ENGINE_NATIVE)
            engine = GlobalSettings.TUN_ENGINE_NATIVE
        }
        enable()
    }
    /** Root asks su here, so the root manager's prompt comes when the user picks it; a refusal changes nothing. */
    fun enableRoot() = scope.launch {
        if (withContext(Dispatchers.IO) { RootTun.isRootAvailable() }) {
            GlobalSettings.setTunEngine(context, GlobalSettings.TUN_ENGINE_ROOT)
            engine = GlobalSettings.TUN_ENGINE_ROOT
            enable()
        } else {
            Toast.makeText(context, context.getString(R.string.nb_tun_root_denied), Toast.LENGTH_LONG).show()
        }
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) enableVpn()
        else Toast.makeText(context, context.getString(R.string.nb_tun_denied), Toast.LENGTH_SHORT).show()
    }

    val activeMode = when {
        !tunOn -> 0
        rootMode -> 2
        else -> 1
    }
    var viewedMode by remember { androidx.compose.runtime.mutableIntStateOf(activeMode) }
    val proxyLabel = stringResource(R.string.nb_tun_mode_proxy)
    val vpnLabel = stringResource(R.string.nb_tun_mode_vpn)
    val rootLabel = stringResource(R.string.nb_tun_engine_root)

    SettingsCard(stringResource(R.string.nb_tun_mode_title)) {
        ModeTileRow(Modifier.settingAnchor(stringResource(R.string.nb_tun_mode_title))) {
            ModeTile(
                title = proxyLabel,
                icon = Icons.Default.Lan,
                active = activeMode == 0,
                viewing = viewedMode == 0,
                modifier = Modifier.weight(1f),
            ) { viewedMode = 0 }
            ModeTile(
                title = vpnLabel,
                icon = Icons.Default.VpnLock,
                active = activeMode == 1,
                viewing = viewedMode == 1,
                modifier = Modifier.weight(1f),
            ) { viewedMode = 1 }
            ModeTile(
                title = rootLabel,
                icon = Icons.Default.AdminPanelSettings,
                active = activeMode == 2,
                viewing = viewedMode == 2,
                danger = true,
                modifier = Modifier.weight(1f),
            ) { viewedMode = 2 }
        }
        Spacer(Modifier.height(10.dp))
        HelpText(
            stringResource(
                when (viewedMode) {
                    0 -> R.string.nb_tun_mode_proxy_desc
                    2 -> R.string.nb_tun_engine_root_desc
                    else -> R.string.nb_tun_mode_vpn_desc
                }
            )
        )
        if (viewedMode != activeMode) {
            Spacer(Modifier.height(10.dp))
            val targetLabel = when (viewedMode) {
                0 -> proxyLabel
                2 -> rootLabel
                else -> vpnLabel
            }
            Button(
                onClick = {
                    when (viewedMode) {
                        0 -> if (tunOn) disable()
                        1 -> if (!tunOn || rootMode) askSlot = true
                        2 -> if (!rootMode) enableRoot()
                    }
                },
                colors = if (viewedMode == 2) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                else ButtonDefaults.buttonColors(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.nb_mode_switch_to, targetLabel))
            }
        }
        if (demo == null && !inPreview && tunOn && !TunVpnService.isAvailable(context)) {
            Text(
                stringResource(R.string.nb_tun_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }

    val showRootCard = viewedMode == 2 || (viewedMode == activeMode && rootMode)
    if (viewedMode == 1 || viewedMode == 2 || tunOn) SettingsCard(stringResource(if (showRootCard) R.string.nb_tun_engine_root else R.string.nb_tun_card)) {
        val needsConsent = remember(running, daemon, lifecycle) {
            !inPreview && !rootMode && VpnService.prepare(context) != null
        }
        val state = when {
            running -> {
                val how = routes?.defaultReason?.let { reason ->
                    stringResource(
                        R.string.nb_tun_routes_all,
                        stringResource(
                            when (reason) {
                                "exit node" -> R.string.nb_tun_reason_exit
                                "domain route" -> R.string.nb_tun_reason_domain
                                else -> R.string.nb_tun_reason_all
                            }
                        )
                    )
                } ?: stringResource(R.string.nb_tun_routes_split)
                stringResource(R.string.nb_tun_status_up, how)
            }
            needsConsent -> stringResource(R.string.nb_tun_status_consent)
            else -> stringResource(R.string.nb_tun_status_waiting)
        }
        Text(
            state,
            style = MaterialTheme.typography.bodyMedium,
            color = if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Root says what it claims: beside another VPN it routes less, and says so.
        val claim = rootState?.takeIf { rootMode && running }
        if (claim != null) {
            val text = when (claim.mode) {
                RootTun.Mode.Own -> null
                RootTun.Mode.Shared -> stringResource(R.string.nb_tun_root_shared)
                RootTun.Mode.Yield -> stringResource(R.string.nb_tun_root_yield)
                RootTun.Mode.Override -> stringResource(R.string.nb_tun_root_override)
            }
            val dns = when (claim.dns) {
                "hold" -> stringResource(R.string.nb_tun_root_dns_hold)
                "unhealthy" -> stringResource(R.string.nb_tun_root_dns_unhealthy)
                else -> null
            }
            listOfNotNull(text, dns).forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (!showRootCard) {
            Spacer(Modifier.height(8.dp))
            SlidingSegmentedChips(
                options = listOf(stringResource(R.string.nb_tun_engine_native), stringResource(R.string.nb_tun_engine_socks)),
                selectedIndex = if (engine == GlobalSettings.TUN_ENGINE_SOCKS) 1 else 0,
                onOptionSelected = { i ->
                    val next = if (i == 1) GlobalSettings.TUN_ENGINE_SOCKS else GlobalSettings.TUN_ENGINE_NATIVE
                    if (next != engine) {
                        GlobalSettings.setTunEngine(context, next)
                        engine = next
                        if (tunOn) TunVpnService.start(context)
                    }
                },
                modifier = Modifier.fillMaxWidth().settingAnchor(stringResource(R.string.nb_tun_engine_title))
            )
        }
        HelpText(
            when {
                showRootCard -> stringResource(R.string.nb_tun_help_root)
                engine == GlobalSettings.TUN_ENGINE_SOCKS -> stringResource(R.string.nb_tun_engine_socks_desc) + "\n" +
                    stringResource(R.string.nb_tun_help, NetAddr.dialable(GlobalSettings.getSocksAddress(context)))
                else -> stringResource(R.string.nb_tun_engine_native_desc) + "\n" + stringResource(R.string.nb_tun_help_native)
            },
            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
        )

        if (showRootCard) {
            var keepLan by remember { mutableStateOf(GlobalSettings.isTunRootKeepLan(context)) }
            SettingsSwitchItem(stringResource(R.string.nb_tun_root_lan_title), stringResource(R.string.nb_tun_root_lan_desc), Icons.Default.Lan, keepLan) {
                GlobalSettings.setTunRootKeepLan(context, it); keepLan = it
                TunVpnService.start(context)
            }
            var take by remember { mutableStateOf(GlobalSettings.isTunRootTakeDevice(context)) }
            SettingsSwitchItem(stringResource(R.string.nb_tun_root_take_title), stringResource(R.string.nb_tun_root_take_desc), Icons.Default.PriorityHigh, take) {
                if (it) askTake = true else {
                    GlobalSettings.setTunRootTakeDevice(context, false); take = false
                    TunVpnService.start(context)
                }
            }
            if (askTake) AlertDialog(
                onDismissRequest = { askTake = false },
                title = { Text(stringResource(R.string.nb_tun_root_take_confirm_title)) },
                text = { Text(stringResource(R.string.nb_tun_root_take_confirm_body)) },
                confirmButton = {
                    Button(onClick = {
                        askTake = false
                        GlobalSettings.setTunRootTakeDevice(context, true); take = true
                        TunVpnService.start(context)
                    }) { Text(stringResource(R.string.nb_tun_root_take_confirm)) }
                },
                dismissButton = { TextButton(onClick = { askTake = false }) { Text(stringResource(R.string.action_cancel)) } }
            )
        }
        var routeAll by remember { mutableStateOf(GlobalSettings.isTunRouteAll(context)) }
        SettingsSwitchItem(stringResource(R.string.nb_tun_route_all_title), stringResource(R.string.nb_tun_route_all_desc), Icons.Default.Route, routeAll) {
            GlobalSettings.setTunRouteAll(context, it); routeAll = it
            TunVpnService.start(context)
        }
        var lockdownAuto by remember { mutableStateOf(GlobalSettings.isTunLockdownAuto(context)) }
        SettingsSwitchItem(stringResource(R.string.nb_tun_lockdown_auto), stringResource(R.string.nb_tun_lockdown_auto_desc), Icons.Default.Security, lockdownAuto) {
            GlobalSettings.setTunLockdownAuto(context, it); lockdownAuto = it
            TunVpnService.start(context)
        }
        var ipv6 by remember { mutableStateOf(GlobalSettings.isTunIpv6Enabled(context)) }
        SettingsSwitchItem(stringResource(R.string.nb_tun_ipv6_title), stringResource(R.string.nb_tun_ipv6_desc), Icons.Default.Language, ipv6) {
            GlobalSettings.setTunIpv6Enabled(context, it); ipv6 = it
            TunVpnService.start(context)
        }
        var appMode by remember { mutableStateOf(GlobalSettings.getTunAppMode(context)) }
        val appModes = listOf(GlobalSettings.TUN_APP_EXCLUDE, GlobalSettings.TUN_APP_INCLUDE)
        val appModeLabels = listOf(
            stringResource(R.string.nb_tun_app_mode_exclude),
            stringResource(R.string.nb_tun_app_mode_include),
        )
        SlidingSegmentedChips(appModeLabels, appModes.indexOf(appMode).coerceAtLeast(0), { i ->
            val next = appModes[i]
            GlobalSettings.setTunAppMode(context, next); appMode = next
            TunVpnService.start(context)
        }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
        val selectedAppCount = remember(lifecycle, appMode) {
            if (appMode == GlobalSettings.TUN_APP_INCLUDE) GlobalSettings.getTunIncludedApps(context).size
            else GlobalSettings.getTunExcludedApps(context).size
        }
        SettingsClickableItem(
            title = stringResource(R.string.nb_tun_apps_title),
            subtitle = stringResource(R.string.nb_tun_apps_desc, selectedAppCount),
            icon = Icons.Default.Apps
        ) { context.startActivity(Intent(context, TunExcludedAppsActivity::class.java)) }
        var cidrs by remember { mutableStateOf(GlobalSettings.getTunExcludedCIDRs(context)) }
        SettingsEditItem(
            stringResource(R.string.nb_tun_cidrs_title), cidrs, Icons.Default.Block,
            placeholder = stringResource(R.string.nb_tun_cidrs_hint), description = stringResource(R.string.nb_tun_cidrs_desc)
        ) { v ->
            val list = v.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val bad = list.firstOrNull { TunRoutes.normalize(it) == null }
            if (bad != null) {
                Toast.makeText(context, context.getString(R.string.nb_tun_address_invalid, bad), Toast.LENGTH_SHORT).show()
            } else {
                GlobalSettings.setTunExcludedCIDRs(context, list.joinToString(","))
                cidrs = GlobalSettings.getTunExcludedCIDRs(context)
                TunVpnService.start(context)
            }
        }
        var address by remember { mutableStateOf(GlobalSettings.getTunAddress(context)) }
        // The native interface takes NetBird's address.
        if (engine == GlobalSettings.TUN_ENGINE_SOCKS) SettingsEditItem(
            stringResource(R.string.nb_tun_address_title), address, Icons.Default.SettingsEthernet,
            placeholder = GlobalSettings.DEFAULT_TUN_ADDRESS, description = stringResource(R.string.nb_tun_address_desc)
        ) { v ->
            val value = v.trim().ifEmpty { GlobalSettings.DEFAULT_TUN_ADDRESS }
            val withPrefix = if ('/' in value) value else "$value/32"
            if (':' in value || TunRoutes.normalize(withPrefix) == null || withPrefix.substringAfter('/').toInt() !in 1..32) {
                Toast.makeText(context, context.getString(R.string.nb_tun_address_invalid, v), Toast.LENGTH_SHORT).show()
            } else {
                GlobalSettings.setTunAddress(context, withPrefix)
                address = GlobalSettings.getTunAddress(context)
                TunVpnService.start(context)
            }
        }
    }

    if (askSlot) {
        val busy = remember { TunVpnService.otherVpnActive(context) }
        AlertDialog(
            onDismissRequest = { askSlot = false },
            title = { Text(context.getString(R.string.nb_tun_warning_title)) },
            text = { Text(context.getString(if (busy) R.string.nb_tun_warning_body_busy else R.string.nb_tun_warning_body)) },
            confirmButton = {
                Button(onClick = {
                    askSlot = false
                    val ask = VpnService.prepare(context)
                    if (ask == null) enableVpn() else runCatching { consent.launch(ask) }.onFailure {
                        Toast.makeText(context, context.getString(R.string.nb_tun_denied), Toast.LENGTH_SHORT).show()
                    }
                }) { Text(context.getString(R.string.nb_tun_warning_confirm)) }
            },
            dismissButton = { TextButton(onClick = { askSlot = false }) { Text(context.getString(R.string.action_cancel)) } }
        )
    }
}
