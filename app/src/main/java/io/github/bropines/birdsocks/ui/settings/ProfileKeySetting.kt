package io.github.bropines.birdsocks.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.ui.*

/** Null means untouched. Only an explicit remove action may send the empty string. */
internal fun profileKeyReplacement(edited: String?): String? = edited?.trim()?.takeIf { it.isNotEmpty() }

/** The daemon returns a mask for an existing PSK. It never becomes an editable value. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileKeySetting(configured: Boolean, save: (String) -> Unit) {
    var open by remember(configured) { mutableStateOf(false) }
    SettingsClickableItem(
        stringResource(R.string.nb_settings_psk),
        stringResource(if (configured) R.string.psk_configured else R.string.nb_settings_psk_desc),
        Icons.Default.Key
    ) { open = true }
    if (!open) return

    // Keep an entered replacement out of saved instance state and release it on dismissal.
    var edited by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf(false) }
    val replacement = profileKeyReplacement(edited)
    AppModalSheet(
        onDismissRequest = { open = false },
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn)
    ) {
        SheetHeader(stringResource(R.string.nb_settings_psk), onClose = { open = false })
        SheetScrollBody(Modifier.weight(1f, fill = false)) {
            HelpText(stringResource(R.string.nb_settings_psk_desc), lines = 4)
            OutlinedTextField(
                value = edited.orEmpty(),
                onValueChange = { edited = it },
                label = { Text(stringResource(R.string.nb_settings_psk)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (configured) TextButton(onClick = { removing = true }) {
                Text(stringResource(R.string.psk_remove), color = MaterialTheme.colorScheme.error)
            }
        }
        SheetActionRow {
            TextButton(onClick = { open = false }) { Text(stringResource(R.string.action_cancel)) }
            Button(
                enabled = replacement != null,
                onClick = {
                    replacement?.let(save)
                    open = false
                }
            ) { Text(stringResource(R.string.action_save)) }
        }
    }

    if (removing) AppAlertDialog(
        onDismissRequest = { removing = false },
        title = { Text(stringResource(R.string.psk_remove_title)) },
        text = { Text(stringResource(R.string.psk_remove_warning)) },
        confirmButton = {
            TextButton(onClick = {
                open = false
                save("")
            }) { Text(stringResource(R.string.psk_remove), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = { removing = false }) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
