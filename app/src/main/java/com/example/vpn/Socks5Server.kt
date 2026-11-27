package com.example.vpn

import com.example.data.VpnRuntimeStore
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
 * Local SOCKS5 proxy server (127.0.0.1:<socksPort>, default 40446) porting main.rs's
 * SOCKS5 listener and 128KB bidirectional worker tunnel streaming.
 */
class Socks5Server(
    private val profile: VpnProfile,
    private val tunnelClient: WorkerTunnelClient,
    private val scope: CoroutineScope
) {
    companion object {
        private const val SOCKS_HANDSHAKE_TIMEOUT_MS = 5_000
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
        VpnRuntimeStore.log(
            LogLevel.SUCCESS,
            "SOCKS5",
            "Listening on $listenEndpoint -> ${profile.workerHost}"
        )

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
        var session: WorkerTunnelSession? = null
        try {
            socket.soTimeout = SOCKS_HANDSHAKE_TIMEOUT_MS
            socket.tcpNoDelay = true
            val rawIn = BufferedInputStream(socket.getInputStream(), WorkerProtocol.MAX_CHUNK_SIZE)
            val dataIn = DataInputStream(rawIn)
            val rawOut = BufferedOutputStream(socket.getOutputStream(), WorkerProtocol.MAX_CHUNK_SIZE)

            val target = performSocks5Handshake(dataIn, rawOut) ?: return
            socket.soTimeout = 0 // Disable handshake timeout for long-lived tunnel

            val (host, port) = target
            session = tunnelClient.openTunnel(profile, host, port)

            // Reply SOCKS5 success: [5, 0, 0, 1, 0, 0, 0, 0, 0, 0]
            rawOut.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            rawOut.flush()

            val activeSession = session
            coroutineScope {
                val upstream = launch(Dispatchers.IO) {
                    val buf = ByteArray(WorkerProtocol.MAX_CHUNK_SIZE)
                    try {
                        while (isActive && activeSession.isOpen) {
                            if (!activeSession.awaitSendCapacity(2L * 1024L * 1024L)) break
                            val n = rawIn.read(buf)
                            if (n <= 0) break
                            if (!activeSession.sendPlaintext(buf, n, inPlace = true)) break
                        }
                    } catch (_: IOException) {
                        // Local socket closed
                    } finally {
                        activeSession.close()
                    }
                }

                val downstream = launch(Dispatchers.IO) {
                    try {
                        for (first in activeSession.incomingPlaintext) {
                            if (first.isNotEmpty()) {
                                rawOut.write(first)
                            }
                            while (true) {
                                val next = activeSession.incomingPlaintext.tryReceive().getOrNull() ?: break
                                if (next.isNotEmpty()) {
                                    rawOut.write(next)
                                }
                            }
                            rawOut.flush()
                        }
                    } catch (_: IOException) {
                        // Downstream write closed
                    } finally {
                        runCatching { rawOut.flush() }
                        runCatching { socket.shutdownOutput() }
                    }
                }

                upstream.join()
                downstream.join()
            }
        } catch (e: Exception) {
            if (running.get()) {
                VpnRuntimeStore.log(LogLevel.WARN, "SOCKS5", "Session closed: ${e.message}")
            }
        } finally {
            session?.close()
            runCatching { socket.close() }
        }
    }

    private fun performSocks5Handshake(
        input: DataInputStream,
        output: BufferedOutputStream
    ): Pair<String, Int>? {
        val ver = input.readUnsignedByte()
        if (ver != 5) return null
        val nMethods = input.readUnsignedByte()
        val methods = ByteArray(nMethods)
        input.readFully(methods)

        // Reply No Auth Required (0x05, 0x00)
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
                val domainBytes = ByteArray(len)
                input.readFully(domainBytes)
                String(domainBytes, Charsets.UTF_8)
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
