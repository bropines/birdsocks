package io.github.bropines.birdsocks.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.*
import io.github.bropines.birdsocks.models.*
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * A titled group of settings rows. [note] is one line under the title saying
 * how a change here applies (a restart, a reconnect), for the groups where
 * that is not obvious.
 */
@Composable
fun SettingsCard(title: String, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = if (note == null) 12.dp else 2.dp)
            )
            if (note != null) HelpText(note, Modifier.padding(bottom = 12.dp), lines = 1)
            content()
        }
    }
}

/**
 * A row that opens something. [modifier] goes on the row, inside its outer
 * padding: a row whose title is not a fixed string gives it a
 * [settingAnchor] of its own there, so the search can still open on it.
 */
@Composable
fun SettingsClickableItem(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    SettingsActionRow(title, subtitle, icon, enabled, modifier, onClick) {
        Icon(Icons.Default.ChevronRight, null, tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline)
    }
}

/** Navigation and switch rows share typography, search anchors and help behaviour. */
@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val help = remember(subtitle) { mutableStateOf(false) }
    ExplainedRow(
        onClick = { if (enabled) onClick() },
        help = help,
        modifier = Modifier.padding(vertical = 4.dp).settingAnchor(title).then(modifier),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.3f else 0.1f)
    ) {
        ListItem(
            supportingContent = { HelpText(subtitle, color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline, expanded = help, inClickableRow = true) },
            leadingContent = { Icon(icon, null, tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline) },
            trailingContent = trailing,
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
        ) { Text(title, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline) }
    }
}

/**
 * Explanatory text that starts folded: [lines] lines at most, an ⓘ at the end
 * when there is more. Tapping unfolds it in place; a parent may drive
 * [expanded] itself, for instance from a long press on its row. Screens used to
 * carry whole paragraphs under every control; this keeps the first sentence in
 * view and the rest one tap away.
 *
 * On its own the whole folded text is the tap target. Inside a row that is a
 * button itself, pass [inClickableRow]: then only the ⓘ unfolds — Compose
 * widens a small clickable to the minimum touch size, so it is easy to hit —
 * and a tap on the text is the row's. Taking the whole text there left the
 * row a few pixels of its own to be pressed.
 *
 * With a remote the same two cases read differently (ExplainedRow.kt). On its
 * own a folded text is a stop, ringed, and OK unfolds it — which also lets the
 * remote scroll to a text that has nothing else near it. In an [ExplainedRow]
 * it is no stop at all: the row unfolds it once the remote has rested there.
 */
@Composable
fun HelpText(
    text: String,
    modifier: Modifier = Modifier,
    lines: Int = 2,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    expanded: MutableState<Boolean> = remember(text) { mutableStateOf(false) },
    inClickableRow: Boolean = false,
) {
    var cut by remember(text) { mutableStateOf(false) }
    // Non-null in a row a television unfolds the help of. Only a text that is
    // cut follows it: one that fits has nothing to unfold, and marking it open
    // would hang the fold's arrow on it.
    val rowRevealed = LocalRowHelpRevealed.current
    val open = expanded.value || (rowRevealed == true && cut)
    // The whole folded text is the tap target, not only the ⓘ: at 16dp the
    // icon was a third of the minimum touch size, and "tap the explanation to
    // read it" is what the fold promises. No ripple — it is text, not a button.
    val expandLabel = stringResource(if (open) R.string.help_collapse else R.string.help_expand)
    val source = remember { MutableInteractionSource() }
    val toggle = Modifier.clickable(
        enabled = cut || open,
        interactionSource = source,
        indication = null,
        onClickLabel = expandLabel,
        role = Role.Button
    ) { expanded.value = !open }
    // What the remote makes of the ⓘ in a row: nothing where the row unfolds
    // the text itself, a ringed stop in a row that does not.
    val iconToggle = if (rowRevealed != null) Modifier.tvNoFocus().then(toggle) else Modifier.tvFocusRing(source, CircleShape).then(toggle)
    Row(
        modifier = modifier
            .then(if (inClickableRow) Modifier else Modifier.tvHelpFocusRing(source))
            .animateContentSize()
            .then(if (inClickableRow) Modifier else toggle),
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text,
            style = style,
            color = color,
            fontWeight = fontWeight,
            textAlign = textAlign,
            lineHeight = lineHeight,
            maxLines = if (open) Int.MAX_VALUE else lines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) cut = it.hasVisualOverflow },
            modifier = Modifier.weight(1f)
        )
        if (cut || open) {
            Icon(
                if (open) Icons.Default.ExpandLess else Icons.Default.Info,
                contentDescription = if (inClickableRow) expandLabel else null,
                tint = color.copy(alpha = 0.7f),
                modifier = Modifier
                    .padding(start = 4.dp, bottom = 1.dp)
                    .then(if (inClickableRow) iconToggle else Modifier)
                    .size(16.dp)
            )
        }
    }
}

/** Long press on a settings row: the full explanation, in the parent's locale. */
@Composable
private fun SettingsHelpDialog(title: String, text: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(ctx.getString(android.R.string.ok)) } }
    )
}

@Composable
fun SettingsSwitchItem(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    SettingsActionRow(title, subtitle, icon, enabled, Modifier, { onCheckedChange(!checked) }) {
        Switch(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            modifier = Modifier.tvNoFocus(),
            enabled = enabled,
        )
    }
}

/**
 * A row with a value, edited in a dialog. [suggestions] are values offered as
 * chips under the field, each added to or taken out of a comma-separated list;
 * [error] says what is wrong with a typed value, under the field, and Save
 * waits until nothing is.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsEditItem(
    title: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    placeholder: String = "",
    description: String = "",
    enabled: Boolean = true,
    suggestions: List<String> = emptyList(),
    onAction: (() -> String)? = null,
    actionIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    error: ((String) -> String?)? = null,
    password: Boolean = false,
    onSave: (String) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(value) }
    LaunchedEffect(showDialog) { if (showDialog) text = value }
    val notSet = stringResource(R.string.settings_not_set)
    // A dialog/sheet opens its own window whose LocalContext ignores the app
    // locale, so its strings are resolved through this parent context instead —
    // see wrapContextWithLocale().
    val ctx = LocalContext.current
    // What the row shows under its title: the description while there is no
    // value (or the row is locked), otherwise the value. A shown description
    // folds like every other explanation; a hidden one opens on a long press.
    val showsDescription = description.isNotEmpty() && (!enabled || value.isEmpty())
    val supporting = if (showsDescription) description else if (value.isEmpty()) placeholder.ifEmpty { notSet } else if (password) "••••••••" else value
    val help = remember(supporting) { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    if (showHelp) SettingsHelpDialog(title, description.ifEmpty { placeholder.ifEmpty { notSet } }) { showHelp = false }
    ExplainedRow(
        onClick = { if (enabled) showDialog = true },
        help = help,
        modifier = Modifier.padding(vertical = 4.dp).settingAnchor(title),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.3f else 0.15f),
        onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            if (showsDescription) help.value = !help.value else showHelp = true
        }
    ) {
        ListItem(
            supportingContent = {
                HelpText(
                    supporting,
                    lines = if (showsDescription) 2 else 1,
                    color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    expanded = help,
                    inClickableRow = true
                )
            },
            leadingContent = { Icon(icon, null, tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)) },
            trailingContent = if (!enabled) { { Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), modifier = Modifier.size(18.dp)) } } else null,
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
        ) { Text(title, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)) }
    }
    if (showDialog) {
        val problem = error?.invoke(text)
        AppModalSheet(onDismissRequest = { showDialog = false }) {
            SheetHeader(title = title)
            SheetScrollBody(modifier = Modifier.weight(1f, fill = false)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    maxLines = 1,
                    visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation()
                        else androidx.compose.ui.text.input.VisualTransformation.None,
                    keyboardOptions = if (password) androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password
                    ) else androidx.compose.foundation.text.KeyboardOptions.Default,
                    shape = MaterialTheme.shapes.medium,
                    label = { if (placeholder.isNotEmpty()) Text(ctx.getString(R.string.settings_field_example, placeholder)) },
                    placeholder = { if (placeholder.isNotEmpty()) Text(placeholder) },
                    isError = problem != null,
                    supportingText = problem?.let { { Text(it) } },
                    trailingIcon = if (onAction != null && actionIcon != null) {
                        { IconButton(onClick = { text = onAction() }) { Icon(actionIcon, ctx.getString(R.string.action_generate)) } }
                    } else null
                )
                if (suggestions.isNotEmpty()) {
                    Text(ctx.getString(R.string.settings_suggested), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        suggestions.forEach { item ->
                            val current = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                            FilterChip(
                                selected = item in current,
                                onClick = { text = (if (item in current) current - item else current + item).joinToString(", ") },
                                label = { Text(item) }
                            )
                        }
                    }
                }
            }
            SheetActionRow {
                TextButton(onClick = { showDialog = false }) { Text(ctx.getString(R.string.action_cancel)) }
                Button(onClick = { onSave(text); showDialog = false }, enabled = problem == null) { Text(ctx.getString(R.string.action_save)) }
            }
        }
    }
}

@Composable
fun CopyablePathItem(
    label: String,
    path: String,
    context: Context
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                copyToClipboard(context, label, path, context.getString(R.string.copied_to_clipboard, label))
            }
            .padding(vertical = 2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Icon(
                Icons.Default.ContentCopy,
                contentDescription = stringResource(R.string.settings_copy_cd_format, label),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                modifier = Modifier.size(14.dp)
            )
        }
        Text(path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
