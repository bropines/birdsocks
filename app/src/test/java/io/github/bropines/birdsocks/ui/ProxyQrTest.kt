package io.github.bropines.birdsocks.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProxyQrTest {
    @Test fun loginUsesTheSameEscapedLinkAsCopy() {
        val endpoint = "192.168.1.3:1080"
        val payload = proxyQrPayload(endpoint, "a@b", "я:#")
        assertEquals("socks5://a%40b:%D1%8F%3A%23@192.168.1.3:1080#BirdSocks", payload)
        assertEquals(sagerLink(endpoint, "a@b", "я:#"), payload)
    }

    @Test fun incompleteLoginDoesNotExposeEitherField() {
        val endpoint = "[::1]:1080"
        val expected = "socks5://[::1]:1080#BirdSocks"
        assertEquals(expected, proxyQrPayload(endpoint, "", "secret"))
        assertEquals(expected, proxyQrPayload(endpoint, "username", " "))
    }

    @Test fun oversizedEncodedCredentialsNeverReachPlainTextFallback() {
        assertNull(proxyQrPayload("127.0.0.1:1080", "alice", "я".repeat(400)))
    }
}
