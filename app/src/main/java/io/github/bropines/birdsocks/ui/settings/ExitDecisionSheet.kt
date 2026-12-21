package io.github.bropines.birdsocks.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.ExitDecision
import io.github.bropines.birdsocks.core.ExitDecisionLog
import io.github.bropines.birdsocks.core.ExitDecisionReason
import io.github.bropines.birdsocks.ui.*
import java.text.DateFormat
import java.util.Date

@StringRes
internal fun ExitDecisionReason.label(): Int = when (this) {
    ExitDecisionReason.SELECTED -> R.string.np_decision_selected
    ExitDecisionReason.FAILOVER -> R.string.np_decision_failover
    ExitDecisionReason.RESTORED -> R.string.np_decision_restored
    ExitDecisionReason.NO_BACKUP -> R.string.np_decision_no_backup
    ExitDecisionReason.MANUAL -> R.string.np_decision_manual
    ExitDecisionReason.PAUSED -> R.string.np_decision_paused
    ExitDecisionReason.DISABLED -> R.string.np_decision_disabled
    ExitDecisionReason.FAILED -> R.string.np_decision_failed
}

/** A row keeps its focus as entries arrive, even if the clock repeats a millisecond. */
internal fun decisionKeys(entries: List<ExitDecision>): List<String> {
    val seen = mutableMapOf<ExitDecision, Int>()
    return entries.asReversed().map { entry ->
        val ordinal = seen.getOrDefault(entry, 0)
        seen[entry] = ordinal + 1
        "${entry.timestamp}/${entry.reason}/$ordinal"
    }.asReversed()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExitDecisionSheet(entries: List<ExitDecision>, close: () -> Unit, clear: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    AppModalSheet(onDismissRequest = close) {
        SheetHeader(stringResource(R.string.np_decisions), onClose = close)
        ExitDecisionList(entries, Modifier.weight(1f, fill = false))
        SheetActionRow {
            TextButton(onClick = { confirming = true }, enabled = entries.isNotEmpty()) {
                Icon(Icons.Default.DeleteOutline, null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.np_decisions_clear))
            }
        }
    }
    if (confirming) AppAlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(stringResource(R.string.np_decisions_clear)) },
        text = { Text(stringResource(R.string.np_decisions_confirm)) },
        dismissButton = {
            TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.action_cancel)) }
        },
        confirmButton = {
            TextButton(onClick = {
                confirming = false
                clear()
            }) { Text(stringResource(R.string.action_clear), color = MaterialTheme.colorScheme.error) }
        }
    )
}

@Composable
internal fun ExitDecisionList(entries: List<ExitDecision>, modifier: Modifier = Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, locale) }
    val keys = remember(entries) { decisionKeys(entries) }
    val state = rememberLazyListState()
    // Clearing disables the focused action. Give the remote a valid stop in the empty list.
    val entry = key(entries.isEmpty()) { rememberWindowEntry() }
    TvWindowEntry(entry)
    LazyColumn(
        modifier.fillMaxWidth().tvWindowEntered(entry).tvScrollPastStops(state),
        state = state,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 4.dp)
    ) {
        item(key = "privacy") {
            Text(
                stringResource(R.string.np_decisions_private, ExitDecisionLog.LIMIT),
                modifier = Modifier.fillMaxWidth().tvEntryPoint(entry).tvReadingStop().padding(8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (entries.isEmpty()) item(key = "empty") {
            Text(
                stringResource(R.string.np_decisions_empty),
                modifier = Modifier.fillMaxWidth().tvReadingStop().padding(12.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        itemsIndexed(entries, key = { index, _ -> keys[index] }) { _, entry ->
            val warning = entry.reason == ExitDecisionReason.FAILED || entry.reason == ExitDecisionReason.NO_BACKUP
            val icon = when (entry.reason) {
                ExitDecisionReason.SELECTED -> Icons.Default.CheckCircle
                ExitDecisionReason.FAILOVER -> Icons.Default.SwapHoriz
                ExitDecisionReason.RESTORED -> Icons.Default.Restore
                ExitDecisionReason.NO_BACKUP, ExitDecisionReason.FAILED -> Icons.Default.Warning
                ExitDecisionReason.MANUAL -> Icons.Default.TouchApp
                ExitDecisionReason.PAUSED -> Icons.Default.PauseCircle
                ExitDecisionReason.DISABLED -> Icons.Default.Block
            }
            Surface(
                modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }.tvReadingStop(),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(entry.reason.label()), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            date.format(Date(entry.timestamp)),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}
