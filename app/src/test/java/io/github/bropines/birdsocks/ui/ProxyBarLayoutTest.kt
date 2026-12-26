package io.github.bropines.birdsocks.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ProxyBarLayoutTest {
    @Test fun pocoNarrowUsesCompactAddressWithAndWithoutPower() {
        for (power in listOf(false, true)) {
            for (scale in listOf(.8f, 1f, 1.25f)) {
                assertEquals(ProxyBarLayout.COMPACT, proxyBarLayout(180f, scale, power, 19))
            }
        }
    }

    @Test fun powerAndTextReserveSpaceBeforeExtraButtons() {
        assertEquals(ProxyBarLayout.WIDE, proxyBarLayout(320f, 1f, false, 19))
        assertEquals(ProxyBarLayout.BAR, proxyBarLayout(320f, 1f, true, 19))
        assertEquals(ProxyBarLayout.COMPACT, proxyBarLayout(320f, 1.25f, false, 19))
        assertEquals(ProxyBarLayout.COMPACT, proxyBarLayout(320f, 1f, false, 40))
        assertEquals(ProxyBarLayout.EXPANDED, proxyBarLayout(460f, 1f, true, 19))
    }

    @Test fun pocoContentWidthAfterLauncherInsetsKeepsTheCopyAndQrChips() {
        val actions = compactProxyActions(164f, .8f, 1f, 13, "IP:Порт", false)
        assertEquals(true, actions.label)
        assertEquals(true, actions.qr)
        assertEquals(true, actions.textWidth >= 13 * 6.8f * .8f)
        val power = compactProxyActions(164f, .8f, 1f, 13, "IP:Порт", true)
        assertEquals(true, power.label)
        assertEquals(false, power.qr)
        assertEquals(false, compactProxyActions(164f, 1f, 1.5f, 13, "IP:Порт", true).copy)
    }

    @Test fun fourCellBarKeepsAllFiveActions() {
        val scale = proxyActionScale(250f, 42f, 1f, 1f, 13, "IPПортIP:Порт", false)
        assertEquals(true, scale != null && scale in .75f..1f)
        assertEquals(null, proxyActionScale(164f, 32f, 1f, 1f, 13, "IPПортIP:Порт", false))
    }
}
