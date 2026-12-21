package io.github.bropines.birdsocks.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.NetAddr
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.core.RootTun
import io.github.bropines.birdsocks.core.SegmentedChipItem
import io.github.bropines.birdsocks.core.SlidingSegmentedChips
import io.github.bropines.birdsocks.core.TunRoutes
import io.github.bropines.birdsocks.core.TunVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → Tunnel mode. The Settings hub shows this section only while
 * [AVAILABLE] is true and draws [TunnelSettings] inside it; the TUN work
 * owns this file.
 */
object TunnelSection {
    const val AVAILABLE = true
}

private data class TunnelModeOption(
    val title: String,
    val icon: ImageVector,
    val description: String,
    val warning: String = description,
    val danger: Boolean = false,
)

/**
 * Proxy, VPN or Root, and each mode's own settings. Browsing a tab never
 * changes the active mode; only confirming in [ModeSwitchSheet] does.
 * Turning the VPN on or off needs no daemon restart: the daemon always answers
 * the VPN's resolver, and the tunnel follows the running daemon (TunVpnService).
 * Its settings apply at once — a changed route set or exclusion list rebuilds the VPN.
 */
@Composable
fun TunnelSettings(
    onOpenProxies: () -> Unit = {},
) {
    val context = LocalContext.current
    // The preview renderer has no VPN service and no native library; a demo draws the VPN it hands in.
    val inPreview = LocalInspectionMode.current
    val demo = LocalDemo.current
    var tunOn by remember { mutableStateOf(GlobalSettings.isTunModeEnabled(context)) }
    var askTake by remember { mutableStateOf(false) }
    var askingSwitch by remember { mutableStateOf<Int?>(null) }
    val rootState by RootTun.state.collectAsState()
    val running by TunVpnService.running.collectAsStateOr { it.vpn }
    val routes by TunVpnService.routes.collectAsStateOr { it.vpnRoutes }
    val daemon by NetbirdState.daemon.collectAsStateOr { it.daemon }
    // Re-read what other screens change (the excluded apps, SOCKS5 address) on the way back.
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()

    var engine by remember { mutableStateOf(GlobalSettings.getTunEngine(context)) }
    var vpnEngine by remember {
        mutableStateOf(vpnTabEngine(engine, GlobalSettings.getString(context, VPN_TAB_ENGINE, "")))
    }
    val rootMode = tunOn && engine == GlobalSettings.TUN_ENGINE_ROOT
    val socks5 = remember(lifecycle) { NetAddr.dialable(GlobalSettings.getSocksAddress(context)) }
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
    /** Commit the preconfigured engine only after the user confirms and grants VPN consent. */
    fun enableVpn() {
        if (engine != vpnEngine) {
            GlobalSettings.setTunEngine(context, vpnEngine)
            engine = vpnEngine
        }
        enable()
    }
    /** Root asks su here, so the root manager's prompt comes when the user picks it; a refusal changes nothing. */
    fun enableRoot() = scope.launch {
        if (withContext(Dispatchers.IO) { RootTun.isRootAvailable() }) {
            GlobalSettings.setString(context, VPN_TAB_ENGINE, vpnEngine)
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
    var settingsTab by remember { mutableIntStateOf(activeMode) }
    val target = LocalSettingTarget.current
    LaunchedEffect(target) {
        target?.entry?.let { settingsTab = tunnelSearchTab(it, activeMode) }
    }

    val otherVpnActive = remember(context, askingSwitch) {
        if (inPreview) false else runCatching { TunVpnService.otherVpnActive(context) }.getOrDefault(false)
    }

    val modes = listOf(
        TunnelModeOption(
            title = stringResource(R.string.nb_tun_mode_proxy),
            icon = Icons.Default.SwapHoriz,
            description = stringResource(R.string.nb_tun_mode_proxy_desc),
        ),
        TunnelModeOption(
            title = stringResource(R.string.nb_tun_mode_vpn),
            icon = Icons.Default.VpnLock,
            description = stringResource(R.string.nb_tun_mode_vpn_desc),
            warning = stringResource(if (otherVpnActive) R.string.nb_tun_warning_body_busy else R.string.nb_tun_warning_body),
        ),
        TunnelModeOption(
            title = stringResource(R.string.nb_tun_engine_root),
            icon = Icons.Default.Security,
            description = stringResource(R.string.nb_tun_engine_root_desc),
            warning = stringResource(R.string.nb_tun_engine_root_desc),
            danger = true,
        ),
    )

    fun chooseMode(index: Int) {
        if (index == activeMode) settingsTab = index
        else askingSwitch = index
    }

    fun switchToMode(to: Int) {
        settingsTab = to
        when (to) {
            0 -> if (tunOn) disable()
            1 -> if (!tunOn || rootMode) {
                val ask = VpnService.prepare(context)
                if (ask == null) enableVpn() else runCatching { consent.launch(ask) }.onFailure {
                    Toast.makeText(context, context.getString(R.string.nb_tun_denied), Toast.LENGTH_SHORT).show()
                }
            }
            2 -> if (!rootMode) enableRoot()
        }
    }

    ModeTileRow(Modifier.settingAnchor(stringResource(R.string.nb_tun_mode_title))) {
        modes.forEachIndexed { i, mode ->
            ModeTile(
                title = mode.title,
                icon = mode.icon,
                active = i == activeMode,
                danger = mode.danger,
                modifier = Modifier.weight(1f),
                onClick = { chooseMode(i) },
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    HelpText(modes[activeMode].description, modifier = Modifier.padding(horizontal = 4.dp))
    if (demo == null && !inPreview && tunOn && !TunVpnService.isAvailable(context)) {
        Text(
            stringResource(R.string.nb_tun_unavailable),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        )
    }
    Spacer(Modifier.height(16.dp))

    Text(
        stringResource(R.string.tunnel_mode_settings_title),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
    )
    SlidingSegmentedChips(
        items = modes.map { mode ->
            SegmentedChipItem(
                title = mode.title,
                icon = mode.icon,
                containerColor = if (mode.danger) MaterialTheme.colorScheme.errorContainer else null,
                contentColor = if (mode.danger) MaterialTheme.colorScheme.onErrorContainer else null,
            )
        },
        selectedIndex = settingsTab.coerceIn(0, modes.lastIndex),
        onOptionSelected = { settingsTab = it },
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        height = 40.dp
    )

    AnimatedVisibility(visible = settingsTab != activeMode) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .background(
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    MaterialTheme.shapes.medium
                )
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.tunnel_mode_inactive_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f).padding(vertical = 6.dp)
            )
            TextButton(onClick = { chooseMode(settingsTab) }) {
                Text(stringResource(R.string.tunnel_mode_switch_action))
            }
        }
    }

    val slideSpringInt = spring<IntOffset>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )
    val fadeSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    AnimatedContent(
        targetState = settingsTab,
        transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (slideInHorizontally(slideSpringInt) { it / 4 * dir } + fadeIn(fadeSpring)) togetherWith
                (slideOutHorizontally(slideSpringInt) { -it / 4 * dir } + fadeOut(fadeSpring))
        },
        label = "tunnelTab"
    ) { tab ->
        Column {
            if (tab == 0) {
                SettingsCard(title = modes[0].title) {
                    SettingsClickableItem(
                        title = stringResource(R.string.tunnel_proxy_listeners_title),
                        subtitle = stringResource(R.string.tunnel_proxy_listeners_desc, socks5),
                        icon = Icons.Default.SwapHoriz,
                        onClick = onOpenProxies
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    HelpText(
                        stringResource(R.string.tunnel_proxy_note),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }

            if (tab == 1 || tab == 2) {
                val showRootCard = tab == 2
                SettingsCard(stringResource(if (showRootCard) R.string.nb_tun_engine_root else R.string.nb_tun_card)) {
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
                                            "kill switch" -> R.string.np_kill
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
                    val claim = rootState?.takeIf { showRootCard && rootMode && running }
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
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                    if (!showRootCard) {
                        Spacer(Modifier.height(8.dp))
                        SlidingSegmentedChips(
                            options = listOf(
                                stringResource(R.string.nb_tun_engine_native),
                                stringResource(R.string.nb_tun_engine_socks),
                            ),
                            selectedIndex = if (vpnEngine == GlobalSettings.TUN_ENGINE_SOCKS) 1 else 0,
                            onOptionSelected = { i ->
                                val next = if (i == 1) GlobalSettings.TUN_ENGINE_SOCKS else GlobalSettings.TUN_ENGINE_NATIVE
                                if (next != vpnEngine) {
                                    vpnEngine = next
                                    if (engine == GlobalSettings.TUN_ENGINE_ROOT) {
                                        GlobalSettings.setString(context, VPN_TAB_ENGINE, next)
                                    } else {
                                        GlobalSettings.setTunEngine(context, next)
                                        engine = next
                                        if (tunOn) TunVpnService.start(context)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().settingAnchor(stringResource(R.string.nb_tun_engine_title))
                        )
                    }
                    if (!showRootCard && vpnEngine == GlobalSettings.TUN_ENGINE_SOCKS) {
                        Spacer(Modifier.height(4.dp))
                        SettingsClickableItem(
                            title = stringResource(R.string.settings_tun_uses_socks_title),
                            subtitle = stringResource(R.string.settings_tun_uses_socks_desc, socks5),
                            icon = Icons.Default.SwapHoriz,
                            onClick = onOpenProxies
                        )
                        HelpText(
                            stringResource(R.string.nb_tun_engine_socks_desc),
                            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                        )
                    } else {
                        HelpText(
                            if (showRootCard) {
                                stringResource(R.string.nb_tun_help_root)
                            } else {
                                stringResource(R.string.nb_tun_engine_native_desc) + "\n" + stringResource(R.string.nb_tun_help_native)
                            },
                            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                        )
                    }

                    if (showRootCard) {
                        var keepLan by remember { mutableStateOf(GlobalSettings.isTunRootKeepLan(context)) }
                        SettingsSwitchItem(
                            stringResource(R.string.nb_tun_root_lan_title),
                            stringResource(R.string.nb_tun_root_lan_desc),
                            Icons.Default.Lan,
                            keepLan
                        ) {
                            GlobalSettings.setTunRootKeepLan(context, it); keepLan = it
                            TunVpnService.start(context)
                        }
                        var take by remember { mutableStateOf(GlobalSettings.isTunRootTakeDevice(context)) }
                        SettingsSwitchItem(
                            stringResource(R.string.nb_tun_root_take_title),
                            stringResource(R.string.nb_tun_root_take_desc),
                            Icons.Default.PriorityHigh,
                            take
                        ) {
                            if (it) askTake = true else {
                                GlobalSettings.setTunRootTakeDevice(context, false); take = false
                                TunVpnService.start(context)
                            }
                        }
                        if (askTake) AppAlertDialog(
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
                            dismissButton = {
                                TextButton(onClick = { askTake = false }) { Text(stringResource(R.string.action_cancel)) }
                            }
                        )
                    }
                    var routeAll by remember { mutableStateOf(GlobalSettings.isTunRouteAll(context)) }
                    SettingsSwitchItem(
                        stringResource(R.string.nb_tun_route_all_title),
                        stringResource(R.string.nb_tun_route_all_desc),
                        Icons.Default.Route,
                        routeAll
                    ) {
                        GlobalSettings.setTunRouteAll(context, it); routeAll = it
                        TunVpnService.start(context)
                    }
                    if (!showRootCard) {
                        var lockdownAuto by remember { mutableStateOf(GlobalSettings.isTunLockdownAuto(context)) }
                        SettingsSwitchItem(
                            stringResource(R.string.nb_tun_lockdown_auto),
                            stringResource(R.string.nb_tun_lockdown_auto_desc),
                            Icons.Default.Security,
                            lockdownAuto
                        ) {
                            GlobalSettings.setTunLockdownAuto(context, it); lockdownAuto = it
                            TunVpnService.start(context)
                        }
                    }
                    var ipv6 by remember { mutableStateOf(GlobalSettings.isTunIpv6Enabled(context)) }
                    SettingsSwitchItem(
                        stringResource(R.string.nb_tun_ipv6_title),
                        stringResource(R.string.nb_tun_ipv6_desc),
                        Icons.Default.Language,
                        ipv6
                    ) {
                        GlobalSettings.setTunIpv6Enabled(context, it); ipv6 = it
                        TunVpnService.start(context)
                    }
                    var appMode by remember { mutableStateOf(GlobalSettings.getTunAppMode(context)) }
                    if (!showRootCard) {
                        val appModes = listOf(GlobalSettings.TUN_APP_EXCLUDE, GlobalSettings.TUN_APP_INCLUDE)
                        val appModeLabels = listOf(
                            stringResource(R.string.nb_tun_app_mode_exclude),
                            stringResource(R.string.nb_tun_app_mode_include),
                        )
                        SlidingSegmentedChips(
                            appModeLabels,
                            appModes.indexOf(appMode).coerceAtLeast(0),
                            { i ->
                                val next = appModes[i]
                                GlobalSettings.setTunAppMode(context, next); appMode = next
                                TunVpnService.start(context)
                            },
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                    val include = useAppAllowlist(showRootCard, appMode)
                    val selectedAppCount = remember(lifecycle, include) {
                        if (include) GlobalSettings.getTunIncludedApps(context).size
                        else GlobalSettings.getTunExcludedApps(context).size
                    }
                    SettingsClickableItem(
                        title = stringResource(if (!include) R.string.nb_tun_apps_title else R.string.tun_included_apps_title),
                        modifier = if (include) Modifier.settingAnchor(stringResource(R.string.nb_tun_apps_title)) else Modifier,
                        subtitle = stringResource(
                            when {
                                include -> R.string.tun_included_apps_desc
                                showRootCard -> R.string.tun_root_apps_desc
                                else -> R.string.nb_tun_apps_desc
                            }, selectedAppCount
                        ),
                        icon = Icons.Default.Apps
                    ) { context.startActivity(TunExcludedAppsActivity.intent(context, include)) }
                    var cidrs by remember { mutableStateOf(GlobalSettings.getTunExcludedCIDRs(context)) }
                    SettingsEditItem(
                        stringResource(R.string.nb_tun_cidrs_title),
                        cidrs,
                        Icons.Default.Block,
                        placeholder = stringResource(R.string.nb_tun_cidrs_hint),
                        description = stringResource(R.string.nb_tun_cidrs_desc)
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
                    if (!showRootCard && vpnEngine == GlobalSettings.TUN_ENGINE_SOCKS) SettingsEditItem(
                        stringResource(R.string.nb_tun_address_title),
                        address,
                        Icons.Default.SettingsEthernet,
                        placeholder = GlobalSettings.DEFAULT_TUN_ADDRESS,
                        description = stringResource(R.string.nb_tun_address_desc)
                    ) { v ->
                        val value = v.trim().ifEmpty { GlobalSettings.DEFAULT_TUN_ADDRESS }
                        val withPrefix = if ('/' in value) value else "$value/32"
                        if (io.github.bropines.birdsocks.core.hevAddress(withPrefix) == null) {
                            Toast.makeText(context, context.getString(R.string.nb_tun_address_invalid, v), Toast.LENGTH_SHORT).show()
                        } else {
                            GlobalSettings.setTunAddress(context, withPrefix)
                            address = GlobalSettings.getTunAddress(context)
                            TunVpnService.start(context)
                        }
                    }
                }
            }
        }
    }

    askingSwitch?.let { to ->
        val mode = modes[to]
        ModeSwitchSheet(
            title = stringResource(R.string.tunnel_mode_switch_title, mode.title),
            icon = mode.icon,
            body = mode.warning,
            danger = mode.danger,
            onConfirm = { switchToMode(to) },
            onDismiss = { askingSwitch = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeSwitchSheet(
    title: String,
    icon: ImageVector,
    body: String,
    danger: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = if (danger) scheme.error else scheme.primary
    AppModalSheet(onDismissRequest = onDismiss) {
        SheetHeader(title = title, onClose = onDismiss)
        SheetScrollBody {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(56.dp)
                    .background(accent.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
            }
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SheetActionRow {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
            Button(
                onClick = { onConfirm(); onDismiss() },
                colors = if (danger) {
                    ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.tunnel_mode_switch_confirm), fontWeight = FontWeight.Bold)
            }
        }
    }
}


// Root routes by UID with exclusions only. Preserve the VPN preference while editing Root.
internal fun useAppAllowlist(root: Boolean, mode: String): Boolean =
    !root && mode == GlobalSettings.TUN_APP_INCLUDE

internal fun tunnelSearchTab(entry: SettingEntry, activeMode: Int): Int = when {
    entry.id == "tun_proxy_listeners" -> 0
    entry.needs == Need.TUN_ROOT -> 2
    entry.needs == Need.TUN_VPN || entry.needs == Need.TUN_SOCKS -> 1
    entry.needs == Need.TUN_MODE -> if (activeMode == 2) 2 else 1
    else -> activeMode
}

internal const val VPN_TAB_ENGINE = "tun_vpn_engine"

internal fun vpnTabEngine(engine: String, saved: String): String {
    val candidate = if (engine == GlobalSettings.TUN_ENGINE_ROOT) saved else engine
    return if (candidate == GlobalSettings.TUN_ENGINE_SOCKS) candidate else GlobalSettings.TUN_ENGINE_NATIVE
}
