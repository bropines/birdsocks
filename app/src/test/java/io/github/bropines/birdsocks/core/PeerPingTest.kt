package io.github.bropines.birdsocks.core

import android.app.Application
import android.content.Context
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PeerPingTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences("global_settings", Context.MODE_PRIVATE)

    @Test fun ipv6ListenerUsesAnUnbracketedHostForGo() {
        GlobalSettings.setSocksAddress(app, "[::1]:1080")
        assertEquals("::1", GlobalSettings.getSocksHost(app))
        assertEquals("[::1]:1080", GlobalSettings.getSocksAddress(app))
    }

    @Test fun unsafeStoredEndpointIsRefusedEvenWithLanSharingAndCredentials() {
        prefs.edit().putString("socks_address", "localhost.:1080").putBoolean("socks_lan", true).commit()
        GlobalSettings.setSocksUser(app, "test-user")
        GlobalSettings.setSocksPass(app, "test-password")

        assertEquals(GlobalSettings.DEFAULT_SOCKS_ADDRESS, GlobalSettings.getSocksAddress(app))
        val result = PeerPing.probeSocks(app, "100.64.0.2")
        assertTrue(result.proxyAddressRefused)
        assertNull(result.latencyMs)
    }

    @Test fun settingsLoadKeepsLocalAndLegacyPortsWithoutBindingWildcard() {
        prefs.edit().putInt("socks_port", 1081).commit()
        assertEquals("127.0.0.1:1081", GlobalSettings.getSocksAddress(app))
        prefs.edit().putString("socks_address", "[::]:1082").commit()
        assertEquals("[::1]:1082", GlobalSettings.getSocksAddress(app))
        assertFalse(GlobalSettings.isSocksLanShared(app))
        prefs.edit().remove("socks_address").putInt("socks_port", 0).commit()
        assertEquals(GlobalSettings.DEFAULT_SOCKS_ADDRESS, GlobalSettings.getSocksAddress(app))
    }

    @Test fun mistypedStoredAddressDoesNotCrashOrOpenAProbe() {
        prefs.edit().putInt("socks_address", 1080).commit()
        assertEquals(GlobalSettings.DEFAULT_SOCKS_ADDRESS, GlobalSettings.getSocksAddress(app))
        assertTrue(PeerPing.probeSocks(app, "100.64.0.2").proxyAddressRefused)
    }

    @Test fun storedExtraEnvironmentCannotReplaceTheSocksListener() {
        prefs.edit().putString("extra_env",
            "\u0085NB_SOCKS5_LISTENER_ADDRESS=192.0.2.1\r\n  NB_FORCE_RELAY=true  \n\tNB_SOCKS5_LISTENER_ADDRESS=::\n"
        ).putBoolean("socks_lan", true).commit()
        assertEquals("  NB_FORCE_RELAY=true  \n", GlobalSettings.getExtraEnv(app))
        assertTrue(GlobalSettings.isSocksLanShared(app))
    }

    @Test fun settingsOnlyRestoreCannotPairUnsafeAddressWithRetainedCredentials() = runBlocking {
        GlobalSettings.setSocksAddress(app, "127.23.24.25:1080")
        GlobalSettings.setSocksUser(app, "test-user")
        GlobalSettings.setSocksPass(app, "test-password")
        Backup.restoreSettings(app, buildJsonObject {
            put("socks_address", "192.0.2.10:1234")
            put("extra_env", "  NB_SOCKS5_LISTENER_ADDRESS=0.0.0.0\nNB_FORCE_RELAY=true")
            put("app_theme", "dark")
        }, secrets = false)
        assertEquals("127.23.24.25:1080", prefs.getString("socks_address", null))
        assertEquals("NB_FORCE_RELAY=true", prefs.getString("extra_env", null))
        assertEquals("test-password", GlobalSettings.getSocksPass(app))
        assertEquals("dark", GlobalSettings.getAppTheme(app))
    }

    @Test fun authenticatedPeerProbeDialsLoopbackDirectlyAndTimesConnectionRefused() {
        val defaultSelector = ProxySelector.getDefault()
        val selections = AtomicInteger()
        withProxy({ socket ->
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            assertPacket(input, 5, 1, 2)
            output.write(byteArrayOf(5, 2))
            assertEquals(1, input.readUnsignedByte())
            assertEquals("test-user", readSizedString(input))
            assertEquals("test-password", readSizedString(input))
            output.write(byteArrayOf(1, 0))
            assertPacket(input, 5, 1, 0, 1, 100, 64, 0, 2, 0, 22)
            output.write(byteArrayOf(5, 5, 0, 1, 0, 0, 0, 0, 0, 0))
        }) { port ->
            ProxySelector.setDefault(object : ProxySelector() {
                override fun select(uri: URI): List<Proxy> {
                    if (uri.scheme == "socket" && uri.port == port) {
                        selections.incrementAndGet()
                        throw AssertionError("local probe consulted the system proxy selector")
                    }
                    return defaultSelector?.select(uri) ?: listOf(Proxy.NO_PROXY)
                }
                override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) = Unit
            })
            try {
                GlobalSettings.setSocksAddress(app, "0.0.0.0:$port")
                GlobalSettings.setSocksUser(app, "test-user")
                GlobalSettings.setSocksPass(app, "test-password")
                val result = PeerPing.probeSocks(app, "100.64.0.2")
                assertEquals(0, selections.get())
                assertEquals(PeerPing.Source.SOCKS_TCP, result.source)
                assertNotNull(result.latencyMs)
            } finally {
                ProxySelector.setDefault(defaultSelector)
            }
        }
    }

    @Test fun unauthenticatedProbeUsesLanListenerWhenSharingIsEnabled() {
        withProxy({ socket ->
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            assertPacket(input, 5, 1, 0)
            output.write(byteArrayOf(5, 0))
            assertPacket(input, 5, 1, 0, 1, 100, 64, 0, 2, 0, 22)
            output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        }) { port ->
            GlobalSettings.setSocksAddress(app, "[::1]:$port")
            GlobalSettings.setSocksLanShared(app, true)
            assertNotNull(PeerPing.probeSocks(app, "100.64.0.2").latencyMs)
        }
    }

    @Test fun proxyCannotRequestAnAuthenticationMethodThatWasNotOffered() {
        withProxy({ socket ->
            val input = DataInputStream(socket.getInputStream())
            assertPacket(input, 5, 1, 0)
            socket.getOutputStream().write(byteArrayOf(5, 2))
            assertEquals(-1, input.read())
        }) { port ->
            GlobalSettings.setSocksAddress(app, "localhost:$port")
            GlobalSettings.setSocksPass(app, "test-password")
            val result = PeerPing.probeSocks(app, "100.64.0.2")
            assertNull(result.latencyMs)
            assertFalse(result.proxyAddressRefused)
        }
    }

    @Test fun invalidAuthenticationReplyDoesNotSendConnect() {
        withProxy({ socket ->
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            assertPacket(input, 5, 1, 2)
            output.write(byteArrayOf(5, 2))
            assertEquals(1, input.readUnsignedByte())
            assertEquals("test-user", readSizedString(input))
            assertEquals("test-password", readSizedString(input))
            output.write(byteArrayOf(2, 0))
            assertEquals(-1, input.read())
        }) { port ->
            GlobalSettings.setSocksAddress(app, "localhost:$port")
            GlobalSettings.setSocksUser(app, "test-user")
            GlobalSettings.setSocksPass(app, "test-password")
            assertNull(PeerPing.probeSocks(app, "100.64.0.2").latencyMs)
        }
    }

    @Test fun oversizedUtf8CredentialIsNotSentWithATruncatedLength() {
        withProxy({ socket ->
            val input = DataInputStream(socket.getInputStream())
            assertPacket(input, 5, 1, 2)
            socket.getOutputStream().write(byteArrayOf(5, 2))
            assertEquals(-1, input.read())
        }) { port ->
            GlobalSettings.setSocksAddress(app, "localhost:$port")
            GlobalSettings.setSocksUser(app, "test-user")
            GlobalSettings.setSocksPass(app, "é".repeat(128))
            assertNull(PeerPing.probeSocks(app, "100.64.0.2").latencyMs)
        }
    }

    private fun withProxy(handle: (Socket) -> Unit, probe: (Int) -> Unit) {
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        ServerSocket(0, 1, loopback).use { listener ->
            listener.soTimeout = 3000
            val exchange = FutureTask<Unit> { listener.accept().use { it.soTimeout = 3000; handle(it) } }
            Thread(exchange, "test-loopback-socks").apply { isDaemon = true }.start()
            probe(listener.localPort)
            exchange.get(4, TimeUnit.SECONDS)
        }
    }

    private fun assertPacket(input: DataInputStream, vararg bytes: Int) {
        for (byte in bytes) assertEquals(byte, input.readUnsignedByte())
    }

    private fun readSizedString(input: DataInputStream): String =
        ByteArray(input.readUnsignedByte()).also { input.readFully(it) }.decodeToString()
}
