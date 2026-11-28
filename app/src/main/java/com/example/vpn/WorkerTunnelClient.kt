package com.example.vpn

import com.example.data.VpnRuntimeStore
import com.example.model.LogLevel
import com.example.model.PingResult
import com.example.model.VpnProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory

/**
 * Active encrypted Worker WebSocket tunnel session.
 */
class WorkerTunnelSession(
    private val webSocket: WebSocket,
    private val key: ByteArray,
    val incomingPlaintext: ReceiveChannel<ByteArray>,
    val viaCleanIp: Boolean,
    val routeLabel: String,
    private val onClosedCallback: () -> Unit
) {
    private val closed = AtomicBoolean(false)

    val isOpen: Boolean
        get() = !closed.get()

    fun sendPlaintext(data: ByteArray, length: Int = data.size): Boolean {
        if (closed.get() || length <= 0) return false
        var offset = 0
        while (offset < length) {
            if (closed.get()) return false
            val targetChunk = WorkerProtocol.randomChunkSize()
            val sliceLen = minOf(targetChunk, length - offset)
            val frame = ByteArray(sliceLen)
            System.arraycopy(data, offset, frame, 0, sliceLen)
            WorkerProtocol.xorInPlace(frame, 0, sliceLen, key)
            val sent = webSocket.send(frame.toByteString(0, sliceLen))
            if (!sent) return false
            VpnRuntimeStore.addTxBytes(sliceLen.toLong())
            offset += sliceLen
        }
        return true
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { webSocket.close(1000, "closed") }
            onClosedCallback()
        }
    }
}

/**
 * High-performance Worker WebSocket tunnel client featuring:
 * - Pre-warmed WebSocket connection pool (eliminates TCP+TLS+WS upgrade RTT on new flows!)
 * - Clean IP circuit-breaker (avoids repeated timeouts when Clean IP is unreachable)
 * - High-concurrency Dispatcher (256/host) + 256 KB TCP socket buffers + TCP_NODELAY
 * - Zero-drop backpressure channel for decrypted frames
 */
class WorkerTunnelClient(
    private val socketProtector: ((Socket) -> Boolean)? = null
) {
    companion object {
        private const val CLEAN_IP_CONNECT_TIMEOUT_MS = 5_000L
        private const val DIRECT_CONNECT_TIMEOUT_MS = 15_000L // matches CONNECT_TIMEOUT = 15s
        private const val ACK_TIMEOUT_MS = 10_000L // matches ACK_TIMEOUT = 10s
        private const val CLEAN_IP_COOLDOWN_MS = 45_000L
        private const val POOL_TARGET_SIZE = 4
        private const val POOL_MAX_AGE_MS = 12_000L
        private const val SOCKET_BUFFER_BYTES = 262_144 // 256 KB
        private const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }

    private class SessionBinding(
        val key: ByteArray,
        val ackDeferred: CompletableDeferred<Boolean>,
        val incomingChannel: Channel<ByteArray>,
        val tunnelCounted: AtomicBoolean
    ) {
        val ackReceived = AtomicBoolean(false)
    }

    private class SwitchableWsListener : WebSocketListener() {
        val openDeferred = CompletableDeferred<WebSocket>()
        val isDead = AtomicBoolean(false)

        @Volatile
        private var binding: SessionBinding? = null

        fun attach(sessionBinding: SessionBinding): Boolean {
            if (isDead.get()) return false
            binding = sessionBinding
            return !isDead.get()
        }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (!openDeferred.complete(webSocket)) {
                webSocket.close(1000, "cancelled")
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            val active = binding ?: return
            val raw = bytes.toByteArray()
            if (active.ackReceived.compareAndSet(false, true)) {
                val valid = WorkerProtocol.verifyAck(raw, active.key)
                if (!valid) {
                    active.ackDeferred.completeExceptionally(IOException("Invalid HMAC ACK from worker"))
                    webSocket.close(1002, "bad ack")
                } else {
                    active.ackDeferred.complete(true)
                }
                return
            }
            if (raw.isEmpty()) return
            WorkerProtocol.xorInPlace(raw, 0, raw.size, active.key)
            VpnRuntimeStore.addRxBytes(raw.size.toLong())
            val sent = runCatching {
                runBlocking { active.incomingChannel.send(raw) }
                true
            }.getOrDefault(false)
            if (!sent) {
                webSocket.close(1000, "consumer closed")
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            isDead.set(true)
            webSocket.close(code, reason)
            binding?.let { active ->
                active.incomingChannel.close()
                if (!active.ackDeferred.isCompleted) {
                    active.ackDeferred.completeExceptionally(IOException("WS closing before ACK: $code $reason"))
                }
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            isDead.set(true)
            binding?.let { active ->
                active.incomingChannel.close()
                if (active.tunnelCounted.compareAndSet(true, false)) {
                    VpnRuntimeStore.onTunnelClosed()
                }
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            isDead.set(true)
            val codeInfo = response?.code?.let { " (HTTP $it)" } ?: ""
            val err = IOException("${t.message ?: t.javaClass.simpleName}$codeInfo", t)
            openDeferred.completeExceptionally(err)
            binding?.let { active ->
                active.ackDeferred.completeExceptionally(err)
                active.incomingChannel.close(err)
                if (active.tunnelCounted.compareAndSet(true, false)) {
                    VpnRuntimeStore.onTunnelClosed()
                }
            }
        }
    }

    private data class PrewarmedWs(
        val ws: WebSocket,
        val listener: SwitchableWsListener,
        val profileKey: String,
        val viaCleanIp: Boolean,
        val routeLabel: String,
        val createdAtMs: Long
    )

    private val baseSocketFactory = object : SocketFactory() {
        private val delegate = getDefault()

        private fun configure(socket: Socket): Socket {
            runCatching { socket.tcpNoDelay = true }
            runCatching { socket.sendBufferSize = SOCKET_BUFFER_BYTES }
            runCatching { socket.receiveBufferSize = SOCKET_BUFFER_BYTES }
            runCatching { socketProtector?.invoke(socket) }
            return socket
        }

        override fun createSocket(): Socket = configure(delegate.createSocket())
        override fun createSocket(host: String?, port: Int): Socket = configure(delegate.createSocket(host, port))
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            configure(delegate.createSocket(host, port, localHost, localPort))
        override fun createSocket(host: InetAddress?, port: Int): Socket = configure(delegate.createSocket(host, port))
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            configure(delegate.createSocket(address, port, localAddress, localPort))
    }

    private val wsDispatcher = Dispatcher().apply {
        maxRequests = 256
        maxRequestsPerHost = 256
    }

    private val directClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(wsDispatcher)
        .connectionPool(ConnectionPool(32, 2, TimeUnit.MINUTES))
        .protocols(listOf(Protocol.HTTP_1_1))
        .socketFactory(baseSocketFactory)
        .connectTimeout(DIRECT_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    @Volatile private var poolScope: CoroutineScope? = null

    private val cleanIpClients = ConcurrentHashMap<String, OkHttpClient>()
    private val cleanIpCooldowns = ConcurrentHashMap<String, Long>()
    private val prewarmedPool = ConcurrentLinkedDeque<PrewarmedWs>()
    private val pendingRefills = AtomicInteger(0)
    private val isShutdown = AtomicBoolean(false)

    fun attachPoolScope(scope: CoroutineScope, profile: VpnProfile) {
        poolScope = scope
        triggerPoolRefill(profile)
    }

    private fun getCleanIpClient(cleanIp: String): OkHttpClient {
        return cleanIpClients.computeIfAbsent(cleanIp) { ip ->
            val customDns = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val ipv4 = WorkerProtocol.parseIpv4Literal(ip)
                    val ipv6 = if (ipv4 == null) WorkerProtocol.parseIpv6Literal(ip) else null
                    return when {
                        ipv4 != null -> listOf(InetAddress.getByAddress(hostname, ipv4))
                        ipv6 != null -> listOf(InetAddress.getByAddress(hostname, ipv6))
                        else -> Dns.SYSTEM.lookup(hostname)
                    }
                }
            }
            directClient.newBuilder()
                .dns(customDns)
                .connectTimeout(CLEAN_IP_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build()
        }
    }

    suspend fun openTunnel(
        profile: VpnProfile,
        targetHost: String,
        targetPort: Int,
        countAsActiveTunnel: Boolean = true
    ): WorkerTunnelSession {
        val pKey = profilePoolKey(profile)

        // Fast path: claim a pre-warmed WebSocket (0ms TCP+TLS+WS upgrade!)
        val warm = claimPrewarmed(pKey)
        if (warm != null) {
            triggerPoolRefill(profile)
            try {
                return performInitHandshake(
                    ws = warm.ws,
                    listener = warm.listener,
                    profile = profile,
                    targetHost = targetHost,
                    targetPort = targetPort,
                    viaCleanIp = warm.viaCleanIp,
                    routeLabel = warm.routeLabel,
                    countAsActiveTunnel = countAsActiveTunnel
                )
            } catch (_: Throwable) {
                // Pre-warmed socket expired remotely; transparently open a fresh one below
            }
        } else {
            triggerPoolRefill(profile)
        }

        val opened = openRawWebSocket(profile)
        return performInitHandshake(
            ws = opened.ws,
            listener = opened.listener,
            profile = profile,
            targetHost = targetHost,
            targetPort = targetPort,
            viaCleanIp = opened.viaCleanIp,
            routeLabel = opened.routeLabel,
            countAsActiveTunnel = countAsActiveTunnel
        )
    }

    suspend fun measureLatency(profile: VpnProfile): Result<PingResult> {
        return try {
            val start = System.currentTimeMillis()
            val opened = openRawWebSocket(profile, ignoreCooldown = true)
            val session = performInitHandshake(
                ws = opened.ws,
                listener = opened.listener,
                profile = profile,
                targetHost = "dns.google",
                targetPort = 443,
                viaCleanIp = opened.viaCleanIp,
                routeLabel = opened.routeLabel,
                countAsActiveTunnel = false
            )
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val viaClean = session.viaCleanIp
            val route = session.routeLabel
            session.close()
            Result.success(PingResult(latencyMs = elapsed, viaCleanIp = viaClean, endpoint = route))
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private suspend fun openRawWebSocket(
        profile: VpnProfile,
        ignoreCooldown: Boolean = false
    ): PrewarmedWs {
        val rng = ThreadLocalRandom.current()
        val subprotos = profile.subprotocolList
        val subproto = subprotos[rng.nextInt(subprotos.size)]

        val allCleanIps = profile.cleanIpList
        val now = System.currentTimeMillis()
        val candidateCleanIps = if (profile.useCleanIp && allCleanIps.isNotEmpty()) {
            if (ignoreCooldown) {
                allCleanIps
            } else {
                allCleanIps.filter { ip -> now >= (cleanIpCooldowns[ip] ?: 0L) }
            }
        } else {
            emptyList()
        }

        var lastError: Throwable? = null
        if (candidateCleanIps.isNotEmpty()) {
            val selectedIp = candidateCleanIps[rng.nextInt(candidateCleanIps.size)]
            try {
                val res = dialWebSocket(
                    client = getCleanIpClient(selectedIp),
                    profile = profile,
                    subproto = subproto,
                    timeoutMs = CLEAN_IP_CONNECT_TIMEOUT_MS,
                    viaCleanIp = true,
                    routeLabel = "Clean IP ($selectedIp) [$subproto]"
                )
                cleanIpCooldowns.remove(selectedIp)
                return res
            } catch (e: Throwable) {
                lastError = e
                cleanIpCooldowns[selectedIp] = System.currentTimeMillis() + CLEAN_IP_COOLDOWN_MS
                VpnRuntimeStore.log(
                    LogLevel.WARN,
                    "WS",
                    "Clean IP ($selectedIp) paused 45s (${e.message}) -> falling back to Direct"
                )
            }
        }

        return try {
            dialWebSocket(
                client = directClient,
                profile = profile,
                subproto = subproto,
                timeoutMs = DIRECT_CONNECT_TIMEOUT_MS,
                viaCleanIp = false,
                routeLabel = "Direct (${profile.workerHost}) [$subproto]"
            )
        } catch (e: Throwable) {
            throw IOException("Worker dial failed: ${e.message ?: lastError?.message}", e)
        }
    }

    private suspend fun dialWebSocket(
        client: OkHttpClient,
        profile: VpnProfile,
        subproto: String,
        timeoutMs: Long,
        viaCleanIp: Boolean,
        routeLabel: String
    ): PrewarmedWs {
        val normalizedUrl = normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val request = Request.Builder()
            .url(normalizedUrl)
            .header("Host", profile.workerHost.trim())
            .header("User-Agent", BROWSER_UA)
            .header("Sec-WebSocket-Protocol", subproto)
            .build()

        val listener = SwitchableWsListener()
        val ws = client.newWebSocket(request, listener)
        try {
            withTimeout(timeoutMs) {
                listener.openDeferred.await()
            }
            return PrewarmedWs(
                ws = ws,
                listener = listener,
                profileKey = profilePoolKey(profile),
                viaCleanIp = viaCleanIp,
                routeLabel = routeLabel,
                createdAtMs = System.currentTimeMillis()
            )
        } catch (e: Throwable) {
            ws.cancel()
            throw e
        }
    }

    private suspend fun performInitHandshake(
        ws: WebSocket,
        listener: SwitchableWsListener,
        profile: VpnProfile,
        targetHost: String,
        targetPort: Int,
        viaCleanIp: Boolean,
        routeLabel: String,
        countAsActiveTunnel: Boolean
    ): WorkerTunnelSession {
        val initFrame = WorkerProtocol.buildInitPacket(profile.uuid.trim(), targetHost, targetPort)
        val ackDeferred = CompletableDeferred<Boolean>()
        val incomingChannel = Channel<ByteArray>(capacity = 96)
        val tunnelCounted = AtomicBoolean(false)
        val binding = SessionBinding(initFrame.key, ackDeferred, incomingChannel, tunnelCounted)

        if (!listener.attach(binding)) {
            ws.cancel()
            incomingChannel.close()
            throw IOException("WebSocket closed before init")
        }

        try {
            if (!ws.send(initFrame.payload.toByteString())) {
                throw IOException("Failed to send init packet")
            }
            withTimeout(ACK_TIMEOUT_MS) {
                ackDeferred.await()
            }
            if (countAsActiveTunnel && tunnelCounted.compareAndSet(false, true)) {
                VpnRuntimeStore.onTunnelOpened(routeLabel)
            }
            return WorkerTunnelSession(
                webSocket = ws,
                key = initFrame.key,
                incomingPlaintext = incomingChannel,
                viaCleanIp = viaCleanIp,
                routeLabel = routeLabel,
                onClosedCallback = {
                    incomingChannel.close()
                    if (tunnelCounted.compareAndSet(true, false)) {
                        VpnRuntimeStore.onTunnelClosed()
                    }
                }
            )
        } catch (e: Throwable) {
            ws.cancel()
            incomingChannel.close()
            if (tunnelCounted.compareAndSet(true, false)) {
                VpnRuntimeStore.onTunnelClosed()
            }
            throw e
        }
    }

    private fun claimPrewarmed(profileKey: String): PrewarmedWs? {
        val now = System.currentTimeMillis()
        while (true) {
            val candidate = prewarmedPool.pollFirst() ?: return null
            val expired = (now - candidate.createdAtMs) > POOL_MAX_AGE_MS
            if (expired || candidate.listener.isDead.get() || candidate.profileKey != profileKey) {
                runCatching { candidate.ws.close(1000, "expired") }
                continue
            }
            return candidate
        }
    }

    private fun triggerPoolRefill(profile: VpnProfile) {
        val scope = poolScope ?: return
        if (isShutdown.get()) return
        val needed = POOL_TARGET_SIZE - (prewarmedPool.size + pendingRefills.get())
        if (needed <= 0) return

        repeat(needed) {
            pendingRefills.incrementAndGet()
            scope.launch(Dispatchers.IO) {
                try {
                    if (isShutdown.get()) return@launch
                    val ws = openRawWebSocket(profile)
                    if (isShutdown.get() || prewarmedPool.size >= POOL_TARGET_SIZE) {
                        runCatching { ws.ws.close(1000, "pool full") }
                    } else {
                        prewarmedPool.addLast(ws)
                    }
                } catch (_: Throwable) {
                    // Best-effort prewarm
                } finally {
                    pendingRefills.decrementAndGet()
                }
            }
        }
    }

    private fun profilePoolKey(profile: VpnProfile): String =
        "${profile.workerHost}|${profile.workerUrl}|${profile.cleanIp}|${profile.useCleanIp}|${profile.subprotocol}"

    private fun normalizeWorkerUrl(rawUrl: String, workerHost: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("wss://") || trimmed.startsWith("ws://") ||
            trimmed.startsWith("https://") || trimmed.startsWith("http://")
        ) {
            return trimmed
        }
        val host = trimmed.ifEmpty { workerHost.trim() }
        return "wss://$host/"
    }

    fun shutdown() {
        isShutdown.set(true)
        while (true) {
            val item = prewarmedPool.pollFirst() ?: break
            runCatching { item.ws.close(1000, "shutdown") }
        }
        cleanIpClients.clear()
        cleanIpCooldowns.clear()
        runCatching { directClient.dispatcher.executorService.shutdown() }
        runCatching { directClient.connectionPool.evictAll() }
    }
}
