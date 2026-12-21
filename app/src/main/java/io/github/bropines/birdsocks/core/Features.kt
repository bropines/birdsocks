package io.github.bropines.birdsocks.core

import android.content.Context
import appctr.Subscription
import io.github.bropines.birdsocks.models.NbEvent
import io.github.bropines.birdsocks.models.NbExposeReady
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Status replays recent daemon events, including ones from a previous profile. */
@kotlinx.serialization.Serializable
internal data class EventHistory(
    val profiles: Map<String, List<NbEvent>> = emptyMap(),
    // Keep only IDs after clearing, never the messages or metadata.
    val seen: List<String> = emptyList(),
) {
    fun add(profile: String, incoming: List<NbEvent>): Pair<EventHistory, List<NbEvent>> {
        val existing = profiles[profile].orEmpty()
        val known = seen.toHashSet()
        profiles.values.forEach { events -> events.mapTo(known) { it.id } }
        var level = existing.lastOrNull { it.metadata["kind"] == LEVEL_KIND }?.metadata?.get("level")
        val fresh = incoming.filter { e ->
            if (e.id.isEmpty() || !known.add(e.id)) return@filter false
            if (e.metadata["kind"] == LEVEL_KIND) {
                if (e.metadata["level"] == level) return@filter false
                level = e.metadata["level"]
            }
            true
        }
        if (fresh.isEmpty()) return this to emptyList()
        val updated = (existing + fresh).sortedBy { it.timestamp.orEmpty() }.takeLast(200)
        return copy(profiles = profiles + (profile to updated), seen = (seen + fresh.map { it.id }).takeLast(2048)) to fresh
    }

    fun clear(profile: String) = copy(profiles = profiles - profile)
    companion object { private const val LEVEL_KIND = "log-level-changed" }
}

object EventLog {
    private val history = MutableStateFlow(EventHistory())
    internal val events = history.asStateFlow()
    private var file: java.io.File? = null

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        // Legacy events.json has no owner. Never attribute those messages to the current profile.
        val f = java.io.File(context.filesDir, "profile-events.json")
        file = f
        history.value = runCatching { AppJson.decodeFromString<EventHistory>(f.readText()) }.getOrDefault(EventHistory())
    }

    @Synchronized
    fun add(incoming: List<NbEvent>, profile: String? = NetbirdState.profile.value): List<NbEvent> {
        if (profile == null || profile != NetbirdState.profile.value || incoming.isEmpty()) return emptyList()
        val (updated, fresh) = history.value.add(profile, incoming)
        if (fresh.isNotEmpty()) save(updated)
        return fresh
    }

    @Synchronized
    fun clear(profile: String) = save(history.value.clear(profile))

    @Synchronized
    fun rename(profile: String, newName: String) {
        val current = history.value
        val entries = current.profiles[profile] ?: return
        save(current.copy(profiles = (current.profiles - profile) + (newName to entries)))
    }

    private fun save(updated: EventHistory) {
        history.value = updated
        val f = file ?: return
        runCatching {
            val tmp = java.io.File(f.parentFile, f.name + ".tmp")
            tmp.writeText(AppJson.encodeToString(updated))
            check(tmp.renameTo(f))
        }
    }
}

/**
 * Publishing a local port through the account's NetBird reverse proxy. It
 * lives in the process, not in a screen: the service's foreground keeps it
 * up, and its notification stops it.
 */
object ExposeFlow {
    sealed interface State {
        data object Idle : State
        data class Starting(val port: Int) : State
        data class Live(val port: Int, val ready: NbExposeReady, val protocol: String) : State
        data class Failed(val reason: String) : State
    }

    private val stateFlow = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = stateFlow.asStateFlow()

    private var sub: Subscription? = null
    // Which start a callback belongs to: an old stream ending must not touch a new one.
    private var generation = 0

    @Synchronized
    fun start(port: Int, protocol: String, namePrefix: String, pin: String, password: String, groups: List<String>) {
        sub?.cancel()
        val gen = ++generation
        stateFlow.value = State.Starting(port)
        sub = Netbird.expose(port, protocol, namePrefix, pin, password, groups,
            onReady = { ready -> synchronized(this) { if (gen == generation) stateFlow.value = State.Live(port, ready, protocol) } },
            onEnd = { err ->
                synchronized(this) {
                    if (gen != generation) return@synchronized
                    sub = null
                    // The daemon ending it is the address gone, not a failure to show.
                    stateFlow.value = if (err.isEmpty() || err == Netbird.STREAM_DONE) State.Idle else State.Failed(err)
                }
            })
    }

    /** Takes the port down; its stream's end is not a failure. */
    @Synchronized
    fun stop() {
        generation++
        stateFlow.value = State.Idle
        sub?.cancel()
        sub = null
    }

    fun dismiss() { if (stateFlow.value is State.Failed) stateFlow.value = State.Idle }
}
