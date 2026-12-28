package io.github.bropines.birdsocks.core

import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket

/** One local SOCKS5 CONNECT. Measure the target separately from the local handshake. */
internal object SocksProbe {
    data class Reply(val status: Int, val latencyMs: Double)

    fun connect(
        endpoint: InetSocketAddress, user: String, pass: String,
        target: InetAddress, port: Int, timeoutMs: Int,
    ): Reply? {
        if (endpoint.address?.isLoopbackAddress != true) return null
        return Socket(Proxy.NO_PROXY).use { socket ->
            socket.connect(endpoint, timeoutMs)
            socket.soTimeout = timeoutMs
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            if (!authenticate(input, output, user, pass)) return null

            val ip = target.address
            val type: Byte = if (ip.size == 4) 1 else 4
            val request = byteArrayOf(5, 1, 0, type) + ip + byteArrayOf((port ushr 8).toByte(), port.toByte())
            val start = System.nanoTime()
            output.write(request)
            output.flush()
            val status = readReply(input) ?: return null
            Reply(status, (System.nanoTime() - start) / 1_000_000.0)
        }
    }

    internal fun authenticate(input: DataInputStream, output: OutputStream, user: String, pass: String): Boolean {
        // Match appctr/core.go: both fields are required for authentication.
        val auth = user.isNotEmpty() && pass.isNotEmpty()
        val method = if (auth) 2 else 0
        output.write(byteArrayOf(5, 1, method.toByte()))
        output.flush()
        if (input.readUnsignedByte() != 5 || input.readUnsignedByte() != method) return false
        if (!auth) return true
        val u = user.toByteArray()
        val p = pass.toByteArray()
        if (u.size > 255 || p.size > 255) return false
        output.write(byteArrayOf(1, u.size.toByte()) + u + byteArrayOf(p.size.toByte()) + p)
        output.flush()
        return input.readUnsignedByte() == 1 && input.readUnsignedByte() == 0
    }

    internal fun readReply(input: DataInputStream): Int? {
        if (input.readUnsignedByte() != 5) return null
        val status = input.readUnsignedByte()
        if (input.readUnsignedByte() != 0) return null
        val length = when (input.readUnsignedByte()) {
            1 -> 4
            4 -> 16
            3 -> input.readUnsignedByte().takeIf { it > 0 } ?: return null
            else -> return null
        }
        input.readFully(ByteArray(length + 2)) // Bound address and port
        return status
    }
}
