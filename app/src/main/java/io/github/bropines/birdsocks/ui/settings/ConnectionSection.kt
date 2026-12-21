package io.github.bropines.birdsocks.ui.settings

import io.github.bropines.birdsocks.ui.settingAnchor
import android.widget.Toast
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.bropines.birdsocks.core.ControlProxyDraft
import io.github.bropines.birdsocks.ui.LocalSettingTarget
import io.github.bropines.birdsocks.ui.Need
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.ByeDpiProxy
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.SlidingSegmentedChips
import io.github.bropines.birdsocks.ui.HelpText
import io.github.bropines.birdsocks.ui.LocalDemo
import io.github.bropines.birdsocks.ui.ModeTile
import io.github.bropines.birdsocks.ui.ModeTileRow
import io.github.bropines.birdsocks.ui.SettingsCard
import io.github.bropines.birdsocks.ui.SettingsEditItem
import io.github.bropines.birdsocks.ui.SettingsSwitchItem
import kotlinx.serialization.json.put

/** Settings → Connection: how peers connect (BirdSocks' start options), and the overlay's addresses and packets (the profile's). */
@Composable
internal fun ConnectionSection(env: SettingsEnv) {
    val context = LocalContext.current
    val cfg = env.config

    SettingsCard(stringResource(R.string.settings_card_peers), note = stringResource(R.string.settings_note_restart)) {
        var lazy by remember { mutableStateOf(GlobalSettings.getLazyConn(context)) }
        val lazyValues = listOf("", "on", "off")
        Column(Modifier.settingAnchor(stringResource(R.string.nb_settings_lazy), outset = 6.dp)) {
            Text(stringResource(R.string.nb_settings_lazy), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
            HelpText(stringResource(R.string.nb_settings_lazy_desc), Modifier.padding(bottom = 8.dp))
            SlidingSegmentedChips(
                listOf(stringResource(R.string.nb_settings_lazy_server), stringResource(R.string.nb_settings_lazy_on), stringResource(R.string.nb_settings_lazy_off)),
                lazyValues.indexOf(lazy).coerceAtLeast(0), { i ->
                    env.startSetting { GlobalSettings.setLazyConn(context, lazyValues[i]); lazy = lazyValues[i] }
                }, Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
        }
        var quic by remember { mutableStateOf(GlobalSettings.isRelayQuic(context)) }
        SettingsSwitchItem(stringResource(R.string.nb_settings_quic), stringResource(R.string.nb_settings_quic_desc), Icons.Default.Speed, quic) {
            env.startSetting { GlobalSettings.setRelayQuic(context, it); quic = it }
        }
        var forceRelay by remember { mutableStateOf(GlobalSettings.isForceRelay(context)) }
        SettingsSwitchItem(stringResource(R.string.nb_settings_force_relay), stringResource(R.string.nb_settings_force_relay_desc), Icons.AutoMirrored.Filled.CallSplit, forceRelay) {
            env.startSetting { GlobalSettings.setForceRelay(context, it); forceRelay = it }
        }
    }

    ServerConnectionCard(env)

    SettingsCard(stringResource(R.string.settings_card_packets), note = stringResource(R.string.settings_note_reconnect)) {
        if (cfg == null) {
            HelpText(stringResource(R.string.nb_settings_netbird_off))
        } else {
            SettingsSwitchItem(stringResource(R.string.nb_settings_ipv6), stringResource(R.string.nb_settings_ipv6_desc), Icons.Default.Language, !cfg.disableIpv6) {
                env.setConfig { put("disableIpv6", !it) }
            }
            SettingsEditItem(stringResource(R.string.nb_settings_mtu), if (cfg.mtu > 0) cfg.mtu.toString() else "", Icons.Default.Straighten,
                placeholder = "1280", description = stringResource(R.string.nb_settings_mtu_desc)
            ) { v ->
                val mtu = v.trim().toIntOrNull()
                if (mtu == null || mtu !in 576..8192) Toast.makeText(context, context.getString(R.string.nb_settings_bad_mtu), Toast.LENGTH_SHORT).show()
                else env.setConfig { put("mtu", mtu) }
            }
        }
    }
}

/**
 * How the daemon reaches its control plane — management, signal, the relay:
 * directly, through a proxy of the user's (SOCKS5 or HTTP), or through
 * ByeDPI, which gets the TLS handshake past DPI. Peer traffic is UDP and
 * keeps its own way.
 */
@Composable
private fun ServerConnectionCard(env: SettingsEnv) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(GlobalSettings.getControlMode(context)) }
    var viewedMode by remember { mutableStateOf(mode) }
    val target = LocalSettingTarget.current
    LaunchedEffect(target) {
        when (target?.entry?.needs) {
            Need.CONTROL_PROXY -> viewedMode = GlobalSettings.CONTROL_PROXY
            Need.CONTROL_BYEDPI -> viewedMode = GlobalSettings.CONTROL_BYEDPI
            else -> Unit
        }
    }
    var saved by remember {
        mutableStateOf(ControlProxyDraft(
            GlobalSettings.getControlProxyType(context), GlobalSettings.getControlProxyHost(context),
            GlobalSettings.getControlProxyPort(context), GlobalSettings.getControlProxyUser(context),
            GlobalSettings.getControlProxyPass(context)
        ))
    }
    // Never persist a password in the activity state bundle.
    var draft by remember { mutableStateOf(saved) }
    val directLabel = stringResource(R.string.cp_mode_direct)
    val proxyLabel = stringResource(R.string.cp_mode_proxy)
    SettingsCard(stringResource(R.string.settings_card_server_connection), note = stringResource(R.string.settings_note_restart)) {
        Column(Modifier.settingAnchor(stringResource(R.string.settings_card_server_connection), outset = 6.dp)) {
            HelpText(stringResource(R.string.cp_desc), Modifier.padding(top = 4.dp, bottom = 10.dp))
            ModeTileRow {
                ModeTile(
                    title = directLabel,
                    icon = Icons.Default.Public,
                    active = mode == GlobalSettings.CONTROL_DIRECT,
                    viewing = viewedMode == GlobalSettings.CONTROL_DIRECT,
                    modifier = Modifier.weight(1f),
                ) { viewedMode = GlobalSettings.CONTROL_DIRECT }
                ModeTile(
                    title = proxyLabel,
                    icon = Icons.Default.Lan,
                    active = mode == GlobalSettings.CONTROL_PROXY,
                    viewing = viewedMode == GlobalSettings.CONTROL_PROXY,
                    modifier = Modifier.weight(1f),
                ) { viewedMode = GlobalSettings.CONTROL_PROXY }
                ModeTile(
                    title = "ByeDPI",
                    icon = Icons.Default.Shield,
                    active = mode == GlobalSettings.CONTROL_BYEDPI,
                    viewing = viewedMode == GlobalSettings.CONTROL_BYEDPI,
                    modifier = Modifier.weight(1f),
                ) { viewedMode = GlobalSettings.CONTROL_BYEDPI }
            }
            if (viewedMode != mode) {
                Spacer(Modifier.height(10.dp))
                val targetLabel = when (viewedMode) {
                    GlobalSettings.CONTROL_PROXY -> proxyLabel
                    GlobalSettings.CONTROL_BYEDPI -> "ByeDPI"
                    else -> directLabel
                }
                Button(
                    enabled = viewedMode != GlobalSettings.CONTROL_PROXY || draft.canActivate(saved),
                    onClick = { env.startSetting { GlobalSettings.setControlMode(context, viewedMode); mode = viewedMode } },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.nb_mode_activate, targetLabel))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        when (viewedMode) {
            GlobalSettings.CONTROL_PROXY -> {
                val types = listOf("socks5", "http")
                SlidingSegmentedChips(
                    listOf("SOCKS5", "HTTP"), types.indexOf(draft.type).coerceAtLeast(0),
                    { draft = draft.copy(type = types[it]) }, Modifier.fillMaxWidth()
                )
                val host = stringResource(R.string.cp_host)
                val port = stringResource(R.string.cp_port)
                val user = stringResource(R.string.cp_user)
                val password = stringResource(R.string.cp_pass)
                OutlinedTextField(
                    value = draft.host, onValueChange = { draft = draft.copy(host = it) },
                    label = { Text(host) }, placeholder = { Text("proxy.example.com") },
                    singleLine = true, isError = !draft.validHost,
                    supportingText = if (draft.validHost) null else ({
                        Text(stringResource(if (draft.host.isBlank()) R.string.cp_no_host else R.string.cp_invalid_hostname))
                    }),
                    modifier = Modifier.fillMaxWidth().settingAnchor(host)
                )
                OutlinedTextField(
                    value = draft.port, onValueChange = { draft = draft.copy(port = it) },
                    label = { Text(port) }, placeholder = { Text(if (draft.type == "http") "8080" else "1080") },
                    singleLine = true, isError = !draft.validPort,
                    supportingText = if (draft.validPort) null else ({ Text(stringResource(R.string.cp_bad_port)) }),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().settingAnchor(port)
                )
                HelpText(stringResource(R.string.cp_auth_desc), Modifier.padding(top = 12.dp))
                val missingUser = draft.password.isNotEmpty() && draft.user.isBlank()
                OutlinedTextField(
                    value = draft.user, onValueChange = { draft = draft.copy(user = it) },
                    label = { Text(user) }, singleLine = true, isError = missingUser,
                    supportingText = if (!missingUser) null else ({ Text(stringResource(R.string.cp_user_required)) }),
                    modifier = Modifier.fillMaxWidth().settingAnchor(user)
                )
                OutlinedTextField(
                    value = draft.password, onValueChange = { draft = draft.copy(password = it) },
                    label = { Text(password) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().settingAnchor(password)
                )
                Button(
                    enabled = draft != saved && draft.valid,
                    onClick = {
                        val value = draft.copy(host = draft.host.trim(), port = draft.port.trim(), user = draft.user.trim())
                        env.startSetting {
                            GlobalSettings.saveControlProxy(context, value)
                            saved = value
                            draft = value
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                ) { Text(stringResource(R.string.action_save)) }
            }
            GlobalSettings.CONTROL_BYEDPI -> {
                var flags by remember { mutableStateOf(GlobalSettings.getByeDpiFlags(context)) }
                var ipv4 by remember { mutableStateOf(GlobalSettings.isByeDpiIpv4Only(context)) }
                SettingsEditItem(stringResource(R.string.cp_byedpi_flags), flags, Icons.Default.Tune,
                    placeholder = ByeDpiProxy.DEFAULT_FLAGS, description = stringResource(R.string.cp_byedpi_flags_desc)
                ) { env.startSetting { GlobalSettings.setByeDpiFlags(context, it); flags = it.trim() } }
                SettingsSwitchItem(stringResource(R.string.cp_byedpi_ipv4), stringResource(R.string.cp_byedpi_ipv4_desc), Icons.Default.Language, ipv4) {
                    env.startSetting { GlobalSettings.setByeDpiIpv4Only(context, it); ipv4 = it }
                }
                // Where it listens, while it does: its own log lines are in Diagnostics.
                (LocalDemo.current?.byeDpiAddress ?: ByeDpiProxy.activeAddress)?.let { (ip, p) ->
                    Text(stringResource(R.string.cp_byedpi_running, "$ip:$p"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}
