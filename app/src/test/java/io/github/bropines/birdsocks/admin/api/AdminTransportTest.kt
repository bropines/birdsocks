package io.github.bropines.birdsocks.admin.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class AdminTransportTest {
    @Test
    fun userProxiesRefusePlainHttpBeforeSendingAdminCredentialsWithoutRetry() = runBlocking {
        val routes = listOf(ProxyRoute.Http(LOOPBACK, 1, "proxy-user", "proxy-pass"), ProxyRoute.Socks(LOOPBACK, 1))
        for (route in routes) {
            for (auth in listOf(ApiAuth.Token("admin-pat"), ApiAuth.Bearer("admin-jwt"))) {
                val api = NetbirdApi(
                    "http://netbird/api", auth, OkHttpTransport(route, timeoutSec = 2),
                    io = Dispatchers.Unconfined, sleeper = { fail("Rejection must not retry") },
                )
                suspend fun reject(request: suspend () -> Unit) {
                    try {
                        request()
                        fail("A user proxy must not carry a cleartext Admin request")
                    } catch (e: AdminApiException.Network) {
                        assertEquals(ProxyRoute.Reason.HTTPS_REQUIRED, (e.cause as? ProxyUnusableException)?.reason)
                        assertFalse(e.detail.contains("admin-pat"))
                        assertFalse(e.detail.contains("admin-jwt"))
                        assertFalse(e.detail.contains("proxy-pass"))
                    }
                }
                reject { api.currentUser() }
                reject { api.deletePeer("peer") }
            }
        }
    }

    @Test
    fun unusableRoutesFailBeforeBuildingTheRequest() {
        for (reason in listOf(ProxyRoute.Reason.BAD_URL, ProxyRoute.Reason.SOCKS_AUTH, ProxyRoute.Reason.BYEDPI_DOWN)) {
            try {
                OkHttpTransport(ProxyRoute.Unusable(reason)).execute(HttpRequest("GET", "not a URL"))
                fail("An unusable route must not build a request")
            } catch (e: ProxyUnusableException) {
                assertEquals(reason, e.reason)
            }
        }
    }

    @Test
    fun directPrivateHttpStillSendsTheAdminHeaderAndDoesNotFollowRedirects() {
        serveOnce({ socket ->
            val request = socket.readHeaders()
            socket.respond("302 Found", "Location: /other\r\n")
            request
        }) { port ->
            val base = AdminUrls.apiBase("http://$LOOPBACK:$port")!!
            val response = OkHttpTransport(ProxyRoute.Direct, timeoutSec = 2).execute(adminRequest("$base/users/current"))
            assertEquals(302, response.status)
        }.let { request ->
            assertEquals("GET /api/users/current HTTP/1.1", request.first())
            assertTrue("Authorization: Token admin-pat" in request)
        }
    }

    @Test
    fun httpsThroughHttpProxyUsesConnectWithoutExposingTheAdminHeader() {
        serveOnce({ socket ->
            val request = socket.readHeaders()
            socket.respond("502 Bad Gateway")
            request
        }) { port ->
            val transport = OkHttpTransport(ProxyRoute.Http(LOOPBACK, port), timeoutSec = 2)
            try {
                transport.execute(adminRequest("https://netbird/api/users/current"))
                fail("The test proxy rejected CONNECT")
            } catch (e: TransportException) {
                assertFalse(e is ProxyUnusableException)
            }
        }.let { request ->
            assertEquals("CONNECT netbird:443 HTTP/1.1", request.first())
            assertFalse(request.any { it.contains("admin-pat") || it.startsWith("Authorization:", ignoreCase = true) })
        }
    }

    @Test
    fun httpsThroughSocksProxyRequestsAConnectionToTheTlsPort() {
        serveOnce({ socket ->
            socket.readSocksConnect().also { socket.replyToSocksConnect(status = 2) }
        }) { port ->
            val transport = OkHttpTransport(ProxyRoute.Socks(LOOPBACK, port), timeoutSec = 2)
            try {
                transport.execute(adminRequest("https://netbird/api/users/current"))
                fail("The test proxy rejected CONNECT")
            } catch (e: TransportException) {
                assertFalse(e is ProxyUnusableException)
            }
        }.let { assertEquals("netbird" to 443, it) }
    }

    @Test
    fun localByeDpiCanStillCarryPrivateHttp() {
        serveOnce({ socket ->
            assertEquals("netbird" to 80, socket.readSocksConnect())
            socket.replyToSocksConnect(status = 0)
            val request = socket.readHeaders()
            socket.respond("200 OK")
            request
        }) { port ->
            val transport = OkHttpTransport(ProxyRoute.ByeDpi(LOOPBACK, port), timeoutSec = 2)
            assertEquals(200, transport.execute(adminRequest("http://netbird/api/users/current")).status)
        }.let { request ->
            assertEquals("GET /api/users/current HTTP/1.1", request.first())
            assertTrue("Authorization: Token admin-pat" in request)
        }
    }

    private fun adminRequest(url: String) = HttpRequest("GET", url, mapOf("Authorization" to "Token admin-pat"))

    private fun Socket.readSocksConnect(): Pair<String, Int> {
        val input = DataInputStream(getInputStream())
        assertEquals(5, input.readUnsignedByte())
        val methods = ByteArray(input.readUnsignedByte()).also(input::readFully)
        assertTrue(0.toByte() in methods)
        getOutputStream().write(byteArrayOf(5, 0))

        assertEquals(5, input.readUnsignedByte())
        assertEquals(1, input.readUnsignedByte()) // CONNECT
        assertEquals(0, input.readUnsignedByte())
        assertEquals(3, input.readUnsignedByte()) // SOCKS resolves the hostname
        val host = ByteArray(input.readUnsignedByte()).also(input::readFully)
        return host.toString(Charsets.US_ASCII) to input.readUnsignedShort()
    }

    private fun Socket.replyToSocksConnect(status: Byte) {
        getOutputStream().write(byteArrayOf(5, status, 0, 1, 127, 0, 0, 1, 0, 0))
    }

    private fun Socket.readHeaders(): List<String> = getInputStream().bufferedReader(Charsets.US_ASCII).let { input ->
        generateSequence { input.readLine()?.takeUnless(String::isEmpty) }.toList()
    }

    private fun Socket.respond(status: String, headers: String = "") {
        getOutputStream().write("HTTP/1.1 $status\r\n${headers}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
    }

    private fun <T> serveOnce(serve: (Socket) -> T, request: (Int) -> Unit): T =
        ServerSocket(0, 1, InetAddress.getByName(LOOPBACK)).use { server ->
            server.soTimeout = 2_000
            val result = FutureTask { server.accept().use { socket -> socket.soTimeout = 2_000; serve(socket) } }
            Thread(result, "admin-transport-test").apply { isDaemon = true }.start()
            request(server.localPort)
            result.get(2, TimeUnit.SECONDS)
        }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
    }
}
