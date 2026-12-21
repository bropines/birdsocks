package io.github.bropines.birdsocks.ui

import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.bropines.birdsocks.BuildConfig
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.*
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

@Composable
internal fun NetworkInspectorPage(active: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val daemon by NetbirdState.daemon.collectAsStateOr { it.daemon }
    val vpn by TunVpnService.running.collectAsState()
    val running = daemon == NetbirdState.Daemon.Running && LocalDemo.current == null
    val supported = running && vpn && Build.VERSION.SDK_INT >= 29 &&
        GlobalSettings.isTunNative(context) && !GlobalSettings.isTunRoot(context)
    val history by NetworkHistory.recent.collectAsState()
    var stats by remember(running) { mutableStateOf<ProxyStats?>(null) }
    var traffic by remember(supported, active) { mutableStateOf(emptyMap<String, AppBytes>()) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var pollError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val time = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
    fun bytes(n: Long) = Formatter.formatShortFileSize(context, n)
    fun request(action: String) {
        busy = true
        scope.launch {
            try {
                stats = NetworkInspector.stats(action)
                failed = false
            } catch (e: Exception) {
                ensureActive()
                failed = true
            } finally { busy = false }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val report = HealthReport(BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT, stats, history)
            failed = runCatching {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(report.json()) }
                }
            }.isFailure
        }
    }
    LaunchedEffect(active, running, lifecycle, supported) {
        if (active && running) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                if (!busy) {
                    pollError = runCatching {
                        val fresh = NetworkInspector.stats()
                        if (!busy) stats = fresh
                        if (supported) traffic = NetworkInspector.traffic(context, traffic)
                    }.isFailure
                }
                delay(2000)
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize().readableWidth(), contentPadding = PaddingValues(16.dp)) {
        item {
            SettingsCard(stringResource(R.string.ins_health)) {
                if (!running) DaemonStoppedState(onStarted = {}, modifier = Modifier.fillMaxWidth())
                if (running) {
                    stats?.let { s ->
                        Text(stringResource(if (s.Healthy) R.string.ins_ok else R.string.ins_bad) +
                            if (s.Checked > 0) " · " + time.format(Date(s.Checked * 1000)) else "")
                        Text(stringResource(R.string.ins_counts, s.Active, s.CloseWait, s.Total, s.Failed,
                            s.Timeouts, s.Restarts, s.AverageMicros / 1000.0, bytes(s.Up), bytes(s.Down),
                            bytes(s.Heap), s.Files, s.Limit, s.Threads), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (busy || (stats == null && !pollError)) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton({ request("check") }, enabled = !busy) { Text(stringResource(R.string.ins_check)) }
                        TextButton({ request("restart") }, enabled = !busy) { Text(stringResource(R.string.ins_restart)) }
                    }
                }
                HelpText(stringResource(R.string.ins_privacy), lines = 4)
                OutlinedButton({
                    launchDocumentPicker({ save.launch("birdsocks.json") }) { failed = true }
                }) { Text(stringResource(R.string.ins_save)) }
                CopyHealthSummary(stats, history)
                if (failed || (running && pollError)) Text(stringResource(R.string.ins_error), color = MaterialTheme.colorScheme.error)
            }
        }
        val latest = history.firstOrNull()
        if (running && latest?.mlKemEnabled != null) item {
            SettingsCard(stringResource(R.string.ins_pq)) {
                Text(protectionSummary(latest))
                HelpText(stringResource(R.string.ins_pq_hint), lines = 6)
            }
        }
        if (running) item { ExitConnectionCheck(active) }
        if (running) item { RouteCard(active, stats?.Locked != false) }
        item {
            SettingsCard(stringResource(R.string.ins_apps)) {
                HelpText(stringResource(if (supported) R.string.ins_sample else R.string.ins_requires), lines = 4)
                if (supported) traffic.entries.sortedByDescending { it.value.sent + it.value.received }.forEach { (app, value) ->
                    Text(app.ifEmpty { stringResource(R.string.ins_unknown) }, Modifier.padding(top = 8.dp))
                    Text("↑ ${bytes(value.sent)}    ↓ ${bytes(value.received)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (history.isNotEmpty()) item {
            SettingsCard(stringResource(R.string.ins_history)) {
                for (event in history) {
                    fun mark(up: Boolean) = if (up) "✓" else "×"
                    Text(time.format(Date(event.time)) + "   " + stringResource(R.string.ins_status,
                        mark(event.online), mark(event.management), mark(event.signal), event.peers, event.dnsErrors) +
                        if (event.mlKemEnabled != null) "\n" + protectionSummary(event) else "",
                        Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun protectionSummary(event: NetworkSample): String {
    if (event.rosenpass) {
        val label = if (event.rosenpassStrict) R.string.nb_settings_mlkem_strict else R.string.nb_settings_mlkem_permissive
        val summary = stringResource(R.string.ins_rp_summary, stringResource(label), event.pqProtected, event.peers,
            event.rpInstalled, event.rpExpired, event.rpFailed, event.rpRotating)
        return event.rpAdmitted?.let { summary + "\n" + stringResource(R.string.rp_guard_summary, it, event.peers) } ?: summary
    }
    val mode = when (MlKemMode.of(event.mlKemEnabled == true, event.mlKemStrict)) {
        MlKemMode.OFF -> R.string.nb_settings_mlkem_off
        MlKemMode.PERMISSIVE -> R.string.nb_settings_mlkem_permissive
        MlKemMode.STRICT -> R.string.nb_settings_mlkem_strict
    }
    return stringResource(R.string.ins_pq_summary, stringResource(mode), event.pqProtected, event.peers)
}

@Composable
private fun RouteCard(active: Boolean, locked: Boolean) {
    val context = LocalContext.current
    var host by remember { mutableStateOf("") }
    var tunnelOnly by remember { mutableStateOf(false) }
    val iface by NetbirdState.interfaceName.collectAsState()
    var report by remember { mutableStateOf<RouteReport?>(null) }
    var hops by remember { mutableStateOf("") }
    var action by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(active, action, lifecycle) {
        if (!active) action = ""
        if (action.isEmpty()) return@LaunchedEffect
        error = false
        hops = ""
        try {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    if (action == "trace") {
                        NetworkInspector.directHops(context, checkNotNull(report)) { hops += "$it\n" }
                    } else {
                        report = null
                        report = NetworkInspector.route(host, action == "aaaa", tunnelOnly)
                    }
                } finally { action = "" }
            }
        } catch (e: Exception) {
            ensureActive()
            error = true
        }
    }
    SettingsCard(stringResource(R.string.ins_route)) {
        OutlinedTextField(host, { host = it; report = null; hops = ""; error = false },
            enabled = action.isEmpty(), singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.ins_host)) })
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(tunnelOnly, {
                tunnelOnly = it
                report = null
                hops = ""
                error = false
            }, enabled = action.isEmpty())
            Text(stringResource(R.string.ins_only))
        }
        Row {
            for (type in listOf("A", "AAAA")) {
                TextButton({ action = type.lowercase() }, enabled = action.isEmpty() && host.isNotBlank()) { Text(type) }
            }
        }
        if (action.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error) Text(stringResource(R.string.ins_error), color = MaterialTheme.colorScheme.error)
        report?.let { r ->
            if (r.Code.isNotEmpty()) {
                Text(listOf(r.Code, r.Source, "${r.Micros} μs",
                    if (r.Cached) stringResource(R.string.ins_cache) else "").filter { it.isNotBlank() }.joinToString(" · "))
            }
            if (r.IP.isNotEmpty()) {
                val peer = NetbirdState.status.value?.fullStatus?.peers?.find { r.Peer.isNotEmpty() && it.pubKey == r.Peer }
                val path = when (r.Path) {
                    "direct" -> listOfNotNull(stringResource(R.string.ins_direct), iface).joinToString(" · ")
                    "netbird" -> "NetBird"
                    else -> stringResource(R.string.ins_blocked)
                }
                Text(listOfNotNull(r.IP, path, peer?.shortName, r.Prefix.takeIf { it.isNotBlank() }).joinToString(" · "))
                if (r.Path == "netbird") TextButton({ context.startActivity(TraceActivity.intent(context, r.IP, inbound = false)) }) {
                    Text(stringResource(R.string.ins_firewall))
                }
                if (!locked && r.Path == "direct" && ':' !in r.IP && Build.VERSION.SDK_INT >= 26) {
                    TextButton({ action = "trace" }, enabled = action.isEmpty()) { Text(stringResource(R.string.ins_hops)) }
                    if (hops.isNotEmpty()) Text(hops, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}


@Composable
internal fun CopyHealthSummary(stats: ProxyStats?, history: List<NetworkSample>) {
    val context = LocalContext.current
    TextButton(onClick = {
        val report = HealthReport(BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT, stats, history.take(5))
        copyToClipboard(context, context.getString(R.string.ins_health), report.json(), context.getString(R.string.peer_copied))
    }) { Text(stringResource(R.string.diag_copy_summary)) }
}

/** A single user-initiated test. Neither route selection nor recurring polls invoke it. */
@Composable
private fun ExitConnectionCheck(active: Boolean) {
    val profile by NetbirdState.profile.collectAsState()
    val snapshot by RouteState.snapshot.collectAsState()
    key(active, profile, snapshot.account, snapshot.revision) {
        val scope = rememberCoroutineScope()
        var result by remember { mutableStateOf<ExitCheck?>(null) }
        var busy by remember { mutableStateOf(false) }
        SettingsCard(stringResource(R.string.ins_exit_title)) {
            Text(stringResource(R.string.ins_exit_description), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = {
                busy = true
                result = null
                scope.launch {
                    try {
                        result = NetworkInspector.checkExit()
                    } catch (e: Exception) {
                        ensureActive()
                        result = ExitCheck("failed")
                    } finally {
                        busy = false
                    }
                }
            }, enabled = active && !busy) {
                Text(stringResource(R.string.ins_exit_action))
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            result?.let { check ->
                Text(when (check.Status) {
                    "ok" -> stringResource(R.string.ins_exit_ok, check.Millis)
                    "no_exit" -> stringResource(R.string.ins_exit_missing)
                    "changed" -> stringResource(R.string.ins_exit_changed)
                    else -> stringResource(R.string.ins_exit_failed)
                })
            }
        }
    }
}
