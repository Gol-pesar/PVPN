package com.example.vpn

import com.example.data.VpnRuntimeStore
import com.example.model.LogLevel
import com.example.model.PingResult
import com.example.model.VpnProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.SocketFactory

/**
 * Active encrypted AMIR WebSocket tunnel session.
 */
class WorkerTunnelSession(
    private val webSocket: WebSocket,
    private val key: ByteArray,
    val incomingPlaintext: ReceiveChannel<ByteArray>,
    val viaCleanIp: Boolean,
    val routeLabel: String,
    private val onClosedCallback: () -> Unit
) {
    companion object {
        private const val MAX_WS_FRAME_BYTES = WorkerProtocol.MAX_CHUNK_SIZE // 128 KB
    }

    private val closed = AtomicBoolean(false)

    val isOpen: Boolean
        get() = !closed.get()

    fun queueSize(): Long = webSocket.queueSize()

    suspend fun awaitSendCapacity(maxQueuedBytes: Long = 512L * 1024L): Boolean {
        while (!closed.get() && webSocket.queueSize() >= maxQueuedBytes) {
            delay(3L)
        }
        return !closed.get()
    }

    fun sendPlaintext(data: ByteArray, length: Int = data.size, inPlace: Boolean = false): Boolean {
        if (closed.get() || length <= 0) return false
        var offset = 0
        while (offset < length) {
            if (closed.get()) return false
            val sliceLen = minOf(MAX_WS_FRAME_BYTES, length - offset)
            val encrypted = if (inPlace && offset == 0 && sliceLen == data.size) {
                WorkerProtocol.xorBytesInPlace(data, sliceLen, key)
                data
            } else {
                val slice = if (offset == 0 && sliceLen == data.size) {
                    data
                } else {
                    data.copyOfRange(offset, offset + sliceLen)
                }
                WorkerProtocol.xorBytesInPlace(slice, sliceLen, key)
                slice
            }
            val sent = webSocket.send(encrypted.toByteString(0, sliceLen))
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
 * Ultra-low-latency AMIR WebSocket tunnel client:
 * - 10-connection pre-warmed WebSocket pool maintained continuously (0ms TCP+TLS+WS upgrade on bursts!)
 * - Happy Eyeballs (RFC 8305) Clean IP vs Direct racing (650ms head start -> instant failover)
 * - Zero-allocation fast path on incoming WS frames (trySend + in-place XOR before blocking backpressure)
 * - 256 KB TCP socket buffers + TCP_NODELAY + 256/host OkHttp Dispatcher
 */
class WorkerTunnelClient(
    private val socketProtector: ((Socket) -> Boolean)? = null
) {
    companion object {
        private const val CLEAN_IP_CONNECT_TIMEOUT_MS = 3_000L
        private const val HAPPY_EYEBALLS_DELAY_MS = 650L
        private const val DIRECT_CONNECT_TIMEOUT_MS = 8_000L
        private const val ACK_TIMEOUT_MS = 6_000L
        private const val CLEAN_IP_COOLDOWN_MS = 60_000L
        private const val POOL_TARGET_SIZE = 10
        private const val POOL_MAX_AGE_MS = 24_000L
        private const val SOCKET_BUFFER_BYTES = 524_288 // 512 KB for high-BDP upload & download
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
                    active.ackDeferred.completeExceptionally(IOException("Invalid AMIR HMAC ACK"))
                    webSocket.close(1002, "bad ack")
                } else {
                    active.ackDeferred.complete(true)
                }
                return
            }
            if (raw.isEmpty()) return

            // Decrypt directly in-place (zero extra allocation!)
            WorkerProtocol.xorBytesInPlace(raw, raw.size, active.key)
            VpnRuntimeStore.addRxBytes(raw.size.toLong())

            // Zero-allocation fast path via trySend; only suspend via runBlocking when buffer is full
            val fast = active.incomingChannel.trySend(raw)
            if (fast.isSuccess) return
            if (fast.isClosed) {
                webSocket.close(1000, "consumer closed")
                return
            }
            val slowSent = runCatching {
                runBlocking { active.incomingChannel.send(raw) }
                true
            }.getOrDefault(false)
            if (!slowSent) {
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
        .connectionPool(ConnectionPool(48, 3, TimeUnit.MINUTES))
        .protocols(listOf(Protocol.HTTP_1_1))
        .socketFactory(baseSocketFactory)
        .connectTimeout(DIRECT_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    @Volatile private var cachedCleanIp: String? = null
    @Volatile private var cachedCleanClient: OkHttpClient? = null
    @Volatile private var poolScope: CoroutineScope? = null
    private var poolMaintainerJob: Job? = null

    private val cleanIpCooldownUntilMs = AtomicLong(0L)
    private val prewarmedPool = ConcurrentLinkedDeque<PrewarmedWs>()
    private val pendingRefills = AtomicInteger(0)
    private val isShutdown = AtomicBoolean(false)

    fun attachPoolScope(scope: CoroutineScope, profile: VpnProfile) {
        poolScope = scope
        triggerPoolRefill(profile)
        poolMaintainerJob?.cancel()
        poolMaintainerJob = scope.launch(Dispatchers.IO) {
            while (isActive && !isShutdown.get()) {
                delay(8_000L)
                pruneExpiredPool(profilePoolKey(profile))
                triggerPoolRefill(profile)
            }
        }
    }

    private fun getCleanIpClient(cleanIp: String): OkHttpClient {
        val existing = cachedCleanClient
        if (existing != null && cachedCleanIp == cleanIp) {
            return existing
        }
        val customDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val ipv4 = WorkerProtocol.parseIpv4Literal(cleanIp)
                val ipv6 = if (ipv4 == null) WorkerProtocol.parseIpv6Literal(cleanIp) else null
                return when {
                    ipv4 != null -> listOf(InetAddress.getByAddress(hostname, ipv4))
                    ipv6 != null -> listOf(InetAddress.getByAddress(hostname, ipv6))
                    else -> Dns.SYSTEM.lookup(hostname)
                }
            }
        }
        val client = directClient.newBuilder()
            .dns(customDns)
            .connectTimeout(CLEAN_IP_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
        cachedCleanIp = cleanIp
        cachedCleanClient = client
        return client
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

    /**
     * Happy Eyeballs (RFC 8305) dialer:
     * Gives Clean IP a 650ms head start; if Clean IP hasn't connected yet, launches Direct in parallel
     * and returns whichever completes first, cancelling the loser cleanly.
     */
    private suspend fun openRawWebSocket(
        profile: VpnProfile,
        ignoreCooldown: Boolean = false
    ): PrewarmedWs {
        val cleanIp = profile.cleanIp.trim()
        val now = System.currentTimeMillis()
        val cleanEligible = profile.useCleanIp &&
            cleanIp.isNotEmpty() &&
            (ignoreCooldown || now >= cleanIpCooldownUntilMs.get())

        if (!cleanEligible) {
            return dialWebSocket(
                client = directClient,
                profile = profile,
                timeoutMs = DIRECT_CONNECT_TIMEOUT_MS,
                viaCleanIp = false,
                routeLabel = "Direct (${profile.workerHost})"
            )
        }

        return coroutineScope {
            val winner = CompletableDeferred<PrewarmedWs>()
            val failures = AtomicInteger(0)
            val lastErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)

            val cleanJob = launch(Dispatchers.IO) {
                try {
                    val ws = dialWebSocket(
                        client = getCleanIpClient(cleanIp),
                        profile = profile,
                        timeoutMs = CLEAN_IP_CONNECT_TIMEOUT_MS,
                        viaCleanIp = true,
                        routeLabel = "Clean IP ($cleanIp)"
                    )
                    if (winner.complete(ws)) {
                        cleanIpCooldownUntilMs.set(0L)
                    } else {
                        runCatching { ws.ws.close(1000, "raced") }
                    }
                } catch (e: Throwable) {
                    lastErr.set(e)
                    cleanIpCooldownUntilMs.set(System.currentTimeMillis() + CLEAN_IP_COOLDOWN_MS)
                    if (failures.incrementAndGet() >= 2) {
                        winner.completeExceptionally(IOException("AMIR dial failed: ${e.message}", e))
                    }
                }
            }

            val directJob = launch(Dispatchers.IO) {
                // Give Clean IP a 650ms head-start, or start immediately if Clean IP already failed
                var waited = 0L
                while (waited < HAPPY_EYEBALLS_DELAY_MS && !winner.isCompleted && cleanJob.isActive) {
                    delay(50L)
                    waited += 50L
                }
                if (winner.isCompleted) return@launch
                try {
                    val ws = dialWebSocket(
                        client = directClient,
                        profile = profile,
                        timeoutMs = DIRECT_CONNECT_TIMEOUT_MS,
                        viaCleanIp = false,
                        routeLabel = "Direct (${profile.workerHost})"
                    )
                    if (winner.complete(ws)) {
                        cleanIpCooldownUntilMs.set(System.currentTimeMillis() + CLEAN_IP_COOLDOWN_MS)
                    } else {
                        runCatching { ws.ws.close(1000, "raced") }
                    }
                } catch (e: Throwable) {
                    if (failures.incrementAndGet() >= 2) {
                        winner.completeExceptionally(
                            IOException("AMIR dial failed: ${e.message ?: lastErr.get()?.message}", e)
                        )
                    }
                }
            }

            try {
                winner.await()
            } finally {
                cleanJob.cancel()
                directJob.cancel()
            }
        }
    }

    private suspend fun dialWebSocket(
        client: OkHttpClient,
        profile: VpnProfile,
        timeoutMs: Long,
        viaCleanIp: Boolean,
        routeLabel: String
    ): PrewarmedWs {
        val normalizedUrl = normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val request = Request.Builder()
            .url(normalizedUrl)
            .header("Host", profile.workerHost.trim())
            .header("User-Agent", BROWSER_UA)
            .header("Sec-WebSocket-Protocol", profile.subprotocol.trim().ifEmpty { VpnProfile.DEFAULT_SUBPROTO })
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
        val incomingChannel = Channel<ByteArray>(capacity = 256)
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

    private fun pruneExpiredPool(profileKey: String) {
        val now = System.currentTimeMillis()
        val iter = prewarmedPool.iterator()
        while (iter.hasNext()) {
            val item = iter.next()
            if ((now - item.createdAtMs) > POOL_MAX_AGE_MS || item.listener.isDead.get() || item.profileKey != profileKey) {
                iter.remove()
                runCatching { item.ws.close(1000, "expired") }
            }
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
        poolMaintainerJob?.cancel()
        while (true) {
            val item = prewarmedPool.pollFirst() ?: break
            runCatching { item.ws.close(1000, "shutdown") }
        }
        runCatching { directClient.dispatcher.executorService.shutdown() }
        runCatching { directClient.connectionPool.evictAll() }
    }
}
