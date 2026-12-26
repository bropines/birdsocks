package io.github.bropines.birdsocks.ui.settings

import android.widget.Toast
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.NetAddr
import io.github.bropines.birdsocks.core.ProxyRules
import io.github.bropines.birdsocks.ui.AppModalSheet
import io.github.bropines.birdsocks.ui.HelpText
import io.github.bropines.birdsocks.ui.SettingsClickableItem
import io.github.bropines.birdsocks.ui.SheetActionRow
import io.github.bropines.birdsocks.ui.SheetHeader
import io.github.bropines.birdsocks.ui.SheetScrollBody
import io.github.bropines.birdsocks.ui.ConnectionCopy
import io.github.bropines.birdsocks.ui.ConnectionTabs
import io.github.bropines.birdsocks.ui.CopyAction
import io.github.bropines.birdsocks.ui.CopyPart
import io.github.bropines.birdsocks.ui.EndpointField
import io.github.bropines.birdsocks.ui.ModeChoice
import io.github.bropines.birdsocks.ui.SettingsCard
import io.github.bropines.birdsocks.ui.SettingsEditItem
import io.github.bropines.birdsocks.ui.SettingsSwitchItem
import io.github.bropines.birdsocks.ui.generateRandomString
import io.github.bropines.birdsocks.ui.localEndpoint
import io.github.bropines.birdsocks.ui.settingAnchor

/** Settings → Local proxies: the SOCKS5 proxy, its link, and sharing it on the Wi-Fi last. */
@Composable
internal fun ProxiesSection(env: SettingsEnv) {
    val context = LocalContext.current
    var socksAddress by remember { mutableStateOf(GlobalSettings.getSocksAddress(context)) }
    var rules by remember { mutableStateOf(ProxyRules.load(context)) }
    var editingRules by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf(GlobalSettings.getSocksUser(context)) }
    var pass by remember { mutableStateOf(GlobalSettings.getSocksPass(context)) }
    var lan by remember { mutableStateOf(GlobalSettings.isSocksLanShared(context)) }
    // The Wi-Fi, Ethernet or hotspot address. Not the NetBird one: the proxies
    // stay off the overlay (patch 07), so a peer could not use it there.
    val lanIp = if (lan) rememberLanAddress() else null

    SettingsCard(stringResource(R.string.nb_socks_title), note = stringResource(R.string.settings_note_restart)) {
        if (localEndpoint(socksAddress) != null) {
            ConnectionCopy(
                scope = "SOCKS5",
                address = socksAddress,
                user = user,
                password = pass,
                proxyTabs = true,
                lan = lanIp.takeIf { lan },
                sagerLink = true,
                portUnavailable = rules::usesPort,
                modifier = Modifier.settingAnchor(stringResource(R.string.nb_settings_socks_address)),
                onAddress = { v ->
                    env.startSetting {
                        GlobalSettings.setSocksAddress(context, v)
                        socksAddress = GlobalSettings.getSocksAddress(context)
                    }
                },
                onUser = { v ->
                    env.startSetting {
                        GlobalSettings.setSocksUser(context, v.trim())
                        user = v.trim()
                    }
                },
                onPassword = { v ->
                    env.startSetting {
                        GlobalSettings.setSocksPass(context, v.trim())
                        pass = v.trim()
                    }
                }
            )
        } else {
            SettingsEditItem(
                stringResource(R.string.nb_settings_socks_address), socksAddress, Icons.Default.SettingsEthernet,
                placeholder = GlobalSettings.DEFAULT_SOCKS_ADDRESS, description = stringResource(R.string.nb_settings_loopback_desc),
                onAction = { GlobalSettings.randomLoopback(GlobalSettings.getSocksPort(context)) }, actionIcon = Icons.Default.Casino
            ) { v ->
                if (!GlobalSettings.isLoopbackAddress(v.trim())) {
                    Toast.makeText(context, context.getString(R.string.nb_settings_bad_loopback), Toast.LENGTH_SHORT).show()
                } else if (rules.usesPort(NetAddr.port(v.trim()) ?: 0)) {
                    Toast.makeText(context, context.getString(R.string.proxy_rules_conflict), Toast.LENGTH_SHORT).show()
                } else env.startSetting { GlobalSettings.setSocksAddress(context, v); socksAddress = GlobalSettings.getSocksAddress(context) }
            }
            SettingsEditItem(
                stringResource(R.string.nb_settings_socks_user), user, Icons.Default.Person,
                description = stringResource(R.string.nb_settings_socks_auth_desc),
                onAction = { generateRandomString(8) }, actionIcon = Icons.Default.Casino
            ) { env.startSetting { GlobalSettings.setSocksUser(context, it.trim()); user = it.trim() } }
            SettingsEditItem(
                stringResource(R.string.nb_settings_socks_pass), pass, Icons.Default.Password, password = true,
                description = stringResource(R.string.nb_settings_socks_auth_desc),
                onAction = { generateRandomString(16) }, actionIcon = Icons.Default.Casino
            ) { env.startSetting { GlobalSettings.setSocksPass(context, it.trim()); pass = it.trim() } }
        }
        // Authentication takes both fields or neither; one alone is ignored,
        // and saying so here beats a proxy that quietly accepts anyone while
        // the user believes it is locked.
        if (user.isBlank() != pass.isBlank()) {
            Text(
                stringResource(R.string.settings_socks5_auth_needs_both),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp)
            )
        }
    }

    SettingsCard(stringResource(R.string.proxy_rules_section), note = stringResource(R.string.settings_note_restart)) {
        SettingsClickableItem(
            stringResource(R.string.proxy_rules_title),
            if (rules == ProxyRules()) stringResource(R.string.proxy_rules_desc)
            else stringResource(
                R.string.proxy_rules_summary,
                rules.httpPort.ifEmpty { "—" },
                rules.extraSocks.split(',').count { it.isNotBlank() },
                rules.domains.split(',').count { it.isNotBlank() },
            ),
            Icons.Default.Route,
        ) { editingRules = true }
    }
    if (editingRules) {
        ProxyRulesEditor(rules, GlobalSettings.getSocksPort(context), onDismiss = { editingRules = false }) { updated ->
            env.startSetting {
                updated.save(context)
                rules = updated
            }
            editingRules = false
        }
    }

    // Last in the section on purpose: the one switch here that opens the
    // proxy above to anyone on the same Wi-Fi.
    SettingsCard(stringResource(R.string.settings_sect_lan), note = stringResource(R.string.settings_note_restart)) {
        SettingsSwitchItem(
            stringResource(R.string.nb_settings_socks_lan),
            if (lan) stringResource(R.string.settings_lan_access_listening) else stringResource(R.string.nb_settings_socks_lan_desc),
            Icons.Default.Wifi,
            lan
        ) { env.startSetting { GlobalSettings.setSocksLanShared(context, it); lan = it } }

        // Keep the switch stationary and reveal the addresses and warning as one block.
        AnimatedVisibility(
            visible = lan,
            enter = expandVertically(tween(260), expandFrom = Alignment.Top),
            exit = shrinkVertically(tween(260), shrinkTowards = Alignment.Top)
        ) {
            Column(Modifier.fillMaxWidth()) {
                LanEndpoints(
                    networks = listOf(stringResource(R.string.settings_lan_endpoint_lan) to lanIp),
                    ports = listOf("SOCKS5" to GlobalSettings.getSocksPort(context))
                )
                if (user.isEmpty() || pass.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f), MaterialTheme.shapes.small)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.settings_lan_access_no_auth_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }
    }
}

/**
 * TailSocks-style LAN endpoints: host field with copy action and per-port
 * copy buttons (port + Host & port).
 */
@Composable
private fun LanEndpoints(
    networks: List<Pair<String, String?>>,
    ports: List<Pair<String, Int>>,
) {
    if (networks.isEmpty()) return
    var selected by rememberSaveable(networks.size) { mutableIntStateOf(0) }
    val index = selected.coerceIn(networks.indices)
    val (network, host) = networks[index]
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        if (networks.size > 1) {
            ConnectionTabs(networks.mapIndexed { i, (name, _) ->
                ModeChoice(i, name, if (i == 0) Icons.Default.Wifi else Icons.Default.Apps)
            }, index) { selected = it }
        }
        if (host == null) {
            Text(
                stringResource(R.string.settings_lan_endpoint_none),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }
        EndpointField(
            network,
            if (networks.size == 1) network else stringResource(R.string.copy_ip_address),
            host,
            Modifier.fillMaxWidth(),
            edit = null,
            lanHost = host,
        )
        val portLabel = stringResource(R.string.settings_control_proxy_port)
        val endpointLabel = stringResource(R.string.copy_endpoint)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            val stacked = maxWidth < 270.dp * scale
            val portWidth = 48.dp + 48.dp * scale
            Column {
                for ((name, port) in ports) {
                    val endpoint = CopyPart(endpointLabel, "$host:$port", lanHost = host)
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp).height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            name,
                            if (stacked) Modifier.weight(1f) else Modifier.width(64.dp * scale),
                            style = MaterialTheme.typography.labelLarge
                        )
                        CopyAction(
                            CopyPart(portLabel, port.toString()),
                            name,
                            Modifier.width(portWidth).fillMaxHeight(),
                            caption = port.toString()
                        )
                        if (!stacked) CopyAction(
                            endpoint,
                            name,
                            Modifier.weight(1f).fillMaxHeight(),
                            caption = endpointLabel,
                            leading = Icons.Default.ContentCopy
                        )
                    }
                    if (stacked) CopyAction(
                        endpoint,
                        name,
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        caption = endpointLabel,
                        leading = Icons.Default.ContentCopy
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ProxyRulesEditor(initial: ProxyRules, primary: Int, onDismiss: () -> Unit, onSave: (ProxyRules) -> Unit) {
    var draft by remember(initial) {
        mutableStateOf(initial.copy(extraSocks = initial.extraSocks.replace(',', '\n'), domains = initial.domains.replace(',', '\n')))
    }
    val (rules, error) = remember(draft, primary) { draft.check(primary) }
    val conflict = error == ProxyRules.Error.PORT_CONFLICT
    AppModalSheet(onDismissRequest = onDismiss) {
        SheetHeader(title = stringResource(R.string.proxy_rules_title), onClose = onDismiss)
        SheetScrollBody {
            HelpText(stringResource(R.string.proxy_rules_local))
            OutlinedTextField(
                value = draft.httpPort,
                onValueChange = { draft = draft.copy(httpPort = it) },
                label = { Text(stringResource(R.string.proxy_rules_http)) },
                placeholder = { Text("8080") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                isError = error == ProxyRules.Error.HTTP || conflict,
                modifier = Modifier.fillMaxWidth(),
            )
            HelpText(stringResource(R.string.proxy_rules_modes))
            OutlinedTextField(
                value = draft.extraSocks,
                onValueChange = { draft = draft.copy(extraSocks = it) },
                label = { Text(stringResource(R.string.proxy_rules_socks)) },
                placeholder = { Text("1081:direct\n1082:netbird") },
                minLines = 2,
                maxLines = 8,
                isError = error == ProxyRules.Error.SOCKS || conflict,
                modifier = Modifier.fillMaxWidth(),
            )
            HelpText(stringResource(R.string.proxy_rules_match))
            OutlinedTextField(
                value = draft.domains,
                onValueChange = { draft = draft.copy(domains = it) },
                label = { Text(stringResource(R.string.proxy_rules_domains)) },
                placeholder = { Text("example.org:netbird\npublic.example.org:direct") },
                minLines = 2,
                maxLines = 8,
                isError = error == ProxyRules.Error.DOMAIN,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (error != null) {
            val message = when (error) {
                ProxyRules.Error.HTTP -> R.string.proxy_rules_bad_http
                ProxyRules.Error.SOCKS -> R.string.proxy_rules_bad_socks
                ProxyRules.Error.PORT_CONFLICT -> R.string.proxy_rules_conflict
                ProxyRules.Error.DOMAIN -> R.string.proxy_rules_bad_domain
            }
            Text(stringResource(message), Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.error)
        }
        SheetActionRow {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            Button(enabled = error == null, onClick = { onSave(rules) }) { Text(stringResource(R.string.action_save)) }
        }
    }
}

/** Watch physical networks too when a VPN is the default network. */
@Composable
internal fun rememberLanAddress(): String? {
    val context = LocalContext.current
    var ip by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(context) {
        val updates = Channel<Unit>(Channel.CONFLATED)
        val job = scope.launch {
            for (event in updates) ip = withContext(Dispatchers.IO) { NetAddr.lanIpv4() }
        }
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val observer = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) { updates.trySend(Unit) }
            override fun onLost(network: Network) { updates.trySend(Unit) }
        }
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
        val registered = runCatching { manager?.registerNetworkCallback(request, observer) }.isSuccess
        updates.trySend(Unit)
        onPauseOrDispose {
            if (registered) runCatching { manager?.unregisterNetworkCallback(observer) }
            updates.close()
            job.cancel()
            ip = null
        }
    }
    return ip
}
