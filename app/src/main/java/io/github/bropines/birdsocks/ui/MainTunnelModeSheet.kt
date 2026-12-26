package io.github.bropines.birdsocks.ui

import android.app.Activity
import android.net.VpnService
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.RootTun
import io.github.bropines.birdsocks.core.TunVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class QuickTunnelMode(
    val title: String,
    val icon: ImageVector,
    val description: String,
    val warning: String = description,
    val danger: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainTunnelModeSheet(
    onChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val vpnDenied = stringResource(R.string.nb_tun_denied)
    val rootDenied = stringResource(R.string.nb_tun_root_denied)
    val scope = rememberCoroutineScope()
    val tunOn = GlobalSettings.isTunModeEnabled(context)
    val engine = GlobalSettings.getTunEngine(context)
    val vpnEngine = vpnTabEngine(engine, GlobalSettings.getString(context, VPN_TAB_ENGINE, ""))
    val current = when {
        !tunOn -> 0
        engine == GlobalSettings.TUN_ENGINE_ROOT -> 2
        else -> 1
    }
    var target by remember(current) { mutableIntStateOf(current) }
    var busy by remember { mutableStateOf(false) }

    val otherVpnActive = remember(context) {
        runCatching { TunVpnService.otherVpnActive(context) }.getOrDefault(false)
    }
    val modes = listOf(
        QuickTunnelMode(
            title = stringResource(R.string.nb_tun_mode_proxy),
            icon = Icons.Default.SwapHoriz,
            description = stringResource(R.string.nb_tun_mode_proxy_desc),
        ),
        QuickTunnelMode(
            title = stringResource(R.string.nb_tun_mode_vpn),
            icon = Icons.Default.VpnLock,
            description = stringResource(R.string.nb_tun_mode_vpn_desc),
            warning = stringResource(if (otherVpnActive) R.string.nb_tun_warning_body_busy else R.string.nb_tun_warning_body),
        ),
        QuickTunnelMode(
            title = stringResource(R.string.nb_tun_engine_root),
            icon = Icons.Default.Security,
            description = stringResource(R.string.nb_tun_engine_root_desc),
            warning = stringResource(R.string.nb_tun_engine_root_desc),
            danger = true,
        ),
    )

    fun enableVpn() {
        if (engine != vpnEngine) GlobalSettings.setTunEngine(context, vpnEngine)
        GlobalSettings.setTunModeEnabled(context, true)
        TunVpnService.clearConsentNotice(context)
        TunVpnService.start(context)
        onChanged(true)
        onDismiss()
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        busy = false
        if (result.resultCode == Activity.RESULT_OK) enableVpn()
        else Toast.makeText(context, vpnDenied, Toast.LENGTH_SHORT).show()
    }

    val choice = modes[target]
    AppModalSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.nb_tun_mode_title), style = MaterialTheme.typography.titleLarge)
            ModeTileRow {
                modes.forEachIndexed { index, mode ->
                    ModeTile(
                        title = mode.title,
                        icon = mode.icon,
                        active = index == target,
                        danger = mode.danger,
                        busy = busy && index == target,
                        nested = true,
                        modifier = Modifier.weight(1f),
                    ) { if (!busy) target = index }
                }
            }
            Text(
                if (current == target) choice.description else choice.warning,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                enabled = current != target && !busy,
                onClick = {
                    when (target) {
                        0 -> {
                            GlobalSettings.setTunModeEnabled(context, false)
                            TunVpnService.stop(waitMs = 0)
                            onChanged(false)
                            onDismiss()
                        }
                        1 -> {
                            val ask = VpnService.prepare(context)
                            if (ask == null) enableVpn()
                            else {
                                busy = true
                                runCatching { consent.launch(ask) }.onFailure {
                                    busy = false
                                    Toast.makeText(context, vpnDenied, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        2 -> scope.launch {
                            busy = true
                            try {
                                if (withContext(Dispatchers.IO) { RootTun.isRootAvailable() }) {
                                    GlobalSettings.setString(context, VPN_TAB_ENGINE, vpnEngine)
                                    GlobalSettings.setTunEngine(context, GlobalSettings.TUN_ENGINE_ROOT)
                                    GlobalSettings.setTunModeEnabled(context, true)
                                    TunVpnService.clearConsentNotice(context)
                                    TunVpnService.start(context)
                                    onChanged(true)
                                    onDismiss()
                                } else {
                                    Toast.makeText(context, rootDenied, Toast.LENGTH_LONG).show()
                                }
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = if (choice.danger) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    else ButtonDefaults.buttonColors(),
            ) { Text(stringResource(R.string.tunnel_mode_switch_confirm)) }
        }
    }
}
