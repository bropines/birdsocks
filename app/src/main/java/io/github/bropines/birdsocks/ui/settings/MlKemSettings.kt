package io.github.bropines.birdsocks.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.PqMechanism
import io.github.bropines.birdsocks.core.PqSelection
import io.github.bropines.birdsocks.core.SlidingSegmentedChips
import io.github.bropines.birdsocks.core.pqSelection
import io.github.bropines.birdsocks.models.NbConfig
import io.github.bropines.birdsocks.models.NbConnState
import io.github.bropines.birdsocks.models.NbStatus
import io.github.bropines.birdsocks.ui.*
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

internal enum class PqAction { IGNORE, CONFIRM, APPLY }

internal data class PqSettingsState(
    val saved: PqSelection?,
    val effective: PqSelection?,
    val conflict: Boolean,
) {
    fun action(target: PqSelection, confirmed: Boolean = false): PqAction = when {
        saved == null || (!conflict && target == saved) -> PqAction.IGNORE
        !confirmed && (conflict || saved.rosenpassGuard || target.strict || target.mechanism != saved.mechanism) -> PqAction.CONFIRM
        else -> PqAction.APPLY
    }
}

internal fun pqSettingsState(running: Boolean, config: NbConfig?, status: NbStatus?): PqSettingsState {
    val profile = config.takeIf { running }
    val local = status?.takeIf { running && it.state == NbConnState.Connected }
        ?.fullStatus?.localPeerState?.takeIf { it.pubKey.isNotBlank() }
    return PqSettingsState(
        saved = profile?.pqSelection,
        effective = local?.pqSelection,
        conflict = profile?.pqMlkemEnabled == true && profile.rosenpassEnabled,
    )
}

/** The two APIs express strictness in opposite directions. Clear the unused pair explicitly. */
internal fun JsonObjectBuilder.putPqSelection(selection: PqSelection) {
    val mlkem = selection.mechanism == PqMechanism.MLKEM
    val rosenpass = selection.mechanism == PqMechanism.ROSENPASS
    put("pqMlkemEnabled", mlkem)
    put("pqMlkemStrict", mlkem && selection.strict)
    put("rosenpassEnabled", rosenpass)
    put("rosenpassPermissive", rosenpass && !selection.strict)
    put("rosenpassGuard", selection.supportsGuard && selection.rosenpassGuard)
}

@Composable
internal fun MlKemSettings(env: SettingsEnv) {
    val state = pqSettingsState(env.running, env.config, env.status)
    val owner = env.status?.fullStatus?.localPeerState?.pubKey
    val saved = state.saved
    var draft by remember(env.profile, owner, env.config, saved) { mutableStateOf(saved) }
    var pending by remember(env.profile, owner, env.config, state) { mutableStateOf<PqSelection?>(null) }

    fun save(target: PqSelection, confirmed: Boolean = false) {
        when (state.action(target, confirmed)) {
            PqAction.IGNORE -> Unit
            PqAction.CONFIRM -> pending = target
            PqAction.APPLY -> env.setConfig { putPqSelection(target) }
        }
    }

    val storedLabel = if (state.conflict) stringResource(R.string.pq_both) else selectionLabel(saved)
    SettingsCard(stringResource(R.string.nb_settings_mlkem), note = stringResource(R.string.mlkem_reconnect)) {
        Column(
            modifier = Modifier.fillMaxWidth().settingAnchor(stringResource(R.string.nb_settings_mlkem))
                .then(if (draft?.supportsGuard != true) Modifier.settingAnchor(stringResource(R.string.rp_guard_title)) else Modifier),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HelpText(stringResource(R.string.nb_settings_mlkem_desc), lines = 3)
            ModeStatus(R.string.mlkem_profile, storedLabel)
            ModeStatus(R.string.mlkem_effective, selectionLabel(state.effective))
            val differs = state.effective != null && saved != null && saved != state.effective
            if (differs) Text(
                stringResource(R.string.mlkem_mismatch),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
            HelpText(stringResource(R.string.mlkem_policy), lines = Int.MAX_VALUE)
            HorizontalDivider()
            val target = draft
            if (target == null) {
                Text(
                    stringResource(if (env.running) R.string.mlkem_config_missing else R.string.nb_settings_netbird_off),
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                if (state.conflict) WarningText(R.string.pq_conflict)
                MechanismPicker(target) { draft = it }
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { save(target) },
                    enabled = state.action(target) != PqAction.IGNORE
                ) { Text(stringResource(R.string.action_save)) }
            }
        }
    }

    pending?.let { target ->
        AppAlertDialog(
            onDismissRequest = { pending = null },
            icon = { Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.pq_confirm_title)) },
            text = {
                Column(
                    Modifier.tvReadingStop().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(stringResource(R.string.pq_confirm_change, storedLabel, selectionLabel(target)))
                    if (target.mechanism == PqMechanism.OFF) {
                        Text(stringResource(R.string.pq_confirm_off))
                    } else {
                        if (state.conflict || (saved?.mechanism != PqMechanism.OFF && saved?.mechanism != target.mechanism)) {
                            Text(stringResource(R.string.pq_confirm_switch))
                        }
                        if (target.strict) WarningText(target.strictWarning)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    save(target, confirmed = true)
                }) { Text(stringResource(R.string.pq_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@get:StringRes
private val PqSelection.strictWarning: Int
    get() = when {
        rosenpassGuard -> R.string.rp_guard_limits
        mechanism == PqMechanism.ROSENPASS -> R.string.pq_rp_strict
        else -> R.string.mlkem_confirm_body
    }

@Composable
private fun MechanismPicker(target: PqSelection, change: (PqSelection) -> Unit) {
    ModeTileRow {
        for (mechanism in PqMechanism.entries) {
            ModeTile(
                title = mechanismLabel(mechanism),
                icon = when (mechanism) {
                    PqMechanism.OFF -> Icons.Default.LockOpen
                    PqMechanism.MLKEM -> Icons.Default.EnhancedEncryption
                    PqMechanism.ROSENPASS -> Icons.Default.VerifiedUser
                },
                active = target.mechanism == mechanism,
                nested = true,
                modifier = Modifier.weight(if (mechanism == PqMechanism.ROSENPASS) 1.35f else 1f)
            ) { change(target.changeMode(mechanism, target.strict)) }
        }
    }
    if (target.mechanism == PqMechanism.OFF) return
    SlidingSegmentedChips(
        options = listOf(stringResource(R.string.nb_settings_mlkem_permissive), stringResource(R.string.nb_settings_mlkem_strict)),
        selectedIndex = if (target.strict) 1 else 0,
        onOptionSelected = { change(target.changeMode(target.mechanism, it == 1)) },
        modifier = Modifier.fillMaxWidth()
    )
    val hint = if (target.mechanism == PqMechanism.ROSENPASS) R.string.pq_rp_help else R.string.mlkem_compatibility
    HelpText(stringResource(hint), lines = Int.MAX_VALUE)
    if (target.supportsGuard) {
        SettingsSwitchItem(
            stringResource(R.string.rp_guard_title), stringResource(R.string.rp_guard_help),
            Icons.Default.VerifiedUser, target.rosenpassGuard
        ) { change(target.copy(rosenpassGuard = it)) }
    }
    if (target.strict) WarningText(target.strictWarning)
}

@Composable
private fun WarningText(@StringRes message: Int) {
    Text(
        stringResource(message),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.tvReadingStop()
    )
}

@Composable
private fun mechanismLabel(mechanism: PqMechanism): String = when (mechanism) {
    PqMechanism.OFF -> stringResource(R.string.nb_settings_mlkem_off)
    PqMechanism.MLKEM -> "ML-KEM"
    PqMechanism.ROSENPASS -> "Rosenpass"
}

@Composable
private fun selectionLabel(mode: PqSelection?): String = when {
    mode == null -> stringResource(R.string.mlkem_unknown)
    mode.rosenpassGuard -> stringResource(R.string.rp_guard_mode)
    mode.mechanism == PqMechanism.OFF -> mechanismLabel(mode.mechanism)
    else -> stringResource(
        R.string.pq_mode_label,
        mechanismLabel(mode.mechanism),
        stringResource(if (mode.strict) R.string.nb_settings_mlkem_strict else R.string.nb_settings_mlkem_permissive)
    )
}

@Composable
private fun ModeStatus(@StringRes label: Int, value: String) {
    Row(
        Modifier.fillMaxWidth().tvReadingStop().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
}
