package com.example.vpn

import com.example.data.VpnStateStore
import com.example.model.LogLevel
import com.example.model.UpstreamProxyConfig
import com.example.model.UpstreamProxyType
import com.example.model.VpnProfile
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bidirectional stream handle opened by [HttpProxyServer] over either the
 * direct Kotlin [DirectAmirDialer] or the local Native Rust SOCKS5 server.
 */
interface ProxyTunnelChannel {
    val isOpen: Boolean
    fun write(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Boolean
    fun read(): ByteArray?
    fun hasBufferedInput(): Boolean = false
    fun close()
}

internal class DirectAmirTunnelChannel(
    private val session: DirectAmirSession
) : ProxyTunnelChannel {
    override val isOpen: Boolean get() = session.isOpen
    override fun write(data: ByteArray, offset: Int, length: Int): Boolean =
        session.sendPlaintext(data, offset, length)
    override fun read(): ByteArray? = session.readPlaintext()
    override fun hasBufferedInput(): Boolean = session.hasBufferedInput()
    override fun close() = session.close()
}

internal class DirectSocketTunnelChannel(
    private val socket: Socket
) : ProxyTunnelChannel {
    private val input = BufferedInputStream(socket.getInputStream(), AmirProtocol.STREAM_BUFFER)
    private val output = socket.getOutputStream()
    private val buf = ByteArray(AmirProtocol.CHUNK_SIZE)
    private val closed = AtomicBoolean(false)

    override val isOpen: Boolean get() = !closed.get() && !socket.isClosed

    override fun write(data: ByteArray, offset: Int, length: Int): Boolean {
        if (closed.get() || length <= 0) return false
        return try {
            output.write(data, offset, length)
            output.flush()
            true
        } catch (_: IOException) {
            close()
            false
        }
    }

    override fun read(): ByteArray? {
        if (closed.get()) return null
        return try {
            val n = input.read(buf, 0, buf.size)
            if (n <= 0) null else buf.copyOf(n)
        } catch (_: IOException) {
            null
        }
    }

    override fun hasBufferedInput(): Boolean = runCatching { input.available() > 0 }.getOrDefault(false)

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { socket.close() }
        }
    }

    companion object {
        fun open(
            host: String,
            port: Int,
            socketProtector: (Socket) -> Boolean = { WorkerVpnService.protectSocket(it) },
            timeoutMs: Int = 5_000
        ): DirectSocketTunnelChannel {
            val sock = IranBypassRules.openDirectSocket(host, port, socketProtector, timeoutMs)
            return DirectSocketTunnelChannel(sock)
        }
    }
}

internal class LocalSocks5TunnelChannel(
    private val socket: Socket
) : ProxyTunnelChannel {
    private val input = BufferedInputStream(socket.getInputStream(), AmirProtocol.STREAM_BUFFER)
    private val output = socket.getOutputStream()
    private val buf = ByteArray(AmirProtocol.CHUNK_SIZE)
    private val closed = AtomicBoolean(false)

    override val isOpen: Boolean get() = !closed.get() && !socket.isClosed

    override fun write(data: ByteArray, offset: Int, length: Int): Boolean {
        if (closed.get() || length <= 0) return false
        return try {
            output.write(data, offset, length)
            output.flush()
            true
        } catch (_: IOException) {
            close()
            false
        }
    }

    override fun read(): ByteArray? {
        if (closed.get()) return null
        return try {
            val n = input.read(buf, 0, buf.size)
            if (n <= 0) null else buf.copyOf(n)
        } catch (_: IOException) {
            null
        }
    }

    override fun hasBufferedInput(): Boolean = runCatching { input.available() > 0 }.getOrDefault(false)

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { socket.close() }
        }
    }

    companion object {
        fun open(localSocksPort: Int, targetHost: String, targetPort: Int, timeoutMs: Int = 6_000): LocalSocks5TunnelChannel {
            val sock = Socket()
            try {
                sock.tcpNoDelay = true
                sock.keepAlive = true
                sock.connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"), localSocksPort), timeoutMs)
                sock.soTimeout = timeoutMs
                UpstreamProxyConnector.establishTunnel(
                    socket = sock,
                    upstream = UpstreamProxyConfig(
                        enabled = true,
                        type = UpstreamProxyType.SOCKS5,
                        host = "127.0.0.1",
                        port = localSocksPort
                    ),
                    targetHost = targetHost,
                    targetPort = targetPort
                )
                sock.soTimeout = 0
                return LocalSocks5TunnelChannel(sock)
            } catch (e: Exception) {
                runCatching { sock.close() }
                throw e
            }
        }
    }
}

internal data class ParsedHttpProxyRequest(
    val isConnect: Boolean,
    val targetHost: String,
    val targetPort: Int,
    val rewrittenHead: ByteArray? // non-null for non-CONNECT plain HTTP requests
)

/**
 * Local HTTP/HTTPS Proxy server on port 40445 (default), respecting [allowLan].
 * Supports both HTTPS `CONNECT host:port` tunneling and plain HTTP proxy forwarding.
 */
class HttpProxyServer(
    val listenPort: Int = VpnProfile.DEFAULT_HTTP_PORT,
    private val allowLan: Boolean = false,
    private val openChannel: (host: String, port: Int) -> ProxyTunnelChannel
) {
    companion object {
        private const val HANDSHAKE_TIMEOUT_MS = 5_000
        private const val LOCAL_BUF_BYTES = AmirProtocol.STREAM_BUFFER
        private const val MAX_HEADER_BYTES = 32 * 1024
        private const val MAX_HEADER_LINES = 128

        internal fun parseRequest(requestLine: String, headerLines: List<String>): ParsedHttpProxyRequest? {
            val parts = requestLine.trim().split(Regex("\\s+"))
            if (parts.size < 3) return null
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val version = parts[2]
            if (!version.startsWith("HTTP/", ignoreCase = true)) return null

            if (method == "CONNECT") {
                val (host, port) = parseAuthority(rawTarget, defaultPort = 443) ?: return null
                return ParsedHttpProxyRequest(
                    isConnect = true,
                    targetHost = host,
                    targetPort = port,
                    rewrittenHead = null
                )
            }

            // Plain HTTP request (GET http://example.com:8080/path?q=1 HTTP/1.1 or origin-form + Host header)
            var targetHost = ""
            var targetPort = 80
            var originTarget = rawTarget

            if (rawTarget.startsWith("http://", ignoreCase = true) ||
                rawTarget.startsWith("https://", ignoreCase = true)
            ) {
                val uri = runCatching { URI(rawTarget) }.getOrNull() ?: return null
                val h = uri.host?.trim().orEmpty()
                if (h.isEmpty()) return null
                targetHost = h.removePrefix("[").removeSuffix("]")
                targetPort = if (uri.port > 0) {
                    uri.port
                } else if (uri.scheme.equals("https", ignoreCase = true)) {
                    443
                } else {
                    80
                }
                val path = uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
                val query = uri.rawQuery?.let { "?$it" }.orEmpty()
                originTarget = path + query
            } else {
                val hostHeader = headerLines.firstOrNull { line ->
                    val colon = line.indexOf(':')
                    colon > 0 && line.substring(0, colon).trim().equals("Host", ignoreCase = true)
                }?.substringAfter(':')?.trim().orEmpty()
                val parsed = parseAuthority(hostHeader, defaultPort = 80) ?: return null
                targetHost = parsed.first
                targetPort = parsed.second
                if (!originTarget.startsWith("/")) {
                    originTarget = "/$originTarget"
                }
            }

            var hasHostHeader = false
            val rebuilt = StringBuilder(512)
            rebuilt.append(method).append(' ').append(originTarget).append(' ').append(version).append("\r\n")
            for (line in headerLines) {
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                val name = line.substring(0, colon).trim()
                if (name.equals("Proxy-Connection", ignoreCase = true) ||
                    name.equals("Proxy-Authorization", ignoreCase = true) ||
                    name.equals("Connection", ignoreCase = true)
                ) {
                    continue
                }
                if (name.equals("Host", ignoreCase = true)) {
                    hasHostHeader = true
                }
                rebuilt.append(line).append("\r\n")
            }
            if (!hasHostHeader) {
                val hostFmt = if (targetHost.contains(':')) "[$targetHost]" else targetHost
                val hostVal = if (targetPort == 80) hostFmt else "$hostFmt:$targetPort"
                rebuilt.append("Host: ").append(hostVal).append("\r\n")
            }
            rebuilt.append("Connection: close\r\n\r\n")

            return ParsedHttpProxyRequest(
                isConnect = false,
                targetHost = targetHost,
                targetPort = targetPort,
                rewrittenHead = rebuilt.toString().toByteArray(Charsets.ISO_8859_1)
            )
        }

        internal fun parseAuthority(raw: String, defaultPort: Int): Pair<String, Int>? {
            val s = raw.trim()
            if (s.isEmpty()) return null
            if (s.startsWith('[')) {
                val close = s.indexOf(']')
                if (close <= 1) return null
                val host = s.substring(1, close).trim()
                if (host.isEmpty()) return null
                val rest = s.substring(close + 1)
                val port = if (rest.startsWith(':')) {
                    rest.substring(1).toIntOrNull() ?: return null
                } else {
                    defaultPort
                }
                return if (port in 1..65535) host to port else null
            }
            val lastColon = s.lastIndexOf(':')
            return if (lastColon > 0 && s.indexOf(':') == lastColon) {
                val host = s.substring(0, lastColon).trim()
                val port = s.substring(lastColon + 1).toIntOrNull() ?: return null
                if (host.isNotEmpty() && port in 1..65535) host to port else null
            } else {
                s to defaultPort
            }
        }
    }

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var executor: ExecutorService? = null
    private val running = AtomicBoolean(false)
    private val threadCounter = AtomicInteger(1)
    private val activeClients = ConcurrentHashMap.newKeySet<Socket>()
    private val activeChannels = ConcurrentHashMap.newKeySet<ProxyTunnelChannel>()

    val bindHost: String
        get() = if (allowLan) "0.0.0.0" else "127.0.0.1"

    val listenEndpoint: String
        get() = "$bindHost:$listenPort"

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val pool = Executors.newCachedThreadPool(ThreadFactory { r ->
            Thread(r, "palang-http-${threadCounter.getAndIncrement()}").apply { isDaemon = true }
        })
        executor = pool

        val bindAddr = InetSocketAddress(InetAddress.getByName(bindHost), listenPort)
        var boundSocket: ServerSocket? = null
        var lastBindErr: Exception? = null
        for (attempt in 0 until 10) {
            val candidate = ServerSocket()
            try {
                candidate.reuseAddress = true
                candidate.bind(bindAddr, 256)
                boundSocket = candidate
                break
            } catch (e: BindException) {
                runCatching { candidate.close() }
                lastBindErr = e
                if (attempt < 9) {
                    runCatching { Thread.sleep(80L) }
                }
            } catch (e: Exception) {
                runCatching { candidate.close() }
                running.set(false)
                pool.shutdownNow()
                executor = null
                throw e
            }
        }
        val ss = boundSocket ?: run {
            running.set(false)
            pool.shutdownNow()
            executor = null
            throw lastBindErr ?: IOException("Unable to bind HTTP proxy on $listenEndpoint")
        }
        serverSocket = ss
        val scopeLabel = if (allowLan) "LAN + local" else "local"
        VpnStateStore.log(LogLevel.SUCCESS, "HTTP", "Listening on $listenEndpoint ($scopeLabel)")

        acceptThread = Thread({
            while (running.get()) {
                val client = try {
                    ss.accept()
                } catch (_: IOException) {
                    if (!running.get()) break
                    continue
                }
                if (!running.get()) {
                    abortSocket(client)
                    break
                }
                runCatching {
                    pool.execute { handleClient(client, pool) }
                }.onFailure {
                    abortSocket(client)
                }
            }
        }, "palang-http-accept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        val ss = serverSocket
        serverSocket = null
        runCatching { ss?.close() }

        val channelsSnapshot = activeChannels.toList()
        activeChannels.clear()
        channelsSnapshot.forEach { ch -> runCatching { ch.close() } }

        val clientsSnapshot = activeClients.toList()
        activeClients.clear()
        clientsSnapshot.forEach { sock -> abortSocket(sock) }

        val t = acceptThread
        acceptThread = null
        t?.interrupt()
        if (t != null && t !== Thread.currentThread()) {
            runCatching { t.join(250L) }
        }

        val pool = executor
        executor = null
        pool?.shutdownNow()
        runCatching { pool?.awaitTermination(200L, TimeUnit.MILLISECONDS) }
    }

    private fun abortSocket(socket: Socket) {
        runCatching { socket.setSoLinger(true, 0) }
        runCatching { socket.close() }
    }

    private fun handleClient(socket: Socket, pool: ExecutorService) {
        activeClients.add(socket)
        if (!running.get()) {
            activeClients.remove(socket)
            abortSocket(socket)
            return
        }
        var channel: ProxyTunnelChannel? = null
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val rawIn = BufferedInputStream(socket.getInputStream(), LOCAL_BUF_BYTES)
            val rawOut = BufferedOutputStream(socket.getOutputStream(), LOCAL_BUF_BYTES)

            val requestLine = readHttpLine(rawIn, MAX_HEADER_BYTES) ?: return
            if (!running.get()) return
            var totalRead = requestLine.length
            val headerLines = ArrayList<String>(16)
            while (headerLines.size < MAX_HEADER_LINES && totalRead < MAX_HEADER_BYTES) {
                val line = readHttpLine(rawIn, MAX_HEADER_BYTES - totalRead) ?: break
                if (line.isEmpty()) break
                headerLines.add(line)
                totalRead += line.length + 2
            }

            val parsed = parseRequest(requestLine, headerLines)
            if (parsed == null) {
                writeSimpleError(rawOut, "400 Bad Request")
                return
            }

            socket.soTimeout = 0
            val activeChannel = try {
                openChannel(parsed.targetHost, parsed.targetPort)
            } catch (_: Exception) {
                writeSimpleError(rawOut, "502 Bad Gateway")
                return
            }
            channel = activeChannel
            activeChannels.add(activeChannel)
            if (!running.get()) {
                activeChannel.close()
                return
            }

            if (parsed.isConnect) {
                rawOut.write("HTTP/1.1 200 Connection Established\r\nProxy-Agent: PalaNG\r\n\r\n".toByteArray(Charsets.US_ASCII))
                rawOut.flush()
            } else {
                val headBytes = parsed.rewrittenHead ?: return
                if (!activeChannel.write(headBytes, 0, headBytes.size)) {
                    writeSimpleError(rawOut, "502 Bad Gateway")
                    return
                }
            }

            val downDone = CountDownLatch(1)

            val upFuture = pool.submit {
                val buf = ByteArray(AmirProtocol.CHUNK_SIZE)
                try {
                    while (running.get() && activeChannel.isOpen) {
                        val n = rawIn.read(buf, 0, buf.size)
                        if (n <= 0) break
                        if (!activeChannel.write(buf, 0, n)) {
                            activeChannel.close()
                            break
                        }
                    }
                } catch (_: IOException) {
                    activeChannel.close()
                }
            }

            pool.execute {
                var pendingFlush = 0
                val flushThreshold = AmirProtocol.MAX_CHUNK / 2
                try {
                    while (running.get() && activeChannel.isOpen) {
                        val data = activeChannel.read() ?: break
                        if (data.isEmpty()) continue
                        rawOut.write(data)
                        pendingFlush += data.size
                        if (pendingFlush >= flushThreshold || !activeChannel.hasBufferedInput()) {
                            rawOut.flush()
                            pendingFlush = 0
                        }
                    }
                } catch (_: IOException) {
                } finally {
                    runCatching { rawOut.flush() }
                    runCatching { socket.shutdownOutput() }
                    activeChannel.close()
                    downDone.countDown()
                }
            }

            downDone.await()
            upFuture.cancel(true)
        } catch (_: Exception) {
        } finally {
            channel?.let {
                activeChannels.remove(it)
                runCatching { it.close() }
            }
            activeClients.remove(socket)
            if (!running.get()) {
                abortSocket(socket)
            } else {
                runCatching { socket.close() }
            }
        }
    }

    private fun writeSimpleError(out: BufferedOutputStream, status: String) {
        runCatching {
            val resp = "HTTP/1.1 $status\r\nConnection: close\r\nContent-Length: 0\r\n\r\n"
            out.write(resp.toByteArray(Charsets.US_ASCII))
            out.flush()
        }
    }

    private fun readHttpLine(input: BufferedInputStream, limit: Int): String? {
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
            if (sb.length < limit) {
                sb.append(b.toChar())
            }
        }
    }
}
