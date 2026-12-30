package io.github.bropines.birdsocks.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.*
import io.github.bropines.birdsocks.models.NbConnState
import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbStatus
import io.github.bropines.birdsocks.ui.*
import java.util.UUID

/** The guard publishes the matched ID with its account, even while screens are switching. */
internal fun NetworkProfiles.activeFor(account: String, active: Pair<String, String>?): NetworkProfile? {
    if (!enabled || account.isEmpty() || active?.first != account) return null
    return entries.firstOrNull { it.id == active.second }
}

/** Apply the editor to the latest settings. A manual exit choice made while
 * the sheet was open must not be undone by a stale enabled flag or pin. */
internal fun NetworkProfiles.saveEntry(updated: NetworkProfile, isNew: Boolean): NetworkProfiles {
    val index = entries.indexOfFirst { it.id == updated.id }
    if (isNew && index < 0) return copy(entries = entries + updated)
    if (isNew || index < 0) return this
    return copy(entries = entries.toMutableList().apply { set(index, updated) })
}

// Only claim that DNS is missing when we have a live report from the daemon.
internal fun NbStatus?.missingExitDns(): Boolean =
    this != null && state == NbConnState.Connected && fullStatus.dnsServers.none { group ->
        group.enabled && group.servers.any { it.isNotBlank() } &&
            (group.domains.isEmpty() || "." in group.domains)
    }

@Composable
internal fun NetworkProfileSettings(killSwitch: Boolean, setKillSwitch: (Boolean) -> Unit) {
    val context = LocalContext.current
    val status by NetbirdState.status.collectAsStateOr { it.status }
    val daemon by NetbirdState.daemon.collectAsStateOr { it.daemon }
    val networks by NetbirdState.networks.collectAsStateOr { it.networks }
    val account = status?.takeIf { it.state == NbConnState.Connected }?.fullStatus?.localPeerState?.pubKey.orEmpty()
    val active by NetworkProfiles.active.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    var history by remember(account) { mutableStateOf(false) }
    var show by remember(account) { mutableStateOf(false) }
    var profiles by remember(account) { mutableStateOf(NetworkProfiles.load(context, account)) }
    // Manual changes from another screen may have switched profiles off.
    fun reload() { profiles = NetworkProfiles.load(context, account) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload() }
    LaunchedEffect(account, active) { reload() }
    val current = profiles.activeFor(account, active)
    val failover = profiles.preventsAutoDirect
    val directAllowed = mayGoDirect(killSwitch, failover, automatic = true)

    fun modify(change: NetworkProfiles.() -> NetworkProfiles) {
        val latest = NetworkProfiles.load(context, account)
        val updated = latest.change()
        if (updated != latest) updated.save(context, account)
        profiles = updated
    }

    SettingsClickableItem(
        stringResource(R.string.np_title),
        when {
            account.isEmpty() -> stringResource(R.string.np_connect)
            current != null -> stringResource(R.string.np_current, current.name)
            profiles.enabled -> stringResource(R.string.np_unmatched)
            else -> stringResource(R.string.np_desc)
        },
        Icons.Default.NetworkCheck,
        enabled = account.isNotEmpty(),
    ) {
        reload()
        show = true
    }
    if (show) {
        ProfileSheet(profiles, networks.filter { it.isExitNode }, current?.id, { show = false }, ::modify)
    }

    SettingsSwitchItem(
        stringResource(R.string.np_failover),
        when {
            account.isEmpty() -> stringResource(R.string.np_connect)
            !profiles.enabled -> stringResource(R.string.np_failover_requires_profiles)
            else -> stringResource(R.string.np_failover_timing, ExitFailover.FAILURE_SECONDS, ExitFailover.RECOVERY_SECONDS)
        },
        Icons.Default.SwapHoriz,
        checked = failover,
        enabled = account.isNotEmpty() && profiles.enabled,
    ) { enabled ->
        modify { if (this.enabled) copy(failover = enabled) else this }
    }
    if (failover && current != null && current.exits.distinct().size < 2) {
        Text(
            stringResource(R.string.np_failover_no_spare),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
    if (failover) {
        HelpText(
            listOf(
                stringResource(R.string.np_failover_detection),
                stringResource(R.string.np_failover_pause),
                stringResource(R.string.np_failover_resume, ExitFailover.RECOVERY_SECONDS),
            ).joinToString("\n\n"),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            lines = 2,
        )
    }
    SettingsClickableItem(
        stringResource(R.string.np_decisions),
        stringResource(if (account.isEmpty()) R.string.np_connect else R.string.np_decisions_desc),
        Icons.Default.History,
        enabled = account.isNotEmpty(),
    ) { history = true }
    if (history && account.isNotEmpty()) {
        val records by remember(account) { ExitDecisionLog.history(context, account) }.collectAsState()
        ExitDecisionSheet(records, close = { history = false }, clear = { ExitDecisionLog.clear(context, account) })
    }

    val kill = stringResource(R.string.np_kill)
    val warning = stringResource(R.string.np_kill_warning)
    val dnsHint = stringResource(if (status.missingExitDns()) R.string.np_kill_dns_missing else R.string.np_kill_dns)
    val description = if (killSwitch && status.missingExitDns()) dnsHint else stringResource(R.string.np_kill_desc)
    SettingsSwitchItem(stringResource(R.string.np_kill), description, Icons.Default.Shield, killSwitch,
        enabled = daemon == NetbirdState.Daemon.Stopped || daemon == NetbirdState.Daemon.Running,
    ) { confirm = true }
    var probe by remember { mutableStateOf(GlobalSettings.isExitCardProbeEnabled(context)) }
    SettingsSwitchItem(stringResource(R.string.np_probe), stringResource(R.string.np_probe_desc), Icons.Default.Public, probe) {
        GlobalSettings.setExitCardProbeEnabled(context, it)
        probe = it
    }
    var exitGuard by remember { mutableStateOf(GlobalSettings.isExitNodeGuardEnabled(context)) }
    SettingsSwitchItem(
        stringResource(R.string.nb_settings_exit_guard),
        stringResource(R.string.nb_settings_exit_guard_desc),
        Icons.Default.Shield, exitGuard,
    ) {
        GlobalSettings.setExitNodeGuardEnabled(context, it)
        exitGuard = it
        ExitNodeGuard.refresh()
    }
    var exitGuardAuto by remember { mutableStateOf(GlobalSettings.isExitNodeGuardAutoDirect(context)) }
    SettingsSwitchItem(
        stringResource(R.string.nb_settings_exit_guard_auto),
        stringResource(if (!killSwitch && !directAllowed) R.string.np_failover_direct_blocked else R.string.nb_settings_exit_guard_auto_desc),
        Icons.AutoMirrored.Filled.AltRoute,
        checked = exitGuardAuto && directAllowed,
        enabled = exitGuard && directAllowed,
    ) {
        GlobalSettings.setExitNodeGuardAutoDirect(context, it)
        exitGuardAuto = it
    }
    if (confirm) AppAlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(kill) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (!killSwitch) {
                    Text(dnsHint, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                }
                Text(warning)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                setKillSwitch(!killSwitch)
                if (NetbirdState.isRunning) NetbirdService.restart(context)
            }) { Text(context.getString(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(context.getString(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileSheet(
    profiles: NetworkProfiles,
    exits: List<NbNetwork>,
    active: String?,
    close: () -> Unit,
    modify: (NetworkProfiles.() -> NetworkProfiles) -> Unit,
) {
    var edit by remember { mutableStateOf<NetworkProfile?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val current = edit
    AppModalSheet(onDismissRequest = close) {
        if (current == null) {
            SheetHeader(stringResource(R.string.np_title), onClose = close)
            SheetScrollBody(Modifier.weight(1f, fill = false)) {
                HelpText(stringResource(R.string.np_matching), lines = 4)
                HelpText(stringResource(R.string.np_manual_help), lines = 3)
                Choice(stringResource(R.string.np_off), !profiles.enabled) {
                    modify { copy(enabled = false, pinned = null) }
                }
                Choice(stringResource(R.string.np_auto), profiles.enabled && profiles.pinned == null) {
                    modify { copy(enabled = true, pinned = null) }
                }
                HorizontalDivider()
                for (entry in profiles.entries) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val name = if (entry.id == active) stringResource(R.string.np_current, entry.name) else entry.name
                        Choice(name, profiles.enabled && profiles.pinned == entry.id, Modifier.weight(1f)) {
                            modify { if (entries.any { it.id == entry.id }) copy(enabled = true, pinned = entry.id) else this }
                        }
                        IconButton(onClick = { creating = false; edit = entry }) {
                            Icon(Icons.Default.Edit, stringResource(R.string.np_edit, entry.name))
                        }
                    }
                }
            }
            SheetActionRow {
                Button(onClick = {
                    creating = true
                    edit = NetworkProfile(id = UUID.randomUUID().toString())
                }) {
                    Text(stringResource(R.string.np_new))
                }
            }
        } else {
            SheetHeader(current.name.ifEmpty { stringResource(R.string.np_new) }, onClose = { edit = null }) {
                if (profiles.entries.any { it.id == current.id }) IconButton(onClick = { deleting = true }) {
                    Icon(Icons.Default.Delete, stringResource(R.string.np_delete))
                }
            }
            if (deleting) AppAlertDialog(
                onDismissRequest = { deleting = false },
                title = { Text(stringResource(R.string.np_delete)) },
                text = { Text(current.name) },
                confirmButton = {
                    TextButton(onClick = {
                        modify { without(current.id) }
                        deleting = false
                        edit = null
                    }) { Text(stringResource(R.string.np_delete)) }
                },
                dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.action_cancel)) } },
            )
            ProfileEditor(current, exits, { edit = null }) { updated ->
                modify { saveEntry(updated, creating) }
                edit = null
            }
        }
    }
}

@Composable
private fun Choice(text: String, checked: Boolean, modifier: Modifier = Modifier, select: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().tvFocusRing(source)
            .selectable(checked, interactionSource = source, indication = LocalIndication.current, role = Role.RadioButton, onClick = select)
            .heightIn(min = 48.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(checked, onClick = null)
        Text(text, Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun ColumnScope.ProfileEditor(
    initial: NetworkProfile,
    available: List<NbNetwork>,
    cancel: () -> Unit,
    save: (NetworkProfile) -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    val missing = stringResource(R.string.np_ssid_missing)
    val context = LocalContext.current
    var notice by remember { mutableStateOf(false) }
    fun useWifi() {
        val wifi = NetworkProfiles.wifiName(context)
        notice = wifi == null
        if (wifi != null) draft = draft.copy(ssid = wifi)
        ExitNodeGuard.refresh()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { useWifi() }
    SheetScrollBody(Modifier.weight(1f, fill = false)) {
        OutlinedTextField(
            draft.name, { if (it.length <= 60) draft = draft.copy(name = it) },
            Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.np_name)) },
        )
        Text(stringResource(R.string.np_network), style = MaterialTheme.typography.titleMedium)
        val labels = listOf(R.string.np_any, R.string.np_wifi, R.string.np_mobile, R.string.np_ethernet)
        Column(Modifier.selectableGroup()) {
            for (type in ProfileTransport.entries) {
                Choice(stringResource(labels[type.ordinal]), draft.transport == type) {
                    draft = draft.copy(transport = type)
                }
            }
        }
        if (draft.transport == ProfileTransport.WIFI) {
            OutlinedTextField(
                draft.ssid, { draft = draft.copy(ssid = it) },
                Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.np_ssid)) },
            )
            HelpText(stringResource(R.string.np_wifi_access), lines = 3)
            TextButton(onClick = {
                permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }) { Text(stringResource(R.string.np_use_wifi)) }
            if (notice) Text(missing, color = MaterialTheme.colorScheme.error)
        }
        Text(stringResource(R.string.np_exits), style = MaterialTheme.typography.titleMedium)
        SlidingSegmentedChips(
            listOf(stringResource(R.string.np_priority), stringResource(R.string.np_fastest)),
            if (draft.fastest) 1 else 0, { draft = draft.copy(fastest = it == 1) },
            Modifier.fillMaxWidth(),
        )
        HelpText(stringResource(if (draft.fastest) R.string.np_fastest_hint else R.string.np_priority_hint), lines = 3)
        val offered = available.map { it.id }
        if (offered.isEmpty()) Text(stringResource(R.string.np_empty))
        for (id in (draft.exits + offered).distinct()) {
            val position = draft.exits.indexOf(id)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val source = remember(id) { MutableInteractionSource() }
                Row(Modifier.weight(1f).tvFocusRing(source).toggleable(
                    value = position >= 0, interactionSource = source, indication = LocalIndication.current, role = Role.Checkbox
                ) { checked ->
                    draft = draft.copy(exits = if (checked) draft.exits + id else draft.exits - id)
                }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(position >= 0, onCheckedChange = null)
                    Text(if (id in offered) id else stringResource(R.string.np_removed, id), Modifier.padding(start = 12.dp))
                }
                if (position > 0) IconButton(onClick = {
                    val updated = draft.exits.toMutableList()
                    updated.add(position - 1, updated.removeAt(position))
                    draft = draft.copy(exits = updated)
                }) { Icon(Icons.Default.ArrowUpward, stringResource(R.string.np_up, id)) }
            }
        }
    }
    SheetActionRow {
        TextButton(onClick = cancel) { Text(stringResource(R.string.action_cancel)) }
        Button(
            enabled = draft.name.isNotBlank() && draft.exits.isNotEmpty(),
            onClick = {
                save(draft.copy(name = draft.name.trim(), ssid = if (draft.transport == ProfileTransport.WIFI) draft.ssid else ""))
            },
        ) { Text(stringResource(R.string.action_save)) }
    }
}
