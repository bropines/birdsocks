package io.github.bropines.birdsocks.ui

internal enum class ProxyBarLayout { COMPACT, BAR, WIDE, EXPANDED }

/** Allow for a monospace endpoint, the optional power button, padding and each action group. */
internal fun proxyBarLayout(width: Float, scale: Float, power: Boolean, length: Int): ProxyBarLayout {
    val endpoint = maxOf(112f, length * 7.5f)
    val room = width / scale - endpoint - 24f - if (power) 32f else 0f
    return when {
        room >= 250f -> ProxyBarLayout.EXPANDED
        room >= 148f -> ProxyBarLayout.WIDE
        room >= 96f -> ProxyBarLayout.BAR
        else -> ProxyBarLayout.COMPACT
    }
}

internal data class CompactProxyActions(val copy: Boolean, val label: Boolean, val qr: Boolean, val textWidth: Float)

// The host subtracts launcher insets. Keep enough room for at least the host on
// its own line, then spend the remaining space on the primary chip and QR.
internal fun compactProxyActions(
    width: Float, scale: Float, font: Float, hostLength: Int, label: String, power: Boolean,
): CompactProxyActions {
    val room = width - 12f - (if (power) 30f * scale else 0f)
    val spare = room - hostLength * 6.8f * scale * font
    val chip = (15f + label.sumOf { if (it.code >= 0x2e80) 12 else 7 } * font) * scale
    val full = spare >= chip
    val copy = full || spare >= 32f * scale
    val used = if (full) chip else if (copy) 32f * scale else 0f
    val qr = copy && spare >= used + 31f * scale
    return CompactProxyActions(copy, full, qr, room - used - (if (qr) 31f * scale else 0f))
}

// Four launcher cells can be as little as 250dp. Preserve all five controls
// by fitting the address on two lines before falling back to fewer controls.
internal fun proxyActionScale(
    width: Float, height: Float, scale: Float, font: Float,
    hostLength: Int, chipLabels: String, power: Boolean,
): Float? {
    val labels = chipLabels.sumOf { if (it.code >= 0x2e80) 12 else 7 }
    val fixed = 16f + 40f + 62f + if (power) 32f else 0f
    val needed = fixed + font * (labels + hostLength * 6.8f)
    return minOf(scale, width / needed, height / (36f * font)).takeIf { it >= .75f }
}
