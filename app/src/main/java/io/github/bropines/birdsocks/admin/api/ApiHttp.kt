package io.github.bropines.birdsocks.admin.api

import io.github.bropines.birdsocks.core.ControlProxyDraft
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** One HTTP request as the API client hands it to a transport. */
data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
) {
    /** Never the headers: one of them is the credential. */
    override fun toString(): String = method
}

class HttpResponse(val status: Int, val body: String, headers: Map<String, String> = emptyMap()) {
    private val headers: Map<String, String> = headers.mapKeys { it.key.lowercase() }

    fun header(name: String): String? = headers[name.lowercase()]
}

/** The request got no HTTP answer at all. The message is credential-free by construction. */
open class TransportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The request was not sent: the configured route cannot be used for this request. */
class ProxyUnusableException(val reason: ProxyRoute.Reason) : TransportException("proxy unusable: ${reason.name.lowercase()}")

/** Sends one request and waits for its answer. Blocking: call it off the main thread. */
fun interface HttpTransport {
    @Throws(TransportException::class)
    fun execute(request: HttpRequest): HttpResponse
}

/**
 * The way to the management server: the control plane's own, as the daemon is
 * handed it in NB_BIRDSOCKS_CONTROL_PROXY — direct, a proxy of the user's
 * (`socks5h://` or `http://`), or ByeDPI's loopback listener.
 */
sealed interface ProxyRoute {
    data object Direct : ProxyRoute
    data class Socks(val host: String, val port: Int) : ProxyRoute
    /** The app's own loopback SOCKS listener, not a user-supplied proxy. */
    data class ByeDpi(val host: String, val port: Int) : ProxyRoute
    data class Http(val host: String, val port: Int, val user: String = "", val pass: String = "") : ProxyRoute {
        override fun toString(): String = "Http($host:$port${if (user.isNotEmpty()) ", with a password" else ""})"
    }
    /** A route the app cannot take: never replaced by a direct connection. [reason] for the user. */
    data class Unusable(val reason: Reason) : ProxyRoute

    enum class Reason {
        /** A SOCKS5 proxy with a password: the JDK's SOCKS handshake sends it wrong. */
        SOCKS_AUTH,
        /** Invalid settings for the chosen user proxy. */
        BAD_URL,
        /** ByeDPI is the chosen way and is not running (BirdSocks is stopped). */
        BYEDPI_DOWN,
        /** A third-party proxy must not see unencrypted Admin credentials. */
        HTTPS_REQUIRED,
    }

    companion object {
        /** Validate the saved fields, not the URL assembled for the daemon. */
        internal fun fromSettings(settings: ControlProxyDraft): ProxyRoute {
            if (!settings.valid) return Unusable(Reason.BAD_URL)
            val host = settings.host.trim().removeSurrounding("[", "]")
            val port = settings.port.trim()
            return when (settings.type) {
                "socks5" -> if (settings.user.isNotEmpty()) Unusable(Reason.SOCKS_AUTH)
                    else Socks(host, if (port.isEmpty()) 1080 else port.toInt())
                "http" -> Http(host, if (port.isEmpty()) 8080 else port.toInt(), settings.user, settings.password)
                else -> Unusable(Reason.BAD_URL)
            }
        }
    }
}

/**
 * OkHttp over [route]. A SOCKS proxy gets the host name unresolved, so the
 * proxy resolves it (socks5h), as the daemon's dials do. No cookies, no cache,
 * no redirects followed: an API answer never needs them, and a redirect would
 * carry the credential somewhere the user did not name.
 */
class OkHttpTransport(private val route: ProxyRoute, timeoutSec: Long = 20) : HttpTransport {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(timeoutSec, TimeUnit.SECONDS)
        .readTimeout(timeoutSec, TimeUnit.SECONDS)
        .writeTimeout(timeoutSec, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .apply {
            when (route) {
                is ProxyRoute.Socks -> proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(route.host, route.port)))
                is ProxyRoute.ByeDpi -> proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(route.host, route.port)))
                is ProxyRoute.Http -> {
                    proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(route.host, route.port)))
                    if (route.user.isNotEmpty()) {
                        val auth = Credentials.basic(route.user, route.pass)
                        proxyAuthenticator { _, response ->
                            if (response.request.header("Proxy-Authorization") != null) null
                            else response.request.newBuilder().header("Proxy-Authorization", auth).build()
                        }
                    }
                }
                ProxyRoute.Direct, is ProxyRoute.Unusable -> proxy(Proxy.NO_PROXY)
            }
        }
        .build()

    override fun execute(request: HttpRequest): HttpResponse {
        if (route is ProxyRoute.Unusable) throw ProxyUnusableException(route.reason)
        val url = request.url.toHttpUrl()
        if (!url.isHttps && (route is ProxyRoute.Http || route is ProxyRoute.Socks)) {
            throw ProxyUnusableException(ProxyRoute.Reason.HTTPS_REQUIRED)
        }
        val body = request.body?.toRequestBody(JSON)
            ?: if (request.method in setOf("POST", "PUT", "PATCH")) "".toRequestBody(JSON) else null
        val okRequest = Request.Builder()
            .url(url)
            .method(request.method, body)
            .apply { request.headers.forEach { (k, v) -> header(k, v) } }
            .build()
        return try {
            client.newCall(okRequest).execute().use { resp ->
                // Resource paths can contain account and token IDs.
                runCatching { appctr.Appctr.logAndroid("DEBUG", "ADMIN", "${request.method} → ${resp.code}") }
                HttpResponse(resp.code, resp.body?.string().orEmpty(), resp.headers.toMultimap().mapValues { it.value.firstOrNull().orEmpty() })
            }
        } catch (e: IOException) {
            // The exception's own text names hosts and causes, never headers.
            throw TransportException(e.javaClass.simpleName + (e.message?.let { ": ${it.take(160)}" } ?: ""), e)
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType()
    }
}

internal object Urls {
    /** One path segment, percent-encoded. */
    fun seg(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
}
