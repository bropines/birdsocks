package io.github.bropines.birdsocks.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.bropines.birdsocks.admin.QrCodeImage
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.NetAddr
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

internal data class ModeChoice<T>(val value: T, val title: String, val icon: ImageVector)

internal fun copyUriHost(host: String): String =
    if (':' in host && !host.startsWith("[")) "[$host]" else host

internal fun localEndpoint(raw: String): String? {
    val port = NetAddr.port(raw)?.takeIf { it in 1..65535 } ?: return null
    if (':' !in raw || raw.any { it.isWhitespace() || it in "/@?#" }) return null
    return "${copyUriHost(NetAddr.dialableHost(raw))}:$port"
}

/**
 * The proxy as a link SOCKS clients import (NekoBox, v2rayNG, SagerNet):
 * socks5://user:pass@host:port#BirdSocks.
 */
internal fun sagerLink(endpoint: String, user: String, pass: String): String {
    val auth = if (user.isNotBlank() && pass.isNotBlank())
        "${GlobalSettings.pctEncodeUserInfo(user)}:${GlobalSettings.pctEncodeUserInfo(pass)}@" else ""
    return "socks5://$auth$endpoint#BirdSocks"
}

// QrCodeImage falls back to printing its input on overflow. Keep secrets
// within the QR version 40-M byte capacity, or return no payload at all.
internal fun proxyQrPayload(endpoint: String, user: String, password: String): String? =
    sagerLink(endpoint, user, password).takeIf { it.toByteArray().size <= 2331 }

internal class CopyPart(
    val label: String,
    val value: String,
    val sensitive: Boolean = false,
    val link: Boolean = false,
    val lanHost: String? = null,
)

/** Only the local tab can be copied without consulting the current LAN. */
internal fun canShareAddress(expected: String?, current: String?): Boolean =
    expected == null || (expected.isNotBlank() && expected == current)

internal suspend fun checkLanAddress(context: android.content.Context, expected: String?): Boolean {
    if (expected == null) return true
    val current = withContext(Dispatchers.IO) { NetAddr.lanIpv4() }
    if (GlobalSettings.isSocksLanShared(context) && canShareAddress(expected, current)) return true
    android.widget.Toast.makeText(context, R.string.proxy_lan_changed, android.widget.Toast.LENGTH_SHORT).show()
    return false
}

@Composable
internal fun CopyIconButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    copied: Boolean = false,
    icon: ImageVector = Icons.Default.ContentCopy,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = if (enabled) scheme.primary.copy(alpha = 0.11f) else scheme.onSurface.copy(alpha = 0.06f),
        contentColor = if (enabled) scheme.primary else scheme.onSurface.copy(alpha = 0.38f),
    ) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            Icon(if (copied) Icons.Default.Check else icon, description, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun CopyAction(
    part: CopyPart,
    scope: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    leading: ImageVector? = null,
) {
    val context = LocalContext.current
    var tick by remember(part.label, part.value) { mutableIntStateOf(0) }
    if (tick != 0) LaunchedEffect(tick) { delay(1200); tick = 0 }
    val description = listOf(stringResource(R.string.action_copy), scope, part.label)
        .filter { it.isNotBlank() }
        .joinToString(" ")
    val copyScope = rememberCoroutineScope()
    val copy: () -> Unit = {
        copyScope.launch {
            if (!checkLanAddress(context, part.lanHost)) return@launch
            if (copyToClipboard(
                    context,
                    part.label,
                    part.value,
                    context.getString(R.string.copied_to_clipboard, part.label),
                    sensitive = part.sensitive
                )
            ) tick++
        }
    }
    val icon = if (tick == 0) leading ?: Icons.Default.ContentCopy else Icons.Default.Check
    val scheme = MaterialTheme.colorScheme
    if (caption == null) {
        CopyIconButton(description, copy, modifier, icon = icon)
        return
    }
    Surface(
        modifier = modifier.semantics { contentDescription = description },
        onClick = copy,
        shape = MaterialTheme.shapes.medium,
        color = scheme.primary.copy(alpha = 0.11f),
        contentColor = scheme.primary
    ) {
        Row(
            Modifier.heightIn(min = 42.dp).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leading != null) Icon(icon, null, Modifier.size(18.dp))
            Text(
                caption,
                style = MaterialTheme.typography.labelLarge,
                maxLines = if (leading == null) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (leading == null) Icon(icon, null, Modifier.size(17.dp))
        }
    }
}

@Composable
internal fun CopyIcon(label: String, value: String, sensitive: Boolean = false) {
    if (value.isNotEmpty()) CopyAction(CopyPart(label, value, sensitive), "")
}

@Composable
internal fun CopyButtons(scope: String, parts: List<CopyPart>, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(top = 8.dp).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (part in parts) CopyAction(
            part,
            scope,
            Modifier.weight(1f).fillMaxHeight(),
            caption = part.label,
            leading = if (part.link) Icons.Default.Link else Icons.Default.ContentCopy
        )
    }
}

@Composable
internal fun PencilLabel(label: String, editable: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (editable) Icon(
            Icons.Default.Edit,
            null,
            Modifier.size(13.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f)
        )
    }
}

private enum class CopyField { HOST, PORT, USER, PASSWORD }

internal fun editedEndpoint(host: String, port: String): String? {
    val h = host.trim().removeSurrounding("[", "]")
    val p = port.trim()
    if (h.isEmpty() || p.any { !it.isDigit() } || p.toIntOrNull() !in 1..65535) return null
    val candidate = "${copyUriHost(h)}:${p.toInt()}"
    return candidate.takeIf { GlobalSettings.isLoopbackAddress(it) }
}

@Composable
internal fun EndpointField(
    scope: String,
    label: String,
    value: String,
    modifier: Modifier,
    edit: (() -> Unit)?,
    lanHost: String? = null,
) {
    val action = stringResource(R.string.action_edit)
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .3f)
    ) {
        Row(
            Modifier
                .then(
                    if (edit != null) Modifier.clickable(onClickLabel = action, role = Role.Button, onClick = edit)
                    else Modifier
                )
                .padding(start = 12.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PencilLabel(label, edit != null)
                Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 14.sp),
                    maxLines = if (value.length > 15) Int.MAX_VALUE else 1
                )
            }
            CopyAction(CopyPart(label, value, lanHost = lanHost), scope)
        }
    }
}

@Composable
private fun LoginRow(
    scope: String,
    label: String,
    value: String,
    password: Boolean,
    anchor: String,
    edit: (() -> Unit)?,
) {
    val action = stringResource(R.string.action_edit)
    val shown = when {
        value.isEmpty() -> stringResource(R.string.settings_not_set)
        password -> "••••••••"
        else -> value
    }
    Row(
        Modifier
            .fillMaxWidth()
            .settingAnchor(anchor)
            .then(
                if (edit != null) Modifier.clickable(onClickLabel = action, role = Role.Button, onClick = edit)
                else Modifier
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            if (password) Icons.Default.Password else Icons.Default.Person,
            null,
            Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        PencilLabel(label, edit != null, Modifier.weight(1f))
        if (value.isNotEmpty()) CopyAction(
            CopyPart(label, value, true),
            scope,
            Modifier.weight(1.35f),
            caption = shown
        )
        else Text(
            shown,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun ConnectionCopy(
    scope: String,
    address: String,
    user: String = "",
    password: String = "",
    lan: String? = null,
    sagerLink: Boolean = false,
    proxyTabs: Boolean = false,
    modifier: Modifier = Modifier,
    onAddress: ((String) -> Unit)? = null,
    onPort: ((String) -> Unit)? = null,
    onUser: ((String) -> Unit)? = null,
    onPassword: ((String) -> Unit)? = null,
    portUnavailable: (Int) -> Boolean = { false },
) {
    val endpoint = localEndpoint(address) ?: return
    val port = NetAddr.port(endpoint)?.toString() ?: return
    val local = NetAddr.host(endpoint)
    // LAN switch lives below these cards. Keep height stable even while addresses load or sharing is off.
    val hosts = buildList<ModeChoice<String?>> {
        add(ModeChoice(local, stringResource(R.string.settings_sagernet_copy_local), Icons.Default.PhoneAndroid))
        if (proxyTabs || lan != null) add(ModeChoice(lan, "Wi-Fi", Icons.Default.Wifi))
    }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val index = selected.takeIf { hosts.getOrNull(it)?.value != null } ?: 0
    if (selected != index) SideEffect { selected = index }
    val host = hosts[index].value ?: local
    val lanHost = host.takeIf { index != 0 }
    var editing by remember { mutableStateOf<CopyField?>(null) }
    val hostLabel = stringResource(R.string.copy_ip_address)
    val portLabel = stringResource(R.string.settings_control_proxy_port)
    val username = stringResource(R.string.copy_username)
    val secret = stringResource(R.string.copy_password)
    val login = user.isNotBlank() && password.isNotBlank()
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        if (hosts.size > 1) ConnectionTabs(hosts, index) { selected = it }
        val hostEdit: (() -> Unit)? = if (index == 0 && onAddress != null) ({ editing = CopyField.HOST }) else null
        val portEdit: (() -> Unit)? = if (onPort != null || onAddress != null) ({ editing = CopyField.PORT }) else null
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            if (local.length > 15 || host.length > 15 || maxWidth.value < 305 * scale) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EndpointField(scope, hostLabel, host, Modifier.fillMaxWidth(), hostEdit, lanHost)
                    EndpointField(scope, portLabel, port, Modifier.fillMaxWidth(), portEdit)
                }
            } else {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EndpointField(scope, hostLabel, host, Modifier.weight(1.44f).fillMaxHeight(), hostEdit, lanHost)
                    EndpointField(scope, portLabel, port, Modifier.weight(1f).fillMaxHeight(), portEdit)
                }
            }
        }
        if (login || onUser != null || onPassword != null) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .3f)
            ) {
                Column {
                    LoginRow(
                        scope,
                        username,
                        user,
                        false,
                        if (onUser != null) stringResource(R.string.nb_settings_socks_user) else username,
                        if (onUser != null) ({ editing = CopyField.USER }) else null
                    )
                    HorizontalDivider(
                        Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    LoginRow(
                        scope,
                        secret,
                        password,
                        true,
                        if (onPassword != null) stringResource(R.string.nb_settings_socks_pass) else secret,
                        if (onPassword != null) ({ editing = CopyField.PASSWORD }) else null
                    )
                }
            }
        }
        val target = "${copyUriHost(host)}:$port"
        CopyButtons(
            scope,
            listOfNotNull(
                CopyPart(stringResource(R.string.copy_endpoint), target, lanHost = lanHost),
                if (sagerLink) CopyPart("SagerNet", sagerLink(target, user, password), login, link = true, lanHost = lanHost) else null
            ),
            if (sagerLink) Modifier.settingAnchor(stringResource(R.string.settings_sagernet_copy)) else Modifier
        )
        if (sagerLink) ProxyQrAction(target, user, password, local = index == 0)
    }
    val field = editing ?: return
    val badHost = stringResource(R.string.copy_bad_host)
    val badPort = stringResource(R.string.serve_editor_port_invalid)
    val portConflict = stringResource(R.string.proxy_rules_conflict)
    val (label, current) = when (field) {
        CopyField.HOST -> hostLabel to NetAddr.host(address)
        CopyField.PORT -> portLabel to port
        CopyField.USER -> username to user
        CopyField.PASSWORD -> secret to password
    }
    fun save(input: String) {
        when (field) {
            CopyField.HOST -> editedEndpoint(input, port)?.let { onAddress?.invoke(it) }
            CopyField.PORT -> if (onPort != null) onPort(input.toInt().toString())
            else onAddress?.invoke(address.substringBeforeLast(':') + ":" + input.toInt())
            CopyField.USER -> onUser?.invoke(input)
            CopyField.PASSWORD -> onPassword?.invoke(input)
        }
    }
    FieldEditorSheet(
        title = "$scope · $label",
        initialValue = current,
        secret = field == CopyField.PASSWORD,
        keyboardType = if (field == CopyField.PORT) KeyboardType.Number else KeyboardType.Text,
        error = { input ->
            when {
                field == CopyField.HOST && editedEndpoint(input, port) == null -> badHost
                field == CopyField.PORT && (input.any { !it.isDigit() } || input.toIntOrNull() !in 1..65535) -> badPort
                field == CopyField.PORT && portUnavailable(input.toInt()) -> portConflict
                else -> null
            }
        },
        onRandomize = {
            when (field) {
                CopyField.HOST -> NetAddr.host(GlobalSettings.randomLoopback(port.toIntOrNull() ?: GlobalSettings.DEFAULT_SOCKS_PORT))
                CopyField.PORT -> (1024..65535).random().toString()
                CopyField.USER -> generateRandomString(8)
                CopyField.PASSWORD -> generateRandomString(12)
            }
        },
        onDismiss = { editing = null },
        onSave = { value ->
            save(value)
            editing = null
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FieldEditorSheet(
    title: String,
    initialValue: String,
    secret: Boolean,
    keyboardType: KeyboardType,
    error: (String) -> String?,
    onRandomize: () -> String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draft by remember(title, initialValue) { mutableStateOf(initialValue) }
    var visible by remember(title, initialValue) { mutableStateOf(!secret) }
    if (secret) LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { visible = false }
    val errorText = error(draft)

    AppModalSheet(
        onDismissRequest = onDismiss,
        properties = if (secret) ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn)
        else ModalBottomSheetDefaults.properties,
    ) {
        SheetHeader(
            title = title,
            onClose = onDismiss,
            closeContentDescription = stringResource(R.string.action_close)
        )
        SheetScrollBody {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                singleLine = true,
                isError = errorText != null,
                supportingText = errorText?.let { msg -> { Text(msg) } },
                keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboardType),
                visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (secret) {
                            IconButton(onClick = { visible = !visible }) {
                                Icon(
                                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null
                                )
                            }
                        }
                        IconButton(onClick = { draft = onRandomize() }) {
                            Icon(Icons.Default.Casino, contentDescription = null)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        SheetActionRow {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
            Button(
                onClick = { if (errorText == null) onSave(draft) },
                enabled = errorText == null
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
}

@Composable
internal fun <T> ConnectionTabs(hosts: List<ModeChoice<T>>, index: Int, onSelect: (Int) -> Unit) {
    ModeTileRow(Modifier.padding(bottom = 10.dp)) {
        hosts.forEachIndexed { i, item ->
            val available = item.value != null
            val active = i == index
            val scheme = MaterialTheme.colorScheme
            Surface(
                selected = active,
                enabled = available,
                onClick = { onSelect(i) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                shape = MaterialTheme.shapes.medium,
                color = if (active) scheme.primaryContainer else scheme.surfaceContainerHigh,
                contentColor = when {
                    active -> scheme.onPrimaryContainer
                    available -> scheme.onSurfaceVariant
                    else -> scheme.onSurface.copy(alpha = .38f)
                }
            ) {
                Column(
                    Modifier.padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
                ) {
                    Icon(item.icon, null, Modifier.size(19.dp))
                    Text(
                        item.title,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProxyQrAction(
    endpoint: String,
    user: String,
    password: String,
    local: Boolean,
    compact: Boolean = false,
) {
    var open by remember(endpoint, user, password) { mutableStateOf(false) }
    val title = stringResource(R.string.proxy_qr_title)
    if (compact) {
        val scheme = MaterialTheme.colorScheme
        Surface(
            modifier = Modifier.semantics { contentDescription = title },
            onClick = { open = true },
            shape = CircleShape,
            color = scheme.primary.copy(alpha = 0.11f),
            contentColor = scheme.primary
        ) {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.QrCode, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    } else {
        TextButton(onClick = { open = true }) {
            Icon(Icons.Default.QrCode, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(title)
        }
    }
    if (!open) return
    val hasCredentials = user.isNotBlank() && password.isNotBlank()
    var revealed by remember { mutableStateOf(!hasCredentials) }
    // A hotspot can change without a default-network callback. Check again
    // before rendering, including after the separate credential confirmation.
    var verified by remember(endpoint, local, revealed) { mutableStateOf(local) }
    val context = LocalContext.current
    LaunchedEffect(endpoint, local, revealed) {
        if (!local) {
            if (checkLanAddress(context, NetAddr.host(endpoint))) verified = true
            else open = false
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { open = false }
    AppModalSheet(
        onDismissRequest = { open = false },
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        SheetHeader(title = stringResource(R.string.proxy_qr_title), subtitle = endpoint, onClose = { open = false })
        SheetScrollBody {
            if (local) Text(stringResource(R.string.proxy_qr_local))
            if (hasCredentials) Text(stringResource(R.string.proxy_qr_credentials), color = MaterialTheme.colorScheme.error)
            if (revealed && verified) {
                val link = proxyQrPayload(endpoint, user, password)
                if (link != null) {
                    QrCodeImage(link, stringResource(R.string.proxy_qr_title), Modifier.fillMaxWidth(.85f).align(Alignment.CenterHorizontally))
                } else {
                    Text(stringResource(R.string.proxy_qr_too_long))
                }
            }
        }
        SheetActionRow {
            TextButton(onClick = { open = false }) { Text(stringResource(R.string.action_close)) }
            if (!revealed) Button(onClick = { revealed = true }) { Text(stringResource(R.string.proxy_qr_show)) }
        }
    }
}
