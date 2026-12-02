package com.example.vpn

import com.example.model.UpstreamProxyConfig
import com.example.model.UpstreamProxyType
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.Socket

/**
 * Establishes a Psiphon-style tunnel through a user-configured Upstream Proxy
 * (HTTP CONNECT or SOCKS5 with optional RFC 1929 / Basic authentication) on an
 * already-connected, VpnService-protected TCP [Socket].
 *
 * After [establishTunnel] returns cleanly, the caller can immediately upgrade
 * the same [Socket] to TLS (SNI = workerHost) and WebSocket (AMIR/AMIR2).
 */
object UpstreamProxyConnector {

    private const val MAX_HEADER_LINES = 64
    private const val MAX_LINE_LEN = 4096

    fun establishTunnel(
        socket: Socket,
        upstream: UpstreamProxyConfig,
        targetHost: String,
        targetPort: Int
    ) {
        val cleanHost = sanitizeToken(targetHost)
        if (cleanHost.isEmpty() || targetPort !in 1..65535) {
            throw IOException("Invalid tunnel target for upstream proxy")
        }
        when (upstream.type) {
            UpstreamProxyType.HTTP -> establishHttpConnect(socket, upstream, cleanHost, targetPort)
            UpstreamProxyType.SOCKS5 -> establishSocks5Connect(socket, upstream, cleanHost, targetPort)
        }
    }

    internal fun buildHttpConnectRequest(
        targetHost: String,
        targetPort: Int,
        username: String = "",
        password: String = ""
    ): String {
        val cleanHost = sanitizeToken(targetHost)
        val authority = if (cleanHost.contains(':') && !cleanHost.startsWith('[')) {
            "[$cleanHost]:$targetPort"
        } else {
            "$cleanHost:$targetPort"
        }
        return buildString(192) {
            append("CONNECT ").append(authority).append(" HTTP/1.1\r\n")
            append("Host: ").append(authority).append("\r\n")
            append("Proxy-Connection: Keep-Alive\r\n")
            if (username.isNotEmpty() || password.isNotEmpty()) {
                val cleanUser = sanitizeToken(username)
                val cleanPass = sanitizeToken(password)
                val encoded = encodeBase64("$cleanUser:$cleanPass".toByteArray(Charsets.UTF_8))
                append("Proxy-Authorization: Basic ").append(encoded).append("\r\n")
            }
            append("\r\n")
        }
    }

    private fun establishHttpConnect(
        socket: Socket,
        upstream: UpstreamProxyConfig,
        targetHost: String,
        targetPort: Int
    ) {
        val req = buildHttpConnectRequest(
            targetHost = targetHost,
            targetPort = targetPort,
            username = upstream.username,
            password = upstream.password
        )
        val out = socket.getOutputStream()
        out.write(req.toByteArray(Charsets.US_ASCII))
        out.flush()

        // Read directly from unbuffered InputStream so zero TLS bytes are over-read
        val rawIn = socket.getInputStream()
        val statusLine = readAsciiLine(rawIn)
            ?: throw IOException("Upstream HTTP proxy closed before response")
        val statusCode = parseHttpStatus(statusLine)
        if (statusCode == 407) {
            throw IOException("Upstream HTTP proxy authentication failed (407)")
        }
        if (statusCode !in 200..299) {
            throw IOException("Upstream HTTP CONNECT rejected: $statusLine")
        }
        var lines = 0
        while (lines < MAX_HEADER_LINES) {
            val line = readAsciiLine(rawIn) ?: throw EOFException("Upstream HTTP proxy truncated headers")
            if (line.isEmpty()) break
            lines++
        }
    }

    private fun establishSocks5Connect(
        socket: Socket,
        upstream: UpstreamProxyConfig,
        targetHost: String,
        targetPort: Int
    ) {
        val out = socket.getOutputStream()
        val dataIn = DataInputStream(socket.getInputStream())
        val hasAuth = upstream.username.isNotEmpty() || upstream.password.isNotEmpty()

        // 1. Greeting: offer No-Auth (0x00), plus Username/Password (0x02) when configured
        if (hasAuth) {
            out.write(byteArrayOf(0x05, 0x02, 0x00, 0x02))
        } else {
            out.write(byteArrayOf(0x05, 0x01, 0x00))
        }
        out.flush()

        val ver = dataIn.readUnsignedByte()
        val method = dataIn.readUnsignedByte()
        if (ver != 5) throw IOException("Upstream SOCKS5 invalid greeting version: $ver")

        when (method) {
            0x00 -> Unit // No authentication required
            0x02 -> {
                if (!hasAuth) {
                    throw IOException("Upstream SOCKS5 requires username/password authentication")
                }
                val uBytes = upstream.username.toByteArray(Charsets.UTF_8)
                val pBytes = upstream.password.toByteArray(Charsets.UTF_8)
                if (uBytes.size > 255 || pBytes.size > 255) {
                    throw IOException("Upstream SOCKS5 credentials exceed 255 bytes")
                }
                val authReq = ByteArray(3 + uBytes.size + pBytes.size)
                authReq[0] = 0x01
                authReq[1] = uBytes.size.toByte()
                System.arraycopy(uBytes, 0, authReq, 2, uBytes.size)
                authReq[2 + uBytes.size] = pBytes.size.toByte()
                System.arraycopy(pBytes, 0, authReq, 3 + uBytes.size, pBytes.size)
                out.write(authReq)
                out.flush()

                val authVer = dataIn.readUnsignedByte()
                val authStatus = dataIn.readUnsignedByte()
                if (authVer != 1 || authStatus != 0) {
                    throw IOException("Upstream SOCKS5 authentication failed (code=$authStatus)")
                }
            }
            0xFF -> throw IOException("Upstream SOCKS5 rejected all offered auth methods")
            else -> throw IOException("Upstream SOCKS5 selected unsupported auth method: $method")
        }

        // 2. CONNECT command
        val reqBytes = buildSocks5ConnectPacket(targetHost, targetPort)
        out.write(reqBytes)
        out.flush()

        // 3. Parse reply and drain exact BND.ADDR + BND.PORT bytes
        val repVer = dataIn.readUnsignedByte()
        val repCode = dataIn.readUnsignedByte()
        dataIn.readUnsignedByte() // RSV
        val atyp = dataIn.readUnsignedByte()
        if (repVer != 5) throw IOException("Upstream SOCKS5 invalid reply version: $repVer")
        if (repCode != 0) throw IOException("Upstream SOCKS5 CONNECT failed (rep=$repCode)")

        val addrSkip = when (atyp) {
            1 -> 4
            3 -> dataIn.readUnsignedByte()
            4 -> 16
            else -> throw IOException("Upstream SOCKS5 unknown reply ATYP: $atyp")
        }
        val discard = ByteArray(addrSkip + 2)
        dataIn.readFully(discard)
    }

    internal fun buildSocks5ConnectPacket(targetHost: String, targetPort: Int): ByteArray {
        val v4 = AmirProtocol.parseIpv4Literal(targetHost)
        if (v4 != null) {
            return ByteArray(4 + 4 + 2).apply {
                this[0] = 0x05; this[1] = 0x01; this[2] = 0x00; this[3] = 0x01
                System.arraycopy(v4, 0, this, 4, 4)
                this[8] = ((targetPort ushr 8) and 0xFF).toByte()
                this[9] = (targetPort and 0xFF).toByte()
            }
        }
        val v6 = AmirProtocol.parseIpv6Literal(targetHost)
        if (v6 != null) {
            return ByteArray(4 + 16 + 2).apply {
                this[0] = 0x05; this[1] = 0x01; this[2] = 0x00; this[3] = 0x04
                System.arraycopy(v6, 0, this, 4, 16)
                this[20] = ((targetPort ushr 8) and 0xFF).toByte()
                this[21] = (targetPort and 0xFF).toByte()
            }
        }
        val hb = targetHost.toByteArray(Charsets.UTF_8)
        val len = hb.size.coerceAtMost(255)
        return ByteArray(4 + 1 + len + 2).apply {
            this[0] = 0x05; this[1] = 0x01; this[2] = 0x00; this[3] = 0x03
            this[4] = len.toByte()
            System.arraycopy(hb, 0, this, 5, len)
            this[5 + len] = ((targetPort ushr 8) and 0xFF).toByte()
            this[6 + len] = (targetPort and 0xFF).toByte()
        }
    }

    internal fun encodeBase64(input: ByteArray): String {
        val table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val out = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i].toInt() and 0xFF
            val hasB1 = (i + 1) < input.size
            val hasB2 = (i + 2) < input.size
            val b1 = if (hasB1) input[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) input[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(table[(triple ushr 18) and 0x3F])
            out.append(table[(triple ushr 12) and 0x3F])
            out.append(if (hasB1) table[(triple ushr 6) and 0x3F] else '=')
            out.append(if (hasB2) table[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    private fun parseHttpStatus(statusLine: String): Int {
        val parts = statusLine.trim().split(' ')
        if (parts.size < 2 || !parts[0].startsWith("HTTP/", ignoreCase = true)) return -1
        return parts[1].toIntOrNull() ?: -1
    }

    private fun readAsciiLine(input: InputStream): String? {
        val sb = StringBuilder(128)
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                    sb.setLength(sb.length - 1)
                }
                return sb.toString()
            }
            if (sb.length < MAX_LINE_LEN) {
                sb.append(b.toChar())
            }
        }
    }

    private fun sanitizeToken(raw: String): String =
        raw.replace("\r", "").replace("\n", "").trim()
}
