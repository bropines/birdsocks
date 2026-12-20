package io.github.bropines.birdsocks.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * Theme-aware log highlighting with precompiled regexes so light theme stays
 * legible and scrolling stays smooth without allocating regexes per row.
 */
data class LogPalette(
    val timestamp: Color,
    val error: Color,
    val warn: Color,
    val core: Color,
    val netbird: Color,
    val logcat: Color,
    val other: Color,
    val ip: Color,
    val kvKey: Color,
    val kvValue: Color,
    val ok: Color,
    val bad: Color,
    val warnWash: Color,
    val errorWash: Color,
) {
    companion object {
        val Dark = LogPalette(
            timestamp = Color(0xFF9E9E9E),
            error = Color(0xFFEF5350),
            warn = Color(0xFFFFB74D),
            core = Color(0xFF64B5F6),
            netbird = Color(0xFF81C784),
            logcat = Color(0xFF4DB6AC),
            other = Color(0xFFFFA726),
            ip = Color(0xFF80DEEA),
            kvKey = Color(0xFFCE93D8),
            kvValue = Color(0xFFEEEEEE),
            ok = Color(0xFF81C784),
            bad = Color(0xFFE57373),
            warnWash = Color(0x1FFFA726),
            errorWash = Color(0x24EF5350),
        )

        val Light = LogPalette(
            timestamp = Color(0xFF616161),
            error = Color(0xFFC62828),
            warn = Color(0xFFEF6C00),
            core = Color(0xFF1565C0),
            netbird = Color(0xFF2E7D32),
            logcat = Color(0xFF00695C),
            other = Color(0xFFAD5700),
            ip = Color(0xFF006064),
            kvKey = Color(0xFF6A1B9A),
            kvValue = Color(0xFF212121),
            ok = Color(0xFF2E7D32),
            bad = Color(0xFFC62828),
            warnWash = Color(0x14EF6C00),
            errorWash = Color(0x14C62828),
        )

        fun forTheme(isDark: Boolean): LogPalette = if (isDark) Dark else Light
    }
}

object LogHighlight {
    private val IP_REGEX = Regex("""\b\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}(:\d+)?\b""")
    private val IPV6_REGEX = Regex("""\b([0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}\b""")
    private val KV_REGEX = Regex("""\b([a-zA-Z0-9_\-]+)=([^\s]+)""")
    private val WORD_REGEX = Regex("""(\s+|\b)""")

    private val OK_WORDS = setOf(
        "success", "successful", "ok", "online", "active", "connected", "working", "available", "healthy", "ready"
    )
    private val BAD_WORDS = setOf(
        "error", "failed", "fail", "blocked", "offline", "unavailable", "unreachable", "exception", "panic", "fatal"
    )
    private val WARN_WORDS = setOf("warning", "warn", "timeout", "retry", "retrying")

    fun sourceColor(category: String, palette: LogPalette): Color = when (category) {
        "ERROR" -> palette.error
        "WARN" -> palette.warn
        "CORE" -> palette.core
        "NETBIRD" -> palette.netbird
        "LOGCAT" -> palette.logcat
        else -> palette.other
    }

    fun format(
        timestamp: String,
        category: String,
        message: String,
        defaultColor: Color,
        palette: LogPalette,
        repeatCount: Int = 1,
    ): AnnotatedString = buildAnnotatedString {
        withStyle(SpanStyle(color = palette.timestamp)) {
            append(timestamp)
            append(' ')
        }
        withStyle(SpanStyle(color = sourceColor(category, palette), fontWeight = FontWeight.Bold)) {
            append('[')
            append(category)
            append("] ")
        }
        appendMessage(message, defaultColor, palette)
        if (repeatCount > 1) {
            withStyle(SpanStyle(color = palette.warn, fontWeight = FontWeight.SemiBold)) {
                append("  ×$repeatCount")
            }
        }
    }

    private fun AnnotatedString.Builder.appendMessage(text: String, defaultColor: Color, p: LogPalette) {
        val matches = (IP_REGEX.findAll(text) + IPV6_REGEX.findAll(text) + KV_REGEX.findAll(text))
            .sortedBy { it.range.first }
        var last = 0
        for (m in matches) {
            if (m.range.first < last) continue
            appendPlain(text.substring(last, m.range.first), defaultColor, p)
            val v = m.value
            val kv = KV_REGEX.matchEntire(v)
            if (IP_REGEX.matches(v) || IPV6_REGEX.matches(v)) {
                withStyle(SpanStyle(color = p.ip, fontWeight = FontWeight.Medium)) { append(v) }
            } else if (kv != null) {
                withStyle(SpanStyle(color = p.kvKey, fontWeight = FontWeight.Medium)) {
                    append(kv.groupValues[1])
                    append('=')
                }
                withStyle(SpanStyle(color = p.kvValue)) { append(kv.groupValues[2]) }
            } else {
                appendPlain(v, defaultColor, p)
            }
            last = m.range.last + 1
        }
        if (last < text.length) appendPlain(text.substring(last), defaultColor, p)
    }

    private fun AnnotatedString.Builder.appendPlain(text: String, defaultColor: Color, p: LogPalette) {
        var idx = 0
        for (m in WORD_REGEX.findAll(text)) {
            if (m.range.first > idx) {
                val word = text.substring(idx, m.range.first)
                val lower = word.lowercase()
                when (lower) {
                    in OK_WORDS -> withStyle(SpanStyle(color = p.ok, fontWeight = FontWeight.Medium)) { append(word) }
                    in BAD_WORDS -> withStyle(SpanStyle(color = p.bad, fontWeight = FontWeight.SemiBold)) { append(word) }
                    in WARN_WORDS -> withStyle(SpanStyle(color = p.warn, fontWeight = FontWeight.Medium)) { append(word) }
                    else -> withStyle(SpanStyle(color = defaultColor)) { append(word) }
                }
            }
            withStyle(SpanStyle(color = defaultColor)) { append(m.value) }
            idx = m.range.last + 1
        }
        if (idx < text.length) {
            val word = text.substring(idx)
            val lower = word.lowercase()
            when (lower) {
                in OK_WORDS -> withStyle(SpanStyle(color = p.ok, fontWeight = FontWeight.Medium)) { append(word) }
                in BAD_WORDS -> withStyle(SpanStyle(color = p.bad, fontWeight = FontWeight.SemiBold)) { append(word) }
                in WARN_WORDS -> withStyle(SpanStyle(color = p.warn, fontWeight = FontWeight.Medium)) { append(word) }
                else -> withStyle(SpanStyle(color = defaultColor)) { append(word) }
            }
        }
    }
}
