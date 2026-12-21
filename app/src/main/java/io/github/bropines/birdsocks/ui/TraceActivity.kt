package io.github.bropines.birdsocks.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.Netbird
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.core.SegmentedChipItem
import io.github.bropines.birdsocks.core.SlidingSegmentedChips
import io.github.bropines.birdsocks.core.wrapContextWithLocale
import io.github.bropines.birdsocks.models.NbTrace
import io.github.bropines.birdsocks.ui.theme.BirdSocksTheme
import kotlinx.coroutines.launch

internal data class TraceQuery(val peer: String, val self: String, val inbound: Boolean, val protocol: String, val port: String) {
    val destinationPort: Int? get() = if (protocol == "icmp") 0 else port.toIntOrNull()?.takeIf { it in 1..65535 }
}

class TraceActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PEER_IP = "peer_ip"
        fun intent(context: Context, peerIp: String? = null, inbound: Boolean = true) =
            Intent(context, TraceActivity::class.java).apply { putExtra("inbound", inbound); peerIp?.let { putExtra(EXTRA_PEER_IP, it) } }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContextWithLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val peer = intent.getStringExtra(EXTRA_PEER_IP).orEmpty()
        setContent {
            BirdSocksTheme {
                io.github.bropines.birdsocks.core.PredictiveBackContainer(onBack = { finish() }, popsInAppState = false) {
                    TraceScreen(peer, initialInbound = intent.getBooleanExtra("inbound", true), onBack = { finish() })
                }
            }
        }
    }
}

/** What TracePacket takes as a protocol, in the order the chips show them. */
private val TRACE_PROTOCOLS = listOf("tcp", "udp", "icmp")

/**
 * Asks NetBird's firewall what it would do with one packet between this
 * device and a peer: each step it takes, and which ACL rule decides.
 */
@Composable
fun TraceScreen(initialPeer: String, initialInbound: Boolean = true, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val status by NetbirdState.status.collectAsState()
    val daemon by NetbirdState.daemon.collectAsState()
    val self = status?.fullStatus?.localPeerState?.address.orEmpty()
    val peers = status?.fullStatus?.peers.orEmpty()
    var peer by remember { mutableStateOf(initialPeer) }
    var inbound by remember { mutableStateOf(initialInbound) }
    var protocol by remember { mutableStateOf("tcp") }
    var port by remember { mutableStateOf("22") }
    val profile by NetbirdState.profile.collectAsState()
    val query = TraceQuery(peer, self, inbound, protocol, port)
    var result by remember(query, daemon, profile) { mutableStateOf<NbTrace?>(null) }
    var error by remember(query, daemon, profile) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pickPeer by remember { mutableStateOf(false) }
    val peerName = peers.firstOrNull { it.ip.substringBefore('/') == peer }?.fqdn?.substringBefore('.')

    fun run() {
        val p = query.destinationPort ?: return
        busy = true; error = null; result = null
        scope.launch {
            runCatching {
                if (query.inbound) Netbird.trace(query.peer, query.self, query.protocol, 40000, p, "in")
                else Netbird.trace(query.self, query.peer, query.protocol, 40000, p, "out")
            }.onSuccess { result = it }.onFailure { error = it.message }
            busy = false
        }
    }

    Scaffold(topBar = { AppTopBar(title = stringResource(R.string.nb_trace_title), onBack = onBack) }) { padding ->
        // The firewall that answers is the running daemon's.
        if (daemon != NetbirdState.Daemon.Running) {
            DaemonStoppedState(onStarted = {}, modifier = Modifier.fillMaxSize().padding(padding))
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).readableWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { HelpText(stringResource(R.string.nb_trace_desc)) }
            item {
                OutlinedTextField(
                    value = peer, onValueChange = { peer = it.trim() },
                    label = { Text(stringResource(R.string.nb_trace_peer)) },
                    supportingText = peerName?.let { { Text(it) } },
                    trailingIcon = { IconButton(onClick = { pickPeer = true }) { Icon(Icons.Default.Devices, stringResource(R.string.nb_trace_pick)) } },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                SlidingSegmentedChips(
                    items = listOf(
                        SegmentedChipItem(stringResource(R.string.nb_trace_in), Icons.AutoMirrored.Filled.CallReceived),
                        SegmentedChipItem(stringResource(R.string.nb_trace_out), Icons.AutoMirrored.Filled.CallMade)
                    ),
                    selectedIndex = if (inbound) 0 else 1,
                    onOptionSelected = { inbound = it == 0 },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                SlidingSegmentedChips(
                    options = TRACE_PROTOCOLS.map { it.uppercase() },
                    selectedIndex = TRACE_PROTOCOLS.indexOf(protocol).coerceAtLeast(0),
                    onOptionSelected = { protocol = TRACE_PROTOCOLS[it] },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (protocol != "icmp") {
                item {
                    OutlinedTextField(
                        value = port, onValueChange = { port = it.filter(Char::isDigit).take(5) },
                        isError = query.destinationPort == null,
                        supportingText = { if (query.destinationPort == null) Text(stringResource(R.string.diag_bad_port)) },
                        label = { Text(stringResource(R.string.nb_trace_port)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            item {
                Button(onClick = ::run, enabled = !busy && query.destinationPort != null && peer.isNotEmpty() && self.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.nb_trace_run))
                }
            }
            error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            result?.let { r ->
                item {
                    val ok = r.finalDisposition
                    Card(colors = CardDefaults.cardColors(containerColor = if (ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer)) {
                        ListItem(
                            leadingContent = { Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.Block, null) },
                            supportingContent = { Text(r.stages.lastOrNull()?.message.orEmpty()) },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
                        ) { Text(stringResource(if (ok) R.string.nb_trace_allowed else R.string.nb_trace_denied)) }
                    }
                }
                items(r.stages) { s ->
                    ListItem(
                        leadingContent = { Icon(if (s.allowed) Icons.Default.Check else Icons.Default.Remove, null, tint = if (s.allowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline) },
                        supportingContent = { Text(listOfNotNull(s.message, s.forwardingDetails).joinToString("\n")) }
                    ) { Text(s.name) }
                }
            }
        }
    }

    if (pickPeer) {
        PickerSheet(
            title = stringResource(R.string.nb_trace_pick),
            options = peers.sortedBy { it.fqdn }.map { PickerOption(it.ip.substringBefore('/'), it.fqdn.substringBefore('.'), Icons.Default.Computer, supporting = it.ip.substringBefore('/')) },
            selected = peer,
            onPick = { peer = it },
            onDismiss = { pickPeer = false }
        )
    }
}
