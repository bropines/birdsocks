package io.github.bropines.birdsocks.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.PublicOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.EgressProbe
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.RouteState
import io.github.bropines.birdsocks.core.NetworkProfiles
import io.github.bropines.birdsocks.core.allowsManualExit
import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The peer that routes [network], by its name, as far as the status shows it. */
fun routingPeerOf(network: NbNetwork, status: NbStatus?): String? =
    network.routingPeer(status?.fullStatus?.peers.orEmpty())?.fqdn

/**
 * Whether the internet answers through the proxy while [exit] is selected;
 * null while unknown or with none. An exit node can be up as a peer and
 * forward nothing, so it is checked every 2 min, every 20 s after a failure.
 */
@Composable
fun rememberExitWorks(exit: NbNetwork?, connected: Boolean): State<Boolean?> {
    val context = LocalContext.current
    val demo = LocalDemo.current
    val enabled = GlobalSettings.isExitCardProbeEnabled(context)
    val works = remember(enabled, exit?.id, connected) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(exit?.id, connected, enabled) {
        if (!enabled) return@LaunchedEffect
        if (demo != null) return@LaunchedEffect
        works.value = null
        if (exit == null || !connected) return@LaunchedEffect
        while (true) {
            works.value = EgressProbe.internetThroughProxy(context)
            delay(if (works.value == true) 120_000L else 20_000L)
        }
    }
    return works
}

/**
 * The exit node row with its picker and the dead-exit check, for a screen
 * that holds [networks] (ListNetworks, exit nodes included). Shows nothing
 * when no exit node is offered.
 */
@Composable
fun ExitNodeCard(
    networks: List<NbNetwork>,
    status: NbStatus?,
    connected: Boolean,
    modifier: Modifier = Modifier,
    openPicker: Boolean = false,
    onPickerOpened: () -> Unit = {},
) {
    val exitNodes = networks.filter { it.isExitNode }
    if (exitNodes.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selected = exitNodes.firstOrNull { it.selected }
    val works by rememberExitWorks(selected, connected)
    val account = status?.fullStatus?.localPeerState?.pubKey.orEmpty()
    var picking by remember(account) { mutableStateOf(false) }
    var manual by remember(account) { mutableStateOf<String?>(null) }

    LaunchedEffect(openPicker, account) {
        if (openPicker && account.isNotEmpty()) {
            picking = true
            onPickerOpened()
        }
    }

    fun change(id: String, confirmed: Boolean = false) {
        scope.launch {
            runCatching { RouteState.select(context, account, id, confirmed) }.onFailure { toast(context, it) }
        }
    }

    fun requestChange(id: String) {
        if (id == selected?.id.orEmpty()) return
        if (NetworkProfiles.load(context, account).allowsManualExit(confirmed = false)) change(id)
        else manual = id
    }

    manual?.let { id ->
        AppAlertDialog(
            onDismissRequest = { manual = null },
            title = { Text(stringResource(R.string.np_manual_title)) },
            text = { Text(stringResource(R.string.np_manual_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    manual = null
                    change(id, confirmed = true)
                }) { Text(stringResource(R.string.np_manual_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { manual = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    ExitNodeRow(
        current = selected,
        via = selected?.let { routingPeerOf(it, status) }?.substringBefore('.'),
        works = works,
        onTurnOff = { requestChange("") },
        onClick = { picking = true },
        modifier = modifier
    )
    if (picking) {
        ExitNodePicker(
            exitNodes = exitNodes,
            status = status,
            onPick = ::requestChange,
            onDismiss = { picking = false }
        )
    }
}

/** The exit node in use; [works] false when the internet does not answer through it. */
@Composable
fun ExitNodeRow(
    current: NbNetwork?,
    via: String?,
    works: Boolean?,
    onTurnOff: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = current != null && works != false
    val dead = current != null && works == false
    val shape = MaterialTheme.shapes.large
    val container = if (active) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    val contentColor = if (active) MaterialTheme.colorScheme.onSecondaryContainer
        else MaterialTheme.colorScheme.onSurface
    val subtitleColor = when {
        dead -> MaterialTheme.colorScheme.error
        active -> MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val subtitle = when {
        dead -> stringResource(R.string.nb_exit_node_dead)
        current != null && via != null -> stringResource(R.string.nb_exit_node_via, via)
        current != null -> stringResource(R.string.nb_exit_node)
        else -> stringResource(R.string.nb_exit_node_none)
    }
    Surface(
        shape = shape,
        color = container,
        contentColor = contentColor,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when {
                    dead -> Icons.Default.PublicOff
                    active -> Icons.Default.Lock
                    else -> Icons.Default.Public
                },
                contentDescription = null,
                tint = when {
                    dead -> MaterialTheme.colorScheme.error
                    active -> MaterialTheme.colorScheme.onSecondaryContainer
                    else -> MaterialTheme.colorScheme.primary
                }
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = current?.id ?: stringResource(R.string.nb_exit_node),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            if (dead) {
                TextButton(onClick = onTurnOff) { Text(stringResource(R.string.nb_exit_node_off)) }
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = if (active) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Picks one of [exitNodes], or none: [onPick] gets its id, or "" for none. */
@Composable
fun ExitNodePicker(exitNodes: List<NbNetwork>, status: NbStatus?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    PickerSheet(
        title = stringResource(R.string.nb_exit_node),
        options = listOf(PickerOption("", stringResource(R.string.nb_exit_node_none), Icons.Default.Block)) +
            exitNodes.map { PickerOption(it.id, it.id, Icons.Default.Public, supporting = routingPeerOf(it, status)) },
        selected = exitNodes.firstOrNull { it.selected }?.id ?: "",
        onPick = onPick,
        onDismiss = onDismiss,
        // By the network's name or the peer that routes it. NetBird peers carry no location,
        // so there are no countries to group by.
        searchPlaceholder = stringResource(R.string.nb_exit_node_search),
        nothingFound = stringResource(R.string.state_nothing_found)
    )
}

private fun toast(context: Context, e: Throwable) {
    Toast.makeText(context, e.message ?: e.toString(), Toast.LENGTH_LONG).show()
}
