package com.example.vpn

import android.os.Build
import android.util.Base64
import com.example.data.VpnStateStore
import com.example.model.AmirConfigCodec
import com.example.model.AmirProtocolType
import com.example.model.PingResult
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * High-speed direct RFC 6455 WebSocket session over native Android BoringSSL SSLSocket.
 * - Zero OkHttp overhead, zero BufferedOutputStream double-copy, lazy-grown frame buffer
 * - Fused single-pass AMIR XOR + WebSocket masking written in one syscall directly to SSLSocket
 * - Fixed 64 KB CHUNK_SIZE matching latest AMIR core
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

    fun sendPlaintext(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Boolean {
        if (closed.get() || length <= 0) return false
        var pos = offset
        val end = offset + length
        while (pos < end) {
            if (closed.get()) return false
            val chunkLen = minOf(AmirProtocol.CHUNK_SIZE, end - pos)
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
                val targetSize = maxOf(totalLen, minOf(txFrameBuf.size * 2, 14 + AmirProtocol.CHUNK_SIZE))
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
                0x8 -> return null
                0x9 -> {
                    runCatching { writeFrameLocked(0xA, payload, 0, payloadLen, null) }
                }
                0xA -> {}
                0x2, 0x0 -> {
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

private data class PreWarmedWs(
    val socket: Socket,
    val input: BufferedInputStream,
    val rawOutput: OutputStream,
    val viaCleanIp: Boolean,
    val routeLabel: String,
    val workerHost: String
)

/**
 * Direct BoringSSL AMIR dialer with pre-warmed WebSocket connection pool:
 * - Single-worker profiles maintain a warm WS pool for instant 0ms stream startup
 * - Multi-worker profiles (e.g. AMIR4 10-worker clusters) maintain per-worker warm WS queues
 *   and distribute every tunnel simultaneously across all workers via atomic round-robin + failover
 */
class DirectAmirDialer(
    private val socketProtector: ((Socket) -> Boolean)? = { WorkerVpnService.protectSocket(it) },
    private val upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig()
) {
    companion object {
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val ACK_TIMEOUT_MS = 6_000
        private const val POOL_WAIT_MS = 120L
        private const val POOL_RETRY_MS = 80L
        private const val WORKER_DNS_TTL_MS = 60_000L
        private const val INPUT_BUFFER_BYTES = AmirProtocol.STREAM_BUFFER
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

        // Shared SSLContext enables TLS 1.3 session ticket reuse across pooled & diagnostic connections
        private val sharedSslSocketFactory: SSLSocketFactory by lazy {
            SSLContext.getInstance("TLS").apply {
                init(null, null, null)
            }.socketFactory
        }

        private const val NAT64_DNS_TIMEOUT_MS = 3_000L
        private const val NAT64_DNS_TTL_MS = 60_000L
        private const val WORKER_PENALTY_MS = 8_000L
        private const val MULTI_WORKER_SLOTS_PER_HOST = 2

        private data class CachedDns(val addr: InetAddress, val expiresAtMs: Long)
        private data class CachedNat64V4(val ipv4: ByteArray?, val expiresAtMs: Long)
        private val workerDnsCache = ConcurrentHashMap<String, CachedDns>()
        private val nat64V4Cache = ConcurrentHashMap<String, CachedNat64V4>()
        private val cleanIpRttMs = ConcurrentHashMap<String, Long>()
        private val nat64DnsExecutor = Executors.newCachedThreadPool(
            ThreadFactory { r ->
                Thread(r, "palang-nat64-dns").apply { isDaemon = true }
            }
        )

        private fun orderCleanIps(cleanIps: List<String>): List<String> {
            if (cleanIps.size <= 1) return cleanIps
            val sorted = cleanIps.sortedBy { cleanIpRttMs[it] ?: 200L }.toMutableList()
            // 80% stick to fastest Clean IP; 20% probe another candidate to adapt to network shifts
            if (ThreadLocalRandom.current().nextInt(5) == 0 && sorted.size > 1) {
                val pick = ThreadLocalRandom.current().nextInt(1, sorted.size)
                val tmp = sorted[0]
                sorted[0] = sorted[pick]
                sorted[pick] = tmp
            }
            return sorted
        }

        private fun recordCleanIpRtt(ip: String, rttMs: Long) {
            val prev = cleanIpRttMs[ip]
            val next = if (prev == null) rttMs else (prev * 3L + rttMs) / 4L
            cleanIpRttMs[ip] = next.coerceAtLeast(1L)
        }

        private fun penalizeCleanIp(ip: String) {
            val prev = cleanIpRttMs[ip] ?: 200L
            cleanIpRttMs[ip] = (prev + 1_500L).coerceAtMost(10_000L)
        }

        private fun resolveHostCached(host: String): InetAddress {
            val literalV4 = AmirProtocol.parseIpv4Literal(host)
            if (literalV4 != null) return InetAddress.getByAddress(host, literalV4)
            val literalV6 = AmirProtocol.parseIpv6Literal(host)
            if (literalV6 != null) return InetAddress.getByAddress(host, literalV6)

            val now = System.currentTimeMillis()
            val cached = workerDnsCache[host]
            if (cached != null && now < cached.expiresAtMs) {
                return cached.addr
            }
            val resolved = InetAddress.getByName(host)
            if (workerDnsCache.size > 64) {
                workerDnsCache.clear()
            }
            workerDnsCache[host] = CachedDns(resolved, now + WORKER_DNS_TTL_MS)
            return resolved
        }

        internal fun isPublicIpv4(bytes: ByteArray): Boolean {
            if (bytes.size != 4) return false
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            return when {
                b0 == 0 -> false                                    // 0.0.0.0/8
                b0 == 10 -> false                                   // 10.0.0.0/8 (RFC1918 + Iran DNS poison 10.10.34.x)
                b0 == 127 -> false                                  // 127.0.0.0/8 loopback
                b0 == 100 && b1 in 64..127 -> false                 // 100.64.0.0/10 CGNAT
                b0 == 169 && b1 == 254 -> false                     // 169.254.0.0/16 link-local
                b0 == 172 && b1 in 16..31 -> false                  // 172.16.0.0/12 RFC1918
                b0 == 192 && b1 == 168 -> false                     // 192.168.0.0/16 RFC1918
                b0 == 198 && (b1 == 18 || b1 == 19) -> false        // 198.18.0.0/15 benchmark / fake-IP
                b0 >= 224 -> false                                  // multicast / reserved
                else -> true
            }
        }

        internal fun resolveTargetForNat64(host: String, nat64Prefix: String): ByteArray? {
            val prefix96 = AmirProtocol.parseNat64Prefix96(nat64Prefix) ?: return null
            val trimmed = host.trim()
            if (trimmed.isEmpty()) return null

            val literalV4 = AmirProtocol.parseIpv4Literal(trimmed)
            if (literalV4 != null) {
                return AmirProtocol.ipv4ToNat64(prefix96, literalV4)
            }
            if (AmirProtocol.parseIpv6Literal(trimmed) != null) {
                return null
            }

            val cacheKey = trimmed.lowercase()
            val now = System.currentTimeMillis()
            val cached = nat64V4Cache[cacheKey]
            if (cached != null && now < cached.expiresAtMs) {
                return cached.ipv4?.let { AmirProtocol.ipv4ToNat64(prefix96, it) }
            }

            val resolvedV4: ByteArray? = try {
                val future = nat64DnsExecutor.submit<ByteArray?> {
                    runCatching {
                        InetAddress.getAllByName(trimmed)
                            .asSequence()
                            .filterIsInstance<Inet4Address>()
                            .map { it.address }
                            .firstOrNull { isPublicIpv4(it) }
                    }.getOrNull()
                }
                future.get(NAT64_DNS_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (_: Exception) {
                null
            }

            if (nat64V4Cache.size > 256) {
                nat64V4Cache.clear()
            }
            nat64V4Cache[cacheKey] = CachedNat64V4(
                ipv4 = resolvedV4,
                expiresAtMs = now + if (resolvedV4 != null) NAT64_DNS_TTL_MS else 10_000L
            )
            return resolvedV4?.let { AmirProtocol.ipv4ToNat64(prefix96, it) }
        }
    }

    private val sslSocketFactory: SSLSocketFactory
        get() = sharedSslSocketFactory

    @Volatile
    private var workerPoolQueues: List<LinkedBlockingQueue<PreWarmedWs>> = emptyList()
    @Volatile
    private var poolWorkerHosts: List<String> = emptyList()
    private val poolRunning = AtomicBoolean(false)
    private val poolThreads = CopyOnWriteArrayList<Thread>()
    @Volatile
    private var poolProfileKey: String? = null
    private val workerRrCounter = AtomicInteger(0)
    private val workerPenaltyUntilMs = ConcurrentHashMap<String, Long>()

    internal fun pickNextWorkerHost(
        hosts: List<String>,
        excludeHost: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (hosts.isEmpty()) return ""
        if (hosts.size == 1) return hosts.first()
        val n = hosts.size
        val start = Math.floorMod(workerRrCounter.getAndIncrement(), n)
        // Pass 1: healthy & not excluded
        for (offset in 0 until n) {
            val candidate = hosts[(start + offset) % n]
            if (excludeHost != null && candidate.equals(excludeHost, ignoreCase = true)) continue
            val penaltyUntil = workerPenaltyUntilMs[candidate.lowercase()] ?: 0L
            if (nowMs >= penaltyUntil) return candidate
        }
        // Pass 2: not excluded (even if penalized)
        if (excludeHost != null) {
            for (offset in 0 until n) {
                val candidate = hosts[(start + offset) % n]
                if (!candidate.equals(excludeHost, ignoreCase = true)) return candidate
            }
        }
        return hosts[start]
    }

    internal fun penalizeWorkerHost(host: String, nowMs: Long = System.currentTimeMillis()) {
        val clean = host.trim().lowercase()
        if (clean.isNotEmpty()) {
            workerPenaltyUntilMs[clean] = nowMs + WORKER_PENALTY_MS
        }
    }

    internal fun clearWorkerPenalty(host: String) {
        val clean = host.trim().lowercase()
        if (clean.isNotEmpty()) {
            workerPenaltyUntilMs.remove(clean)
        }
    }

    fun startPool(
        profile: VpnProfile,
        poolSize: Int = if (profile.isMultiWorker) {
            profile.allWorkerHosts.size * MULTI_WORKER_SLOTS_PER_HOST
        } else if (profile.protocol.isV2Family) {
            AmirProtocol.AMIR2_WS_POOL_SIZE
        } else {
            AmirProtocol.WS_POOL_SIZE
        }
    ) {
        stopPool()
        val hosts = profile.allWorkerHosts.ifEmpty { listOf(profile.workerHost.trim()) }
        val key = profilePoolKey(profile)
        poolProfileKey = key
        poolWorkerHosts = hosts
        workerPenaltyUntilMs.clear()

        val retryBackoffMs = if (profile.protocol.isV2Family) {
            AmirProtocol.AMIR2_POOL_RETRY_MS
        } else {
            POOL_RETRY_MS
        }

        if (hosts.size > 1) {
            // Multi-worker cluster (e.g. AMIR4 10 workers):
            // 1 dedicated queue + 1 warmer thread per worker host keeps ALL workers warm simultaneously.
            val queues = hosts.map { LinkedBlockingQueue<PreWarmedWs>(MULTI_WORKER_SLOTS_PER_HOST) }
            workerPoolQueues = queues
            poolRunning.set(true)
            hosts.forEachIndexed { hostIdx, targetHost ->
                val queue = queues[hostIdx]
                val t = Thread({
                    while (poolRunning.get()) {
                        try {
                            val ws = connectRawWs(profile, overrideWorkerHost = targetHost)
                            clearWorkerPenalty(targetHost)
                            if (!poolRunning.get()) {
                                runCatching { ws.socket.close() }
                                break
                            }
                            var enqueued = false
                            while (poolRunning.get() && !enqueued) {
                                enqueued = queue.offer(ws, 400L, TimeUnit.MILLISECONDS)
                            }
                            if (!enqueued) {
                                runCatching { ws.socket.close() }
                            }
                        } catch (_: InterruptedException) {
                            break
                        } catch (_: Exception) {
                            penalizeWorkerHost(targetHost)
                            if (!poolRunning.get()) break
                            try {
                                Thread.sleep(retryBackoffMs * 4L)
                            } catch (_: InterruptedException) {
                                break
                            }
                        }
                    }
                }, "palang-ws-cluster-${hostIdx + 1}").apply {
                    isDaemon = true
                    start()
                }
                poolThreads.add(t)
            }
        } else {
            val count = poolSize.coerceAtLeast(1)
            val singleQueue = LinkedBlockingQueue<PreWarmedWs>(count)
            workerPoolQueues = listOf(singleQueue)
            poolRunning.set(true)
            val onlyHost = hosts.first()
            for (idx in 1..count) {
                val t = Thread({
                    while (poolRunning.get()) {
                        try {
                            val ws = connectRawWs(profile, overrideWorkerHost = onlyHost)
                            if (!poolRunning.get()) {
                                runCatching { ws.socket.close() }
                                break
                            }
                            var enqueued = false
                            while (poolRunning.get() && !enqueued) {
                                enqueued = singleQueue.offer(ws, 400L, TimeUnit.MILLISECONDS)
                            }
                            if (!enqueued) {
                                runCatching { ws.socket.close() }
                            }
                        } catch (_: InterruptedException) {
                            break
                        } catch (_: Exception) {
                            if (!poolRunning.get()) break
                            try {
                                Thread.sleep(retryBackoffMs)
                            } catch (_: InterruptedException) {
                                break
                            }
                        }
                    }
                }, "palang-ws-pool-$idx").apply {
                    isDaemon = true
                    start()
                }
                poolThreads.add(t)
            }
        }
    }

    fun stopPool() {
        poolRunning.set(false)
        poolProfileKey = null
        for (t in poolThreads) {
            t.interrupt()
        }
        poolThreads.clear()
        val queues = workerPoolQueues
        workerPoolQueues = emptyList()
        poolWorkerHosts = emptyList()
        for (q in queues) {
            while (true) {
                val ws = q.poll() ?: break
                runCatching { ws.socket.close() }
            }
        }
    }

    private fun profilePoolKey(profile: VpnProfile): String =
        "${profile.id}|${profile.protocol.id}|${profile.proxyIp}|${profile.workerUrl}|${profile.workerHost}|${profile.allWorkerHosts.joinToString(",")}|${profile.useCleanIp}|${profile.cleanIp}|${upstreamProxy.enabled}|${upstreamProxy.type.id}|${upstreamProxy.host}|${upstreamProxy.port}"

    private fun acquireRawWs(
        profile: VpnProfile,
        usePool: Boolean,
        excludeWorkerHost: String? = null
    ): Pair<PreWarmedWs, Boolean> {
        val waitMs = if (profile.protocol.isV2Family) {
            AmirProtocol.AMIR2_POOL_WAIT_MS
        } else {
            POOL_WAIT_MS
        }
        val queues = workerPoolQueues
        val hosts = poolWorkerHosts
        if (usePool && poolRunning.get() && queues.isNotEmpty() && poolProfileKey == profilePoolKey(profile)) {
            if (queues.size > 1 && hosts.size == queues.size) {
                val n = queues.size
                val startIdx = Math.floorMod(workerRrCounter.getAndIncrement(), n)
                // Round-robin: grab warm socket from next worker in ring first, then scan others
                for (offset in 0 until n) {
                    val idx = (startIdx + offset) % n
                    if (excludeWorkerHost != null && hosts[idx].equals(excludeWorkerHost, ignoreCase = true)) {
                        continue
                    }
                    queues[idx].poll()?.let { ws ->
                        if (!ws.socket.isClosed) return ws to true
                    }
                }
                // Brief wait on preferred slot before direct dial
                val preferredIdx = if (excludeWorkerHost != null && hosts[startIdx].equals(excludeWorkerHost, ignoreCase = true)) {
                    (startIdx + 1) % n
                } else {
                    startIdx
                }
                runCatching { queues[preferredIdx].poll(waitMs, TimeUnit.MILLISECONDS) }
                    .getOrNull()
                    ?.let { ws ->
                        if (!ws.socket.isClosed) return ws to true
                    }
                return connectRawWs(profile, overrideWorkerHost = hosts[preferredIdx]) to false
            } else {
                val q = queues.first()
                q.poll()?.let { ws ->
                    if (!ws.socket.isClosed) return ws to true
                }
                runCatching { q.poll(waitMs, TimeUnit.MILLISECONDS) }
                    .getOrNull()
                    ?.let { ws ->
                        if (!ws.socket.isClosed) return ws to true
                    }
            }
        }
        val allHosts = profile.allWorkerHosts
        val targetHost = if (allHosts.size > 1) {
            pickNextWorkerHost(allHosts, excludeHost = excludeWorkerHost)
        } else {
            null
        }
        return connectRawWs(profile, overrideWorkerHost = targetHost) to false
    }

    fun openTunnel(
        profile: VpnProfile,
        targetHost: String,
        targetPort: Int,
        countAsActiveTunnel: Boolean = true,
        usePool: Boolean = true,
        initialPayload: ByteArray = ByteArray(0)
    ): DirectAmirSession {
        val (rawWs, fromPool) = acquireRawWs(profile, usePool)
        return try {
            val session = handshakeAmir(
                rawWs = rawWs,
                profile = profile,
                targetHost = targetHost,
                targetPort = targetPort,
                countAsActiveTunnel = countAsActiveTunnel,
                initialPayload = initialPayload
            )
            clearWorkerPenalty(rawWs.workerHost)
            session
        } catch (e: Exception) {
            runCatching { rawWs.socket.close() }
            val shouldRetry = fromPool || profile.isMultiWorker
            if (shouldRetry) {
                if (profile.isMultiWorker) {
                    penalizeWorkerHost(rawWs.workerHost)
                }
                val (fresh, _) = acquireRawWs(
                    profile = profile,
                    usePool = fromPool && profile.isMultiWorker,
                    excludeWorkerHost = if (profile.isMultiWorker) rawWs.workerHost else null
                )
                try {
                    val session = handshakeAmir(
                        rawWs = fresh,
                        profile = profile,
                        targetHost = targetHost,
                        targetPort = targetPort,
                        countAsActiveTunnel = countAsActiveTunnel,
                        initialPayload = initialPayload
                    )
                    clearWorkerPenalty(fresh.workerHost)
                    session
                } catch (retryErr: Exception) {
                    runCatching { fresh.socket.close() }
                    if (profile.isMultiWorker) {
                        penalizeWorkerHost(fresh.workerHost)
                    }
                    throw retryErr
                }
            } else {
                throw e
            }
        }
    }

    fun measureLatency(profile: VpnProfile): Result<PingResult> {
        return runCatching {
            val start = System.currentTimeMillis()
            val session = openTunnel(
                profile = profile,
                targetHost = "8.8.8.8",
                targetPort = 443,
                countAsActiveTunnel = false,
                usePool = false
            )
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val viaClean = session.viaCleanIp
            val route = session.routeLabel
            session.close()
            PingResult(latencyMs = elapsed, viaCleanIp = viaClean, endpoint = route)
        }
    }

    /**
     * Real Delay test (HTTPS 204 over the encrypted AMIR/AMIR2 tunnel):
     * Probes https://www.gstatic.com/generate_204 over TLS and validates HTTP 204/200.
     */
    fun measureRealDelay(profile: VpnProfile, timeoutMs: Int = 8_000): Result<PingResult> {
        return TunnelDiagnostics.measureRealDelay(
            profile = profile,
            connectedSocksPort = null,
            timeoutMs = timeoutMs
        )
    }

    private fun connectRawWs(
        profile: VpnProfile,
        overrideWorkerHost: String? = null
    ): PreWarmedWs {
        val normalizedUrl = AmirConfigCodec.normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val uri = URI(normalizedUrl)
        val isTls = uri.scheme.equals("wss", true) || uri.scheme.equals("https", true)
        val allHosts = profile.allWorkerHosts
        val effectiveHost = overrideWorkerHost?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (allHosts.size > 1) pickNextWorkerHost(allHosts) else (uri.host?.takeIf { it.isNotBlank() } ?: profile.workerHost.trim())
        val urlHost = effectiveHost
        val sniHost = effectiveHost
        val port = if (uri.port > 0) uri.port else if (isTls) 443 else 80
        val pathAndQuery = buildString {
            append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
            if (!uri.rawQuery.isNullOrEmpty()) {
                append('?').append(uri.rawQuery)
            }
        }
        val rng = ThreadLocalRandom.current()
        val isAmir2 = profile.protocol.isV2Family
        val subprotos = profile.subprotocolList
        val subproto = if (isAmir2) {
            if (subprotos.size == 1) subprotos.first() else AmirProtocol.AMIR2_SUBPROTOCOL
        } else {
            subprotos[rng.nextInt(subprotos.size)]
        }
        val connectTimeoutMs = if (isAmir2) AmirProtocol.AMIR2_CONNECT_TIMEOUT_MS else CONNECT_TIMEOUT_MS
        val cleanIps = profile.cleanIpList
        val clusterPrefix = if (allHosts.size > 1) "${allHosts.size} Workers • " else ""

        var cleanError: Exception? = null
        if (profile.useCleanIp && cleanIps.isNotEmpty()) {
            val ordered = orderCleanIps(cleanIps)
            for (cleanIp in ordered.take(2)) {
                val startNs = System.nanoTime()
                try {
                    val ws = dialWsEndpoint(
                        dialHost = cleanIp,
                        sniHost = sniHost,
                        port = port,
                        pathAndQuery = pathAndQuery,
                        isTls = isTls,
                        subprotocol = subproto,
                        connectTimeoutMs = connectTimeoutMs,
                        viaCleanIp = true,
                        routeLabel = "${clusterPrefix}Clean IP ($cleanIp)"
                    )
                    val dialMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    recordCleanIpRtt(cleanIp, dialMs)
                    return ws
                } catch (e: Exception) {
                    penalizeCleanIp(cleanIp)
                    cleanError = e
                }
            }
        }

        return try {
            dialWsEndpoint(
                dialHost = urlHost,
                sniHost = sniHost,
                port = port,
                pathAndQuery = pathAndQuery,
                isTls = isTls,
                subprotocol = subproto,
                connectTimeoutMs = connectTimeoutMs,
                viaCleanIp = false,
                routeLabel = if (allHosts.size > 1) "${allHosts.size} Workers • Direct" else "Direct ($sniHost)"
            )
        } catch (directError: Exception) {
            if (cleanError != null) {
                throw IOException(
                    "CleanIP failed (${cleanError.message}); Direct failed (${directError.message})",
                    directError
                )
            }
            throw directError
        }
    }

    private fun dialWsEndpoint(
        dialHost: String,
        sniHost: String,
        port: Int,
        pathAndQuery: String,
        isTls: Boolean,
        subprotocol: String,
        connectTimeoutMs: Int,
        viaCleanIp: Boolean,
        routeLabel: String
    ): PreWarmedWs {
        val rawSocket = Socket()
        var activeSocket: Socket = rawSocket
        try {
            socketProtector?.invoke(rawSocket)
            rawSocket.tcpNoDelay = true
            rawSocket.keepAlive = true

            val effectiveRouteLabel = if (upstreamProxy.isUsable) {
                "$routeLabel • ${upstreamProxy.type.displayName} Upstream"
            } else {
                routeLabel
            }

            if (upstreamProxy.isUsable) {
                val proxyAddr = resolveHostCached(upstreamProxy.host.trim())
                rawSocket.connect(InetSocketAddress(proxyAddr, upstreamProxy.port), connectTimeoutMs)
                rawSocket.soTimeout = connectTimeoutMs
                UpstreamProxyConnector.establishTunnel(
                    socket = rawSocket,
                    upstream = upstreamProxy,
                    targetHost = dialHost,
                    targetPort = port
                )
            } else {
                val dialAddr = resolveHostCached(dialHost)
                rawSocket.connect(InetSocketAddress(dialAddr, port), connectTimeoutMs)
                rawSocket.soTimeout = connectTimeoutMs
            }

            if (isTls) {
                val cleanSni = sniHost.trim().trimEnd('.')
                val sslSocket = sslSocketFactory.createSocket(rawSocket, cleanSni, port, true) as SSLSocket
                activeSocket = sslSocket
                sslSocket.tcpNoDelay = true
                sslSocket.soTimeout = connectTimeoutMs
                val params = sslSocket.sslParameters
                if (cleanSni.isNotEmpty() &&
                    AmirProtocol.parseIpv4Literal(cleanSni) == null &&
                    AmirProtocol.parseIpv6Literal(cleanSni) == null
                ) {
                    runCatching { params.serverNames = listOf(SNIHostName(cleanSni)) }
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

            return PreWarmedWs(
                socket = activeSocket,
                input = input,
                rawOutput = rawOutput,
                viaCleanIp = viaCleanIp,
                routeLabel = effectiveRouteLabel,
                workerHost = sniHost
            )
        } catch (e: Exception) {
            runCatching { activeSocket.close() }
            runCatching { rawSocket.close() }
            throw e
        }
    }

    private fun handshakeAmir(
        rawWs: PreWarmedWs,
        profile: VpnProfile,
        targetHost: String,
        targetPort: Int,
        countAsActiveTunnel: Boolean,
        initialPayload: ByteArray = ByteArray(0)
    ): DirectAmirSession {
        val secret = profile.uuid.trim()
        val isAmir2 = profile.protocol.isV2Family
        // NAT64 is configured on the AMIR2.1 worker during signup; keep client-side NAT64 disabled
        // so local DNS/IPv6 synthesis never interferes with client connections.
        val initFrame = if (isAmir2) {
            AmirProtocol.buildInitV2Frame(
                secret = secret,
                host = targetHost,
                port = targetPort,
                proxyIp = profile.proxyIp.trim(),
                initialPayload = initialPayload,
                nat64V6 = null
            )
        } else {
            AmirProtocol.buildInitFrame(secret, targetHost, targetPort)
        }
        val effectiveRoute = if (isAmir2 && profile.proxyIp.isNotBlank()) {
            "${rawWs.routeLabel} • Proxy ${profile.proxyIp.trim()}"
        } else {
            rawWs.routeLabel
        }
        val session = DirectAmirSession(
            socket = rawWs.socket,
            input = rawWs.input,
            rawOutput = rawWs.rawOutput,
            key = initFrame.key,
            viaCleanIp = rawWs.viaCleanIp,
            routeLabel = effectiveRoute
        )
        rawWs.socket.soTimeout = if (isAmir2) AmirProtocol.AMIR2_ACK_TIMEOUT_MS else ACK_TIMEOUT_MS
        session.sendRawBinary(initFrame.payload)
        val ack = session.readRawBinary()
            ?: throw IOException("Worker closed before ${profile.protocol.displayName} ACK")
        if (!AmirProtocol.verifyAck(ack, initFrame.key)) {
            throw IOException("Invalid ${profile.protocol.displayName} HMAC ACK")
        }

        rawWs.socket.soTimeout = 0
        if (countAsActiveTunnel) {
            session.markActiveTunnel()
        }
        return session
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
