package io.github.bropines.birdsocks.core

import android.content.Context
import java.net.IDN

/** One editor for all the local listeners so their port numbers can be checked together. */
internal data class ProxyRules(
    val httpPort: String = "",
    val extraSocks: String = "",
    val domains: String = "",
) {
    enum class Error { HTTP, SOCKS, DOMAIN, PORT_CONFLICT }

    data class Checked(val rules: ProxyRules, val error: Error?)

    fun check(primary: Int): Checked {
        val http = httpPort.trim().takeUnless { it == "0" }.orEmpty()
        val httpNumber = port(http)
        val socks = parse(extraSocks, 8) { port(it)?.toString() }
        val names = parse(domains, 256, ::domain)
        val used = mutableSetOf(primary)
        val conflict = (httpNumber != null && !used.add(httpNumber)) ||
            socks.orEmpty().keys.any { !used.add(it.toInt()) }
        val error = when {
            http.isNotEmpty() && httpNumber == null -> Error.HTTP
            socks == null -> Error.SOCKS
            conflict -> Error.PORT_CONFLICT
            names == null -> Error.DOMAIN
            else -> null
        }
        // Restored preferences may bypass the editor. Never interpolate unchecked
        // text into the daemon environment or drop valid rules on a port conflict.
        val normalized = ProxyRules(
            httpNumber?.takeUnless { conflict }?.toString().orEmpty(),
            socks?.takeUnless { conflict }.orEmpty().serialize(),
            names.orEmpty().serialize(),
        )
        return Checked(normalized, error)
    }

    private fun Map<String, String>.serialize() = entries.joinToString(",") { (key, mode) -> "$key:$mode" }

    fun usesPort(number: Int): Boolean = port(httpPort.trim()) == number ||
        extraSocks.split(',', '\n').any { port(it.substringBefore(':').trim()) == number }

    fun toEnvironment(primary: Int): String {
        val settings = check(primary).rules
        return buildList {
            if (settings.httpPort.isNotEmpty()) add("NB_BIRDSOCKS_HTTP_PORT=" + settings.httpPort)
            if (settings.extraSocks.isNotEmpty()) add("NB_BIRDSOCKS_EXTRA_SOCKS=" + settings.extraSocks)
            if (settings.domains.isNotEmpty()) add("NB_BIRDSOCKS_DOMAIN_RULES=" + settings.domains)
        }.joinToString("\n")
    }

    fun save(context: Context) {
        GlobalSettings.setString(context, HTTP_PORT, httpPort)
        GlobalSettings.setString(context, EXTRA_SOCKS, extraSocks)
        GlobalSettings.setString(context, DOMAIN_RULES, domains)
    }

    companion object {
        const val HTTP_PORT = "http_connect_port"
        const val EXTRA_SOCKS = "extra_socks_ports"
        const val DOMAIN_RULES = "proxy_domain_rules"

        fun load(context: Context) = ProxyRules(
            GlobalSettings.getString(context, HTTP_PORT, ""),
            GlobalSettings.getString(context, EXTRA_SOCKS, ""),
            GlobalSettings.getString(context, DOMAIN_RULES, ""),
        )

        fun environment(context: Context): String = load(context).toEnvironment(GlobalSettings.getSocksPort(context))

        private fun port(input: String): Int? =
            input.takeIf { it.all { c -> c in '0'..'9' } }?.toIntOrNull()?.takeIf { it in 1024..65535 }

        private fun domain(input: String): String? {
            val ascii = try {
                IDN.toASCII(input, IDN.USE_STD3_ASCII_RULES).removeSuffix(".").lowercase()
            } catch (_: IllegalArgumentException) {
                return null
            }
            return ascii.takeIf {
                it.length in 1..253 && it.any { c -> c in 'a'..'z' } &&
                    it.split('.').all { label ->
                        label.length in 1..63 && !label.startsWith('-') && !label.endsWith('-') &&
                            label.all { c -> c in 'a'..'z' || c in '0'..'9' || c == '-' }
                    }
            }
        }

        private fun parse(text: String, limit: Int, key: (String) -> String?): Map<String, String>? {
            val entries = linkedMapOf<String, String>()
            for (line in text.splitToSequence(',', '\n')) {
                if (line.isBlank()) continue
                if (entries.size >= limit) return null
                val mode = line.substringAfter(':', "").trim().lowercase()
                if (mode != "auto" && mode != "direct" && mode != "netbird") return null
                val name = key(line.substringBefore(':').trim()) ?: return null
                if (entries.put(name, mode) != null) return null
            }
            return entries
        }
    }
}
