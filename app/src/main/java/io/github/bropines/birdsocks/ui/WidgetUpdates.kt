package io.github.bropines.birdsocks.ui

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.core.EgressProbe
import io.github.bropines.birdsocks.core.ExitPath
import io.github.bropines.birdsocks.core.eligibleExitPeers
import io.github.bropines.birdsocks.core.view
import io.github.bropines.birdsocks.core.GlobalSettings
import io.github.bropines.birdsocks.core.NetAddr
import io.github.bropines.birdsocks.core.Netbird
import io.github.bropines.birdsocks.core.RouteState
import io.github.bropines.birdsocks.core.NetbirdState
import io.github.bropines.birdsocks.core.TunVpnService
import io.github.bropines.birdsocks.core.wrapContextWithLocale
import io.github.bropines.birdsocks.models.NbProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/** The host can delete an instance between getAppWidgetIds and Glance validating its ID. */
internal fun <T> resolveWidgetIds(ids: IntArray, resolve: (Int) -> T): List<T> = buildList {
    for (id in ids) {
        try {
            add(resolve(id))
        } catch (_: IllegalArgumentException) {
            // Glance rejects an ID whose AppWidgetProviderInfo has already gone away.
        }
    }
}

internal fun widgetListenAddress(context: Context): String = appliedWidgetAddress(
    GlobalSettings.getSocksAddress(context),
    GlobalSettings.isSocksLanShared(context),
    GlobalSettings.getSocksUser(context).isNotEmpty() && GlobalSettings.getSocksPass(context).isNotEmpty(),
    NetbirdState.daemon.value,
    NetbirdState.startup.value,
    NetbirdState.socksCredentialsChanged.value,
)

/**
 * Keeps the home-screen widgets in step with the app — the only code that writes their state.
 *
 * A pass builds each widget's model once (WidgetModels.kt) and repaints an instance only when
 * its serialized model differs from what it shows: Glance itself republishes identical output
 * on every update, so this comparison is what makes following the status stream cheap. Passes
 * are serialized, and requests that arrive while one is queued fold into it.
 *
 * Triggers: [NetbirdState] (the daemon, the connection, the profile), the VPN, the app's
 * language, an exit-node choice, the refresh button, and the system's own update (placement,
 * the 30-minute period, a locale change). The daemon lives in this process, so when the
 * process is gone the service is too, and a widget drawn from a fresh process is right.
 */
object WidgetUpdates {
    private const val TAG = "WidgetUpdates"
    private const val WIDGET_PREFS = "widgets"
    private const val KEY_CACHED_PROFILES = "cached_profiles"

    private val reread = AtomicBoolean(false)
    internal val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val lock = Mutex()
    private val queued = AtomicBoolean(false)
    private val forceQueued = AtomicBoolean(false)

    // Guarded by [lock]. Empty after a process start, so the first pass repaints every instance.
    private val painted = HashMap<Int, String>()

    // Guarded by lock.
    private var cachedProfiles: List<NbProfile> = emptyList()

    /** A mutation may race an ongoing ListProfiles call. Invalidate after that pass, even if
     * the daemon was stopped in the meantime, so deleted profiles never return on a cold start. */
    internal fun profilesChanged(context: Context) {
        val app = context.applicationContext
        scope.launch {
            lock.withLock {
                cachedProfiles = emptyList()
                app.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
                    .edit().remove(KEY_CACHED_PROFILES).apply()
            }
            request(app)
        }
    }

    internal fun hasCachedProfile(context: Context, name: String): Boolean =
        knownWidgetAccount(name, loadCachedProfiles(context))

    private fun saveCachedProfiles(context: Context, profiles: List<NbProfile>) {
        val raw = profiles.map { it.name }.filter { it.isNotBlank() }.distinct().joinToString("\n")
        context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CACHED_PROFILES, raw)
            .apply()
    }

    private fun loadCachedProfiles(context: Context): List<NbProfile> {
        val raw = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CACHED_PROFILES, null)
            .orEmpty()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .map { NbProfile(name = it) }
            .toList()
    }

    private var localeListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    /** Follows the app's state for the process's lifetime; called once from the Application. */
    @OptIn(FlowPreview::class)
    fun watch(context: Context) {
        val app = context.applicationContext
        scope.launch {
            combine(NetbirdState.daemon, NetbirdState.status, NetbirdState.profile, TunVpnService.running, NetbirdState.network) { d, s, p, vpn, online ->
                listOf(
                    d,
                    s?.state?.name,
                    p,
                    vpn,
                    online,
                    s?.fullStatus?.localPeerState,
                    s?.fullStatus?.managementState?.connected,
                    s?.fullStatus?.signalState?.connected,
                    s?.fullStatus?.peers?.map { Triple(widgetPeerRow(it), it.networks, it.rosenpassReady) }
                )
            }
                .distinctUntilChanged()
                .debounce(300)
                .collect { request(app) }
        }
        scope.launch { RouteState.snapshot.collect { request(app) } }
        scope.launch { NetbirdState.socksCredentialsChanged.collect { request(app) } }
        scope.launch { NetbirdState.startup.collect { request(app) } }
        // The app's own language, picked in Settings, and SOCKS5 proxy settings.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when {
                key == "app_locale" || key == "widget_scale_pct" -> request(app, force = true)
                key?.startsWith("socks") == true -> request(app)
            }
        }
        localeListener = listener
        app.getSharedPreferences("global_settings", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(listener)
    }

    /** Asks for a pass soon; a pass already waiting absorbs this one. [force] repaints every instance. */
    fun request(context: Context, force: Boolean = false, networks: Boolean = false) {
        if (networks) reread.set(true)
        if (force) forceQueued.set(true)
        if (!queued.compareAndSet(false, true)) return
        val app = context.applicationContext
        scope.launch { refresh(app) }
    }

    /** Runs a pass now, after any pass in progress; [rereadNetworks] asks the daemon for the exit nodes. */
    suspend fun refresh(context: Context, force: Boolean = false, rereadNetworks: Boolean = false) {
        lock.withLock {
            queued.set(false)
            val forced = forceQueued.getAndSet(false) || force
            if (reread.getAndSet(false) || rereadNetworks) RouteState.refresh()
            try {
                pass(context.applicationContext, forced)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "widget refresh failed", e)
            }
        }
    }

    /** The system's update for [receiver]: a forced repaint, with the broadcast held open until it is done. */
    internal fun repaintFromSystem(receiver: BroadcastReceiver, context: Context) {
        val result = receiver.goAsync()
        val app = context.applicationContext
        scope.launch {
            try { refresh(app, force = true) } finally { result.finish() }
        }
    }

    /** Loads the per-instance configuration for a [ProxyInfoWidget]. */
    suspend fun loadProxyConfig(context: Context, appWidgetId: Int): ProxyWidgetConfig {
        val manager = GlanceAppWidgetManager(context)
        val id = runCatching { manager.getGlanceIdBy(appWidgetId) }.getOrNull() ?: return ProxyWidgetConfig()
        val raw = runCatching { getAppWidgetState(context, WidgetStateDef, id)[WidgetStateKeys.CONFIG] }.getOrNull()
        return decodeProxyConfig(raw)
    }

    /** Saves the per-instance configuration for a [ProxyInfoWidget] and repaints immediately. */
    suspend fun saveProxyConfig(context: Context, appWidgetId: Int, config: ProxyWidgetConfig) {
        val app = context.applicationContext
        val manager = GlanceAppWidgetManager(app)
        val id = runCatching { manager.getGlanceIdBy(appWidgetId) }.getOrNull() ?: return
        val encoded = encodeProxyConfig(config)
        updateAppWidgetState(app, WidgetStateDef, id) { prefs: Preferences ->
            prefs.toMutablePreferences().apply { this[WidgetStateKeys.CONFIG] = encoded }
        }
        refresh(app, force = true)
    }

    /** Loads the per-instance configuration for a [PinnedPeersWidget]. */
    suspend fun loadPinnedPeersConfig(context: Context, appWidgetId: Int): PinnedPeersWidgetConfig {
        val manager = GlanceAppWidgetManager(context)
        val id = runCatching { manager.getGlanceIdBy(appWidgetId) }.getOrNull() ?: return PinnedPeersWidgetConfig()
        val raw = runCatching { getAppWidgetState(context, WidgetStateDef, id)[WidgetStateKeys.CONFIG] }.getOrNull()
        return decodePinnedPeersConfig(raw)
    }

    /** Saves the per-instance configuration for a [PinnedPeersWidget] and repaints immediately. */
    suspend fun savePinnedPeersConfig(context: Context, appWidgetId: Int, config: PinnedPeersWidgetConfig) {
        val app = context.applicationContext
        val manager = GlanceAppWidgetManager(app)
        val id = runCatching { manager.getGlanceIdBy(appWidgetId) }.getOrNull() ?: return
        val encoded = encodePinnedPeersConfig(config)
        updateAppWidgetState(app, WidgetStateDef, id) { prefs: Preferences ->
            prefs.toMutablePreferences().apply { this[WidgetStateKeys.CONFIG] = encoded }
        }
        refresh(app, force = true)
    }

    private suspend fun pass(context: Context, force: Boolean) {
        val manager = GlanceAppWidgetManager(context)
        // Android knows the currently bound receivers even after an APK upgrade. Glance's
        // persisted widget-class mapping can still contain only the old providers.
        val system = AppWidgetManager.getInstance(context)
        fun instances(receiver: Class<out BirdSocksWidgetReceiver>): List<GlanceId> =
            resolveWidgetIds(system.getAppWidgetIds(ComponentName(context, receiver)), manager::getGlanceIdBy)

        val serviceIds = instances(ServiceToggleWidgetReceiver::class.java)
        val exitIds = instances(ExitNodeWidgetReceiver::class.java)
        val proxyIds = instances(ProxyInfoWidgetReceiver::class.java)
        val pulseIds = instances(MeshPulseWidgetReceiver::class.java)
        val accountIds = instances(AccountSwitcherWidgetReceiver::class.java)
        val pinnedIds = instances(PinnedPeersWidgetReceiver::class.java)
        val bound = listOf(serviceIds, exitIds, proxyIds, pulseIds, accountIds, pinnedIds)
        painted.keys.retainAll(bound.flatten().mapTo(mutableSetOf(), manager::getAppWidgetId))
        if (bound.all { it.isEmpty() }) return

        val res = wrapContextWithLocale(context)
        val locale = res.resources.configuration.locales[0].toLanguageTag()
        val scalePct = GlobalSettings.getWidgetScale(context)
        val daemon = NetbirdState.daemon.value
        val status = NetbirdState.status.value?.takeIf { daemon == NetbirdState.Daemon.Running }
        val state = status?.state?.name
        val running = daemon == NetbirdState.Daemon.Running

        val account = status?.fullStatus?.localPeerState?.pubKey.orEmpty()
        val snapshot = RouteState.snapshot.value.forOwner(account, NetbirdState.profile.value)
        val networks = snapshot.routes.orEmpty().takeIf { state == "Connected" }.orEmpty()
        val rows = exitRows(networks, status?.fullStatus?.peers.orEmpty())
        val selected = rows.firstOrNull { it.selected }
        val exit = networks.firstOrNull { it.isExitNode && it.selected }
        val exitLabel = if (exit != null && (serviceIds.isNotEmpty() || exitIds.isNotEmpty())) {
            val path = EgressProbe().localRoute().view(exit, status?.fullStatus?.eligibleExitPeers().orEmpty()).path
            if (path == ExitPath.ACTIVE) res.getString(R.string.widget_exit_format, exit.id)
            else res.getString(path.warningText())
        } else ""

        if (serviceIds.isNotEmpty()) {
            val widgetStatus = widgetStatus(daemon, state, NetbirdState.network.value)
            val on = daemon == NetbirdState.Daemon.Starting || daemon == NetbirdState.Daemon.Running
            val local = status?.fullStatus?.localPeerState
            val profile = NetbirdState.profile.value?.takeIf { it != "default" }.orEmpty()
            val model = ServiceWidgetModel(
                on = on,
                status = widgetStatus,
                statusText = res.getString(statusRes(widgetStatus, TunVpnService.running.value, context)),
                shortStatus = when (widgetStatus) {
                    WidgetStatus.CONNECTED -> res.getString(R.string.nb_on)
                    WidgetStatus.STOPPED -> res.getString(R.string.nb_off)
                    WidgetStatus.NEEDS_LOGIN -> res.getString(R.string.nb_events_cat_auth)
                    WidgetStatus.OFFLINE -> res.getString(R.string.nb_status_offline)
                    WidgetStatus.IDLE -> "—"
                    else -> "•••"
                },
                name = local?.fqdn?.substringBefore('.')?.takeIf { it.isNotEmpty() } ?: profile,
                exitLabel = exitLabel,
                address = if (widgetStatus == WidgetStatus.CONNECTED) local?.address.orEmpty() else "",
                toggleLabel = res.getString(if (on) R.string.main_status_action_stop else R.string.main_status_action_start),
                refreshLabel = res.getString(R.string.widget_refresh),
                copyLabel = res.getString(R.string.widget_copy_ip),
                locale = locale,
                scalePct = scalePct,
            )
            val encoded = encodeModel(model)
            val widget = ServiceToggleWidget()
            serviceIds.forEach { publish(context, manager, widget, it, encoded, force) }
        }

        if (exitIds.isNotEmpty()) {
            val model = ExitWidgetModel(
                account = account,
                title = res.getString(R.string.nb_exit_node),
                subtitle = if (snapshot.failed) res.getString(R.string.route_load_failed) else exitLabel.ifEmpty { res.getString(R.string.widget_exit_inactive) },
                active = selected != null,
                running = running,
                directLabel = res.getString(R.string.exit_route_none),
                emptyText = res.getString(when {
                    !running -> R.string.widget_exit_stopped
                    state != "Connected" -> R.string.route_disconnected
                    snapshot.failed -> R.string.route_load_failed
                    else -> R.string.widget_exit_none
                }),
                refreshLabel = res.getString(R.string.widget_refresh),
                offlineLabel = res.getString(R.string.widget_offline),
                rows = rows,
                locale = locale,
                scalePct = scalePct,
            )
            val encoded = encodeModel(model)
            val widget = ExitNodeWidget()
            exitIds.forEach { publish(context, manager, widget, it, encoded, force) }
        }

        if (proxyIds.isNotEmpty()) {
            val widgetStatus = widgetStatus(daemon, state, NetbirdState.network.value)
            val on = daemon == NetbirdState.Daemon.Starting || daemon == NetbirdState.Daemon.Running
            val statusText = res.getString(statusRes(widgetStatus, TunVpnService.running.value, context))
            val listenAddress = widgetListenAddress(context)
            val lanIp = if (GlobalSettings.isSocksLanShared(context)) NetAddr.lanIpv4() else null
            val widget = ProxyInfoWidget()
            proxyIds.forEach { id ->
                val rawConfig = runCatching { getAppWidgetState(context, WidgetStateDef, id)[WidgetStateKeys.CONFIG] }.getOrNull()
                val config = decodeProxyConfig(rawConfig)
                val (ip, port) = resolveProxyInfo(listenAddress, config.mode, lanIp)
                val available = ip.isNotEmpty() && port.isNotEmpty()
                val model = ProxyWidgetModel(
                    on = on,
                    status = widgetStatus,
                    statusText = statusText,
                    mode = config.mode,
                    showPower = config.showPower,
                    title = res.getString(R.string.widget_proxy_title),
                    modeLabel = res.getString(
                        if (config.mode == ProxyWidgetMode.LAN) R.string.widget_proxy_mode_lan
                        else R.string.widget_proxy_mode_local
                    ),
                    ip = ip,
                    port = port,
                    address = if (available) "${copyUriHost(ip)}:$port" else "",
                    available = available,
                    unavailableText = res.getString(
                        if (listenAddress.isEmpty()) R.string.settings_note_restart else R.string.widget_proxy_lan_unavailable
                    ),
                    copyIpLabel = res.getString(R.string.widget_proxy_copy_ip),
                    copyPortLabel = res.getString(R.string.widget_proxy_copy_port),
                    copyAllLabel = res.getString(R.string.widget_proxy_copy_all),
                    copyIpDesc = res.getString(R.string.widget_proxy_copy_ip_desc),
                    copyPortDesc = res.getString(R.string.widget_proxy_copy_port_desc),
                    copyAllDesc = res.getString(R.string.widget_proxy_copy_all_desc),
                    copySagerDesc = res.getString(R.string.widget_proxy_copy_sager_desc),
                    qrDesc = res.getString(R.string.widget_proxy_qr_desc),
                    sagerLabel = res.getString(R.string.widget_proxy_sager_label),
                    refreshLabel = res.getString(R.string.widget_refresh),
                    toggleLabel = res.getString(if (on) R.string.main_status_action_stop else R.string.main_status_action_start),
                    locale = locale,
                    scalePct = scalePct,
                )
                publish(context, manager, widget, id, encodeModel(model), force)
            }
        }

        if (pulseIds.isNotEmpty()) {
            val widgetStatus = widgetStatus(daemon, state, NetbirdState.network.value)
            val on = daemon == NetbirdState.Daemon.Starting || daemon == NetbirdState.Daemon.Running
            val full = status?.fullStatus
            val stats = computeMeshPulse(full)
            val local = full?.localPeerState
            val model = MeshPulseWidgetModel(
                on = on,
                status = widgetStatus,
                statusText = if (running) res.getString(statusRes(widgetStatus, TunVpnService.running.value, context))
                else res.getString(R.string.widget_pulse_offline),
                title = res.getString(R.string.widget_pulse_title),
                onlinePeers = stats.onlinePeers,
                totalPeers = stats.totalPeers,
                directPeers = stats.directPeers,
                relayedPeers = stats.relayedPeers,
                mgmtConnected = stats.mgmtConnected,
                signalConnected = stats.signalConnected,
                address = if (widgetStatus == WidgetStatus.CONNECTED) local?.address.orEmpty() else "",
                peersText = res.getString(R.string.widget_pulse_counts, stats.onlinePeers, stats.totalPeers),
                detailText = res.getString(R.string.widget_pulse_direct_relay, stats.directPeers, stats.relayedPeers),
                detailShortText = res.getString(R.string.widget_pulse_direct_relay_short, stats.directPeers, stats.relayedPeers),
                mgmtLabel = res.getString(R.string.widget_pulse_mgmt),
                signalLabel = res.getString(R.string.widget_pulse_signal),
                copyLabel = res.getString(R.string.widget_copy_ip),
                refreshLabel = res.getString(R.string.widget_refresh),
                locale = locale,
                scalePct = scalePct,
            )
            val encoded = encodeModel(model)
            val widget = MeshPulseWidget()
            pulseIds.forEach { publish(context, manager, widget, it, encoded, force) }
        }

        if (accountIds.isNotEmpty()) {
            if (running && (force || cachedProfiles.isEmpty())) {
                runCatching { Netbird.profiles() }.onSuccess {
                    cachedProfiles = it
                    saveCachedProfiles(context, it)
                }
            }
            if (cachedProfiles.isEmpty()) {
                cachedProfiles = loadCachedProfiles(context)
            }
            val widgetStatus = widgetStatus(daemon, state, NetbirdState.network.value)
            val activeName = NetbirdState.profile.value
            val rows = accountRows(cachedProfiles, activeName)
            val model = AccountSwitcherWidgetModel(
                status = widgetStatus,
                canSwitch = daemon == NetbirdState.Daemon.Stopped,
                title = res.getString(R.string.widget_accounts_title),
                emptyText = res.getString(R.string.widget_accounts_empty),
                runningHint = res.getString(R.string.widget_accounts_running_hint),
                refreshLabel = res.getString(R.string.widget_refresh),
                rows = rows,
                locale = locale,
                scalePct = scalePct,
            )
            val encoded = encodeModel(model)
            val widget = AccountSwitcherWidget()
            accountIds.forEach { publish(context, manager, widget, it, encoded, force) }
        }

        if (pinnedIds.isNotEmpty()) {
            val allPeers = status?.fullStatus?.peers.orEmpty()
            val widget = PinnedPeersWidget()
            pinnedIds.forEach { id ->
                val rawConfig = runCatching { getAppWidgetState(context, WidgetStateDef, id)[WidgetStateKeys.CONFIG] }.getOrNull()
                val config = decodePinnedPeersConfig(rawConfig)
                val peerRows = if (running) pinnedPeerRows(allPeers, config.pinnedIds) else emptyList()
                val model = PinnedPeersWidgetModel(
                    running = running,
                    title = res.getString(R.string.widget_pinned_peers_title),
                    emptyText = res.getString(
                        if (!running) R.string.widget_pinned_peers_stopped
                        else R.string.widget_pinned_peers_empty
                    ),
                    relayedLabel = res.getString(R.string.widget_pinned_peers_relayed),
                    copyLabel = res.getString(R.string.widget_copy_ip),
                    refreshLabel = res.getString(R.string.widget_refresh),
                    rows = peerRows,
                    locale = locale,
                    scalePct = scalePct,
                )
                publish(context, manager, widget, id, encodeModel(model), force)
            }
        }
    }

    /**
     * Compare-and-set: writes [encoded] and repaints only when the instance shows something
     * else — or when [force]d, or when this process has not painted it yet.
     */
    private suspend fun publish(
        context: Context,
        manager: GlanceAppWidgetManager,
        widget: GlanceAppWidget,
        id: GlanceId,
        encoded: String,
        force: Boolean,
    ) {
        val key = manager.getAppWidgetId(id)
        val shown = painted[key]
        if (!force && shown == encoded) return
        try {
            var repaint = force || shown == null
            updateAppWidgetState(context, WidgetStateDef, id) { prefs: Preferences ->
                // Handing back the same preferences writes nothing.
                if (prefs[WidgetStateKeys.MODEL] == encoded) prefs
                else {
                    repaint = true
                    prefs.toMutablePreferences().apply { this[WidgetStateKeys.MODEL] = encoded }
                }
            }
            if (repaint) widget.update(context, id)
            painted[key] = encoded
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // A removal during delivery must not prevent the remaining receivers from updating.
            painted.remove(key)
            if (AppWidgetManager.getInstance(context).getAppWidgetInfo(key) != null) {
                Log.w(TAG, "Widget update failed for ${widget.javaClass.simpleName}", e)
            }
        }
    }

    private fun statusRes(status: WidgetStatus, vpn: Boolean, context: Context): Int = when (status) {
        WidgetStatus.IDLE -> R.string.nb_status_idle
        WidgetStatus.OFFLINE -> R.string.nb_status_offline
        WidgetStatus.STOPPED -> R.string.main_status_state_off
        WidgetStatus.STARTING -> R.string.main_status_starting
        WidgetStatus.STOPPING -> R.string.nb_status_stopping
        WidgetStatus.CONNECTING -> R.string.main_status_connecting
        WidgetStatus.NEEDS_LOGIN -> R.string.main_status_needs_login
        WidgetStatus.CONNECTED -> when {
            !vpn -> R.string.main_status_active
            io.github.bropines.birdsocks.core.GlobalSettings.isTunRoot(context) -> R.string.nb_tun_tile_active_root
            else -> R.string.nb_tun_tile_active
        }
    }
}
