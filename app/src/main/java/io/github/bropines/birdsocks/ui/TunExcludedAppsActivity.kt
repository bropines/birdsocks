package io.github.bropines.birdsocks.ui

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import android.util.LruCache
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.PredictiveBackContainer
import io.github.bropines.birdsocks.core.SlidingSegmentedChips
import io.github.bropines.birdsocks.core.CompactSearchBar
import io.github.bropines.birdsocks.core.TunVpnService
import io.github.bropines.birdsocks.ui.theme.BirdSocksTheme
import io.github.bropines.birdsocks.ui.theme.findActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One row of the picker. */
internal data class AppItem(
    val packageName: String,
    val label: String,
    val hiddenSystem: Boolean = false,
    /** False for a package that is on the exclusion list but no longer on the phone. */
    val installed: Boolean = true,
)

/**
 * The apps included in or excluded from the VPN. BirdSocks' own packages are not listed: they
 * always bypass it (TunVpnService). A package excluded earlier and since
 * removed stays on the list, greyed, so it can be seen and taken off.
 */
class TunExcludedAppsActivity : ComponentActivity() {
    companion object {
        private const val EXTRA_INCLUDE = "include_apps"

        // Editing the inactive tab must never use the active engine's list.
        fun intent(
            context: Context,
            include: Boolean = useAppAllowlist(GlobalSettings.isTunRoot(context), GlobalSettings.getTunAppMode(context)),
        ): Intent =
            Intent(context, TunExcludedAppsActivity::class.java).putExtra(EXTRA_INCLUDE, include)
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BirdSocksTheme {
                TunExcludedAppsScreen(intent.getBooleanExtra(EXTRA_INCLUDE, false)) { finish() }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TunExcludedAppsScreen(includeMode: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val initialSelection = remember {
        (if (includeMode) GlobalSettings.getTunIncludedApps(context) else GlobalSettings.getTunExcludedApps(context))
            .filter { !it.startsWith("io.github.bropines.birdsocks") }
            .toSet()
    }
    val selection = rememberSaveable(
        stateSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })
    ) { mutableStateOf(initialSelection) }
    val icons = rememberAppIcons()
    val layout = rememberWindowLayout()
    var apps by remember { mutableStateOf<List<AppItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    // UI states
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var showOnlySelected by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val installed = withContext(Dispatchers.IO) { loadInstalledApps(context) }
        // Packages excluded earlier but gone from the phone still count against
        // the list; show them greyed so they can be seen and removed.
        apps = withMissingApps(installed, initialSelection + selection.value)
        loading = false
    }

    // Persisting is no longer tied to onBack(): the back gesture is handled by the platform now
    // (see PredictiveBackContainer), which finishes the Activity without going through us.
    val persistedSelection = remember { mutableStateOf(initialSelection) }
    fun persistSelection() {
        val value = selection.value
        if (value == persistedSelection.value) return
        persistedSelection.value = value
        if (includeMode) GlobalSettings.setTunIncludedApps(context, value)
        else GlobalSettings.setTunExcludedApps(context, value)
        // A running VPN rebuilds when its inputs changed; nothing runs, nothing happens.
        TunVpnService.start(context)
    }

    fun saveAndExit() {
        persistSelection()
        onBack()
    }

    // Save on the way out, whichever way the user leaves: back gesture, back key or the arrow.
    // Only when the Activity is really finishing, so a trip to Home does not restart the tunnel
    // behind the user's back.
    val hostActivity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, hostActivity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && hostActivity?.isFinishing != false) {
                persistSelection()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Filter apps based on search query and tab/chip selection
    val selectedView = selection.value + persistedSelection.value
    val visible = remember(apps, showSystem, selectedView) {
        apps.filter { it.visibleInPicker(showSystem, selectedView) }
    }
    val filteredApps = remember(visible, searchQuery, showOnlySelected, selectedView) {
        // In the selected view an app switched off stays on screen, switch off,
        // until the screen is left — a slip can be undone where it happened.
        visible.filter { app ->
            val matchesSearch = app.label.contains(searchQuery, ignoreCase = true) ||
                                app.packageName.contains(searchQuery, ignoreCase = true)
            val matchesFilter = !showOnlySelected || app.packageName in selectedView
            matchesSearch && matchesFilter
        }
    }

    PredictiveBackContainer(
        onBack = { saveAndExit() },
        // Back here only closes the Activity, so the container installs no callback and
        // the platform animates across to the real screen underneath.
        popsInAppState = false
    ) {
        Scaffold(
            topBar = {
                AppTopBar(
                    title = stringResource(if (includeMode) R.string.tun_included_apps_title else R.string.title_activity_tun_excluded_apps),
                    subtitle = stringResource(if (includeMode) R.string.tun_included_apps_count else R.string.tun_excluded_apps_count, selection.value.size),
                    onBack = { saveAndExit() },
                    actions = {
                        TextButton(
                            onClick = { saveAndExit() },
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
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 1120.dp)
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp)
                ) {
                    // Search Bar
                    CompactSearchBar(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholderText = stringResource(R.string.logs_search_placeholder),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val filterOptions = listOf(
                            stringResource(R.string.tun_apps_filter_all) + " (${visible.size})",
                            stringResource(if (includeMode) R.string.tun_apps_filter_included else R.string.tun_apps_filter_excluded) + " (${selection.value.size})"
                        )
                        SlidingSegmentedChips(
                            options = filterOptions,
                            selectedIndex = if (showOnlySelected) 1 else 0,
                            onOptionSelected = { idx -> showOnlySelected = (idx == 1) },
                            modifier = Modifier.weight(1f),
                            height = 38.dp
                        )
                        FilterChip(
                            selected = showSystem,
                            onClick = { showSystem = !showSystem },
                            label = { Text(stringResource(R.string.tun_show_system)) },
                            leadingIcon = if (showSystem) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null
                        )
                    }

                    if (loading) {
                        Box(Modifier.fillMaxSize().weight(1f), contentAlignment = Alignment.Center) {
                            LoadingIndicator()
                        }
                    } else if (filteredApps.isEmpty()) {
                        Box(Modifier.fillMaxSize().weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.nb_tun_apps_empty),
                                color = MaterialTheme.colorScheme.outline,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = if (layout.multiColumn) GridCells.Adaptive(320.dp) else GridCells.Fixed(1),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            items(filteredApps, key = { it.packageName }) { app ->
                                val selected = app.packageName in selection.value
                                AppSelectionCard(
                                    icons = icons,
                                    app = app,
                                    selected = selected,
                                    onToggle = {
                                        selection.value = if (selected) {
                                            selection.value - app.packageName
                                        } else {
                                            selection.value + app.packageName
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppSelectionCard(icons: PickerIcons, app: AppItem, selected: Boolean, onToggle: () -> Unit) {
    val icon = rowIcon(app, icons)
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = if (selected)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f)
            else
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = selected, role = Role.Switch, onValueChange = { onToggle() })
            .alpha(if (app.installed) 1f else 0.55f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(MaterialTheme.shapes.small)
                )
            } else {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = app.label.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (app.installed) app.packageName
                           else stringResource(R.string.tun_excluded_apps_not_installed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(
                modifier = Modifier.tvNoFocus(),
                checked = selected,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.primary,
                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer
                )
            )
        }
    }
}

private fun loadInstalledApps(context: Context): List<AppItem> {
    val pm = context.packageManager
    return pm.getInstalledApplications(0)
        .filterNot { it.packageName.startsWith("io.github.bropines.birdsocks") }
        .map { info ->
            val hidden = info.flags and ApplicationInfo.FLAG_SYSTEM != 0 &&
                pm.getLaunchIntentForPackage(info.packageName) == null &&
                pm.getLeanbackLaunchIntentForPackage(info.packageName) == null
            val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName)
            AppItem(info.packageName, label, hiddenSystem = hidden)
        }
        .sortedBy { it.label.lowercase() }
}

internal fun withMissingApps(installed: List<AppItem>, selected: Set<String>): List<AppItem> {
    val present = installed.mapTo(hashSetOf()) { it.packageName }
    return installed + (selected - present).sorted().map { AppItem(it, it, installed = false) }
}

internal fun AppItem.visibleInPicker(showSystem: Boolean, selected: Set<String>) =
    !hiddenSystem || showSystem || packageName in selected

/** The size an app's icon is drawn at in its row. */
private val AppIconSize = 40.dp

/**
 * App icons for the rows, loaded one row at a time as rows are composed, off the main thread,
 * at the pixel size of [AppIconSize] — they used to be rasterised at 48 px for all apps before
 * the list could show, and then drawn upscaled at 40 dp. A screen-scoped LRU, bounded in bytes,
 * keeps the icons scrolled past so scrolling back does not decode them again; a package whose
 * icon could not be loaded is remembered too and not asked again.
 */
private class PickerIcons(private val pm: PackageManager, val px: Int) {
    private val cache = object : LruCache<String, ImageBitmap>(ICON_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val failed = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    fun cached(packageName: String): ImageBitmap? = cache.get(packageName)

    /** Decodes the icon; null when the package has none to give. Blocks: call it on IO. */
    fun load(packageName: String): ImageBitmap? {
        cache.get(packageName)?.let { return it }
        if (packageName in failed) return null
        return try {
            pm.getApplicationIcon(packageName).toBitmap(px, px).asImageBitmap().also { cache.put(packageName, it) }
        } catch (_: Exception) {
            failed += packageName
            null
        }
    }

    private companion object {
        /** About a hundred icons at 140 px (40 dp on a 3.5x screen); more than a screen or two. */
        const val ICON_CACHE_BYTES = 8 * 1024 * 1024
    }
}

@Composable
private fun rememberAppIcons(): PickerIcons {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { AppIconSize.roundToPx() }
    return remember(context, px) { PickerIcons(context.packageManager, px) }
}

/**
 * The cached or lazily loaded icon,
 * null while it loads or when there is none (the row shows the label's first letter then).
 */
@Composable
private fun rowIcon(app: AppItem, icons: PickerIcons): ImageBitmap? {
    if (!app.installed) return null
    val icon by produceState(icons.cached(app.packageName), app.packageName, icons) {
        if (value == null) value = withContext(Dispatchers.IO) { icons.load(app.packageName) }
    }
    return icon
}
