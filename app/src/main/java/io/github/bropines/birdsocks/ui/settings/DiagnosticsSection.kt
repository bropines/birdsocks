package io.github.bropines.birdsocks.ui.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import appctr.Appctr
import io.github.bropines.birdsocks.BuildConfig
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.BatteryNotice
import io.github.bropines.birdsocks.core.Exposure
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.LinkMtu
import io.github.bropines.birdsocks.core.Netbird
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.core.SlidingSegmentedChips
import io.github.bropines.birdsocks.ui.AppModalSheet
import io.github.bropines.birdsocks.ui.DiagnosticsActivity
import io.github.bropines.birdsocks.ui.HelpText
import io.github.bropines.birdsocks.ui.LogsActivity
import io.github.bropines.birdsocks.ui.SensitiveClipboard
import io.github.bropines.birdsocks.ui.SettingsCard
import io.github.bropines.birdsocks.ui.SettingsClickableItem
import io.github.bropines.birdsocks.ui.SettingsEditItem
import io.github.bropines.birdsocks.ui.SettingsSwitchItem
import io.github.bropines.birdsocks.ui.SheetActionRow
import io.github.bropines.birdsocks.ui.SheetFooterSpacer
import io.github.bropines.birdsocks.ui.SheetHeader
import io.github.bropines.birdsocks.ui.SheetScrollBody
import io.github.bropines.birdsocks.ui.settingAnchor
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put

/**
 * Settings → Diagnostics & developer: how much the daemon logs and with what
 * environment, whether the server may ask for a debug bundle, and the way to
 * the Diagnostics screen and the logs.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun DiagnosticsSection(env: SettingsEnv) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cfg = env.config

    SettingsCard(stringResource(R.string.settings_card_developer)) {
        var level by remember { mutableStateOf(GlobalSettings.getLogLevel(context)) }
        val levels = listOf("info", "debug", "trace")
        Column(Modifier.settingAnchor(stringResource(R.string.nb_settings_log_level), outset = 6.dp)) {
            Text(stringResource(R.string.nb_settings_log_level), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            SlidingSegmentedChips(levels, levels.indexOf(level).coerceAtLeast(0), { i ->
                // Saved for the next start, and applied to the running daemon at once.
                GlobalSettings.setLogLevel(context, levels[i]); level = levels[i]
                if (env.running) scope.launch { runCatching { Netbird.setLogLevel(levels[i]) } }
            }, Modifier.fillMaxWidth().padding(bottom = 8.dp))
        }
        var extraEnv by remember { mutableStateOf(GlobalSettings.getExtraEnv(context)) }
        SettingsEditItem(stringResource(R.string.nb_settings_env), extraEnv.lines().filter { it.isNotBlank() }.joinToString(", "), Icons.Default.Code,
            placeholder = "NB_RELAY_TRANSPORT=ws", description = stringResource(R.string.nb_settings_env_desc)
        ) { env.startSetting { GlobalSettings.setExtraEnv(context, it.split(',', '\n').joinToString("\n") { l -> l.trim() }); extraEnv = GlobalSettings.getExtraEnv(context) } }
        // A profile setting: next to the bundle it serves rather than with the network's.
        if (cfg == null) {
            HelpText(stringResource(R.string.nb_settings_netbird_off), Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        } else {
            SettingsSwitchItem(stringResource(R.string.nb_settings_remote_jobs), stringResource(R.string.nb_settings_remote_jobs_desc), Icons.Default.BugReport, cfg.remoteJobsAllowed) {
                env.setConfig { put("remoteJobsAllowed", it) }
            }
        }
    }

    SettingsCard(stringResource(R.string.settings_sect_tools)) {
        val mtu = remember { LinkMtu.read(context) }
        var showExposure by remember { mutableStateOf(false) }
        var showReport by remember { mutableStateOf(false) }

        if (mtu != null) {
            HelpText(
                if (mtu.isLow) stringResource(R.string.nb_settings_link_mtu_low, mtu.ifaceName, mtu.mtu)
                else stringResource(R.string.nb_settings_link_mtu_ok, mtu.ifaceName, mtu.mtu),
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = if (mtu.isLow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        SettingsClickableItem(stringResource(R.string.nb_settings_exposure), stringResource(R.string.nb_settings_exposure_desc), Icons.Default.Security) {
            showExposure = true
        }
        SettingsClickableItem(stringResource(R.string.nb_settings_report_issue), stringResource(R.string.nb_settings_report_issue_desc), Icons.Default.Assignment) {
            showReport = true
        }
        SettingsClickableItem(stringResource(R.string.nb_menu_diagnostics), stringResource(R.string.settings_link_diagnostics_desc), Icons.Default.MonitorHeart) {
            context.startActivity(DiagnosticsActivity.intent(context))
        }
        SettingsClickableItem(stringResource(R.string.logs_title), stringResource(R.string.settings_link_logs_desc), Icons.AutoMirrored.Filled.List) {
            context.startActivity(LogsActivity.intent(context, "ALL"))
        }

        if (showExposure) {
            val items = io.github.bropines.birdsocks.ui.rememberExposure()
            val title = stringResource(R.string.nb_settings_exposure)
            AppModalSheet(onDismissRequest = { showExposure = false }) {
                SheetHeader(title = title, onClose = { showExposure = false })
                SheetScrollBody(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items.forEach { item ->
                        Text(
                            "[${item.scope}] ${item.label}: ${item.detail}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (item.active && item.scope == Exposure.Scope.LAN && !item.authenticated)
                                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
                SheetFooterSpacer()
            }
        }

        if (showReport) {
            val title = stringResource(R.string.nb_report_title)
            val shareLabel = stringResource(R.string.nb_report_share)
            val copyLabel = stringResource(R.string.nb_report_copy)
            val report = remember {
                buildString {
                    appendLine("BirdSocks ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH})")
                    appendLine("Core: ${Appctr.coreVersion()}")
                    appendLine("Android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}), ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                    appendLine("Mode: ${if (!GlobalSettings.isTunModeEnabled(context)) "Proxy" else if (GlobalSettings.isTunRoot(context)) "Root" else "VPN (${GlobalSettings.getTunEngine(context)})"}")
                    appendLine("Running: ${NetbirdState.isRunning}, State: ${NetbirdState.statusFlow.value?.state?.name ?: "None"}")
                    appendLine("Background restricted: ${BatteryNotice.isBackgroundRestricted(context)}")
                    appendLine("Watchdog: ${GlobalSettings.isServiceWatchdogEnabled(context)}, Sleep: ${GlobalSettings.getSleepMode(context)}")
                    appendLine("DNS proxy: ${GlobalSettings.isDnsProxyEnabled(context)}, noFallback: ${GlobalSettings.isDnsNoFallback(context)}, keepOrder: ${GlobalSettings.isDnsKeepOrder(context)}")
                    if (mtu != null) appendLine("Link MTU: ${mtu.ifaceName}=${mtu.mtu} (v6=${mtu.hasIpv6}, low=${mtu.isLow})")
                    appendLine("Exposure:")
                    appendLine(Exposure.summaryText(context))
                }
            }
            AppModalSheet(onDismissRequest = { showReport = false }) {
                SheetHeader(title = title, onClose = { showReport = false })
                SheetScrollBody(modifier = Modifier.weight(1f, fill = false)) {
                    Text(report, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
                SheetActionRow {
                    TextButton(onClick = {
                        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
                        context.startActivity(Intent.createChooser(share, title))
                    }) { Text(shareLabel) }
                    Button(onClick = {
                        SensitiveClipboard.copy(context, "BirdSocks diagnostics", report, sensitive = false)
                        showReport = false
                    }) { Text(copyLabel) }
                }
            }
        }
    }
}
