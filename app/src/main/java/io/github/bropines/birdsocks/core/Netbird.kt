package io.github.bropines.birdsocks.core

import android.content.Context
import appctr.Appctr
import appctr.StreamHandler
import appctr.Subscription
import io.github.bropines.birdsocks.models.NbConfig
import io.github.bropines.birdsocks.models.NbDebugBundle
import io.github.bropines.birdsocks.models.NbDnsTable
import io.github.bropines.birdsocks.models.NbExtendRequest
import io.github.bropines.birdsocks.models.NbExtendResult
import io.github.bropines.birdsocks.models.NbLoginResponse
import io.github.bropines.birdsocks.models.NbNetwork
import io.github.bropines.birdsocks.models.NbNetworks
import io.github.bropines.birdsocks.models.NbActiveProfile
import io.github.bropines.birdsocks.models.NbProfile
import io.github.bropines.birdsocks.models.NbProfiles
import io.github.bropines.birdsocks.models.NbStatus
import io.github.bropines.birdsocks.models.NbWaitSsoResponse
import io.github.bropines.birdsocks.models.NbCapturePacket
import io.github.bropines.birdsocks.models.NbExposeEvent
import io.github.bropines.birdsocks.models.NbExposeReady
import io.github.bropines.birdsocks.models.NbTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add

/**
 * The NetBird daemon's API, as the app uses it. Every call goes through the
 * bridge's generic Call (appctr/rpc.go): a daemon.proto method by name, its
 * request and response as protobuf JSON. Calls block on the daemon, so they
 * run on Dispatchers.IO; a failure throws with the daemon's own message.
 */
object Netbird {
    /**
     * The user the daemon files profiles under: the USER it is started with
     * (appctr/core.go). The default profile needs none; every other one lives
     * in files/netbird/<user>/.
     */
    private const val USER = "birdsocks"
    private const val DEFAULT_PROFILE = "default"

    private fun userFor(profile: String) = if (profile == DEFAULT_PROFILE) "" else USER

    suspend fun call(method: String, request: String = "", timeoutMs: Long = 15_000): String =
        withContext(Dispatchers.IO) { Appctr.call(method, request, timeoutMs) }

    private suspend inline fun <reified T> callAs(method: String, request: String = "", timeoutMs: Long = 15_000): T =
        AppJson.decodeFromString(call(method, request, timeoutMs))

    suspend fun status(): NbStatus = callAs("Status", """{"getFullPeerStatus":true}""", 5_000)

    /**
     * The DNS records and nameservers the server gave this peer, or null with
     * no engine running: birdsocksd keeps them in a file beside its socket.
     */
    suspend fun dnsTable(context: Context): NbDnsTable? = withContext(Dispatchers.IO) {
        runCatching { AppJson.decodeFromString<NbDnsTable>(java.io.File(context.filesDir, "dns-table.json").readText()) }.getOrNull()
    }

    /**
     * Registers this device: with [setupKey] it is done when this returns;
     * without one the answer asks for an SSO login — open its URL, then [waitSso].
     * [managementUrl] switches the profile to that server first.
     */
    suspend fun login(setupKey: String?, managementUrl: String?, hostname: String): NbLoginResponse =
        callAs("Login", buildJsonObject {
            if (!setupKey.isNullOrBlank()) put("setupKey", setupKey.trim())
            if (!managementUrl.isNullOrBlank()) put("managementUrl", managementUrl.trim())
            put("hostname", hostname)
            // PKCE, the way desktop clients and NetBird's own app sign in: the
            // browser comes back to the daemon on localhost. Without it a Linux
            // daemon uses the device code flow, whose polling breaks behind
            // reverse proxies that rewrite 4xx bodies; the daemon still falls
            // back to it when the server offers no PKCE.
            put("isUnixDesktopClient", true)
        }.toString(), 60_000)

    /** Cancel this specific browser wait when its login job is cancelled. */
    internal fun waitSso(userCode: String, hostname: String): suspend () -> NbWaitSsoResponse {
        val request = buildJsonObject {
            put("userCode", userCode)
            put("hostname", hostname)
        }.toString()
        val response = CompletableDeferred<String>()
        val waiter = subscribe("WaitSSOLogin", request,
            onMessage = { response.complete(it) },
            onEnd = { reason -> if (!response.isCompleted) response.completeExceptionally(IllegalStateException(reason)) },
        )
        return {
            try {
                AppJson.decodeFromString<NbWaitSsoResponse>(response.await())
            } finally {
                waiter.cancel()
            }
        }
    }

    /** Connects; async, so it returns before the engine is up — the status stream tells the rest. */
    suspend fun up() { call("Up", """{"async":true}""", 30_000) }

    suspend fun down() { call("Down", "", 20_000) }

    /** Deregisters this peer on the server and forgets its keys. */
    suspend fun logout() { call("Logout", "", 20_000) }

    suspend fun networks(): List<NbNetwork> = callAs<NbNetworks>("ListNetworks").routes

    /** Selects networks; for an exit node the daemon drops every other exit node itself. */
    suspend fun selectNetworks(ids: List<String>, append: Boolean = true) {
        call("SelectNetworks", buildJsonObject {
            putJsonArray("networkIDs") { ids.forEach { add(it) } }
            put("append", append)
        }.toString())
    }

    suspend fun deselectNetworks(ids: List<String>) {
        call("DeselectNetworks", buildJsonObject {
            putJsonArray("networkIDs") { ids.forEach { add(it) } }
        }.toString())
    }

    /** The active profile's settings, or [profile]'s. */
    suspend fun config(profile: String? = null): NbConfig {
        val name = profile ?: activeProfile()
        return callAs("GetConfig", buildJsonObject {
            put("profileName", name)
            put("username", userFor(name))
        }.toString())
    }

    /** Serialize the write and restart with switchProfile. A queued edit belongs
     * to the profile that opened the editor, even if a different one is active now. */
    internal suspend fun updateConfig(
        owner: String, account: String?, changed: String,
        fields: JsonObjectBuilder.() -> Unit,
        saved: (NbConfig) -> Unit,
    ) = RouteState.lock.withLock {
        suspend fun verifyOwner() {
            check(NetbirdState.isRunning && owner == NetbirdState.profile.value &&
                (account.isNullOrEmpty() || account == NetbirdState.status.value?.fullStatus?.localPeerState?.pubKey) &&
                owner == activeProfile()) { changed }
        }
        verifyOwner()
        val request = buildJsonObject {
            fields()
            put("profileName", owner)
            put("username", userFor(owner))
        }
        // Once the write starts, leaving the screen must not leave the engine
        // running with the previous protection mode until the next manual restart.
        withContext(NonCancellable) {
            call("SetConfig", request.toString())
            verifyOwner()
            val result = runCatching { config(owner) }
            result.onSuccess(saved)
            verifyOwner()
            reconnect()
            result.getOrThrow()
            Unit
        }
    }

    // --- Session ---

    /** Starts renewing the session: the answer is a page to open; [waitExtend] then waits for it. */
    suspend fun requestExtend(hint: String? = null): NbExtendRequest =
        callAs("RequestExtendAuthSession", buildJsonObject {
            hint?.let { put("hint", it) }
            // PKCE in the browser, as the login does.
            put("hasGraphicalSession", true)
        }.toString(), 60_000)

    suspend fun waitExtend(request: NbExtendRequest): NbExtendResult =
        callAs("WaitExtendAuthSession", buildJsonObject {
            put("deviceCode", request.deviceCode)
            put("userCode", request.userCode)
        }.toString(), 20 * 60_000)

    // --- Troubleshooting ---

    /** Builds NetBird's debug bundle; with [upload] it goes to NetBird's upload server and returns a key. */
    suspend fun debugBundle(anonymize: Boolean, upload: Boolean): NbDebugBundle =
        callAs("DebugBundle", buildJsonObject {
            put("anonymize", anonymize)
            put("systemInfo", true)
            put("logFileCount", 2)
            put("cliVersion", "BirdSocks")
            if (upload) put("uploadURL", "https://upload.debug.netbird.io/upload-url")
        }.toString(), 5 * 60_000)

    // --- Profiles: one per account ---

    suspend fun profiles(): List<NbProfile> =
        callAs<NbProfiles>("ListProfiles", buildJsonObject { put("username", USER) }.toString()).profiles

    suspend fun activeProfile(): String =
        callAs<NbActiveProfile>("GetActiveProfile").profileName.ifEmpty { DEFAULT_PROFILE }

    suspend fun addProfile(name: String) {
        call("AddProfile", buildJsonObject {
            put("username", USER)
            put("profileName", name.trim())
        }.toString())
    }

    /**
     * Makes [name] the active profile and connects it; one not logged in yet
     * asks for a login. [connect] false leaves that to a login about to start.
     */
    suspend fun switchProfile(name: String, connect: Boolean = true) = RouteState.lock.withLock {
        LoginFlow.reset()
        runCatching { down() }
        call("SwitchProfile", buildJsonObject {
            put("profileName", name)
            put("username", userFor(name))
        }.toString())
        RouteState.clear()
        NetbirdState.profileFlow.value = name
        if (connect) up()
    }

    /** Removes [name], its keys and settings; never the active or the default one. */
    suspend fun removeProfile(name: String) {
        call("RemoveProfile", buildJsonObject {
            put("username", USER)
            put("profileName", name)
        }.toString())
        EventLog.clear(name)
    }

    suspend fun renameProfile(name: String, newName: String) {
        call("RenameProfile", buildJsonObject {
            put("username", USER)
            put("handle", name)
            put("newProfileName", newName.trim())
        }.toString())
        EventLog.rename(name, newName.trim())
    }

    /** Down and Up: what a changed setting needs to take effect. */
    suspend fun reconnect() {
        runCatching { down() }
        up()
    }

    // --- Diagnostics and exposure ---

    /** Changes the running daemon's log level; [level] is info, debug or trace. */
    suspend fun setLogLevel(level: String) {
        call("SetLogLevel", buildJsonObject { put("level", level.uppercase()) }.toString())
    }

    /**
     * Asks the firewall what it would do with one packet: [direction] "in"
     * for a peer reaching this device, "out" for this device reaching a peer.
     */
    suspend fun trace(sourceIp: String, destinationIp: String, protocol: String, sourcePort: Int, destinationPort: Int, direction: String): NbTrace =
        callAs("TracePacket", buildJsonObject {
            put("sourceIp", sourceIp)
            put("destinationIp", destinationIp)
            put("protocol", protocol)
            put("sourcePort", sourcePort)
            put("destinationPort", destinationPort)
            put("direction", direction)
        }.toString())

    /**
     * Publishes local [port] through the account's NetBird reverse proxy; the
     * service stays up while the stream does. [protocol] is one of
     * EXPOSE_HTTP, EXPOSE_HTTPS, EXPOSE_TCP, EXPOSE_UDP, EXPOSE_TLS.
     */
    fun expose(
        port: Int, protocol: String, namePrefix: String, pin: String, password: String, groups: List<String>,
        onReady: (NbExposeReady) -> Unit, onEnd: (String) -> Unit
    ): Subscription = subscribe("ExposeService", buildJsonObject {
        put("port", port)
        put("protocol", protocol)
        if (namePrefix.isNotEmpty()) put("namePrefix", namePrefix)
        if (pin.isNotEmpty()) put("pin", pin)
        if (password.isNotEmpty()) put("password", password)
        if (groups.isNotEmpty()) putJsonArray("userGroups") { groups.forEach { add(it) } }
    }.toString(), onMessage = { json ->
        runCatching { AppJson.decodeFromString<NbExposeEvent>(json) }.getOrNull()?.ready?.let(onReady)
    }, onEnd = onEnd)

    /** Records the tunnel's packets for [seconds] as pcap, handed over slice by slice. */
    fun capture(seconds: Int, filter: String, onData: (ByteArray) -> Unit, onEnd: (String) -> Unit): Subscription =
        subscribe("StartCapture", buildJsonObject {
            put("duration", "${seconds}s")
            put("snapLen", 0)
            if (filter.isNotBlank()) put("filterExpr", filter.trim())
        }.toString(), onMessage = { json ->
            val data = runCatching { AppJson.decodeFromString<NbCapturePacket>(json).data }.getOrDefault("")
            if (data.isNotEmpty()) onData(android.util.Base64.decode(data, android.util.Base64.DEFAULT))
        }, onEnd = onEnd)

    /** What a stream's end says when the daemon finished it itself (appctr/rpc.go); "" when the app cancelled it. */
    const val STREAM_DONE = "the daemon closed the stream"

    /** Opens a server stream; [onMessage] and [onEnd] run on the bridge's goroutine thread. */
    fun subscribe(method: String, request: String, onMessage: (String) -> Unit, onEnd: (String) -> Unit): Subscription =
        Appctr.subscribe(method, request, object : StreamHandler {
            override fun onMessage(json: String) = onMessage(json)
            override fun onEnd(err: String) = onEnd(err)
        })
}

/**
 * What the app knows about the daemon right now, for every screen and the
 * notification. The service writes it; everything else reads.
 */
object NetbirdState {
    enum class Daemon { Stopped, Starting, Running, Stopping }

    internal val daemonFlow = MutableStateFlow(Daemon.Stopped)
    val daemon: StateFlow<Daemon> = daemonFlow.asStateFlow()

    internal val socksCredentialsChangedFlow = MutableStateFlow(false)
    val socksCredentialsChanged: StateFlow<Boolean> = socksCredentialsChangedFlow.asStateFlow()
    internal val startupFlow = MutableStateFlow<Exposure.Startup?>(null)
    val startup: StateFlow<Exposure.Startup?> = startupFlow.asStateFlow()

    internal val statusFlow = MutableStateFlow<NbStatus?>(null)
    /** The last status the daemon streamed, null while it is not running. */
    val status: StateFlow<NbStatus?> = statusFlow.asStateFlow()

    internal val networksFlow = MutableStateFlow<List<NbNetwork>>(emptyList())
    /** The last networks list read from the daemon. */
    val networks: StateFlow<List<NbNetwork>> = networksFlow.asStateFlow()

    internal val profileFlow = MutableStateFlow<String?>(null)
    /** The active NetBird profile's name, null until the daemon has said. */
    val profile: StateFlow<String?> = profileFlow.asStateFlow()

    // A login can replace the server of "default" without changing its name.
    // Re-read the daemon's config, never display the unconfirmed login URL.
    private val accountRevision = MutableStateFlow(0L)
    internal fun accountChanged() = accountRevision.update { it + 1 }
    internal val accountChanges = combine(daemon, profile, accountRevision) { state, name, _ ->
        name.takeIf { state == Daemon.Running }
    }

    internal val errorFlow = MutableStateFlow<String?>(null)
    /** Why the daemon is not running when it should be: a failed start, a crash. */
    val error: StateFlow<String?> = errorFlow.asStateFlow()

    fun dismissError() { errorFlow.value = null }

    internal val interfaceName = MutableStateFlow<String?>(null)
    internal val networkFlow = MutableStateFlow(true)
    /** Whether the device has a network at all; the service follows the default network. */
    val network: StateFlow<Boolean> = networkFlow.asStateFlow()

    val isRunning: Boolean get() = daemonFlow.value == Daemon.Running
}

/**
 * Signing in, run in the app's scope so that leaving the screen, or the
 * browser taking the foreground, does not cancel the wait for it.
 */
object LoginFlow {
    sealed interface State {
        data object Idle : State
        data object Working : State
        /** The browser has to finish it: [url] opens the page; [userCode], empty for PKCE, is what a device-code page asks for. */
        data class Browser(val url: String, val userCode: String, val attempt: Long) : State
        data class Failed(val message: String) : State
    }

    private val stateFlow = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = stateFlow.asStateFlow()

    private var job: Job? = null
    private var generation = 0L

    @Synchronized
    fun reset() {
        generation++
        job?.cancel()
        job = null
        stateFlow.value = State.Idle
    }

    @Synchronized
    private fun publish(attempt: Long, next: State) {
        if (attempt == generation) stateFlow.value = next
    }

    @Synchronized
    fun start(context: Context, managementUrl: String?, setupKey: String?, profile: String? = NetbirdState.profile.value) {
        val app = context.applicationContext
        if (stateFlow.value is State.Working || stateFlow.value is State.Browser) return
        val attempt = ++generation
        stateFlow.value = State.Working
        job = BirdSocksApp.scope.launchIO {
            try {
                check(NetbirdService.awaitRunning(app)) { NetbirdState.error.value ?: "The NetBird daemon did not start" }
                val hostname = GlobalSettings.getDeviceName(app)
                val (owner, wait) = RouteState.lock.withLock {
                    val active = Netbird.activeProfile()
                    check(profile == null || profile == active) { app.getString(io.github.bropines.birdsocks.R.string.route_account_changed) }
                    val answer = Netbird.login(setupKey, managementUrl, hostname)
                    val wait = if (answer.needsSSOLogin) {
                        // Register before publishing the browser URL or allowing a profile switch.
                        val await = Netbird.waitSso(answer.userCode, hostname)
                        publish(attempt, State.Browser(answer.verificationURIComplete.ifEmpty { answer.verificationURI }, answer.userCode, attempt))
                        await
                    } else null
                    active to wait
                }
                val signedIn = wait?.invoke()
                RouteState.lock.withLock {
                    check(owner == Netbird.activeProfile()) { app.getString(io.github.bropines.birdsocks.R.string.route_account_changed) }
                    ensureActive()
                    if (signedIn != null) {
                        if (signedIn.email.isNotEmpty()) GlobalSettings.setAccountEmail(app, owner, signedIn.email)
                        bringToFront(app)
                    }
                    NetbirdState.accountChanged()
                    Netbird.up()
                    publish(attempt, State.Idle)
                }
            } catch (e: CancellationException) {
                publish(attempt, State.Idle)
                throw e
            } catch (e: Exception) {
                publish(attempt, State.Failed(e.message ?: e.toString()))
            }
        }
    }
}

/**
 * Renewing the session before it expires, in the browser, while the
 * connection stays up. Like [LoginFlow], run in the app's scope.
 */
object ExtendFlow {
    sealed interface State {
        data object Idle : State
        data object Working : State
        data class Browser(val url: String) : State
        data class Failed(val message: String) : State
    }

    private val stateFlow = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = stateFlow.asStateFlow()

    fun reset() { stateFlow.value = State.Idle }

    fun start(context: Context? = null) {
        if (stateFlow.value is State.Working || stateFlow.value is State.Browser) return
        stateFlow.value = State.Working
        BirdSocksApp.scope.launchIO {
            try {
                val request = Netbird.requestExtend()
                stateFlow.value = State.Browser(request.verificationURIComplete.ifEmpty { request.verificationURI })
                Netbird.waitExtend(request)
                stateFlow.value = State.Idle
                context?.let(::bringToFront)
            } catch (e: Exception) {
                stateFlow.value = State.Failed(e.message ?: e.toString())
            }
        }
    }
}

/**
 * Brings the main screen back over the browser tab a sign-in left open: the
 * tab lives in the app's task, so the app may still start its own activity.
 */
fun bringToFront(context: Context) {
    runCatching {
        context.startActivity(
            android.content.Intent(context, io.github.bropines.birdsocks.ui.MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }
}
