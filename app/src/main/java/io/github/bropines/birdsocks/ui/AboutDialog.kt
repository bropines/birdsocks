package io.github.bropines.birdsocks.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import appctr.Appctr
import io.github.bropines.birdsocks.BuildConfig
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.AppIcons
import io.github.bropines.birdsocks.core.BirdSocksApp
import io.github.bropines.birdsocks.core.Changelog
import io.github.bropines.birdsocks.core.UpdateChannel
import io.github.bropines.birdsocks.core.Updater
import io.github.bropines.birdsocks.ui.settings.AppIconImage
import kotlinx.coroutines.launch

/**
 * About BirdSocks: the versions and the update state first, then the project's
 * pages, the credits and the licenses. Opened from the Info button on the main
 * screen and from Settings → About.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    // The screen's context is also carried into the sheet's window by AppModalSheet,
    // and reading strings through it keeps the app locale consistent everywhere.
    val context = LocalContext.current
    val selfUpdate = remember { UpdateChannel.selfUpdate(context) }
    val core = rememberCoreVersion()
    var showChangelog by remember { mutableStateOf(false) }

    AppModalSheet(onDismissRequest = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(context.getString(R.string.app_name), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.heightIn(min = 36.dp).height(36.dp)
            ) { Text(context.getString(R.string.action_close)) }
        }
        SheetScrollBody(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Identity and update state, one block a step above the sheet's own ground.
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIconImage(remember { AppIcons.current(context) }, 56.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(context.getString(R.string.about_version, "${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH})"), style = MaterialTheme.typography.bodyMedium)
                            Text(context.getString(R.string.about_core_version, core), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    // A copy a store keeps up to date has no GitHub check to offer.
                    if (selfUpdate) {
                        Spacer(Modifier.height(12.dp))
                        UpdateBlock(context)
                    }
                }
            }

            ButtonPair(
                Triple(context.getString(R.string.about_whats_new), Icons.Default.NewReleases) { showChangelog = true },
                Triple(context.getString(R.string.about_releases), Icons.AutoMirrored.Filled.OpenInNew) { openUrl(context, Updater.RELEASES_URL) }
            )
            ButtonPair(
                Triple(context.getString(R.string.nb_about_source), Icons.Default.Code) { openUrl(context, Updater.REPO_URL) },
                Triple(context.getString(R.string.about_docs), Icons.AutoMirrored.Filled.MenuBook) { openUrl(context, "https://docs.netbird.io/") }
            )

            Credits()

            Surface(
                onClick = { openUrl(context, Updater.DONATE_URL) },
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().semantics { role = Role.Button }
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AboutTileIcon(Icons.Default.Favorite)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(context.getString(R.string.about_support), style = MaterialTheme.typography.titleSmall)
                        Text("boosty.to/pinus", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }

            Surface(
                onClick = { context.startActivity(android.content.Intent(context, LicensesActivity::class.java)) },
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AboutTileIcon(Icons.Default.Gavel)
                    Spacer(Modifier.width(12.dp))
                    Text(context.getString(R.string.nb_about_licenses), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(context.getString(R.string.about_license_line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SheetFooterSpacer()
    }

    if (showChangelog) ChangelogDialog(onDismiss = { showChangelog = false })
}

@Composable
internal fun rememberCoreVersion(): String {
    val core by produceState("…") {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { Appctr.coreVersion() }.getOrDefault("?")
        }
    }
    return core
}

@Composable
private fun ButtonPair(vararg buttons: Triple<String, ImageVector, () -> Unit>) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        buttons.forEach { (label, icon, onClick) ->
            AboutActionTile(icon, label, Modifier.weight(1f).fillMaxHeight(), onClick)
        }
    }
}

/** The round, tonal icon every tile of About leads with. */
@Composable
private fun AboutTileIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(36.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * One of About's four actions: the icon above, the label under it, centred. A label too long
 * for its half wraps under its icon instead of pushing it to the edge, and the row gives both
 * tiles the height of the taller one.
 */
@Composable
private fun AboutActionTile(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.heightIn(min = 88.dp).padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AboutTileIcon(icon)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

/** Who made this and what it stands on, each a tap from their page. */
@Composable
internal fun Credits() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CreditHeading(R.string.about_credits)
        CreditButton(R.string.about_credit_bropines, R.string.about_credit_bropines_role, Icons.Default.Person, "https://github.com/bropines")
        CreditButton(R.string.about_credit_claude, R.string.about_credit_claude_role, Icons.Default.AutoAwesome, "https://www.anthropic.com/claude")
        CreditHeading(R.string.about_components)
        CreditButton(R.string.about_credit_netbird, R.string.about_credit_netbird_role, Icons.Default.Hub, "https://github.com/netbirdio/netbird")
        CreditButton(R.string.about_credit_hev, R.string.about_credit_hev_role, Icons.Default.VpnLock, "https://github.com/heiher/hev-socks5-tunnel")
        CreditButton(R.string.about_credit_byedpi, R.string.about_credit_byedpi_role, Icons.Default.Shield, "https://github.com/hufrea/byedpi")
        CreditButton(R.string.about_credit_anet, R.string.about_credit_anet_role, Icons.Default.Lan, "https://github.com/wlynxg/anet")
    }
}

@Composable
private fun CreditHeading(title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp)
    )
}

@Composable
private fun CreditButton(title: Int, description: Int, icon: ImageVector, url: String) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { openUrl(context, url) },
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AboutTileIcon(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(description), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp), tint = colors.primary)
        }
    }
}

/**
 * The update state and its one action: check, download, install. A newer
 * release brings its notes; a debug build and a release without an APK for
 * this device are sent to the release page instead.
 */
@Composable
private fun UpdateBlock(context: android.content.Context) {
    val state by Updater.state.collectAsStateOr { Updater.State.Idle }
    val check: () -> Unit = { BirdSocksApp.scope.launch { Updater.check(context) } }

    when (val s = state) {
        Updater.State.Idle -> FilledTonalButton(onClick = check, modifier = Modifier.fillMaxWidth()) {
            Text(context.getString(R.string.update_check_now))
        }
        Updater.State.Checking -> FilledTonalButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
            ButtonBusyIndicator(18.dp, color = LocalContentColor.current)
            Spacer(Modifier.width(8.dp))
            Text(context.getString(R.string.update_checking))
        }
        is Updater.State.UpToDate -> {
            StatusLine(Icons.Default.CheckCircle, context.getString(R.string.update_up_to_date))
            FilledTonalButton(onClick = check, modifier = Modifier.fillMaxWidth()) { Text(context.getString(R.string.update_check_now)) }
        }
        is Updater.State.Failed -> {
            StatusLine(Icons.Default.ErrorOutline, context.getString(s.reason), MaterialTheme.colorScheme.error)
            s.detail?.takeIf { it.isNotBlank() }?.let { HelpText(it) }
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(
                onClick = { if (s.release != null) download(context) else check() },
                modifier = Modifier.fillMaxWidth()
            ) { Text(context.getString(R.string.update_retry)) }
        }
        is Updater.State.Available, is Updater.State.Downloading, is Updater.State.Ready -> {
            val release = (s as? Updater.State.Available)?.release
                ?: (s as? Updater.State.Downloading)?.release
                ?: (s as Updater.State.Ready).release
            StatusLine(Icons.Default.Download, context.getString(R.string.update_new_version, release.version))
            ReleaseNotes(release, context)
            Spacer(Modifier.height(8.dp))
            when {
                !Updater.canInstall || release.apkUrl == null -> {
                    HelpText(context.getString(if (!Updater.canInstall) R.string.update_dev_build else R.string.update_no_apk))
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { openUrl(context, release.pageUrl) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(context.getString(R.string.update_open_page))
                    }
                }
                s is Updater.State.Downloading -> {
                    LinearProgressIndicator(
                        progress = { s.percent / 100f },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(context.getString(R.string.update_downloading, s.percent), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                }
                else -> {
                    Button(
                        onClick = {
                            if (s is Updater.State.Ready) Updater.install(context, s.apk) else download(context)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(if (s is Updater.State.Ready) Icons.Default.SystemUpdate else Icons.Default.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(context.getString(if (s is Updater.State.Ready) R.string.update_install else R.string.update_download))
                    }
                    Spacer(Modifier.height(4.dp))
                    HelpText(context.getString(R.string.update_verify_desc))
                }
            }
        }
    }
}

private fun download(context: android.content.Context) {
    // Asked before the download, so the user is not sent away after it.
    if (Updater.canInstallPackages(context)) BirdSocksApp.scope.launch { Updater.download(context) }
}

@Composable
private fun StatusLine(icon: ImageVector, text: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, color = color)
    }
}

/** The release's notes, folded behind a button: the dialog stays short until they are wanted. */
@Composable
private fun ReleaseNotes(release: Updater.Release, context: android.content.Context) {
    val section = remember(release) { Changelog.releaseSection(release.version, release.notes) } ?: return
    var open by rememberSaveable(release.version) { mutableStateOf(false) }
    TextButton(onClick = { open = !open }, contentPadding = PaddingValues(horizontal = 0.dp)) {
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(context.getString(R.string.update_notes))
    }
    if (open) {
        Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
            ChangelogSectionBody(section)
        }
    }
}

