package com.example.vpn

import android.os.Build
import android.util.Base64
import com.example.data.VpnStateStore
import com.example.model.AmirConfigCodec
import com.example.model.PingResult
import com.example.model.VpnProfile
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * High-speed direct RFC 6455 WebSocket session over native Android BoringSSL SSLSocket.
 * - Zero OkHttp overhead, zero BufferedOutputStream double-copy, lazy-grown frame buffer
 * - Fused single-pass AMIR XOR + WebSocket masking written in one syscall directly to SSLSocket
 * - True synchronous kernel TCP backpressure matching Rust main.rs
 */
class DirectAmirSession(
    private val socket: Socket,
    private val input: BufferedInputStream,
    private val rawOutput: OutputStream,
    val key: ByteArray,
    val viaCleanIp: Boolean,
    val routeLabel: String
) {
    private val closed = AtomicBoolean(false)
    private val countedAsTunnel = AtomicBoolean(false)
    private val writeLock = Any()
    // Start small (16 KB) to avoid 256 KB heap churn on control connections; grows up to MAX_CHUNK+14 on demand
    private var txFrameBuf = ByteArray(16_384)

    internal fun markActiveTunnel() {
        if (!closed.get() && countedAsTunnel.compareAndSet(false, true)) {
            VpnStateStore.onTunnelOpened(routeLabel)
        }
    }

    val isOpen: Boolean
        get() = !closed.get() && !socket.isClosed

    fun hasBufferedInput(): Boolean = runCatching { input.available() > 0 }.getOrDefault(false)

    fun setReadTimeout(timeoutMs: Int) {
        runCatching { socket.soTimeout = timeoutMs }
    }

    /**
     * Encrypts plaintext with AMIR key + RFC 6455 mask in a single pass and writes directly
     * into BoringSSL/kernel socket with zero intermediate BufferedOutputStream copy.
     */
    fun sendPlaintext(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Boolean {
        if (closed.get() || length <= 0) return false
        var pos = offset
        val end = offset + length
        while (pos < end) {
            if (closed.get()) return false
            val chunkLen = minOf(AmirProtocol.randomChunkSize(), end - pos)
            try {
                writeFrameLocked(
                    opcode = 0x2,
                    src = data,
                    srcOff = pos,
                    length = chunkLen,
                    amirKey = key
                )
                VpnStateStore.addTx(chunkLen.toLong())
            } catch (_: IOException) {
                close()
                return false
            }
            pos += chunkLen
        }
        return true
    }

    fun readPlaintext(): ByteArray? = readBinaryMessage(decryptWithKey = key)

    internal fun sendRawBinary(payload: ByteArray) {
        writeFrameLocked(
            opcode = 0x2,
            src = payload,
            srcOff = 0,
            length = payload.size,
            amirKey = null
        )
    }

    internal fun readRawBinary(): ByteArray? = readBinaryMessage(decryptWithKey = null)

    private fun writeFrameLocked(
        opcode: Int,
        src: ByteArray,
        srcOff: Int,
        length: Int,
        amirKey: ByteArray?
    ) {
        synchronized(writeLock) {
            if (closed.get()) throw IOException("WebSocket closed")
            val headerLen = when {
                length < 126 -> 2 + 4
                length <= 65_535 -> 4 + 4
                else -> 10 + 4
            }
            val totalLen = headerLen + length
            if (txFrameBuf.size < totalLen) {
                val targetSize = maxOf(totalLen, minOf(txFrameBuf.size * 2, 14 + AmirProtocol.MAX_CHUNK))
                txFrameBuf = ByteArray(targetSize)
            }
            val buf = txFrameBuf
            buf[0] = (0x80 or (opcode and 0x0F)).toByte()
            var p = 1
            when {
                length < 126 -> {
                    buf[p++] = (0x80 or length).toByte()
                }
                length <= 65_535 -> {
                    buf[p++] = (0x80 or 126).toByte()
                    buf[p++] = ((length ushr 8) and 0xFF).toByte()
                    buf[p++] = (length and 0xFF).toByte()
                }
                else -> {
                    buf[p++] = (0x80 or 127).toByte()
                    val lenLong = length.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        buf[p++] = ((lenLong ushr shift) and 0xFF).toByte()
                    }
                }
            }
            val maskInt = ThreadLocalRandom.current().nextInt()
            val m0 = (maskInt ushr 24) and 0xFF
            val m1 = (maskInt ushr 16) and 0xFF
            val m2 = (maskInt ushr 8) and 0xFF
            val m3 = maskInt and 0xFF
            buf[p++] = m0.toByte()
            buf[p++] = m1.toByte()
            buf[p++] = m2.toByte()
            buf[p++] = m3.toByte()

            if (length > 0) {
                AmirProtocol.fusedXorAndMaskCopy(
                    src = src,
                    srcOff = srcOff,
                    dst = buf,
                    dstOff = p,
                    length = length,
                    amirKey = amirKey,
                    m0 = m0,
                    m1 = m1,
                    m2 = m2,
                    m3 = m3
                )
            }
            // Single direct write into SSLSocket (no redundant BufferedOutputStream memcpy)
            rawOutput.write(buf, 0, totalLen)
        }
    }

    private fun readBinaryMessage(decryptWithKey: ByteArray?): ByteArray? {
        var fragmented: ByteArrayOutputStream? = null
        while (!closed.get()) {
            val b0 = input.read()
            if (b0 == -1) return null
            val b1 = input.read()
            if (b1 == -1) return null

            val fin = (b0 and 0x80) != 0
            val opcode = b0 and 0x0F
            val masked = (b1 and 0x80) != 0
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) {
                val h = readByteOrEof()
                val l = readByteOrEof()
                len = ((h shl 8) or l).toLong()
            } else if (len == 127L) {
                len = 0L
                for (i in 0 until 8) {
                    len = (len shl 8) or readByteOrEof().toLong()
                }
            }
            if (len < 0L || len > 16L * 1024L * 1024L) {
                throw IOException("Invalid WebSocket frame length: $len")
            }
            val payloadLen = len.toInt()
            val mask = if (masked) {
                byteArrayOf(
                    readByteOrEof().toByte(),
                    readByteOrEof().toByte(),
                    readByteOrEof().toByte(),
                    readByteOrEof().toByte()
                )
            } else {
                null
            }

            val payload = ByteArray(payloadLen)
            if (payloadLen > 0) {
                readFully(payload, payloadLen)
                if (mask != null) {
                    for (i in 0 until payloadLen) {
                        payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                    }
                }
            }

            when (opcode) {
                0x8 -> return null // Close
                0x9 -> { // Ping -> reply Pong
                    runCatching { writeFrameLocked(0xA, payload, 0, payloadLen, null) }
                }
                0xA -> { // Pong
                }
                0x2, 0x0 -> { // Binary or Continuation
                    if (fin && fragmented == null) {
                        if (decryptWithKey != null && payloadLen > 0) {
                            AmirProtocol.xorInPlace(payload, 0, payloadLen, decryptWithKey)
                            VpnStateStore.addRx(payloadLen.toLong())
                        }
                        return payload
                    } else {
                        val acc = fragmented ?: ByteArrayOutputStream(maxOf(payloadLen * 2, 4096)).also {
                            fragmented = it
                        }
                        acc.write(payload)
                        if (fin) {
                            val full = acc.toByteArray()
                            if (decryptWithKey != null && full.isNotEmpty()) {
                                AmirProtocol.xorInPlace(full, 0, full.size, decryptWithKey)
                                VpnStateStore.addRx(full.size.toLong())
                            }
                            return full
                        }
                    }
                }
            }
        }
        return null
    }

    private fun readByteOrEof(): Int {
        val v = input.read()
        if (v == -1) throw EOFException("Unexpected EOF on WebSocket stream")
        return v
    }

    private fun readFully(dst: ByteArray, length: Int) {
        var off = 0
        while (off < length) {
            val n = input.read(dst, off, length - off)
            if (n <= 0) throw EOFException("Unexpected EOF reading WebSocket payload")
            off += n
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { socket.close() }
            if (countedAsTunnel.compareAndSet(true, false)) {
                VpnStateStore.onTunnelClosed()
            }
        }
    }
}

/**
 * Direct BoringSSL dialer matching Rust main.rs:
 * - Tries CLEAN_IP first (with SNI & Host = WORKER_HOST), falls back to WORKER_URL on failure
 * - Shared SSLContext enables automatic BoringSSL TLS 1.3 session resumption (1-RTT reconnects)
 * - Zero duplicate allocations, direct SSLSocket writes, full Linux TCP autotuning
 */
class DirectAmirDialer(
    private val socketProtector: ((Socket) -> Boolean)? = null
) {
    companion object {
        private const val CLEAN_CONNECT_TIMEOUT_MS = 5_000
        private const val DIRECT_CONNECT_TIMEOUT_MS = 15_000
        private const val ACK_TIMEOUT_MS = 10_000
        private const val INPUT_BUFFER_BYTES = AmirProtocol.STREAM_BUFFER
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    }

    private val sslSocketFactory: SSLSocketFactory = SSLContext.getInstance("TLS").apply {
        init(null, null, null)
    }.socketFactory

    fun openTunnel(
        profile: VpnProfile,
        targetHost: String,
        targetPort: Int,
        countAsActiveTunnel: Boolean = true
    ): DirectAmirSession {
        val normalizedUrl = AmirConfigCodec.normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val uri = URI(normalizedUrl)
        val isTls = uri.scheme.equals("wss", true) || uri.scheme.equals("https", true)
        val urlHost = uri.host?.takeIf { it.isNotBlank() } ?: profile.workerHost.trim()
        val sniHost = profile.workerHost.trim().ifEmpty { urlHost }
        val port = if (uri.port > 0) uri.port else if (isTls) 443 else 80
        val pathAndQuery = buildString {
            append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
            if (!uri.rawQuery.isNullOrEmpty()) {
                append('?').append(uri.rawQuery)
            }
        }
        val rng = ThreadLocalRandom.current()
        val subprotos = profile.subprotocolList
        val subproto = subprotos[rng.nextInt(subprotos.size)]
        val cleanIps = profile.cleanIpList

        var cleanError: Exception? = null
        if (profile.useCleanIp && cleanIps.isNotEmpty()) {
            val cleanIp = cleanIps[rng.nextInt(cleanIps.size)]
            try {
                return dialAndHandshake(
                    dialHost = cleanIp,
                    sniHost = sniHost,
                    port = port,
                    pathAndQuery = pathAndQuery,
                    isTls = isTls,
                    subprotocol = subproto,
                    uuid = profile.uuid.trim(),
                    targetHost = targetHost,
                    targetPort = targetPort,
                    connectTimeoutMs = CLEAN_CONNECT_TIMEOUT_MS,
                    viaCleanIp = true,
                    routeLabel = "Clean IP ($cleanIp)",
                    countAsActiveTunnel = countAsActiveTunnel
                )
            } catch (e: Exception) {
                cleanError = e
            }
        }

        return try {
            dialAndHandshake(
                dialHost = urlHost,
                sniHost = sniHost,
                port = port,
                pathAndQuery = pathAndQuery,
                isTls = isTls,
                subprotocol = subproto,
                uuid = profile.uuid.trim(),
                targetHost = targetHost,
                targetPort = targetPort,
                connectTimeoutMs = DIRECT_CONNECT_TIMEOUT_MS,
                viaCleanIp = false,
                routeLabel = "Direct ($sniHost)",
                countAsActiveTunnel = countAsActiveTunnel
            )
        } catch (directError: Exception) {
            if (cleanError != null) {
                throw IOException("CleanIP failed (${cleanError.message}); Direct failed (${directError.message})", directError)
            }
            throw directError
        }
    }

    /**
     * Measures true end-to-end AMIR tunnel latency using 8.8.8.8:443 handshake.
     */
    fun measureLatency(profile: VpnProfile): Result<PingResult> {
        return runCatching {
            val start = System.currentTimeMillis()
            val session = openTunnel(
                profile = profile,
                targetHost = "8.8.8.8",
                targetPort = 443,
                countAsActiveTunnel = false
            )
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val viaClean = session.viaCleanIp
            val route = session.routeLabel
            session.close()
            PingResult(latencyMs = elapsed, viaCleanIp = viaClean, endpoint = route)
        }
    }

    /**
     * Real Delay test (HTTP 204 over the encrypted AMIR tunnel):
     * Opens a tunnel to connectivitycheck.gstatic.com:80, sends a real HTTP/1.1 /generate_204
     * request inside the AMIR session, and validates the HTTP response to confirm live egress.
     */
    fun measureRealDelay(profile: VpnProfile, timeoutMs: Int = 8_000): Result<PingResult> {
        return runCatching {
            val start = System.currentTimeMillis()
            val session = openTunnel(
                profile = profile,
                targetHost = "connectivitycheck.gstatic.com",
                targetPort = 80,
                countAsActiveTunnel = false
            )
            try {
                session.setReadTimeout(timeoutMs)
                val req = (
                    "GET /generate_204 HTTP/1.1\r\n" +
                        "Host: connectivitycheck.gstatic.com\r\n" +
                        "User-Agent: Mozilla/5.0\r\n" +
                        "Connection: close\r\n\r\n"
                    ).toByteArray(Charsets.US_ASCII)
                if (!session.sendPlaintext(req, 0, req.size)) {
                    throw IOException("Failed to send HTTP 204 probe")
                }
                val respBytes = session.readPlaintext()
                    ?: throw IOException("No HTTP response from test endpoint")
                val head = String(respBytes, 0, minOf(respBytes.size, 64), Charsets.US_ASCII)
                if (!head.startsWith("HTTP/")) {
                    throw IOException("Unexpected response: ${head.take(24)}")
                }
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                PingResult(
                    latencyMs = elapsed,
                    viaCleanIp = session.viaCleanIp,
                    endpoint = session.routeLabel
                )
            } finally {
                session.close()
            }
        }
    }

    private fun dialAndHandshake(
        dialHost: String,
        sniHost: String,
        port: Int,
        pathAndQuery: String,
        isTls: Boolean,
        subprotocol: String,
        uuid: String,
        targetHost: String,
        targetPort: Int,
        connectTimeoutMs: Int,
        viaCleanIp: Boolean,
        routeLabel: String,
        countAsActiveTunnel: Boolean
    ): DirectAmirSession {
        val rawSocket = Socket()
        var activeSocket: Socket = rawSocket
        try {
            // Protect socket BEFORE connect() so it never loops back into Android TUN
            socketProtector?.invoke(rawSocket)
            rawSocket.tcpNoDelay = true
            rawSocket.keepAlive = true

            val literalV4 = AmirProtocol.parseIpv4Literal(dialHost)
            val literalV6 = if (literalV4 == null) AmirProtocol.parseIpv6Literal(dialHost) else null
            val dialAddr = when {
                literalV4 != null -> InetAddress.getByAddress(dialHost, literalV4)
                literalV6 != null -> InetAddress.getByAddress(dialHost, literalV6)
                else -> InetAddress.getByName(dialHost)
            }
            rawSocket.connect(InetSocketAddress(dialAddr, port), connectTimeoutMs)
            rawSocket.soTimeout = connectTimeoutMs

            if (isTls) {
                val sslSocket = sslSocketFactory.createSocket(rawSocket, sniHost, port, true) as SSLSocket
                activeSocket = sslSocket
                sslSocket.tcpNoDelay = true
                sslSocket.soTimeout = connectTimeoutMs
                val params = sslSocket.sslParameters
                if (AmirProtocol.parseIpv4Literal(sniHost) == null && AmirProtocol.parseIpv6Literal(sniHost) == null) {
                    params.serverNames = listOf(SNIHostName(sniHost))
                }
                params.endpointIdentificationAlgorithm = "HTTPS"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    params.applicationProtocols = arrayOf("http/1.1")
                }
                sslSocket.sslParameters = params
                sslSocket.startHandshake()
            }

            val input = BufferedInputStream(activeSocket.getInputStream(), INPUT_BUFFER_BYTES)
            val rawOutput = activeSocket.getOutputStream()

            // Minimal RFC 6455 HTTP/1.1 Upgrade matching tokio-tungstenite in main.rs
            val wsKeyBytes = ByteArray(16).also { ThreadLocalRandom.current().nextBytes(it) }
            val wsKey = Base64.encodeToString(wsKeyBytes, Base64.NO_WRAP)
            val hostHeader = if ((isTls && port == 443) || (!isTls && port == 80)) sniHost else "$sniHost:$port"
            val req = buildString(256) {
                append("GET ").append(pathAndQuery).append(" HTTP/1.1\r\n")
                append("Host: ").append(hostHeader).append("\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                append("Sec-WebSocket-Protocol: ").append(subprotocol).append("\r\n")
                append("\r\n")
            }
            rawOutput.write(req.toByteArray(Charsets.US_ASCII))
            rawOutput.flush()

            val statusLine = readHttpLine(input)
                ?: throw IOException("Empty WebSocket upgrade response")
            if (!statusLine.contains(" 101")) {
                throw IOException("WebSocket upgrade rejected: $statusLine")
            }
            var acceptHeader: String? = null
            while (true) {
                val line = readHttpLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0 && line.substring(0, colon).equals("Sec-WebSocket-Accept", ignoreCase = true)) {
                    acceptHeader = line.substring(colon + 1).trim()
                }
            }
            val expectedAccept = Base64.encodeToString(
                MessageDigest.getInstance("SHA-1").digest((wsKey + WS_GUID).toByteArray(Charsets.US_ASCII)),
                Base64.NO_WRAP
            )
            if (acceptHeader != null && acceptHeader != expectedAccept) {
                throw IOException("Invalid Sec-WebSocket-Accept header")
            }

            // Single DirectAmirSession allocation reused for handshake + streaming
            val initFrame = AmirProtocol.buildInitFrame(uuid, targetHost, targetPort)
            val session = DirectAmirSession(
                socket = activeSocket,
                input = input,
                rawOutput = rawOutput,
                key = initFrame.key,
                viaCleanIp = viaCleanIp,
                routeLabel = routeLabel
            )
            activeSocket.soTimeout = ACK_TIMEOUT_MS
            session.sendRawBinary(initFrame.payload)
            val ack = session.readRawBinary()
                ?: throw IOException("Worker closed before AMIR ACK")
            if (!AmirProtocol.verifyAck(ack, initFrame.key)) {
                throw IOException("Invalid AMIR HMAC ACK")
            }

            activeSocket.soTimeout = 0
            if (countAsActiveTunnel) {
                session.markActiveTunnel()
            }
            return session
        } catch (e: Exception) {
            runCatching { activeSocket.close() }
            runCatching { rawSocket.close() }
            throw e
        }
    }

    private fun readHttpLine(input: BufferedInputStream): String? {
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
            if (sb.length < 4096) {
                sb.append(b.toChar())
            }
        }
    }
}
