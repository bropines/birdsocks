package io.github.bropines.birdsocks.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.lifecycleScope
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.admin.AdminPanel
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import io.github.bropines.birdsocks.core.Changelog
import io.github.bropines.birdsocks.core.Automation
import io.github.bropines.birdsocks.core.Gestures
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.LoginFlow
import io.github.bropines.birdsocks.core.MainItem
import io.github.bropines.birdsocks.core.MainLayout
import io.github.bropines.birdsocks.core.MainLayoutStore
import io.github.bropines.birdsocks.core.NetAddr
import io.github.bropines.birdsocks.core.Netbird
import io.github.bropines.birdsocks.core.NetbirdService
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.core.NetworkProfiles
import io.github.bropines.birdsocks.core.SegmentedChipItem
import io.github.bropines.birdsocks.core.SlidingSegmentedChips
import io.github.bropines.birdsocks.core.StatusHold
import io.github.bropines.birdsocks.core.StatusSwipe
import io.github.bropines.birdsocks.core.Updater
import io.github.bropines.birdsocks.core.allowsManualExit
import io.github.bropines.birdsocks.core.wrapContextWithLocale
import io.github.bropines.birdsocks.models.NbConnState
import io.github.bropines.birdsocks.core.RouteState
import io.github.bropines.birdsocks.models.NbStatus
import io.github.bropines.birdsocks.ui.settings.rememberLanAddress
import io.github.bropines.birdsocks.ui.settings.statusHoldLabel
import io.github.bropines.birdsocks.ui.theme.BirdSocksTheme
import io.github.bropines.birdsocks.ui.theme.findActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put

class MainActivity : ComponentActivity() {
    companion object {
        /** Opened from the "session expiring" notice: start renewing at once. */
        const val EXTRA_EXTEND = "extend"
        /** Opened from Settings → Appearance → Main screen: the main screen with its editor. */
        private const val EXTRA_EDIT_LAYOUT = "edit_layout"

        fun editLayoutIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).putExtra(EXTRA_EDIT_LAYOUT, true)

        /** Set by [EXTRA_EDIT_LAYOUT]; the main screen takes it and turns into its editor. */
        internal val editRequest = kotlinx.coroutines.flow.MutableStateFlow(false)
    }

    private val requestPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** "What's new" for this launch: once after an update (see [checkWhatsNew]). */
    private val showChangelog = mutableStateOf(false)
    private var widgetAccount by mutableStateOf<String?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContextWithLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // On but not running: an update or a task killer took it down, never
        // the user — a manual stop clears the flag first. An activity in the
        // foreground may always start a foreground service.
        // An account widget must reach its confirmation before starting the previous profile.
        if (savedInstanceState == null && !intent.hasExtra(EXTRA_WIDGET_ACCOUNT) && GlobalSettings.wasRunning(this) &&
            NetbirdState.daemon.value == NetbirdState.Daemon.Stopped
        ) {
            NetbirdService.start(this)
        }
        handleIntent(intent)
        // Every creation: one recreated before the dialog was closed (a rotation) shows it again.
        checkWhatsNew()
        // A newer release on GitHub, once per launch: said in a toast and by a
        // badge on the Info button; nothing is downloaded until asked.
        if (savedInstanceState == null && GlobalSettings.isUpdateCheckOnLaunch(this)) {
            lifecycleScope.launch {
                val found = Updater.check(this@MainActivity)
                val release = (found as? Updater.State.Available)?.release ?: (found as? Updater.State.Ready)?.release
                if (release != null) {
                    Toast.makeText(this@MainActivity, getString(R.string.update_available_toast, release.version), Toast.LENGTH_LONG).show()
                }
            }
        } else if (savedInstanceState == null) {
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { Updater.prune(this@MainActivity) }
        }
        setContent {
            BirdSocksTheme {
                MainScreen()
                ActionLinkDialogs()
                widgetAccount?.let { name ->
                    key(name) { WidgetAccountConfirmation(name) { widgetAccount = null } }
                }
                if (showChangelog.value) ChangelogDialog(onDismiss = {
                    showChangelog.value = false
                    GlobalSettings.setLastSeenChangelogVersion(this, Changelog.currentVersion())
                })
            }
        }
    }

    /**
     * Whether this launch shows "What's new": the first one after an update. A fresh
     * install only records the version — it has nothing to compare with — and so does
     * an install of the same version again (a debug rebuild). An update from a build
     * older than this check has no version stored; Android's own install and update
     * times tell it from a fresh install.
     */
    private fun checkWhatsNew() {
        val current = Changelog.currentVersion()
        val seen = GlobalSettings.getLastSeenChangelogVersion(this)
        val updated = runCatching {
            val info = packageManager.getPackageInfo(packageName, 0)
            info.lastUpdateTime != info.firstInstallTime
        }.getOrDefault(false)
        when {
            seen == current -> Unit
            seen.isEmpty() && !updated -> GlobalSettings.setLastSeenChangelogVersion(this, current)
            else -> showChangelog.value = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_WIDGET_ACCOUNT)?.let {
            intent.removeExtra(EXTRA_WIDGET_ACCOUNT)
            widgetAccount = it
        }
        if (intent?.getBooleanExtra(EXTRA_EXTEND, false) == true) {
            intent.removeExtra(EXTRA_EXTEND)
            io.github.bropines.birdsocks.core.ExtendFlow.start(this)
        }
        if (intent?.getBooleanExtra(EXTRA_EDIT_LAYOUT, false) == true) {
            intent.removeExtra(EXTRA_EDIT_LAYOUT)
            editRequest.value = true
        }
        // The installer session's answer (Updater.installWithSession).
        if (intent?.action == Updater.ACTION_INSTALL_STATUS) {
            Updater.onInstallStatus(this, intent)
            intent.action = null
        }
        // birdsocks:// links (DeepLinks): a screen opens on top of this one,
        // an action asks here first (ActionLinks).
        if (intent?.action == Intent.ACTION_VIEW && intent.data?.scheme == DeepLinks.SCHEME) {
            val uri = intent.data!!
            intent.data = null
            val target = DeepLinks.intentFor(this, uri)
            if (target != null) startActivity(target)
            else DeepLinks.requestFor(uri)?.let { ActionLinks.receive(this, it, runCatching { uri.getQueryParameter("secret") }.getOrNull()) }
        }
    }
}

/** What the status card shows: the service and the daemon's connection in one word. */
enum class CardState { Stopped, Starting, Connecting, Connected, NeedsLogin, Idle, Stopping, Offline }

fun cardStateOf(daemon: NetbirdState.Daemon, status: NbStatus?, network: Boolean = true): CardState = when (daemon) {
    NetbirdState.Daemon.Stopped -> CardState.Stopped
    NetbirdState.Daemon.Starting -> CardState.Starting
    NetbirdState.Daemon.Stopping -> CardState.Stopping
    NetbirdState.Daemon.Running -> if (!network && status?.state?.needsLogin != true) CardState.Offline else when (status?.state) {
        null -> CardState.Connecting
        NbConnState.Connected -> CardState.Connected
        NbConnState.Connecting -> CardState.Connecting
        NbConnState.NeedsLogin, NbConnState.LoginFailed, NbConnState.SessionExpired -> CardState.NeedsLogin
        else -> CardState.Idle
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MainScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A preview may hand in a whole state to draw; see LocalDemo.
    val demo = LocalDemo.current
    val daemon by NetbirdState.daemon.collectAsStateOr { it.daemon }
    val status by NetbirdState.status.collectAsStateOr { it.status }
    val error by NetbirdState.error.collectAsStateOr { null }
    val login by LoginFlow.state.collectAsState()
    val network by NetbirdState.network.collectAsStateOr { true }
    val card = cardStateOf(daemon, status, network)

    val snapshot by RouteState.snapshot.collectAsState()
    val sessionShown = sessionNeedsAttention(status?.sessionExpiresAt)
    var showAccounts by remember { mutableStateOf(false) }
    val profile by NetbirdState.profile.collectAsStateOr { it.profile }
    val routes = snapshot.forOwner(status?.fullStatus?.localPeerState?.pubKey.orEmpty(), profile)
    val networks = demo?.networks ?: routes.routes.orEmpty()
    val accounts by rememberAccounts(profile)
    val accountLabel = accounts.firstOrNull { it.profile.name == profile }?.label
        ?: profile?.takeIf { it != "default" }

    val running = daemon == NetbirdState.Daemon.Running
    var showAbout by remember { mutableStateOf(false) }
    val update by Updater.state.collectAsStateOr { Updater.State.Idle }
    val updateWaiting = update is Updater.State.Available || update is Updater.State.Ready

    // The arrangement (core/MainLayout.kt), read again on every return: Settings may have put
    // something back on the screen, a restore may have brought another arrangement.
    var layout by remember { mutableStateOf(MainLayoutStore.load(context)) }
    fun loadSpacerHeights(): Map<String, Int> =
        MainItem.entries.filter { it.isSpacer }.associate { it.id to GlobalSettings.getMainSpacerHeight(context, it.id) }
    var blockGap by remember { mutableIntStateOf(GlobalSettings.getMainBlockGap(context)) }
    val setBlockGap: (Int) -> Unit = { dp ->
        blockGap = dp
        GlobalSettings.setMainBlockGap(context, dp)
    }
    var spacerHeights by remember { mutableStateOf(loadSpacerHeights()) }
    val tv = isTv
    var confirmStop by remember { mutableStateOf(false) }
    var editing by rememberSaveable(tv) { mutableStateOf(false) }
    var showPalette by remember { mutableStateOf(false) }
    var showMainSearch by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var showTunnelMode by remember { mutableStateOf(false) }
    var openExitPicker by remember { mutableStateOf(false) }
    var confirmManualExit by remember(profile) { mutableStateOf<String?>(null) }
    var lastExitId by remember(profile) { mutableStateOf<String?>(null) }
    var vpnEnabled by remember { mutableStateOf(GlobalSettings.isTunModeEnabled(context)) }
    var statusToEnd by remember { mutableStateOf(Gestures.statusToEnd(context)) }
    var statusToStart by remember { mutableStateOf(Gestures.statusToStart(context)) }
    var statusHold by remember { mutableStateOf(Gestures.statusHold(context)) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                // Android may reveal a Wi-Fi name again only after returning to the app.
                io.github.bropines.birdsocks.core.ExitNodeGuard.refresh()
                layout = MainLayoutStore.load(context)
                blockGap = GlobalSettings.getMainBlockGap(context)
                spacerHeights = loadSpacerHeights()
                vpnEnabled = GlobalSettings.isTunModeEnabled(context)
                statusToEnd = Gestures.statusToEnd(context)
                statusToStart = Gestures.statusToStart(context)
                statusHold = Gestures.statusHold(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val editRequested by MainActivity.editRequest.collectAsState()
    LaunchedEffect(editRequested) {
        if (editRequested) {
            editing = !tv
            MainActivity.editRequest.value = false
        }
    }
    BackHandler(enabled = editing) { editing = false }
    fun edit(change: (MainLayout) -> MainLayout) {
        val next = change(layout)
        if (next != layout) {
            layout = next
            MainLayoutStore.save(context, next)
        }
    }
    val addable = layout.addable(mainItemsOffered)
    val accountKey = status?.fullStatus?.localPeerState?.pubKey.orEmpty()
    val exitNodes = remember(networks) { networks.filter { it.isExitNode } }
    val selectedExit = exitNodes.firstOrNull { it.selected }
    LaunchedEffect(selectedExit?.id) {
        selectedExit?.id?.let { lastExitId = it }
    }
    // The exit-node row is there only with an exit node to pick; keep edit mode from shifting the grid.
    val exitShown = card == CardState.Connected && exitNodes.isNotEmpty()
    LaunchedEffect(exitShown) { if (!exitShown) openExitPicker = false }
    val cells = layout.shown(mainItemsOffered).filter { it.item != MainItem.EXIT_NODE || exitShown }

    fun changeExit(id: String, confirmed: Boolean = false) {
        if (accountKey.isEmpty()) return
        scope.launch {
            runCatching { RouteState.select(context, accountKey, id, confirmed) }.onFailure { toast(context, it) }
        }
    }

    fun requestExitChange(id: String) {
        if (accountKey.isEmpty() || id == selectedExit?.id.orEmpty()) return
        if (NetworkProfiles.load(context, accountKey).allowsManualExit(confirmed = false)) changeExit(id)
        else confirmManualExit = id
    }

    fun open(item: MainItem) {
        when (item) {
            MainItem.ACCOUNTS -> showAccounts = true
            MainItem.VPN -> {
                val activity = context.findActivity() ?: return
                Automation.runFromActivity(activity, Automation.Command.Tun(!vpnEnabled))
                vpnEnabled = !vpnEnabled
            }
            else -> item.screen(context)?.let { context.startActivity(it) }
        }
    }

    fun stepAccount(delta: Int) {
        if (accounts.size < 2) return
        val current = accounts.indexOfFirst { it.profile.name == profile }.coerceAtLeast(0)
        val next = accounts[(current + delta + accounts.size) % accounts.size]
        switchAccount(context, next.profile.name)
    }

    val nextAccountLabel = stringResource(R.string.gesture_status_next_account)
    val prevAccountLabel = stringResource(R.string.gesture_status_prev_account)
    val exitToggleLabel = stringResource(R.string.gesture_status_exit_toggle)
    val exitPickerLabel = stringResource(R.string.gesture_status_exit_picker)
    val reconnectLabel = stringResource(R.string.gesture_status_reconnect)
    val openPeersLabel = stringResource(R.string.gesture_status_open_peers)
    val openLogsLabel = stringResource(R.string.gesture_status_open_logs)
    val openSettingsLabel = stringResource(R.string.gesture_status_open_settings)
    val openNetworksLabel = stringResource(R.string.gesture_status_open_networks)
    val openDnsLabel = stringResource(R.string.gesture_status_open_dns)
    val openDiagnosticsLabel = stringResource(R.string.gesture_status_open_diagnostics)

    fun statusSwipeAction(swipe: StatusSwipe): SwipeAction? = when (swipe) {
        StatusSwipe.NONE -> null
        StatusSwipe.NEXT_ACCOUNT -> if (accounts.size < 2) null else SwipeAction(
            nextAccountLabel, Icons.Default.SwitchAccount, onAction = { stepAccount(+1) }
        )
        StatusSwipe.PREV_ACCOUNT -> if (accounts.size < 2) null else SwipeAction(
            prevAccountLabel, Icons.Default.SwitchAccount, onAction = { stepAccount(-1) }
        )
        StatusSwipe.EXIT_NODE_TOGGLE -> if (!exitShown || accountKey.isEmpty()) null else SwipeAction(
            exitToggleLabel,
            if (selectedExit != null) Icons.Default.PublicOff else Icons.Default.Public,
            onAction = {
                val target = if (selectedExit != null) ""
                else lastExitId?.takeIf { id -> exitNodes.any { it.id == id } } ?: exitNodes.first().id
                requestExitChange(target)
            }
        )
        StatusSwipe.EXIT_NODE_PICKER -> if (!exitShown || accountKey.isEmpty()) null else SwipeAction(
            exitPickerLabel,
            Icons.Default.VpnLock,
            onAction = { openExitPicker = true }
        )
        StatusSwipe.RECONNECT -> if (!running) null else SwipeAction(
            reconnectLabel, Icons.Default.Refresh, onAction = {
                scope.launch {
                    runCatching {
                        Netbird.down()
                        Netbird.up()
                    }.onFailure { toast(context, it) }
                }
            }
        )
        StatusSwipe.OPEN_PEERS -> SwipeAction(openPeersLabel, MainItem.PEERS.spec().icon, onAction = { open(MainItem.PEERS) })
        StatusSwipe.OPEN_LOGS -> SwipeAction(openLogsLabel, MainItem.LOGS.spec().icon, onAction = { open(MainItem.LOGS) })
        StatusSwipe.OPEN_SETTINGS -> SwipeAction(openSettingsLabel, MainItem.SETTINGS.spec().icon, onAction = { open(MainItem.SETTINGS) })
        StatusSwipe.OPEN_NETWORKS -> SwipeAction(openNetworksLabel, MainItem.NETWORKS.spec().icon, onAction = { open(MainItem.NETWORKS) })
        StatusSwipe.OPEN_DNS -> SwipeAction(openDnsLabel, MainItem.DNS.spec().icon, onAction = { open(MainItem.DNS) })
        StatusSwipe.OPEN_DIAGNOSTICS -> SwipeAction(openDiagnosticsLabel, MainItem.DIAGNOSTICS.spec().icon, onAction = { open(MainItem.DIAGNOSTICS) })
    }

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    // On its side a phone has no height to spare for a bar under the canvas: the controls stand beside it.
    val sideways = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
        configuration.screenHeightDp < 480
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val pullThresholdPx = with(density) { 68.dp.toPx() }
    val pullMaxPx = with(density) { 108.dp.toPx() }
    var pullPx by remember { mutableFloatStateOf(0f) }
    var pullThresholdHit by remember { mutableStateOf(false) }
    var pullResetJob by remember { mutableStateOf<Job?>(null) }

    fun resetPull() {
        pullThresholdHit = false
        val start = pullPx
        if (start <= 0f) return
        pullResetJob?.cancel()
        pullResetJob = scope.launch {
            animate(
                initialValue = start,
                targetValue = 0f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            ) { value, _ -> pullPx = value }
        }
    }

    LaunchedEffect(editing, showMainSearch) {
        if (editing || showMainSearch) {
            pullResetJob?.cancel()
            pullPx = 0f
            pullThresholdHit = false
        }
    }

    val pullNestedScroll = remember(editing, showMainSearch, pullThresholdPx, pullMaxPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (editing || showMainSearch || source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y < 0f && pullPx > 0f) {
                    pullResetJob?.cancel()
                    val consumeY = maxOf(available.y, -pullPx)
                    pullPx = (pullPx + consumeY).coerceAtLeast(0f)
                    if (pullPx < pullThresholdPx) pullThresholdHit = false
                    return Offset(0f, consumeY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (editing || showMainSearch || source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y > 0f && scroll.value == 0) {
                    pullResetJob?.cancel()
                    val next = (pullPx + available.y * 0.55f).coerceIn(0f, pullMaxPx)
                    pullPx = next
                    if (!pullThresholdHit && next >= pullThresholdPx) {
                        pullThresholdHit = true
                        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullPx > 0f) {
                    val trigger = !editing && !showMainSearch && pullPx >= pullThresholdPx
                    resetPull()
                    if (trigger) showMainSearch = true
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (pullPx > 0f) resetPull()
                return Velocity.Zero
            }
        }
    }

    Box(Modifier.fillMaxSize().nestedScroll(pullNestedScroll)) {
        Scaffold(
            topBar = {
                if (editing) {
                    AppTopBar(title = stringResource(R.string.main_layout_title), onBack = { editing = false })
                } else AppTopBar(
                    title = stringResource(R.string.app_name),
                    subtitle = accountLabel,
                    // Stopped too: the sheet starts the daemon for what it does.
                    onTitleClick = { showAccounts = true },
                    actions = {
                        // The admin panel shows its own token setup until the account has one.
                        IconButton(onClick = { AdminPanel.open(context) }) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = stringResource(R.string.main_cd_admin_panel))
                        }
                        IconButton(onClick = { showAbout = true }) {
                            BadgedBox(badge = { if (updateWaiting) Badge() }) {
                                Icon(
                                    Icons.Default.Info,
                                    contentDescription = stringResource(if (updateWaiting) R.string.about_cd_update else R.string.about_open)
                                )
                            }
                        }
                    }
                )
            },
            bottomBar = {}
        ) { padding ->
        val window = rememberWindowLayout()
        val split = !editing && card == CardState.Connected && cells.any { it.item == MainItem.PEERS } &&
            (window.listDetail || window.fold is Fold.Horizontal)
        AdaptivePanes(window, padding, split, secondary = {
            val peers = remember(status?.fullStatus?.peers) {
                status?.fullStatus?.peers.orEmpty().sortedWith(compareBy({ it.conn.ordinal }, { it.shortName.lowercase() }))
            }
            val now = remember(status) { System.currentTimeMillis() }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) {
                item {
                    TextButton(onClick = { open(MainItem.PEERS) }, modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text(stringResource(R.string.nb_menu_peers) + " · " + peers.size, style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (peers.isEmpty()) item {
                    EmptyState(Icons.Default.Devices, stringResource(R.string.state_peers_alone), Modifier.fillMaxWidth().padding(24.dp))
                }
                items(peers, key = { it.pubKey }) { peer ->
                    PeerItem(peer, now, local = status?.fullStatus?.localPeerState) {
                        context.startActivity(Intent(context, PeersActivity::class.java).putExtra("peer_key", peer.pubKey))
                    }
                }
            }
        }) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .tvScrollPastStops(scroll)
                        .verticalScroll(scroll)
                        .readableWidth()
                        .padding(16.dp)
                ) {
                    MainCanvas(
                        cells = cells,
                        columns = layout.effectiveColumns,
                        gapDp = blockGap,
                        cardHeight = 96.dp,
                        editing = editing,
                        scroll = scroll,
                        inserts = listOf(
                            // The banners stand under the status card, wherever it is: only when something needs the user.
                            MainCanvasInsert(MainItem.STATUS) {
                                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    error?.let { message -> ErrorCard(message) { NetbirdState.dismissError() } }
                                    if (routes.failed && card == CardState.Connected) RouteLoadError()
                                    // The server refuses extra DNS names to a device not added with a key that allows them.
                                    val mgmtError = status?.fullStatus?.managementState?.error.orEmpty()
                                    if ("extra DNS labels" in mgmtError) DnsLabelsRefusedCard()
                                    if (card == CardState.NeedsLogin || login !is LoginFlow.State.Idle) {
                                        key(profile) { LoginCard(login, status?.fullStatus?.managementState?.error.orEmpty(), profile) }
                                    }
                                    // The session lives in Settings → Account; here only when it needs a hand.
                                    if (card == CardState.Connected && sessionShown) status?.sessionExpiresAt?.let { expiry -> SessionRow(expiry) }
                                }
                            }
                        ),
                        title = { stringResource(it.spec().title) },
                        // A long press on any cell other than the status card opens the layout editor;
                        // the status card handles its own configurable long-press action.
                        onLongPress = { item ->
                            if (tv || item == MainItem.STATUS) false
                            else { editing = true; true }
                        },
                        onMove = { item, target -> edit { it.move(item, target) } },
                        onStep = { item, by -> edit { it.step(item, by, mainItemsOffered) } },
                        onRemove = { item -> edit { it.remove(item) } },
                        onSetWide = { item, wide -> edit { it.setWide(item, wide) } },
                    ) { placed ->
                        when (val item = placed.item) {
                            MainItem.STATUS -> {
                                val toEnd = if (editing || tv) null else statusSwipeAction(statusToEnd)
                                val toStart = if (editing || tv) null else statusSwipeAction(statusToStart)
                                val swiped = toEnd != null || toStart != null
                                val holdActive = !editing && statusHold != StatusHold.NONE &&
                                    (statusHold != StatusHold.TUNNEL_MODE || TunnelSection.AVAILABLE)
                                val holdLabel = if (holdActive) stringResource(statusHoldLabel(statusHold)) else null
                                val cardContent: @Composable () -> Unit = {
                                    StatusCard(
                                        state = card,
                                        status = status,
                                        longPressLabel = holdLabel,
                                        onLongPress = {
                                            if (editing || card == CardState.Stopping) return@StatusCard
                                            when (statusHold) {
                                                StatusHold.TUNNEL_MODE -> if (TunnelSection.AVAILABLE) showTunnelMode = true
                                                StatusHold.OPEN_SETTINGS -> open(MainItem.SETTINGS)
                                                StatusHold.OPEN_ACCOUNTS -> showAccounts = true
                                                StatusHold.NONE -> Unit
                                            }
                                        },
                                        onToggle = {
                                            when {
                                                card == CardState.Stopped -> NetbirdService.start(context)
                                                tv -> confirmStop = true
                                                else -> NetbirdService.stop(context)
                                            }
                                        },
                                        onConnect = { scope.launch { runCatching { Netbird.up() }.onFailure { toast(context, it) } } }
                                    )
                                }
                                // One card wherever it stands: a swipe becoming available moves it into
                                // the swipe box without restarting its animations.
                                val placeCard = remember { movableContentOf<@Composable () -> Unit> { draw -> draw() } }
                                if (swiped) {
                                    SwipeActionBox(
                                        toEnd = toEnd,
                                        toStart = toStart,
                                        shape = MaterialTheme.shapes.extraLarge,
                                    ) {
                                        placeCard(cardContent)
                                    }
                                } else {
                                    placeCard(cardContent)
                                }
                            }
                            MainItem.EXIT_NODE ->
                                if (exitShown) ExitNodeCard(networks, status, connected = true)
                                else MainBlockPlaceholder(item, note = R.string.main_layout_exit_when)
                            MainItem.PROXY -> ProxyAddressCard()
                            MainItem.DNS_PROXY -> DnsProxyBlock()
                            MainItem.EXPOSURE -> ExposureBlock()
                            MainItem.VPN -> {
                                val spec = item.spec()
                                val stateWord = stringResource(if (vpnEnabled) R.string.main_status_state_on else R.string.main_status_state_off)
                                MenuCard(
                                    stringResource(spec.title),
                                    if (vpnEnabled) Icons.Default.VpnKey else Icons.Default.VpnKeyOff,
                                    Modifier.semantics { role = Role.Switch; stateDescription = stateWord },
                                    highlighted = vpnEnabled,
                                ) { open(item) }
                            }
                            else -> if (item.isSpacer) {
                                val currentHeight = spacerHeights[item.id] ?: GlobalSettings.getMainSpacerHeight(context, item.id)
                                SpacerBlock(
                                    heightDp = currentHeight,
                                    editing = editing,
                                    onCycleHeight = {
                                        val steps = GlobalSettings.MAIN_SPACER_HEIGHTS
                                        val next = steps.firstOrNull { it > currentHeight } ?: steps.first()
                                        spacerHeights = spacerHeights + (item.id to next)
                                        GlobalSettings.setMainSpacerHeight(context, next, item.id)
                                    },
                                    onHeightChange = { h ->
                                        spacerHeights = spacerHeights + (item.id to h)
                                        GlobalSettings.setMainSpacerHeight(context, h, item.id)
                                    },
                                )
                            } else {
                                val spec = item.spec()
                                MenuCard(stringResource(spec.title), spec.icon) { open(item) }
                            }
                        }
                    }
                    if (editing && addable.isNotEmpty()) {
                        Spacer(Modifier.height(blockGap.dp))
                        MainAddCell(onClick = { showPalette = true })
                    }
                    Spacer(Modifier.height(if (editing && !sideways) 136.dp else 0.dp))
                }
                if (editing && sideways) MainEditRail(
                    gapDp = blockGap, onGap = setBlockGap,
                    columns = layout.columns,
                    onColumns = { c -> edit { it.withColumns(c) } },
                    canAdd = addable.isNotEmpty(),
                    onAdd = { showPalette = true },
                    onReset = { confirmReset = true },
                    onDone = { editing = false },
                )
            }
        }
        }
        if (pullPx > 2f && !editing) {
            val progress = (pullPx / pullThresholdPx).coerceIn(0f, 1f)
            val ready = pullPx >= pullThresholdPx
            val pillColor by animateColorAsState(
                if (ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                label = "pullSearchPill",
            )
            val pillContent by animateColorAsState(
                if (ready) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                label = "pullSearchContent",
            )
            Surface(
                shape = androidx.compose.foundation.shape.CircleShape,
                color = pillColor,
                contentColor = pillContent,
                tonalElevation = 4.dp,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 60.dp)
                    .graphicsLayer {
                        alpha = (progress * 1.4f).coerceIn(0f, 1f)
                        translationY = (pullPx * 0.45f) - 16.dp.toPx() * (1f - progress)
                        val scale = 0.85f + 0.15f * progress
                        scaleX = scale
                        scaleY = scale
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(if (ready) R.string.main_search_pull_hint else R.string.main_search_pull_keep),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
        if (editing && !sideways) MainEditBar(
            gapDp = blockGap, onGap = setBlockGap,
            columns = layout.columns,
            onColumns = { c -> edit { it.withColumns(c) } },
            canAdd = addable.isNotEmpty(),
            onAdd = { showPalette = true },
            onReset = { confirmReset = true },
            onDone = { editing = false },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (tv && confirmStop) {
        AppAlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text(stringResource(R.string.tv_stop_title)) },
            text = { Text(stringResource(R.string.tv_stop_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmStop = false
                    if (card != CardState.Stopped) NetbirdService.stop(context)
                }) { Text(stringResource(R.string.main_status_action_stop)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmStop = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    if (showPalette) MainPaletteSheet(addable, onAdd = { item -> edit { it.add(item) } }, onDismiss = { showPalette = false })
    if (showMainSearch) {
        MainSearchSheet(
            layout = layout,
            onOpenItem = ::open,
            onAddAndEdit = { item ->
                edit { it.add(item) }
                showMainSearch = false
                if (!tv) editing = true
            },
            onDismiss = { showMainSearch = false },
        )
    }
    if (confirmReset) {
        // Resolved here: a dialog is a window of its own, outside the app's language.
        val resetTitle = stringResource(R.string.main_layout_reset_title)
        val resetText = stringResource(R.string.main_layout_reset_text)
        val resetLabel = stringResource(R.string.main_layout_reset)
        val cancelLabel = stringResource(R.string.action_cancel)
        AppAlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(resetTitle) },
            text = { Text(resetText) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    MainLayoutStore.reset(context)
                    layout = MainLayoutStore.load(context)
                    GlobalSettings.resetMainSpacing(context)
                    blockGap = GlobalSettings.getMainBlockGap(context)
                    spacerHeights = loadSpacerHeights()
                }) { Text(resetLabel) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(cancelLabel) } }
        )
    }
    if (showAccounts) AccountSheet(onDismiss = { showAccounts = false })
    if (showAbout) AboutDialog(onDismiss = { showAbout = false })
    if (showTunnelMode && TunnelSection.AVAILABLE) {
        MainTunnelModeSheet(
            onChanged = { vpnEnabled = it },
            onDismiss = { showTunnelMode = false },
        )
    }
    if (openExitPicker && exitShown) {
        ExitNodePicker(
            exitNodes = exitNodes,
            status = status,
            onPick = ::requestExitChange,
            onDismiss = { openExitPicker = false },
        )
    }
    confirmManualExit?.let { id ->
        AppAlertDialog(
            onDismissRequest = { confirmManualExit = null },
            title = { Text(stringResource(R.string.np_manual_title)) },
            text = { Text(stringResource(R.string.np_manual_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmManualExit = null
                    changeExit(id, confirmed = true)
                }) { Text(stringResource(R.string.np_manual_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmManualExit = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** The SOCKS5 proxy's address: compact Local / Wi-Fi toggle, 1-tap copy for IP, port and IP:port, plus SagerNet link and QR. */
@Composable
private fun ProxyAddressCard() {
    val context = LocalContext.current
    var address by remember { mutableStateOf(GlobalSettings.getSocksAddress(context)) }
    var user by remember { mutableStateOf(GlobalSettings.getSocksUser(context)) }
    var password by remember { mutableStateOf(GlobalSettings.getSocksPass(context)) }
    var lanShared by remember { mutableStateOf(GlobalSettings.isSocksLanShared(context)) }
    val lanIp = if (lanShared) rememberLanAddress() else null
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    fun refresh() {
        address = GlobalSettings.getSocksAddress(context)
        user = GlobalSettings.getSocksUser(context)
        password = GlobalSettings.getSocksPass(context)
        lanShared = GlobalSettings.isSocksLanShared(context)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }

    val daemon by NetbirdState.daemon.collectAsState()
    val startup by NetbirdState.startup.collectAsState()
    val credentialsChanged by NetbirdState.socksCredentialsChanged.collectAsState()
    val endpoint = appliedWidgetAddress(
        address, lanShared, user.isNotEmpty() && password.isNotEmpty(), daemon, startup, credentialsChanged,
    )
    if (endpoint.isEmpty()) {
        Card(onClick = { SettingsSections.open(context, SettingsSections.PROXIES) }) {
            ListItem(
                leadingContent = { Icon(Icons.Default.Lan, null) },
                overlineContent = { Text(stringResource(R.string.nb_socks_title)) },
            ) {
                Text(stringResource(when (daemon) {
                    NetbirdState.Daemon.Starting -> R.string.main_status_starting
                    NetbirdState.Daemon.Stopping -> R.string.nb_status_stopping
                    else -> R.string.nb_settings_restart_needed
                }))
            }
        }
        return
    }
    val localHost = NetAddr.host(endpoint)
    val port = NetAddr.port(endpoint)?.toString() ?: return
    val currentLan = lanIp?.takeIf { lanShared && it.isNotBlank() }
    val showToggle = currentLan != null
    val tabIndex = if (showToggle && selectedTab == 1) 1 else 0
    if (selectedTab != tabIndex) SideEffect { selectedTab = tabIndex }
    val host = if (tabIndex == 1 && currentLan != null) currentLan else localHost
    val lanHost = currentLan.takeIf { tabIndex == 1 }
    val target = "${copyUriHost(host)}:$port"
    val hostLabel = stringResource(R.string.copy_ip_address)
    val portLabel = stringResource(R.string.settings_control_proxy_port)
    val endpointLabel = stringResource(R.string.copy_endpoint)
    val hasCredentials = user.isNotBlank() && password.isNotBlank()

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Lan, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.nb_socks_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (showToggle) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val localLabel = stringResource(R.string.settings_sagernet_copy_local)
                        val scheme = MaterialTheme.colorScheme
                        listOf(localLabel to 0, "Wi-Fi" to 1).forEach { (label, idx) ->
                            val active = tabIndex == idx
                            Surface(
                                selected = active,
                                onClick = { selectedTab = idx },
                                shape = MaterialTheme.shapes.small,
                                color = if (active) scheme.primaryContainer else scheme.surfaceContainerHigh,
                                contentColor = if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val scale = LocalDensity.current.fontScale
                if (host.length > 15 || maxWidth.value < 290 * scale) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        EndpointField("SOCKS5", hostLabel, host, Modifier.fillMaxWidth(), edit = null, lanHost = lanHost)
                        EndpointField("SOCKS5", portLabel, port, Modifier.fillMaxWidth(), edit = null)
                    }
                } else {
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EndpointField("SOCKS5", hostLabel, host, Modifier.weight(1.45f).fillMaxHeight(), edit = null, lanHost = lanHost)
                        EndpointField("SOCKS5", portLabel, port, Modifier.weight(1f).fillMaxHeight(), edit = null)
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CopyAction(
                    part = CopyPart(endpointLabel, target, lanHost = lanHost),
                    scope = "SOCKS5",
                    modifier = Modifier.weight(1f),
                    caption = target,
                )
                CopyAction(
                    part = CopyPart("SagerNet", sagerLink(target, user, password), sensitive = hasCredentials, link = true, lanHost = lanHost),
                    scope = "SOCKS5",
                    leading = Icons.Default.Link,
                )
                ProxyQrAction(target, user, password, local = tabIndex == 0, compact = true)
            }
        }
    }
}

/**
 * Whether the session row belongs on the main screen: the session ends
 * within the hour, or a renewal is under way or has just failed.
 */
@Composable
private fun sessionNeedsAttention(expiresAt: String?): Boolean {
    val extend by io.github.bropines.birdsocks.core.ExtendFlow.state.collectAsState()
    val until = expiresAt?.let { parseRfc3339Millis(it) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(until) {
        while (until != null) { now = System.currentTimeMillis(); delay(60_000) }
    }
    return until != null && (extend !is io.github.bropines.birdsocks.core.ExtendFlow.State.Idle || until - now < 60 * 60_000)
}

private fun toast(context: Context, e: Throwable) {
    Toast.makeText(context, e.message ?: e.toString(), Toast.LENGTH_LONG).show()
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StatusCard(
    state: CardState,
    status: NbStatus?,
    modifier: Modifier = Modifier,
    longPressLabel: String? = null,
    onLongPress: () -> Unit = {},
    onToggle: () -> Unit,
    onConnect: () -> Unit
) {
    // Progress reads calm (secondary), a pending sign-in warm (tertiary).
    val scheme = MaterialTheme.colorScheme
    val on = state != CardState.Stopped
    val background by animateColorAsState(
        when (state) {
            CardState.Connected -> scheme.primaryContainer
            CardState.Starting, CardState.Connecting, CardState.Stopping -> scheme.secondaryContainer
            CardState.NeedsLogin, CardState.Idle, CardState.Offline -> scheme.tertiaryContainer
            CardState.Stopped -> scheme.surfaceContainerHigh
        }, label = "status_bg"
    )
    val content by animateColorAsState(
        when (state) {
            CardState.Connected -> scheme.onPrimaryContainer
            CardState.Starting, CardState.Connecting, CardState.Stopping -> scheme.onSecondaryContainer
            CardState.NeedsLogin, CardState.Idle, CardState.Offline -> scheme.onTertiaryContainer
            CardState.Stopped -> scheme.onSurfaceVariant
        }, label = "status_fg"
    )
    val haptics = LocalHapticFeedback.current
    val shape = MaterialTheme.shapes.extraLarge
    val stateWord = stringResource(if (on) R.string.main_status_state_on else R.string.main_status_state_off)
    val actionWord = stringResource(if (on) R.string.main_status_action_stop else R.string.main_status_action_start)
    val busy = state == CardState.Starting || state == CardState.Connecting || state == CardState.Stopping
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "status_press"
    )

    Surface(
        shape = shape,
        color = background,
        tonalElevation = 4.dp,
        modifier = modifier
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .fillMaxWidth()
            .heightIn(min = 130.dp)
            .tvEntryPoint(rememberWindowEntry())
            .animateContentSize()
            // Ahead of the clip, which would cut the ring's corners off.
            .tvFocusRing(interactions, shape)
            .clip(shape)
            .semantics { role = Role.Switch; stateDescription = stateWord }
            .combinedClickable(
                interactionSource = interactions,
                indication = LocalIndication.current,
                enabled = state != CardState.Stopping,
                onClickLabel = actionWord,
                onClick = {
                    haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                    onToggle()
                },
                // Consume even an unassigned hold so releasing it cannot toggle the VPN.
                onLongClickLabel = longPressLabel,
                hapticFeedbackEnabled = longPressLabel != null,
                onLongClick = onLongPress,
            )
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedContent(
                targetState = if (busy) null else state,
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    (scaleIn(popSpring(), initialScale = 0.3f) + fadeIn(softSpring())) togetherWith
                        (scaleOut(softSpring(), targetScale = 0.3f) + fadeOut(softSpring()))
                },
                label = "status_icon"
            ) { shown ->
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    when (shown) {
                        null -> LoadingIndicator(color = content, modifier = Modifier.size(40.dp))
                        CardState.Connected -> Icon(Icons.Default.CheckCircle, null, tint = content, modifier = Modifier.size(32.dp))
                        CardState.NeedsLogin -> Icon(Icons.AutoMirrored.Filled.Login, null, tint = content, modifier = Modifier.size(32.dp))
                        CardState.Idle -> Icon(Icons.Default.LinkOff, null, tint = content, modifier = Modifier.size(32.dp))
                        CardState.Offline -> Icon(Icons.Default.SignalWifiOff, null, tint = content, modifier = Modifier.size(32.dp))
                        else -> Icon(Icons.Default.PowerSettingsNew, null, tint = content, modifier = Modifier.size(32.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            val title = stringResource(
                when (state) {
                    CardState.Connected -> R.string.main_status_active
                    CardState.Starting -> R.string.main_status_starting
                    CardState.Connecting -> R.string.main_status_connecting
                    CardState.NeedsLogin -> R.string.main_status_needs_login
                    CardState.Idle -> R.string.nb_status_idle
                    CardState.Stopping -> R.string.nb_status_stopping
                    CardState.Offline -> R.string.nb_status_offline
                    CardState.Stopped -> R.string.status_stopped
                }
            )
            AnimatedContent(
                targetState = title,
                transitionSpec = {
                    (slideInVertically(softSpring()) { it / 2 } + fadeIn(softSpring())) togetherWith
                        (slideOutVertically(softSpring()) { -it / 2 } + fadeOut(softSpring()))
                },
                label = "status_title"
            ) { t ->
                Text(t, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = content, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(4.dp))
            val peers = status?.fullStatus?.peers.orEmpty()
            val subtitle = when (state) {
                CardState.Connected -> stringResource(R.string.nb_status_connected_desc, peers.size, peers.count { it.connected })
                CardState.Starting -> stringResource(R.string.main_status_starting_desc)
                CardState.Connecting -> stringResource(R.string.nb_status_connecting_desc)
                CardState.NeedsLogin -> stringResource(R.string.nb_status_login_desc)
                CardState.Idle -> stringResource(R.string.nb_status_idle_desc)
                CardState.Stopping -> stringResource(R.string.main_status_please_wait)
                CardState.Offline -> stringResource(R.string.nb_status_offline_desc)
                CardState.Stopped -> stringResource(if (isTv) R.string.tv_start else R.string.tap_to_start)
            }
            // The VPN mode says itself, as the notification and the tile do.
            val vpn by io.github.bropines.birdsocks.core.TunVpnService.running.collectAsStateOr { it.vpn }
            // Root says so: it takes no VPN slot, which is why one would pick it.
            val rootState by io.github.bropines.birdsocks.core.RootTun.state.collectAsState()
            val how = if (vpn && io.github.bropines.birdsocks.core.GlobalSettings.isTunRoot(LocalContext.current)) {
                when (rootState?.mode) {
                    io.github.bropines.birdsocks.core.RootTun.Mode.Shared -> stringResource(R.string.nb_main_root_shared)
                    io.github.bropines.birdsocks.core.RootTun.Mode.Yield -> stringResource(R.string.nb_main_root_yield)
                    else -> "Root"
                }
            } else "VPN"
            val line = if (vpn && state == CardState.Connected) "$subtitle · $how" else subtitle
            StatusLine(
                line = line,
                modifier = Modifier.alpha(0.8f),
                color = content
            )
            if (state == CardState.Idle) {
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = onConnect) { Text(stringResource(R.string.nb_action_connect)) }
            }
        }
    }
}

/** The smallest the status card's second line gets to stay on one line. */
private val STATUS_LINE_MIN = 13.sp

/**
 * The status card's second line: on one line when it fits there at the body size or a little
 * smaller, down to [STATUS_LINE_MIN] — the Russian "Служба запущена • Нажмите для остановки" broke
 * after its last word on a phone — and at the body size over two lines when not even that fits.
 *
 * A layout of its own that draws the text it measured: the size depends on the width it is
 * given, and the card stands in rows sized by their content's intrinsic height, which a
 * BoxWithConstraints cannot answer.
 */
@Composable
private fun StatusLine(line: String, modifier: Modifier, color: Color) {
    val style = LocalTextStyle.current.copy(color = color, textAlign = TextAlign.Center)
    val measurer = rememberTextMeasurer()
    val fit = remember(line, style, measurer) { StatusLineFit(measurer, line, style) }
    Layout(
        content = {},
        modifier = modifier
            .semantics { text = AnnotatedString(line) }
            .drawBehind { fit.last?.let { drawText(it) } },
        measurePolicy = object : MeasurePolicy {
            override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
                val laid = fit.at(constraints.maxWidth)
                return layout(constraints.constrainWidth(laid.size.width), constraints.constrainHeight(laid.size.height)) {}
            }
            override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = fit.at(width).size.height
            override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = fit.at(width).size.height
            override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = fit.oneLineWidth()
            override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = fit.oneLineWidth()
        }
    )
}

/** [text] laid out for a width, by StatusLine's rule; the last answer is what is drawn. */
private class StatusLineFit(private val measurer: TextMeasurer, private val text: String, private val style: TextStyle) {
    private val full = style.fontSize.takeIf { it.isSp } ?: 16.sp
    private var width = -1
    var last: TextLayoutResult? = null
        private set

    fun oneLineWidth(): Int = measurer.measure(text, style.copy(fontSize = full), maxLines = 1, softWrap = false).size.width

    fun at(maxWidth: Int): TextLayoutResult {
        last?.takeIf { width == maxWidth }?.let { return it }
        val bounded = if (maxWidth == Constraints.Infinity) Constraints() else Constraints(maxWidth = maxWidth)
        var size = full.value
        var chosen = full
        while (maxWidth != Constraints.Infinity && size >= STATUS_LINE_MIN.value) {
            val line = measurer.measure(text, style.copy(fontSize = size.sp), maxLines = 1, softWrap = false)
            if (line.size.width <= maxWidth) { chosen = size.sp; break }
            size -= 0.5f
        }
        return measurer.measure(text, style.copy(fontSize = chosen), constraints = bounded).also { width = maxWidth; last = it }
    }
}

@Composable
private fun ErrorCard(message: String, onDismiss: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(12.dp))
            Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.action_close), tint = MaterialTheme.colorScheme.onErrorContainer) }
        }
    }
}

/**
 * Signing in: NetBird Cloud or a server of the user's own, and a setup key or
 * the browser. A browser login shows its code and waits here; the wait lives
 * in [LoginFlow], so the browser taking over the screen does not end it.
 */
@Composable
private fun LoginCard(login: LoginFlow.State, serverMessage: String, profile: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A server that did not answer the probe: the next tap signs in anyway.
    var unreachable by remember { mutableStateOf<String?>(null) }
    var selfHosted by rememberSaveable { mutableStateOf(false) }
    var server by rememberSaveable { mutableStateOf("") }
    // The server the profile already points at: a re-login is to that one.
    // Read again when a login fails: one started with a server (a new
    // account) has stored it by then.
    LaunchedEffect(login is LoginFlow.State.Failed) {
        val url = runCatching { Netbird.config().managementUrl }.getOrNull()?.trimEnd('/') ?: return@LaunchedEffect
        if (server.isEmpty() && url.isNotEmpty() && !url.startsWith(GlobalSettings.CLOUD_MANAGEMENT_URL.substringBeforeLast(':'))) {
            selfHosted = true
            server = url.removeSuffix(":443")
        }
    }
    var setupKey by remember { mutableStateOf("") }
    var useKey by rememberSaveable { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    val busy = probing || login is LoginFlow.State.Working || login is LoginFlow.State.Browser

    // A device-code page can open on a phone. PKCE needs the browser on this device.
    val phoneLogin = isTv && login is LoginFlow.State.Browser && tvDeviceLogin(login.url, login.userCode)
    var openedFor by rememberSaveable { mutableStateOf<Long?>(null) }
    if (!phoneLogin && login is LoginFlow.State.Browser && openedFor != login.attempt) {
        LaunchedEffect(login.attempt) {
            openedFor = login.attempt
            openUrl(context, login.url)
        }
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.nb_login_title), style = MaterialTheme.typography.titleMedium)
            // What the server said when it refused: "pending approval", an expired session.
            if (serverMessage.isNotBlank() && login !is LoginFlow.State.Browser) {
                HelpText(serverMessage, color = MaterialTheme.colorScheme.error)
            }
            when (login) {
                is LoginFlow.State.Browser -> {
                    if (login.userCode.isNotEmpty()) {
                        if (phoneLogin) {
                            HelpText(stringResource(R.string.tv_login_scan))
                            io.github.bropines.birdsocks.admin.QrCodeImage(
                                login.url, stringResource(R.string.tv_login_scan),
                                Modifier.size(156.dp).align(Alignment.CenterHorizontally).tvReadingStop(),
                            )
                        } else HelpText(stringResource(R.string.nb_login_browser_desc))
                        Text(
                            login.userCode,
                            style = MaterialTheme.typography.headlineMedium,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                    } else {
                        HelpText(stringResource(R.string.nb_login_browser_pkce_desc))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ButtonBusyIndicator(18.dp)
                        Text(stringResource(R.string.nb_login_waiting), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { openUrl(context, login.url) }) { Text(stringResource(if (phoneLogin) R.string.tv_login_browser else R.string.nb_login_open_again)) }
                    }
                    TextButton(onClick = { LoginFlow.reset() }) { Text(stringResource(R.string.action_cancel)) }
                }
                else -> {
                    SlidingSegmentedChips(
                        items = listOf(
                            SegmentedChipItem(stringResource(R.string.nb_login_cloud), Icons.Default.Cloud),
                            SegmentedChipItem(stringResource(R.string.nb_login_self_hosted), Icons.Default.Dns)
                        ),
                        selectedIndex = if (selfHosted) 1 else 0,
                        onOptionSelected = { if (!busy) { selfHosted = it == 1; unreachable = null } },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (selfHosted) {
                        OutlinedTextField(
                            value = server,
                            onValueChange = { server = it.trim(); unreachable = null },
                            label = { Text(stringResource(R.string.nb_login_server)) },
                            placeholder = { Text("https://netbird.example.com") },
                            singleLine = true,
                            enabled = !busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = useKey, onCheckedChange = { useKey = it }, enabled = !busy)
                        Text(stringResource(R.string.nb_login_use_setup_key))
                    }
                    if (useKey) {
                        OutlinedTextField(
                            value = setupKey,
                            onValueChange = { setupKey = it.trim() },
                            label = { Text(stringResource(R.string.nb_login_setup_key)) },
                            singleLine = true,
                            enabled = !busy,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    unreachable?.let {
                        Text(stringResource(R.string.nb_login_unreachable, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (login is LoginFlow.State.Failed) {
                        Text(login.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        enabled = !busy && (!selfHosted || server.isNotBlank()) && (!useKey || setupKey.isNotBlank()),
                        onClick = {
                            val url = if (selfHosted) serverOrigin(server) else GlobalSettings.CLOUD_MANAGEMENT_URL
                            if (!selfHosted || unreachable != null) {
                                unreachable = null
                                LoginFlow.start(context, url, setupKey.takeIf { useKey }, profile)
                            } else scope.launch {
                                // A typo in an own server's address should not end in a 30 s timeout.
                                probing = true
                                val problem = try { probeServer(context, url) } finally { probing = false }
                                if (problem == null) LoginFlow.start(context, url, setupKey.takeIf { useKey }, profile)
                                else unreachable = problem
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (busy) {
                            ButtonBusyIndicator(18.dp, color = LocalContentColor.current)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(when {
                            unreachable != null -> R.string.nb_login_anyway
                            useKey -> R.string.nb_login_action_key
                            else -> R.string.nb_login_action_browser
                        }))
                    }
                }
            }
        }
    }
}

/** netbird.example.com → https://netbird.example.com; a scheme the user typed is kept. */
fun normalizeServer(raw: String): String {
    val s = raw.trim().trimEnd('/')
    return if ("://" in s) s else "https://$s"
}

/**
 * Opens [url] in a Custom Tab: over the app, with Chrome's cookies, so a
 * signed-in identity provider asks for one tap. A plain browser when no
 * Custom Tabs provider is installed.
 */
fun openUrl(context: Context, url: String) {
    val uri = Uri.parse(url)
    if (uri.scheme?.lowercase() !in setOf("https", "http") || uri.host.isNullOrBlank()) {
        Toast.makeText(context, R.string.perm_open_failed, Toast.LENGTH_LONG).show()
        return
    }
    runCatching {
        val tab = androidx.browser.customtabs.CustomTabsIntent.Builder().setShowTitle(true).build()
        if (context !is android.app.Activity) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        tab.launchUrl(context, uri)
    }.recoverCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { Toast.makeText(context, R.string.perm_open_failed, Toast.LENGTH_LONG).show() }
}

/** Sign-in refused because of the extra DNS names asked for: the way out is to drop them. */
@Composable
private fun DnsLabelsRefusedCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        ListItem(
            leadingContent = { Icon(Icons.AutoMirrored.Filled.Label, null) },
            supportingContent = { HelpText(stringResource(R.string.nb_dns_labels_refused_desc), inClickableRow = true) },
            trailingContent = {
                TextButton(onClick = {
                    val owner = NetbirdState.profile.value ?: return@TextButton
                    val key = NetbirdState.status.value?.fullStatus?.localPeerState?.pubKey
                    scope.launch {
                        runCatching {
                            Netbird.updateConfig(owner, key, context.getString(R.string.route_account_changed),
                                { put("cleanDNSLabels", true) }) { GlobalSettings.setDnsLabels(context, owner, "") }
                        }.onFailure { toast(context, it) }
                    }
                }) { Text(stringResource(R.string.nb_dns_labels_remove)) }
            },
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)
        ) { Text(stringResource(R.string.nb_dns_labels_refused)) }
    }
}

@Composable
fun MenuCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    icon2: ImageVector? = null,
    /** A tile that is a switch, while it is on. */
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = if (highlighted) scheme.primaryContainer else scheme.surfaceContainer, modifier = modifier) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                if (icon2 != null) Icon(icon2, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                title,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Null when [url] answers at all (any status counts), the reason otherwise.
 * An http:// server is probed by a TCP connect to its port (a raw socket is
 * not cleartext HTTP, so the network security config does not stand in the
 * way): a typo or a stopped server is reported at once instead of after the
 * daemon's long timeout. A server behind a control proxy or ByeDPI is not
 * probed: the daemon goes that way, this probe would go direct, where the
 * server may well be blocked.
 */
suspend fun probeServer(context: Context, url: String): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    if (GlobalSettings.getControlMode(context) != GlobalSettings.CONTROL_DIRECT) return@withContext null
    if (url.startsWith("http://", ignoreCase = true)) {
        return@withContext runCatching {
            val uri = java.net.URI(url.trim())
            val host = uri.host ?: error("no host in $url")
            java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, if (uri.port > 0) uri.port else 80), 8000) }
        }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
    }
    runCatching {
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        client.newCall(okhttp3.Request.Builder().url(url).head().build()).execute().close()
    }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
}

