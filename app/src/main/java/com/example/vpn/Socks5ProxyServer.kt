package com.example.vpn

import com.example.data.VpnStateStore
import com.example.model.LogLevel
import com.example.model.VpnProfile
import kotlinx.coroutines.CoroutineScope
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unbounded cached-thread-pool SOCKS5 server on 127.0.0.1:<socksPort> (default 40446),
 * matching Rust main.rs 1:1 with zero Dispatchers.IO 64-thread starvation.
 */
class Socks5ProxyServer(
    private val profile: VpnProfile,
    private val dialer: DirectAmirDialer,
    @Suppress("UNUSED_PARAMETER") private val scope: CoroutineScope,
    val listenPort: Int = profile.socksPort,
    private val allowLan: Boolean = false,
    private val bypassIran: Boolean = false,
    private val socketProtector: (Socket) -> Boolean = { WorkerVpnService.protectSocket(it) }
) {
    companion object {
        private const val HANDSHAKE_TIMEOUT_MS = 3_000
        private const val LOCAL_BUF_BYTES = AmirProtocol.STREAM_BUFFER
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
            Thread(r, "palang-socks-${threadCounter.getAndIncrement()}").apply { isDaemon = true }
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
            throw lastBindErr ?: IOException("Unable to bind SOCKS5 on $listenEndpoint")
        }
        serverSocket = ss
        val scopeLabel = if (allowLan) "LAN + local" else "direct Telegram-ready"
        VpnStateStore.log(LogLevel.SUCCESS, "SOCKS5", "Listening on $listenEndpoint ($scopeLabel)")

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
        }, "palang-socks-accept").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        val ss = serverSocket
        serverSocket = null
        runCatching { ss?.close() }

        // Force-close every active upstream/downstream tunnel channel immediately
        val channelsSnapshot = activeChannels.toList()
        activeChannels.clear()
        channelsSnapshot.forEach { ch -> runCatching { ch.close() } }

        // Abort every live local client socket with RST (SO_LINGER=0) so blocking reads
        // unblock instantly and no TIME_WAIT sockets hold the local port after disconnect.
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
            val dataIn = DataInputStream(rawIn)
            val rawOut = BufferedOutputStream(socket.getOutputStream(), LOCAL_BUF_BYTES)

            val target = socks5Handshake(dataIn, rawOut) ?: return
            if (!running.get()) return
            socket.soTimeout = 0

            val (host, port) = target
            val activeChannel: ProxyTunnelChannel = if (bypassIran && IranBypassRules.shouldBypassHost(host)) {
                DirectSocketTunnelChannel.open(host, port, socketProtector)
            } else {
                DirectAmirTunnelChannel(dialer.openTunnel(profile, host, port))
            }
            channel = activeChannel
            activeChannels.add(activeChannel)
            if (!running.get()) {
                activeChannel.close()
                return
            }

            rawOut.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            rawOut.flush()

            val downDone = CountDownLatch(1)

            // Upstream: local TCP -> AMIR WebSocket or Direct bypassed socket
            val upFuture = pool.submit {
                val buf = ByteArray(AmirProtocol.CHUNK_SIZE)
                try {
                    while (running.get() && activeChannel.isOpen) {
                        val n = rawIn.read(buf, 0, buf.size)
                        if (n <= 0) {
                            break
                        }
                        if (!activeChannel.write(buf, 0, n)) {
                            activeChannel.close()
                            break
                        }
                    }
                } catch (_: IOException) {
                    activeChannel.close()
                }
            }

            // Downstream: AMIR WebSocket or Direct socket -> local TCP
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
