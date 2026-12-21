package io.github.bropines.birdsocks.core

import android.content.Context
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal enum class ExitDecisionReason {
    SELECTED, FAILOVER, RESTORED, NO_BACKUP, MANUAL, PAUSED, DISABLED, FAILED,
}

/** Intentionally no route, peer, network, account or exception text. */
@Serializable
internal data class ExitDecision(val timestamp: Long, val reason: ExitDecisionReason)

/** Separate from GlobalSettings so neither kind of settings export contains this journal. */
internal object ExitDecisionLog {
    const val LIMIT = 50
    private const val STORE = "exit_decisions"
    private val histories = mutableMapOf<String, MutableStateFlow<List<ExitDecision>>>()

    private fun key(account: String): String =
        MessageDigest.getInstance("SHA-256").digest(account.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun state(context: Context, key: String) = histories.getOrPut(key) {
        val records = runCatching {
            val encoded = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).getString(key, null)
            encoded?.let { AppJson.decodeFromString<List<ExitDecision>>(it) }?.take(LIMIT)
        }.getOrNull()
        MutableStateFlow(records.orEmpty())
    }

    @Synchronized
    fun history(context: Context, account: String): StateFlow<List<ExitDecision>> =
        if (account.isBlank()) MutableStateFlow(emptyList()) else state(context, key(account))

    @Synchronized
    fun clear(context: Context, account: String) {
        if (account.isBlank()) return
        val key = key(account)
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().remove(key).apply()
        histories[key]?.value = emptyList()
    }

    @Synchronized
    fun record(context: Context, account: String, reason: ExitDecisionReason) {
        if (account.isBlank()) return
        // A storage error must not cause another attempt at an already successful RPC.
        runCatching {
            val key = key(account)
            val state = state(context, key)
            val previous = state.value
            val now = System.currentTimeMillis()
            if (reason == ExitDecisionReason.FAILED && previous.firstOrNull()?.let {
                    it.reason == reason && now - it.timestamp in 0L until 60_000L
                } == true
            ) return
            val next = listOf(ExitDecision(now, reason)) + previous.take(LIMIT - 1)
            state.value = next
            context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().putString(key, AppJson.encodeToString(next)).apply()
        }
    }
}
