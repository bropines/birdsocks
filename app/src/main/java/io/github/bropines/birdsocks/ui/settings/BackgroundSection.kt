package io.github.bropines.birdsocks.ui.settings

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.BatteryNotice
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.ServiceWatchdog
import io.github.bropines.birdsocks.core.SleepMode
import io.github.bropines.birdsocks.core.SlidingSegmentedChips
import io.github.bropines.birdsocks.ui.HelpText
import io.github.bropines.birdsocks.ui.PermissionsActivity
import io.github.bropines.birdsocks.ui.SettingsCard
import io.github.bropines.birdsocks.ui.SettingsClickableItem
import io.github.bropines.birdsocks.ui.SettingsSwitchItem
import io.github.bropines.birdsocks.ui.settingAnchor

/** Settings → Background & permissions. Each of these applies at once. */
@Composable
internal fun BackgroundSection() {
    val context = LocalContext.current
    if (BatteryNotice.isBackgroundRestricted(context)) {
        SettingsCard(stringResource(R.string.nb_settings_background)) {
            HelpText(
                stringResource(R.string.nb_settings_battery_restricted),
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.error
            )
        }
    }
    SettingsCard(stringResource(R.string.nb_settings_background)) {
        // The one place for this switch: the events page reads it, it does not offer it.
        var eventNotes by remember { mutableStateOf(GlobalSettings.isEventNotifications(context)) }
        SettingsSwitchItem(stringResource(R.string.nb_settings_event_notifications), stringResource(R.string.nb_settings_event_notifications_desc), Icons.Default.NotificationsActive, eventNotes) {
            GlobalSettings.setEventNotifications(context, it); eventNotes = it
        }
        var autoStart by remember { mutableStateOf(GlobalSettings.isAutoStartEnabled(context)) }
        SettingsSwitchItem(stringResource(R.string.nb_settings_boot), stringResource(R.string.nb_settings_boot_desc), Icons.Default.RestartAlt, autoStart) {
            GlobalSettings.setAutoStartEnabled(context, it); autoStart = it
        }
        var watchdog by remember { mutableStateOf(GlobalSettings.isServiceWatchdogEnabled(context)) }
        SettingsSwitchItem(stringResource(R.string.nb_settings_watchdog), stringResource(R.string.nb_settings_watchdog_desc), Icons.Default.HealthAndSafety, watchdog) {
            GlobalSettings.setServiceWatchdogEnabled(context, it); watchdog = it
            ServiceWatchdog.schedule(context)
        }
        var sleepMode by remember { mutableStateOf(GlobalSettings.getSleepMode(context)) }
        Column(Modifier.settingAnchor(stringResource(R.string.nb_settings_sleep_mode), outset = 6.dp)) {
            Text(stringResource(R.string.nb_settings_sleep_mode), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
            io.github.bropines.birdsocks.ui.ModeTileRow(Modifier.padding(bottom = 8.dp)) {
                io.github.bropines.birdsocks.ui.ModeTile(
                    title = stringResource(R.string.nb_settings_sleep_off),
                    icon = Icons.Default.Bedtime,
                    active = sleepMode == GlobalSettings.SLEEP_OFF,
                    nested = true,
                    modifier = Modifier.weight(1f),
                ) { GlobalSettings.setSleepMode(context, GlobalSettings.SLEEP_OFF); sleepMode = GlobalSettings.SLEEP_OFF; SleepMode.apply(context) }
                io.github.bropines.birdsocks.ui.ModeTile(
                    title = stringResource(R.string.nb_settings_sleep_periodic),
                    icon = Icons.Default.Alarm,
                    active = sleepMode == GlobalSettings.SLEEP_PERIODIC,
                    nested = true,
                    modifier = Modifier.weight(1f),
                ) { GlobalSettings.setSleepMode(context, GlobalSettings.SLEEP_PERIODIC); sleepMode = GlobalSettings.SLEEP_PERIODIC; SleepMode.apply(context) }
                io.github.bropines.birdsocks.ui.ModeTile(
                    title = stringResource(R.string.nb_settings_sleep_always),
                    icon = Icons.Default.Bolt,
                    active = sleepMode == GlobalSettings.SLEEP_ALWAYS,
                    nested = true,
                    modifier = Modifier.weight(1f),
                ) { GlobalSettings.setSleepMode(context, GlobalSettings.SLEEP_ALWAYS); sleepMode = GlobalSettings.SLEEP_ALWAYS; SleepMode.apply(context) }
            }
        }
        var exitGuard by remember { mutableStateOf(GlobalSettings.isExitNodeGuardEnabled(context)) }
        SettingsSwitchItem(stringResource(R.string.nb_settings_exit_guard), stringResource(R.string.nb_settings_exit_guard_desc), Icons.Default.Shield, exitGuard) {
            GlobalSettings.setExitNodeGuardEnabled(context, it); exitGuard = it
        }
        var exitGuardAuto by remember { mutableStateOf(GlobalSettings.isExitNodeGuardAutoDirect(context)) }
        SettingsSwitchItem(stringResource(R.string.nb_settings_exit_guard_auto), stringResource(R.string.nb_settings_exit_guard_auto_desc), Icons.Default.AltRoute, exitGuardAuto, enabled = exitGuard) {
            GlobalSettings.setExitNodeGuardAutoDirect(context, it); exitGuardAuto = it
        }
        var hideFromRecents by remember { mutableStateOf(GlobalSettings.isHideFromRecents(context)) }
        SettingsSwitchItem(stringResource(R.string.settings_hide_from_recents), stringResource(R.string.settings_hide_from_recents_desc), Icons.Default.VisibilityOff, hideFromRecents) {
            GlobalSettings.setHideFromRecents(context, it); hideFromRecents = it
        }
        SettingsClickableItem(stringResource(R.string.nb_settings_permissions), stringResource(R.string.nb_settings_permissions_desc), Icons.Default.BatteryChargingFull) {
            context.startActivity(Intent(context, PermissionsActivity::class.java))
        }
    }
}
