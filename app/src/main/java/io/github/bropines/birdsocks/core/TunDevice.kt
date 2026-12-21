package io.github.bropines.birdsocks.core

/** Device operations are serialized on TunVpnService's process-wide executor.
 * Destroying an older service must not release the successor's native device. */
internal class TunOwner<T : Any> {
    private var current: T? = null

    fun claim(service: T, stopPrevious: (T) -> Unit) {
        current?.takeUnless { it === service }?.let(stopPrevious)
        current = service
    }

    fun release(service: T, stop: () -> Unit) {
        if (current !== service) return
        current = null
        stop()
    }
}

/** Preserve the host bits of the local HEV interface. */
internal fun hevAddress(raw: String): Pair<String, Int>? {
    val host = raw.substringBefore('/').trim()
    val prefix = raw.substringAfter('/', "32").trim().toIntOrNull() ?: return null
    if (prefix !in 1..32 || ':' in host) return null
    val address = TunRoutes.normalize("$host/32")?.substringBefore('/') ?: return null
    if (address.substringBefore('.').toInt() !in 1..223 || address.startsWith("127.")) return null
    return address to prefix
}
