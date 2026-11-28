package com.example.vpn

import com.example.data.VpnStateStore
import com.example.model.LogLevel
import com.example.model.VpnProfile
import kotlinx.coroutines.CoroutineScope
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unbounded cached-thread-pool SOCKS5 server on 127.0.0.1:<socksPort> (default 40446),
 * matching Rust main.rs 1:1 with zero Dispatchers.IO 64-thread starvation.
 */
class Socks5ProxyServer(
    private val profile: VpnProfile,
    private val dialer: DirectAmirDialer,
    @Suppress("UNUSED_PARAMETER") private val scope: CoroutineScope
) {
    companion object {
        private const val HANDSHAKE_TIMEOUT_MS = 5_000
        private const val LOCAL_BUF_BYTES = AmirProtocol.STREAM_BUFFER
    }

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var executor: ExecutorService? = null
    private val running = AtomicBoolean(false)
    private val threadCounter = AtomicInteger(1)

    val listenEndpoint: String
        get() = "127.0.0.1:${profile.socksPort}"

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val pool = Executors.newCachedThreadPool(ThreadFactory { r ->
            Thread(r, "palang-socks-${threadCounter.getAndIncrement()}").apply { isDaemon = true }
        })
        executor = pool

        val ss = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), profile.socksPort), 256)
        }
        serverSocket = ss
        VpnStateStore.log(LogLevel.SUCCESS, "SOCKS5", "Listening on $listenEndpoint (direct Telegram-ready)")

        acceptThread = Thread({
            while (running.get()) {
                val client = try {
                    ss.accept()
                } catch (_: IOException) {
                    if (!running.get()) break
                    continue
                }
                if (!running.get()) {
                    runCatching { client.close() }
                    break
                }
                runCatching {
                    pool.execute { handleClient(client, pool) }
                }.onFailure {
                    runCatching { client.close() }
                }
            }
        }, "palang-socks-accept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        executor?.shutdownNow()
        executor = null
    }

    private fun handleClient(socket: Socket, pool: ExecutorService) {
        var session: DirectAmirSession? = null
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val rawIn = BufferedInputStream(socket.getInputStream(), LOCAL_BUF_BYTES)
            val dataIn = DataInputStream(rawIn)
            val rawOut = BufferedOutputStream(socket.getOutputStream(), LOCAL_BUF_BYTES)

            val target = socks5Handshake(dataIn, rawOut) ?: return
            socket.soTimeout = 0

            val (host, port) = target
            val activeSession = dialer.openTunnel(profile, host, port)
            session = activeSession

            rawOut.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            rawOut.flush()

            val downDone = CountDownLatch(1)

            // Upstream: local TCP -> AMIR WebSocket (randomized 32-64 KB frames; never closes WS on client TCP FIN!)
            val upFuture = pool.submit {
                val buf = ByteArray(AmirProtocol.MAX_CHUNK)
                try {
                    while (running.get() && activeSession.isOpen) {
                        val targetLen = AmirProtocol.randomChunkSize()
                        val n = rawIn.read(buf, 0, targetLen)
                        if (n <= 0) {
                            // Client TCP half-closed (FIN) — keep WS open so server's HTTP 200 OK arrives!
                            break
                        }
                        if (!activeSession.sendPlaintext(buf, 0, n)) {
                            activeSession.close()
                            break
                        }
                    }
                } catch (_: IOException) {
                    activeSession.close()
                }
            }

            // Downstream: AMIR WebSocket -> local TCP (hybrid flush: 0ms interactive + batched bulk)
            pool.execute {
                var pendingFlush = 0
                val flushThreshold = AmirProtocol.MAX_CHUNK / 2
                try {
                    while (running.get() && activeSession.isOpen) {
                        val data = activeSession.readPlaintext() ?: break
                        if (data.isEmpty()) continue
                        rawOut.write(data)
                        pendingFlush += data.size
                        if (pendingFlush >= flushThreshold || !activeSession.hasBufferedInput()) {
                            rawOut.flush()
                            pendingFlush = 0
                        }
                    }
                } catch (_: IOException) {
                } finally {
                    runCatching { rawOut.flush() }
                    runCatching { socket.shutdownOutput() }
                    activeSession.close()
                    downDone.countDown()
                }
            }

            downDone.await()
            upFuture.cancel(true)
        } catch (_: Exception) {
        } finally {
            session?.close()
            runCatching { socket.close() }
        }
    }

    private fun socks5Handshake(
        input: DataInputStream,
        output: BufferedOutputStream
    ): Pair<String, Int>? {
        val ver = input.readUnsignedByte()
        if (ver != 5) return null
        val nMethods = input.readUnsignedByte()
        val methods = ByteArray(nMethods)
        input.readFully(methods)

        output.write(byteArrayOf(5, 0))
        output.flush()

        val reqVer = input.readUnsignedByte()
        val cmd = input.readUnsignedByte()
        input.readUnsignedByte() // RSV
        val atyp = input.readUnsignedByte()
        if (reqVer != 5 || cmd != 1) return null

        val host = when (atyp) {
            1 -> {
                val a = ByteArray(4)
                input.readFully(a)
                "${a[0].toInt() and 0xFF}.${a[1].toInt() and 0xFF}.${a[2].toInt() and 0xFF}.${a[3].toInt() and 0xFF}"
            }
            3 -> {
                val len = input.readUnsignedByte()
                val hb = ByteArray(len)
                input.readFully(hb)
                String(hb, Charsets.UTF_8)
            }
            4 -> {
                val a = ByteArray(16)
                input.readFully(a)
                InetAddress.getByAddress(a).hostAddress ?: return null
            }
            else -> return null
        }
        val port = input.readUnsignedShort()
        return host to port
    }
}
