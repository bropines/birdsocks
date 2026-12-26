package io.github.bropines.birdsocks.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.core.wrapContextWithLocale
import io.github.bropines.birdsocks.ui.theme.BirdSocksTheme
import kotlinx.coroutines.launch

/**
 * The pinned peers widget's configuration (`android:configure`, optional and reconfigurable):
 * lets the user choose which peers to pin to a specific [PinnedPeersWidget] instance.
 * Saved in the instance's own Glance state.
 */
class PinnedPeersWidgetConfigActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContextWithLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        setResult(RESULT_CANCELED, result)

        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)?.provider
        if (provider != ComponentName(this, PinnedPeersWidgetReceiver::class.java)) {
            finish()
            return
        }

        setContent {
            BirdSocksTheme {
                PinnedPeersWidgetConfigScreen(
                    appWidgetId = appWidgetId,
                    onSaved = {
                        setResult(RESULT_OK, result)
                        finish()
                    },
                    onCancel = { finish() }
                )
            }
        }
    }
}

private data class PeerChoice(val id: String, val name: String, val ip: String, val online: Boolean)

@Composable
private fun PinnedPeersWidgetConfigScreen(
    appWidgetId: Int,
    onSaved: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(appWidgetId) {
        val config = WidgetUpdates.loadPinnedPeersConfig(context, appWidgetId)
        selectedIds = config.pinnedIds.toSet()
        loaded = true
    }

    val livePeers = remember {
        NetbirdState.status.value?.fullStatus?.peers.orEmpty()
            .filter { it.pubKey.isNotEmpty() || it.shortName.isNotEmpty() }
            .map { p -> PeerChoice(id = p.pubKey.ifEmpty { p.shortName.ifEmpty { p.address } }, name = p.shortName, ip = p.address, online = p.connected) }
            .distinctBy { it.id }
            .sortedWith(compareByDescending<PeerChoice> { it.online }.thenBy { it.name.lowercase() })
    }

    val choices = remember(livePeers, selectedIds) {
        val knownIds = livePeers.map { it.id }.toSet()
        val offlineMissing = selectedIds.filter { it !in knownIds }
            .sortedBy { it.lowercase() }
            .map { PeerChoice(id = it, name = it.take(16), ip = "", online = false) }
        livePeers + offlineMissing
    }

    fun toggle(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    fun save() = scope.launch {
        WidgetUpdates.savePinnedPeersConfig(
            context,
            appWidgetId,
            PinnedPeersWidgetConfig(pinnedIds = selectedIds.toList())
        )
        onSaved()
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.widget_pinned_peers_config_title),
                onBack = onCancel,
                actions = {
                    TextButton(
                        onClick = { save() },
                        enabled = loaded,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_save), fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HelpText(stringResource(R.string.widget_pinned_peers_config_help))

            if (choices.isEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.widget_pinned_peers_config_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(choices, key = { it.id }) { peer ->
                        val checked = peer.id in selectedIds
                        Surface(
                            onClick = { toggle(peer.id) },
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ListItem(
                                headlineContent = {
                                    Text(peer.name, fontWeight = FontWeight.Medium)
                                },
                                supportingContent = if (peer.ip.isNotEmpty()) {
                                    {
                                        Text(
                                            text = peer.ip,
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else null,
                                trailingContent = {
                                    Checkbox(checked = checked, onCheckedChange = { toggle(peer.id) })
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                            )
                        }
                    }
                }
            }
        }
    }
}
