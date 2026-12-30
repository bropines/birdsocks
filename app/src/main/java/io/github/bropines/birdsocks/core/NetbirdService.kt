package io.github.bropines.birdsocks.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import appctr.Appctr
import appctr.DaemonListener
import appctr.StartOptions
import appctr.Subscription
import io.github.bropines.birdsocks.R
import io.github.bropines.birdsocks.models.NbConnState
import io.github.bropines.birdsocks.models.NbEvent
import io.github.bropines.birdsocks.models.NbStatus
import io.github.bropines.birdsocks.ui.DiagnosticsActivity
import io.github.bropines.birdsocks.ui.ExposeActivity
import io.github.bropines.birdsocks.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The foreground service that keeps the NetBird daemon alive: it starts
 * libnetbird.so (appctr/core.go), follows its status stream into
 * [NetbirdState], keeps the notification current, and tells the daemon which
 * DNS servers the network has. The daemon connects by itself once it has a
 * profile it is logged into; signing in is [LoginFlow]'s.
 */
class NetbirdService : Service() {
    companion object {
        private val serial = java.util.concurrent.Executors.newSingleThreadExecutor()
        private const val TAG = "NetbirdService"
        const val ACTION_START = "START_ACTION"
        const val ACTION_STOP = "STOP_ACTION"
        const val ACTION_RESTART = "RESTART_ACTION"
        const val ACTION_EXPOSE_STOP = "EXPOSE_STOP_ACTION"
        private const val EVENTS_CHANNEL_ID = "events"
        private const val EXPOSE_CHANNEL_ID = "expose"
        private const val EXPOSE_NOTIF_ID = 3
        private const val NOTIF_ID = 1
        private const val CHANNEL_ID = "status"
        private const val SESSION_CHANNEL_ID = "session"
        private const val SESSION_NOTIF_ID = 2

        fun start(context: Context) {
            GlobalSettings.setWasRunning(context, true)
            NetbirdState.errorFlow.value = null
            if (NetbirdState.daemonFlow.value == NetbirdState.Daemon.Stopped) {
                NetbirdState.daemonFlow.value = NetbirdState.Daemon.Starting
            }
            try {
                ContextCompat.startForegroundService(context, Intent(context, NetbirdService::class.java).setAction(ACTION_START))
            } catch (e: Exception) {
                // Refused (Android 12+ from the background): nothing is starting, so say so,
                // or the screens and the tile wait on a start that never comes.
                if (NetbirdState.daemonFlow.value == NetbirdState.Daemon.Starting) {
                    NetbirdState.daemonFlow.value = NetbirdState.Daemon.Stopped
                }
                GlobalSettings.setWasRunning(context, false)
                throw e
            }
        }

        fun stop(context: Context) {
            GlobalSettings.setWasRunning(context, false)
            if (NetbirdState.daemonFlow.value == NetbirdState.Daemon.Stopped) return
            context.startService(Intent(context, NetbirdService::class.java).setAction(ACTION_STOP))
        }

        /**
         * Restarts the daemon inside the running service, for settings it reads at
         * start. A stop and a start from outside raced: the new daemon could start
         * in the service instance that was being destroyed, and its onDestroy killed it.
         */
        fun restart(context: Context) {
            if (NetbirdState.daemonFlow.value == NetbirdState.Daemon.Stopped) return start(context)
            ContextCompat.startForegroundService(context, Intent(context, NetbirdService::class.java).setAction(ACTION_RESTART))
        }

        /** Starts the service unless it runs, and waits up to 20 s for the daemon to answer. */
        suspend fun awaitRunning(context: Context): Boolean {
            if (NetbirdState.isRunning) return true
            if (NetbirdState.daemonFlow.value != NetbirdState.Daemon.Starting) start(context)
            return withTimeoutOrNull(20_000) {
                NetbirdState.daemon.first { it == NetbirdState.Daemon.Running || it == NetbirdState.Daemon.Stopped }
            } == NetbirdState.Daemon.Running
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val commands = ServiceCommands(serial) { main.post(it) }
    @Volatile private var session = 0L
    private var statusSub: Subscription? = null
    private var eventsSub: Subscription? = null
    private lateinit var connectivity: ConnectivityManager
    @Volatile private var stopping = false
    private var shownText: String? = null

    /** The default network last seen; a different one is a switch the daemon must hear about. */
    @Volatile private var defaultNetwork: Network? = null
    @Volatile private var defaultGateway: String? = null
    @Volatile private var connectedSinceMs: Long = 0L
    @Volatile private var lastNotifState: NbConnState? = null
    private var lostJob: Job? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> {
                    if (GlobalSettings.getSleepMode(this@NetbirdService) != GlobalSettings.SLEEP_ALWAYS) {
                        SleepMode.nudgeDaemon()
                    }
                }
                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> {
                    val pm = getSystemService(PowerManager::class.java)
                    if (pm != null && !pm.isDeviceIdleMode) {
                        SleepMode.nudgeDaemon()
                    }
                }
            }
        }
    }

    private fun extractGateway(lp: LinkProperties): String? =
        lp.routes.firstOrNull { it.isDefaultRoute && it.gateway?.isAnyLocalAddress == false }?.gateway?.hostAddress

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
            // Our VPN's resolver (198.18.0.2) answers inside the tunnel, which
            // the daemon is kept out of: the network beneath has the ones it can use.
            val effective = if (isOwnVpn(network)) networkUnder(network)?.let { connectivity.getLinkProperties(it) } else lp
            effective?.let { props ->
                NetbirdState.interfaceName.value = props.interfaceName
                writeDnsServers(props)
                val gw = extractGateway(props)
                val prevGw = defaultGateway
                if (gw != null && prevGw != null && gw != prevGw) {
                    Appctr.logAndroid("INFO", "CORE", "Default gateway changed: telling the daemon")
                    Appctr.networkChanged()
                }
                defaultGateway = gw
            }
        }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            ExitNodeGuard.refresh()
            // Under our VPN a Wi-Fi ↔ mobile switch shows only as the VPN's
            // underlying network changing.
            if (isOwnVpn(network)) networkUnder(network)?.takeIf { it != defaultNetwork }?.let(::onDefaultNetwork)
        }
        override fun onAvailable(network: Network) {
            // Android may name this app's own VPN its default network (HyperOS
            // does), though the app is excluded from it: the network beneath
            // is the one the daemon runs on, and the VPN coming up is no switch.
            onDefaultNetwork(if (isOwnVpn(network)) networkUnder(network) ?: return else network)
        }
        override fun onLost(network: Network) {
            if (network != defaultNetwork) return
            defaultNetwork = null
            NetbirdState.interfaceName.value = null
            ExitNodeGuard.refresh()
            // A switch reports the old network lost just before the new one
            // arrives; only a loss that stays is "no network".
            lostJob?.cancel()
            lostJob = scope.launch {
                kotlinx.coroutines.delay(2000)
                if (defaultNetwork == null) {
                    networkWasLost = true
                    NetbirdState.networkFlow.value = false
                    shownText = null
                    NetbirdState.statusFlow.value?.let(::updateNotification)
                    Appctr.logAndroid("INFO", "CORE", "No network: telling the daemon")
                    Appctr.networkLost()
                }
            }
        }
    }

    private fun onDefaultNetwork(network: Network) {
        val properties = connectivity.getLinkProperties(network)
        NetbirdState.interfaceName.value = properties?.interfaceName
        properties?.let(::writeDnsServers)
        lostJob?.cancel()
        val previous = defaultNetwork
        defaultNetwork = network
        ExitNodeGuard.refresh()
        // NetBird's netstack mode watches no network: without this a
        // Wi-Fi ↔ mobile switch is noticed only when the old sockets time
        // out. The first network after registering is no switch.
        NetbirdState.networkFlow.value = true
        if (previous != null && previous != network) {
            Appctr.logAndroid("INFO", "CORE", "Default network changed: telling the daemon")
            Appctr.networkChanged()
        } else if (previous == null && networkWasLost) {
            networkWasLost = false
            Appctr.logAndroid("INFO", "CORE", "A network is back: telling the daemon")
            Appctr.networkChanged()
        }
    }

    /** Whether [network] is this app's own VPN (VPN mode), not another app's. */
    private fun isOwnVpn(network: Network): Boolean {
        val caps = connectivity.getNetworkCapabilities(network) ?: return false
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return false
        // The owner is told only to the owner itself (Android 11+); before
        // that, one VPN runs at a time, and ours is the one when it is up.
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) caps.ownerUid == android.os.Process.myUid() else TunVpnService.running.value
    }

    /**
     * The network under our VPN: the validated non-VPN network with internet,
     * Wi-Fi first, as Android itself would pick (a VPN's underlying networks
     * are system API).
     */
    @Suppress("UNUSED_PARAMETER")
    private fun networkUnder(vpn: Network): Network? {
        @Suppress("DEPRECATION")
        val candidates = connectivity.allNetworks.mapNotNull { n -> connectivity.getNetworkCapabilities(n)?.let { n to it } }
            .filter { (_, c) -> !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
        return (candidates.firstOrNull { it.second.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } ?: candidates.firstOrNull())?.first
    }
    @Volatile private var networkWasLost = false

    override fun onBind(intent: Intent?): IBinder? = null

    // A restart is required after editing the login. Never retain a copy of the password.
    private val proxySettingsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "socks_user" || key == "socks_pass") {
            NetbirdState.socksCredentialsChangedFlow.value = true
        }
    }

    override fun onCreate() {
        super.onCreate()
        getSharedPreferences("global_settings", MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(proxySettingsListener)
        connectivity = getSystemService(ConnectivityManager::class.java)
        // The default network as this app sees it: possibly another app's VPN,
        // whose DNS is what the device uses then, and so the daemon too. Its
        // own VPN the callback looks through (isOwnVpn): the app is kept out
        // of it (TunVpnService), yet Android may still report it as the default.
        runCatching { connectivity.registerDefaultNetworkCallback(networkCallback) }
            .onFailure { Log.w(TAG, "no default network callback: ${it.message}") }
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
            }
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.onFailure { Log.w(TAG, "screen receiver: ${it.message}") }
        EventLog.init(this)
        scope.launch { NetworkHistory.watch() }
        scope.launch { ExposeFlow.state.collect(::showExpose) }
        scope.launch {
            ExitNodeGuard.watch(this@NetbirdService) { needSsid ->
                val caps = defaultNetwork?.let { connectivity.getNetworkCapabilities(it) }
                NetworkProfiles.link(this@NetbirdService, caps, needSsid)
            }
        }
        // The admin panel opens with NetBird stopped on the account active last.
        scope.launch {
            NetbirdState.accountChanges.collect { profile ->
                if (profile != null) runCatching {
                    io.github.bropines.birdsocks.admin.AdminSession.remember(this@NetbirdService)
                }
            }
        }
        // "· VPN" in the notification follows the tunnel.
        scope.launch {
            TunVpnService.running.collect {
                shownText = null
                NetbirdState.statusFlow.value?.let(::updateNotification)
            }
        }
    }

    /** The newest start; stopping for an older one must not end a service asked to run since. */
    @Volatile private var lastStartId = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // Foreground first: Android kills a foreground-service start that has
        // not called startForeground within a few seconds, whatever it does next.
        goForeground(getString(R.string.nb_notif_starting))
        val action = intent?.action ?: if (GlobalSettings.wasRunning(this)) ACTION_START else ACTION_STOP
        if (action == ACTION_EXPOSE_STOP) {
            ExposeFlow.stop()
            return START_STICKY
        }
        // Invalidate queued starts, but always drain a requested shutdown.
        if (action == ACTION_STOP || action == ACTION_RESTART) {
            commands.invalidate()
            stopping = true
            NetbirdState.daemonFlow.value = NetbirdState.Daemon.Stopping
        }
        val ticket = commands.generation
        when (action) {
            ACTION_STOP -> commands.shutdown { stopDaemon(ticket, startId) }
            ACTION_RESTART -> commands.submit(ticket) { restartDaemon(ticket, startId) }
            else -> commands.submit(ticket) { startDaemon(ticket, startId) }
        }
        return START_STICKY
    }

    /** All process transitions run on serial, shared by successive Service instances. */
    private fun startDaemon(ticket: Int, startId: Int) {
        if (!commands.current(ticket)) return
        stopping = false
        ServiceWatchdog.clearRevivalNotice(this)
        ServiceWatchdog.schedule(this)
        SleepMode.apply(this)
        if (Appctr.isRunning()) return
        val run = ++session
        Appctr.setDaemonListener(object : DaemonListener {
            override fun onExit(err: String) {
                commands.submit(ticket) {
                    if (run == session && !stopping) onDaemonExit(err, ticket)
                }
            }
        })
        NetbirdState.daemonFlow.value = NetbirdState.Daemon.Starting
        try {
            connectivity.activeNetwork?.let { if (isOwnVpn(it)) networkUnder(it) else it }?.let { connectivity.getLinkProperties(it) }?.let(::writeDnsServers)
            NetbirdState.socksCredentialsChangedFlow.value = false
            val options = startOptions()
            Appctr.start(options)
            Appctr.waitReady(15_000)
            if (!commands.current(ticket)) return
            val profile = runCatching { kotlinx.coroutines.runBlocking { Netbird.activeProfile() } }.getOrNull()
            if (!commands.current(ticket)) return
            NetbirdState.profileFlow.value = profile
            NetbirdState.startupFlow.value = with(options) {
                Exposure.Startup(
                    socksAddress = "$socksHost:$socksPort",
                    socksAuth = socksUser.isNotEmpty() && socksPass.isNotEmpty(),
                    inbound = inboundAccess,
                    dnsAddress = dnsProxy,
                    upstream = dnsUpstream,
                    noFallback = dnsNoFallback,
                    keepOrder = dnsKeepOrder,
                )
            }
            NetbirdState.daemonFlow.value = NetbirdState.Daemon.Running
            followStatus()
            followEvents()
            TunVpnService.start(this)
        } catch (e: Exception) {
            stopping = true
            runCatching { Appctr.stop() }
            if (!commands.current(ticket)) return
            Log.e(TAG, "start failed", e)
            Appctr.logAndroid("ERROR", "CORE", "NetBird did not start: ${e.message}")
            NetbirdState.errorFlow.value = getString(R.string.nb_error_start, e.message ?: e.toString())
            finish(ticket, startId)
        }
    }

    private fun startOptions() = StartOptions().apply {
        nativeLibDir = applicationInfo.nativeLibraryDir
        dataDir = filesDir.absolutePath
        socksHost = if (GlobalSettings.isSocksLanShared(this@NetbirdService)) "0.0.0.0" else GlobalSettings.getSocksHost(this@NetbirdService)
        socksPort = GlobalSettings.getSocksPort(this@NetbirdService).toLong()
        socksUser = GlobalSettings.getSocksUser(this@NetbirdService)
        socksPass = GlobalSettings.getSocksPass(this@NetbirdService)
        logLevel = GlobalSettings.getLogLevel(this@NetbirdService)
        dnsProxy = if (GlobalSettings.isDnsProxyEnabled(this@NetbirdService)) GlobalSettings.getDnsProxyAddress(this@NetbirdService) else ""
        dnsUpstream = GlobalSettings.getDnsUpstream(this@NetbirdService)
        dnsNoFallback = GlobalSettings.isDnsNoFallback(this@NetbirdService)
        dnsKeepOrder = GlobalSettings.isDnsKeepOrder(this@NetbirdService)
        tunDNS = TunRoutes.DNS_IP + "," + TunRoutes.DNS_IP6
        relayQUIC = GlobalSettings.isRelayQuic(this@NetbirdService)
        controlProxy = controlProxyUrl()
        lazyConn = GlobalSettings.getLazyConn(this@NetbirdService)
        inboundAccess = GlobalSettings.isInboundAccess(this@NetbirdService)
        hostname = GlobalSettings.getDeviceName(this@NetbirdService)
        androidVersion = Build.VERSION.RELEASE
        model = Build.MODEL
        manufacturer = Build.MANUFACTURER
        androidSdk = Build.VERSION.SDK_INT.toLong()
        env = buildString {
            if (GlobalSettings.isForceRelay(this@NetbirdService)) appendLine("NB_FORCE_RELAY=true")
            appendLine(GlobalSettings.getExtraEnv(this@NetbirdService))
            appendLine(ProxyRules.environment(this@NetbirdService))
            appendLine("NB_BIRDSOCKS_KILL_SWITCH=${GlobalSettings.isExitKillSwitchEnabled(this@NetbirdService)}")
        }
    }

    /** The flags and IPv4 switch ByeDPI runs with, to restart it when they change. */
    private var byeDpiArgs: Pair<String, Boolean>? = null

    /**
     * The control plane's proxy for this start: the user's own, or ByeDPI's
     * loopback listener, started (or restarted with new flags) here; ByeDPI
     * stops when it is not the chosen way.
     */
    private fun controlProxyUrl(): String {
        if (GlobalSettings.getControlMode(this) != GlobalSettings.CONTROL_BYEDPI) {
            ByeDpiProxy.stop()
            byeDpiArgs = null
            return GlobalSettings.getControlProxyUrl(this).also {
                check(it.isNotBlank() || GlobalSettings.getControlMode(this) != GlobalSettings.CONTROL_PROXY) {
                    "Missing control proxy address"
                }
            }
        }
        val args = GlobalSettings.getByeDpiFlags(this) to GlobalSettings.isByeDpiIpv4Only(this)
        if (args != byeDpiArgs) ByeDpiProxy.stop()
        byeDpiArgs = args
        val address = ByeDpiProxy.activeAddress ?: ByeDpiProxy.start(this, args.first, args.second)
            ?: error("ByeDPI listener unavailable")
        return "socks5h://${address.first}:${address.second}"
    }

    /** Mirrors the daemon's status stream into NetbirdState and the notification. */
    private fun followStatus() {
        val run = session
        val ticket = commands.generation
        statusSub?.cancel()
        statusSub = Netbird.subscribe(
            "SubscribeStatus", """{"getFullPeerStatus":true}""",
            onMessage = { json ->
                if (session != run || stopping) return@subscribe
                val status = runCatching { AppJson.decodeFromString<NbStatus>(json) }.getOrNull() ?: return@subscribe
                // The active profile can change under the app (a CLI, a switch
                // that half failed): re-read it whenever the connection state moves.
                if (status.status != NetbirdState.statusFlow.value?.status) {
                    scope.launch { runCatching { Netbird.activeProfile() }.onSuccess { if (session == run && !stopping) NetbirdState.profileFlow.value = it } }
                }
                val previous = NetbirdState.statusFlow.value
                NetbirdState.statusFlow.value = status
                notifyEvents(EventLog.add(status.fullStatus.events))
                updateNotification(status)
                watchSession(previous, status)
            },
            onEnd = { err ->
                if (err.isNotEmpty() && !stopping && Appctr.isRunning()) {
                    // The stream broke but the daemon lives: open it again.
                    scope.launch {
                        kotlinx.coroutines.delay(1000)
                        commands.submit(ticket) { if (session == run && !stopping) followStatus() }
                    }
                }
            }
        )
    }

    /** NetBird's events as they happen; the status only carries the recent ones. */
    private fun followEvents() {
        val run = session
        val ticket = commands.generation
        eventsSub?.cancel()
        eventsSub = Netbird.subscribe(
            "SubscribeEvents", "{}",
            onMessage = { json ->
                if (session != run || stopping) return@subscribe
                runCatching { AppJson.decodeFromString<NbEvent>(json) }.getOrNull()?.let { notifyEvents(EventLog.add(listOf(it))) }
            },
            onEnd = { err ->
                if (err.isNotEmpty() && !stopping && Appctr.isRunning()) {
                    scope.launch {
                        kotlinx.coroutines.delay(1000)
                        commands.submit(ticket) { if (session == run && !stopping) followEvents() }
                    }
                }
            }
        )
    }

    /** Notification channels exist from Android 8; before that a notification needs none. */
    private fun ensureChannel(id: String, name: String, importance: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(id, name, importance))
        }
    }

    /** Warnings and worse that just happened become notifications; old ones replayed after a restart do not. */
    private fun notifyEvents(fresh: List<NbEvent>) {
        if (fresh.isEmpty() || !GlobalSettings.isEventNotifications(this)) return
        val now = System.currentTimeMillis()
        val nm = getSystemService(NotificationManager::class.java)
        ensureChannel(EVENTS_CHANNEL_ID, getString(R.string.nb_events_channel), NotificationManager.IMPORTANCE_DEFAULT)
        for (e in fresh) {
            if (e.severity !in setOf("WARNING", "ERROR", "CRITICAL")) continue
            // A switch between redundant routing peers is NetBird balancing latency, not trouble:
            // it stays in Events, without a notification each time.
            if (e.message == "Routing peer changed") continue
            val at = io.github.bropines.birdsocks.ui.parseRfc3339Millis(e.timestamp) ?: continue
            if (now - at > 2 * 60_000) continue
            val open = PendingIntent.getActivity(this, 4, DiagnosticsActivity.intent(this, DiagnosticsActivity.PAGE_EVENTS), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(this, EVENTS_CHANNEL_ID)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(e.userMessage.ifEmpty { e.message })
                .setStyle(NotificationCompat.BigTextStyle().bigText(e.userMessage.ifEmpty { e.message }))
                .setSmallIcon(R.drawable.ic_qs_tile)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            nm.notify(1000 + (e.id.hashCode() and 0xfff), n)
        }
    }

    /** The published port's own notification: its address, and a way to take it down. */
    private fun showExpose(state: ExposeFlow.State) {
        val nm = getSystemService(NotificationManager::class.java)
        if (state !is ExposeFlow.State.Live) {
            nm.cancel(EXPOSE_NOTIF_ID)
            return
        }
        ensureChannel(EXPOSE_CHANNEL_ID, getString(R.string.nb_expose_channel), NotificationManager.IMPORTANCE_LOW)
        val open = PendingIntent.getActivity(this, 5, Intent(this, ExposeActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 6, Intent(this, NetbirdService::class.java).setAction(ACTION_EXPOSE_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, EXPOSE_CHANNEL_ID)
            .setContentTitle(getString(R.string.nb_expose_live_title, state.port))
            .setContentText(state.ready.serviceUrl)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.nb_expose_stop), stop)
            .build()
        nm.notify(EXPOSE_NOTIF_ID, n)
    }

    private fun drainDaemon() {
        session++
        TunVpnService.stop()
        statusSub?.cancel()
        statusSub = null
        eventsSub?.cancel()
        eventsSub = null
        ExposeFlow.stop()
        runCatching { Appctr.stop() }
        NetbirdState.startupFlow.value = null
        NetbirdState.statusFlow.value = null
    }

    private fun restartDaemon(ticket: Int, startId: Int) {
        drainDaemon()
        startDaemon(ticket, startId)
    }

    private fun stopDaemon(ticket: Int, startId: Int) {
        ServiceWatchdog.cancel(this)
        SleepMode.releaseAll(this)
        ExitNodeGuard.clearAlert(this)
        connectedSinceMs = 0L
        lastNotifState = null
        drainDaemon()
        ByeDpiProxy.stop()
        byeDpiArgs = null
        finish(ticket, startId)
    }

    /** When the daemon died on its own lately; three deaths in five minutes and it stays down. */
    private val crashTimes = ArrayDeque<Long>()

    private fun onDaemonExit(err: String, ticket: Int) {
        if (stopping) return
        NetbirdState.startupFlow.value = null
        // Not asked for: a crash, or the system killing the process.
        Appctr.logAndroid("ERROR", "CORE", "The NetBird daemon exited: ${err.ifEmpty { "no error" }}")
        // Its SOCKS port is gone: the VPN goes until the daemon is back, so
        // the device falls back to the network's DNS instead of a black hole.
        TunVpnService.stop()
        val now = System.currentTimeMillis()
        crashTimes.addLast(now)
        while (crashTimes.isNotEmpty() && now - crashTimes.first() > 5 * 60_000) crashTimes.removeFirst()
        statusSub?.cancel()
        statusSub = null
        NetbirdState.statusFlow.value = null
        if (crashTimes.size <= 3 && GlobalSettings.wasRunning(this)) {
            // It keeps its profile and keys on disk: a new process logs back in by itself.
            Appctr.logAndroid("WARN", "CORE", "Restarting the daemon (${crashTimes.size}/3 in 5 min)")
            NetbirdState.daemonFlow.value = NetbirdState.Daemon.Starting
            scope.launch {
                kotlinx.coroutines.delay(2000)
                commands.submit(ticket) { if (!stopping) startDaemon(ticket, lastStartId) }
            }
            return
        }
        NetbirdState.errorFlow.value = getString(R.string.nb_error_exit, err.ifEmpty { "exit 0" })
        finish(ticket, lastStartId)
    }

    private fun finish(ticket: Int, startId: Int) {
        NetbirdState.startupFlow.value = null
        statusSub?.cancel()
        statusSub = null
        NetbirdState.statusFlow.value = null
        NetbirdState.daemonFlow.value = NetbirdState.Daemon.Stopped
        // Only if no start came in since: then onDestroy, which kills the
        // daemon, cannot run under a daemon that start just launched.
        commands.post(ticket) {
            if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    override fun onDestroy() {
        getSharedPreferences("global_settings", MODE_PRIVATE)
            .unregisterOnSharedPreferenceChangeListener(proxySettingsListener)
        NetbirdState.socksCredentialsChangedFlow.value = false
        NetbirdState.startupFlow.value = null
        NetbirdState.interfaceName.value = null
        TunVpnService.stop(waitMs = 0)
        SleepMode.releaseAll(this)
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
        commands.invalidate()
        stopping = true
        // Off the main thread: Stop waits for the daemon to exit (up to 10 s),
        // and a start queued behind it must reach startForeground in time —
        // Android kills the app otherwise (ForegroundServiceDidNotStartInTime).
        commands.shutdown {
            Appctr.setDaemonListener(null)
            runCatching { Appctr.stop() }
            ByeDpiProxy.stop()
        }
        if (NetbirdState.daemonFlow.value != NetbirdState.Daemon.Stopped) {
            NetbirdState.statusFlow.value = null
            NetbirdState.daemonFlow.value = NetbirdState.Daemon.Stopped
        }
        scope.cancel()
        super.onDestroy()
    }

    /** The network's resolvers, for the daemon's own lookups (appctr/birdsocksd/resolver.go). */
    private fun writeDnsServers(lp: LinkProperties) {
        val servers = lp.dnsServers.mapNotNull { it.hostAddress }
        if (servers.isEmpty()) return
        runCatching { Appctr.setDNSServers(filesDir.absolutePath, servers.joinToString("\n")) }
            .onFailure { Log.w(TAG, "dns servers: ${it.message}") }
    }

    // --- Session expiry ---

    private var sessionJob: Job? = null
    private var sessionWatched: String? = null

    /**
     * Warns ten minutes before the server signs this device out, and says so
     * when it has: an expired session stops the engine and with it the proxy,
     * so every app behind it loses the network.
     */
    private fun watchSession(previous: NbStatus?, status: NbStatus) {
        if (status.state.needsLogin && previous?.state == NbConnState.Connected) {
            postSessionNotice(getString(R.string.nb_session_expired), extend = false)
        }
        val expiry = status.sessionExpiresAt
        if (expiry == sessionWatched) return
        sessionWatched = expiry
        sessionJob?.cancel()
        val until = expiry?.let { io.github.bropines.birdsocks.ui.parseRfc3339Millis(it) } ?: return
        sessionJob = scope.launch {
            val warnAt = until - 10 * 60_000
            kotlinx.coroutines.delay((warnAt - System.currentTimeMillis()).coerceAtLeast(0))
            if (NetbirdState.statusFlow.value?.sessionExpiresAt == expiry) {
                val clock = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(until))
                postSessionNotice(getString(R.string.nb_session_expiring, clock), extend = true)
            }
        }
    }

    private fun postSessionNotice(text: String, extend: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        ensureChannel(SESSION_CHANNEL_ID, getString(R.string.nb_session_channel), NotificationManager.IMPORTANCE_HIGH)
        val open = PendingIntent.getActivity(
            this, 2,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_EXTEND, extend),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, SESSION_CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setAutoCancel(true)
            .setContentIntent(open)
            .apply { if (extend) addAction(0, getString(R.string.nb_session_extend), open) }
            .build()
        nm.notify(SESSION_NOTIF_ID, n)
    }

    // --- Notification ---

    private fun updateNotification(status: NbStatus) {
        val peers = status.fullStatus.peers
        val text = if (!NetbirdState.networkFlow.value && !status.state.needsLogin) getString(R.string.nb_status_offline) else when (status.state) {
            NbConnState.Connected -> getString(
                R.string.nb_notif_connected,
                status.fullStatus.localPeerState.address,
                peers.size, peers.count { it.connected }
            )
            NbConnState.Connecting -> getString(R.string.nb_notif_connecting)
            NbConnState.NeedsLogin, NbConnState.LoginFailed, NbConnState.SessionExpired -> getString(R.string.nb_notif_login)
            else -> getString(R.string.nb_notif_idle)
        }.let {
            when {
                !TunVpnService.running.value -> it
                GlobalSettings.isTunRoot(this) -> getString(R.string.nb_tun_notif_text_root, it)
                else -> getString(R.string.nb_tun_notif_text, it)
            }
        }
        val state = status.state
        if (state == NbConnState.Connected && connectedSinceMs == 0L) {
            connectedSinceMs = System.currentTimeMillis()
        } else if (state != NbConnState.Connected) {
            connectedSinceMs = 0L
        }
        if (text == shownText && state == lastNotifState) return
        lastNotifState = state
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text, state))
        shownText = text
    }

    private fun goForeground(text: String) {
        val notification = buildNotification(shownText ?: text, lastNotifState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun buildNotification(text: String, state: NbConnState?): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        ensureChannel(CHANNEL_ID, getString(R.string.notif_channel_status), NotificationManager.IMPORTANCE_LOW)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, NetbirdService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val accent = when {
            !NetbirdState.networkFlow.value && state != null && !state.needsLogin -> 0xFFF59E0B.toInt()
            state == NbConnState.Connected -> 0xFF2E7D32.toInt()
            state?.needsLogin == true -> 0xFFF59E0B.toInt()
            state == NbConnState.Connecting -> 0xFF1E88E5.toInt()
            else -> 0xFF546E7A.toInt()
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setColor(accent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.notif_action_stop), stop)
        if (connectedSinceMs > 0L) {
            builder.setWhen(connectedSinceMs).setShowWhen(true).setUsesChronometer(true)
        }
        if (Build.VERSION.SDK_INT >= 36 && state == NbConnState.Connecting) {
            runCatching {
                val mReq = Notification.Builder::class.java.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                val mShort = Notification.Builder::class.java.getMethod("setShortCriticalText", CharSequence::class.java)
                val plat = builder.build()
                val nb = Notification.Builder.recoverBuilder(this, plat)
                mReq.invoke(nb, true)
                mShort.invoke(nb, getString(R.string.nb_notif_connecting))
                return nb.build()
            }
        }
        return builder.build()
    }
}
