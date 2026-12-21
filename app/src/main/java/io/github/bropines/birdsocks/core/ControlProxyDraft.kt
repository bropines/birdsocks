package io.github.bropines.birdsocks.core

import java.net.URI

/** Only a plain host or an IP literal belongs in the host field. Never resolve it here. */
internal data class ControlProxyDraft(
    val type: String,
    val host: String,
    val port: String,
    val user: String,
    val password: String,
) {
    val validHost: Boolean
        get() {
            val value = host.trim()
            if (value.isEmpty() || value.any { it.isWhitespace() || it in "/?#@%" }) return false
            val literal = if (':' in value && !value.startsWith('[')) "[$value]" else value
            return runCatching { URI("http://$literal").host == literal }.getOrDefault(false)
        }
    val validPort: Boolean
        get() = port.isBlank() || (port.trim().all { it in '0'..'9' } && (port.trim().toIntOrNull() ?: 0) in 1..65535)
    val valid: Boolean
        get() = type in listOf("http", "socks5") && validHost && validPort && (password.isEmpty() || user.isNotBlank())

    fun canActivate(saved: ControlProxyDraft): Boolean = valid && this == saved

    override fun toString() = "ControlProxyDraft(type=$type)"
}
