package io.github.bropines.birdsocks.core

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException

class SocksProbeTest {
    private fun input(vararg bytes: Byte) = DataInputStream(bytes.inputStream())

    @Test fun incompleteCredentialsMatchDaemonNoAuthMode() {
        for ((user, pass) in listOf("user" to "", "" to "pass")) {
            val out = ByteArrayOutputStream()
            assertTrue(SocksProbe.authenticate(input(5, 0), out, user, pass))
            assertArrayEquals(byteArrayOf(5, 1, 0), out.toByteArray())
        }
    }

    @Test fun credentialsAreLimitedByEncodedBytes() {
        for ((user, pass) in listOf("я".repeat(128) to "p", "u" to "a".repeat(256))) {
            val out = ByteArrayOutputStream()
            assertFalse(SocksProbe.authenticate(input(5, 2), out, user, pass))
            assertArrayEquals(byteArrayOf(5, 1, 2), out.toByteArray())
        }
        assertTrue(SocksProbe.authenticate(input(5, 2, 1, 0), ByteArrayOutputStream(), "u".repeat(255), "p"))
    }

    @Test fun replyRequiresCompleteAddressAndPort() {
        assertThrows(EOFException::class.java) { SocksProbe.readReply(input(5, 0)) }
        assertThrows(EOFException::class.java) { SocksProbe.readReply(input(5, 0, 0, 1, 0, 0, 0, 0, 1)) }
        assertNull(SocksProbe.readReply(input(5, 0, 1, 1)))
        assertNull(SocksProbe.readReply(input(5, 0, 0, 3, 0)))
        assertNull(SocksProbe.readReply(input(5, 0, 0, 7)))
        assertEquals(0, SocksProbe.readReply(input(5, 0, 0, 3, 1, 97, 0, 80)))
        assertEquals(5, SocksProbe.readReply(input(5, 5, 0, 4, *ByteArray(18))))
    }
}
