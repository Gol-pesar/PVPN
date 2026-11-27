package com.example.vpn

import com.example.data.VpnStateStore
import com.example.model.LogLevel
import com.example.model.VpnProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local SOCKS5 server (127.0.0.1:<socksPort>, default 40446) matching main.rs 1:1,
 * powered directly by DirectAmirDialer (BoringSSL + RFC 6455).
 */
class Socks5ProxyServer(
    private val profile: VpnProfile,
    private val dialer: DirectAmirDialer,
    private val scope: CoroutineScope
) {
    companion object {
        private const val HANDSHAKE_TIMEOUT_MS = 5_000
    }

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val running = AtomicBoolean(false)

    val listenEndpoint: String
        get() = "127.0.0.1:${profile.socksPort}"

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val ss = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), profile.socksPort))
        }
        serverSocket = ss
        VpnStateStore.log(LogLevel.SUCCESS, "SOCKS5", "Listening on $listenEndpoint")

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && running.get()) {
                val client = try {
                    ss.accept()
                } catch (_: IOException) {
                    if (!running.get()) break
                    continue
                }
                launch(Dispatchers.IO) {
                    handleClient(client)
                }
            }
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
    }

    private suspend fun handleClient(socket: Socket) {
        var session: DirectAmirSession? = null
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val rawIn = BufferedInputStream(socket.getInputStream(), AmirProtocol.MAX_CHUNK)
            val dataIn = DataInputStream(rawIn)
            val rawOut = BufferedOutputStream(socket.getOutputStream(), AmirProtocol.MAX_CHUNK)

            val target = socks5Handshake(dataIn, rawOut) ?: return
            socket.soTimeout = 0

            val (host, port) = target
            val activeSession = dialer.openTunnel(profile, host, port)
            session = activeSession

            rawOut.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            rawOut.flush()

            coroutineScope {
                val up = launch(Dispatchers.IO) {
                    val buf = ByteArray(AmirProtocol.MAX_CHUNK)
                    try {
                        while (isActive && activeSession.isOpen) {
                            val n = rawIn.read(buf)
                            if (n <= 0) break
                            if (!activeSession.sendPlaintext(buf, 0, n)) break
                        }
                    } catch (_: IOException) {
                    } finally {
                        activeSession.close()
                    }
                }

                val down = launch(Dispatchers.IO) {
                    var pendingFlush = 0
                    val flushThreshold = AmirProtocol.MAX_CHUNK / 2
                    try {
                        while (isActive && activeSession.isOpen) {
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
                    }
                }

                up.join()
                down.join()
            }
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
