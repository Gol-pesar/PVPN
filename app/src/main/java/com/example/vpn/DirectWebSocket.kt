package com.example.vpn

import android.os.Build
import com.example.data.VpnStateStore
import com.example.model.AmirConfigCodec
import com.example.model.LogLevel
import com.example.model.PingResult
import com.example.model.SniSpoofConfig
import com.example.model.TlsFragmentConfig
import com.example.model.TlsFragmentMode
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * High-speed direct RFC 6455 WebSocket session over native Android BoringSSL SSLSocket.
 * - Zero OkHttp overhead, zero BufferedOutputStream double-copy, lazy-grown frame buffer
 * - Fused single-pass AMIR XOR + WebSocket masking written in one syscall directly to SSLSocket
 * - Fixed 64 KB CHUNK_SIZE matching the classic AMIR core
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

    fun hasBufferedInput(): Boolean =
        runCatching { input.available() > 0 }.getOrDefault(false)

    fun setReadTimeout(timeoutMs: Int) {
        runCatching { socket.soTimeout = timeoutMs }
    }

    fun sendPlaintext(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Boolean {
        if (closed.get() || length <= 0) return false
        var pos = offset
        val end = offset + length
        while (pos < end) {
            if (closed.get()) return false
            val chunkLen = minOf(end - pos, AmirProtocol.CHUNK_SIZE)
            val isLastChunk = (pos + chunkLen) >= end
            try {
                writeFrameLocked(
                    opcode = 0x2,
                    src = data,
                    srcOff = pos,
                    length = chunkLen,
                    amirKey = key,
                    flushAfterWrite = isLastChunk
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
            amirKey = null,
            flushAfterWrite = true
        )
    }

    internal fun readRawBinary(): ByteArray? = readBinaryMessage(decryptWithKey = null)

    private fun writeFrameLocked(
        opcode: Int,
        src: ByteArray,
        srcOff: Int,
        length: Int,
        amirKey: ByteArray?,
        flushAfterWrite: Boolean = false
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
                val targetSize = maxOf(totalLen, minOf(txFrameBuf.size * 2, 16 + AmirProtocol.CHUNK_SIZE))
                txFrameBuf = ByteArray(targetSize)
            }
            val buf = txFrameBuf
            var p = 0
            buf[p++] = (0x80 or (opcode and 0x0F)).toByte()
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
            if (flushAfterWrite) {
                rawOutput.flush()
            }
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
                    runCatching { writeFrameLocked(0xA, payload, 0, payloadLen, null, flushAfterWrite = true) }
                }
                0xA -> Unit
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
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Clean, fast direct BoringSSL AMIR dialer with pre-warmed WebSocket connection pool,
 * classic TLS Fragment, Upstream Proxy, Clean IP routing, and SNI Spoof.
 */
class DirectAmirDialer(
    private val socketProtector: ((Socket) -> Boolean)? = { WorkerVpnService.protectSocket(it) },
    private val upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
    private val tlsFragment: TlsFragmentConfig = TlsFragmentConfig(),
    private val sniSpoof: SniSpoofConfig = SniSpoofConfig(),
    private val sslContextOverride: SSLContext? = null
) {
    private class SniSpoofRejectedException(val statusCode: Int, message: String) : IOException(message)

    private enum class SniAttemptKind { DIRECT, CUSTOM_SPOOF, SAME_ZONE_SPOOF, SPLIT_CASE_SPOOF }

    private data class SniAttempt(
        val kind: SniAttemptKind,
        val sniHost: String,
        val useSurgicalSplit: Boolean,
        val cacheKey: String?,
        val badge: String
    )

    companion object {
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val ACK_TIMEOUT_MS = 6_000
        private const val POOL_WAIT_MS = 60L
        private const val POOL_RETRY_MS = 40L
        private const val POOL_MAX_AGE_MS = 45_000L
        private const val SOCKET_BUFFER_BYTES = 512 * 1024
        private const val MAX_PARALLEL_RACE_CANDIDATES = 6
        private const val RACE_STAGGER_MS = 30L
        private const val WORKER_DNS_TTL_MS = 60_000L
        private const val SNI_REJECT_TTL_MS = 10 * 60_000L
        private const val INPUT_BUFFER_BYTES = AmirProtocol.STREAM_BUFFER
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

        private val SURGICAL_SNI_FRAGMENT_CONFIG = TlsFragmentConfig(
            enabled = true,
            mode = TlsFragmentMode.TLS_HELLO,
            lengthMin = 20,
            lengthMax = 40,
            intervalMinMs = 1,
            intervalMaxMs = 3
        )

        private val sharedSslContext: SSLContext by lazy {
            SSLContext.getInstance("TLS").apply {
                init(null, null, null)
            }
        }
        private val sharedSslSocketFactory: SSLSocketFactory
            get() = sharedSslContext.socketFactory

        private const val NAT64_DNS_TIMEOUT_MS = 3_000L
        private const val NAT64_DNS_TTL_MS = 60_000L

        private data class CachedDnsList(val addrs: List<InetAddress>, val expiresAtMs: Long)
        private data class CachedNat64V4(val ipv4: ByteArray?, val expiresAtMs: Long)
        private val workerDnsCache = ConcurrentHashMap<String, CachedDnsList>()
        private val nat64V4Cache = ConcurrentHashMap<String, CachedNat64V4>()
        private val baselineIpRttMs = ConcurrentHashMap<String, Long>()
        private val sniSpoofRejectedUntilMs = ConcurrentHashMap<String, Long>()
        private val sniFallbackLoggedAtMs = ConcurrentHashMap<String, Long>()

        fun clearSniSpoofCache() {
            sniSpoofRejectedUntilMs.clear()
            sniFallbackLoggedAtMs.clear()
            SniDecoyBuilder.clearCooldownCache()
        }

        private fun isSniStageRejected(key: String): Boolean {
            val expiresAt = sniSpoofRejectedUntilMs[key] ?: return false
            if (System.currentTimeMillis() < expiresAt) return true
            sniSpoofRejectedUntilMs.remove(key)
            return false
        }

        private fun markSniStageRejected(key: String) {
            if (sniSpoofRejectedUntilMs.size > 128) sniSpoofRejectedUntilMs.clear()
            sniSpoofRejectedUntilMs[key] = System.currentTimeMillis() + SNI_REJECT_TTL_MS
        }

        private fun logSniFallbackOnce(key: String, message: String) {
            val now = System.currentTimeMillis()
            val last = sniFallbackLoggedAtMs[key] ?: 0L
            if (now - last >= 60_000L) {
                if (sniFallbackLoggedAtMs.size > 64) sniFallbackLoggedAtMs.clear()
                sniFallbackLoggedAtMs[key] = now
                VpnStateStore.log(LogLevel.INFO, "SNI", message)
            }
        }

        internal fun parseHttpStatusCode(statusLine: String): Int {
            val firstSpace = statusLine.indexOf(' ')
            if (firstSpace < 0 || firstSpace + 4 > statusLine.length) return -1
            return statusLine.substring(firstSpace + 1, firstSpace + 4).toIntOrNull() ?: -1
        }

        internal fun resetBaselineRttForTest() {
            baselineIpRttMs.clear()
        }

        internal fun clearTransientPenalties() {
            for (entry in baselineIpRttMs.entries) {
                if (entry.value >= 1_500L) {
                    baselineIpRttMs.remove(entry.key)
                }
            }
        }

        internal fun orderBaselineIps(ips: List<String>): List<String> {
            if (ips.size <= 1) return ips
            return ips.sortedBy { baselineIpRttMs[it] ?: 200L }
        }

        internal fun recordBaselineIpRtt(ip: String, rttMs: Long) {
            if (baselineIpRttMs.size > 128) baselineIpRttMs.clear()
            val safe = rttMs.coerceAtLeast(1L)
            baselineIpRttMs.compute(ip) { _, prev ->
                if (prev == null) safe else ((prev * 3L + safe) / 4L).coerceAtLeast(1L)
            }
        }

        internal fun penalizeBaselineIp(ip: String) {
            if (baselineIpRttMs.size > 128) baselineIpRttMs.clear()
            baselineIpRttMs.compute(ip) { _, prev ->
                ((prev ?: 200L) + 2_000L).coerceAtMost(12_000L)
            }
        }

        private val nat64DnsExecutor = Executors.newCachedThreadPool(
            ThreadFactory { r ->
                Thread(r, "palang-nat64-dns").apply { isDaemon = true }
            }
        )

        private val raceExecutor = Executors.newCachedThreadPool(
            ThreadFactory { r ->
                Thread(r, "palang-parallel-race").apply { isDaemon = true }
            }
        )

        /**
         * Happy-Eyeballs multi-threaded parallel racer:
         * launches up to [maxConcurrency] candidate dials concurrently (staggered by [staggerMs]
         * so the historically fastest IP gets first shot while backups race in parallel).
         * Returns the first winner immediately and cancels/closes all slower losers.
         */
        internal fun <T : Any> raceCandidatesParallel(
            candidates: List<String>,
            staggerMs: Long = RACE_STAGGER_MS,
            maxConcurrency: Int = MAX_PARALLEL_RACE_CANDIDATES,
            onWinnerRtt: ((String, Long) -> Unit)? = null,
            onFailure: ((String) -> Unit)? = null,
            closeUnused: (T) -> Unit,
            dialOne: (candidate: String, cancelSignal: AtomicBoolean, registerSocket: (Socket) -> Unit) -> T
        ): Pair<String, T> {
            val batch = candidates.distinct().take(maxConcurrency.coerceAtLeast(1))
            require(batch.isNotEmpty()) { "No candidates to race" }
            if (batch.size == 1) {
                val ip = batch.first()
                val startNs = System.nanoTime()
                return try {
                    val res = dialOne(ip, AtomicBoolean(false)) {}
                    val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    onWinnerRtt?.invoke(ip, rttMs)
                    ip to res
                } catch (e: Exception) {
                    onFailure?.invoke(ip)
                    throw e
                }
            }

            val cancelled = AtomicBoolean(false)
            val winner = AtomicReference<Pair<String, T>?>(null)
            val lastError = AtomicReference<Exception?>(null)
            val remaining = AtomicInteger(batch.size)
            val doneLatch = CountDownLatch(1)
            val inFlightSockets = CopyOnWriteArrayList<Pair<String, Socket>>()

            for ((idx, candidate) in batch.withIndex()) {
                val delayMs = idx * staggerMs
                raceExecutor.execute {
                    try {
                        if (delayMs > 0L) {
                            var waited = 0L
                            while (waited < delayMs) {
                                if (cancelled.get()) return@execute
                                val slice = minOf(10L, delayMs - waited)
                                Thread.sleep(slice)
                                waited += slice
                            }
                        }
                        if (cancelled.get()) return@execute

                        val startNs = System.nanoTime()
                        val result = dialOne(candidate, cancelled) { sock ->
                            if (cancelled.get()) {
                                runCatching { sock.close() }
                            } else {
                                inFlightSockets.add(candidate to sock)
                            }
                        }
                        val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        if (winner.compareAndSet(null, candidate to result)) {
                            cancelled.set(true)
                            onWinnerRtt?.invoke(candidate, rttMs)
                            doneLatch.countDown()
                            // Immediately abort all losing sockets so stalled handshakes never linger
                            for ((sockCandidate, sock) in inFlightSockets) {
                                if (sockCandidate != candidate) {
                                    runCatching { sock.close() }
                                }
                            }
                        } else {
                            runCatching { closeUnused(result) }
                        }
                    } catch (e: Exception) {
                        if (!cancelled.get()) {
                            onFailure?.invoke(candidate)
                            lastError.set(e)
                        }
                    } finally {
                        if (remaining.decrementAndGet() == 0) {
                            doneLatch.countDown()
                        }
                    }
                }
            }

            try {
                doneLatch.await()
            } catch (ie: InterruptedException) {
                cancelled.set(true)
                for ((_, sock) in inFlightSockets) {
                    runCatching { sock.close() }
                }
                Thread.currentThread().interrupt()
                throw IOException("Parallel dial interrupted", ie)
            }

            val won = winner.get()
            if (won != null) {
                return won
            }
            throw lastError.get() ?: IOException("All parallel dial candidates failed")
        }

        private fun resolveAllHostsCached(host: String): List<InetAddress> {
            val clean = host.trim().removePrefix("[").removeSuffix("]")
            val literalV4 = AmirProtocol.parseIpv4Literal(clean)
            if (literalV4 != null) return listOf(InetAddress.getByAddress(clean, literalV4))
            val literalV6 = AmirProtocol.parseIpv6Literal(clean)
            if (literalV6 != null) return listOf(InetAddress.getByAddress(clean, literalV6))

            val now = System.currentTimeMillis()
            val cached = workerDnsCache[clean]
            if (cached != null && now < cached.expiresAtMs && cached.addrs.isNotEmpty()) {
                return cached.addrs
            }
            val resolved = InetAddress.getAllByName(clean).toList()
            if (workerDnsCache.size > 64) {
                workerDnsCache.clear()
            }
            workerDnsCache[clean] = CachedDnsList(resolved, now + WORKER_DNS_TTL_MS)
            return resolved
        }

        private fun resolveHostCached(host: String): InetAddress =
            resolveAllHostsCached(host).first()

        internal fun isPublicIpv4(bytes: ByteArray): Boolean {
            if (bytes.size != 4) return false
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            return when {
                b0 == 0 -> false
                b0 == 10 -> false
                b0 == 127 -> false
                b0 == 100 && b1 in 64..127 -> false
                b0 == 169 && b1 == 254 -> false
                b0 == 172 && b1 in 16..31 -> false
                b0 == 192 && b1 == 168 -> false
                b0 == 198 && (b1 == 18 || b1 == 19) -> false
                b0 >= 224 -> false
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

    private val activeSslContext: SSLContext
        get() = sslContextOverride ?: sharedSslContext

    private val sslSocketFactory: SSLSocketFactory
        get() = sslContextOverride?.socketFactory ?: sharedSslSocketFactory

    @Volatile
    private var wsPool: LinkedBlockingQueue<PreWarmedWs>? = null
    private val poolRunning = AtomicBoolean(false)
    private val poolThreads = CopyOnWriteArrayList<Thread>()
    @Volatile
    private var poolProfileKey: String? = null

    fun startPool(
        profile: VpnProfile,
        poolSize: Int = if (profile.protocol.isV2Family) {
            AmirProtocol.AMIR2_WS_POOL_SIZE
        } else {
            AmirProtocol.WS_POOL_SIZE
        }
    ) {
        stopPool()
        poolProfileKey = profilePoolKey(profile)
        poolRunning.set(true)

        val count = poolSize.coerceAtLeast(1)
        val queue = LinkedBlockingQueue<PreWarmedWs>(count)
        wsPool = queue

        val retryBackoffMs = if (profile.protocol.isV2Family) {
            AmirProtocol.AMIR2_POOL_RETRY_MS
        } else {
            POOL_RETRY_MS
        }

        for (idx in 1..count) {
            val staggerStartMs = (idx - 1) * 18L
            val t = Thread({
                if (staggerStartMs > 0L) {
                    try {
                        Thread.sleep(staggerStartMs)
                    } catch (_: InterruptedException) {
                        return@Thread
                    }
                }
                while (poolRunning.get()) {
                    try {
                        val ws = connectRawWs(profile)
                        if (!poolRunning.get()) {
                            runCatching { ws.socket.close() }
                            break
                        }
                        var enqueued = false
                        while (poolRunning.get() && !enqueued) {
                            if (System.currentTimeMillis() - ws.createdAtMs >= POOL_MAX_AGE_MS) {
                                break
                            }
                            enqueued = queue.offer(ws, 400L, TimeUnit.MILLISECONDS)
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

    fun stopPool() {
        poolRunning.set(false)
        poolProfileKey = null
        for (t in poolThreads) {
            t.interrupt()
        }
        poolThreads.clear()
        val queue = wsPool
        wsPool = null
        if (queue != null) {
            while (true) {
                val ws = queue.poll() ?: break
                runCatching { ws.socket.close() }
            }
        }
    }

    private fun profilePoolKey(profile: VpnProfile): String {
        val frag = tlsFragment.normalized()
        return "${profile.id}|${profile.protocol.id}|${profile.proxyIp}|${profile.workerUrl}|${profile.workerHost}|${profile.useCleanIp}|${profile.cleanIp}|${upstreamProxy.enabled}|${upstreamProxy.type.id}|${upstreamProxy.host}|${upstreamProxy.port}|${frag.enabled}|${frag.mode.id}|${frag.lengthMin}-${frag.lengthMax}|${frag.intervalMinMs}-${frag.intervalMaxMs}|${sniSpoof.enabled}|${sniSpoof.resolvedSniHost()}"
    }

    private fun isPooledWsFresh(ws: PreWarmedWs): Boolean =
        !ws.socket.isClosed && (System.currentTimeMillis() - ws.createdAtMs) < POOL_MAX_AGE_MS

    private fun acquireRawWs(profile: VpnProfile, usePool: Boolean): Pair<PreWarmedWs, Boolean> {
        val waitMs = if (profile.protocol.isV2Family) {
            AmirProtocol.AMIR2_POOL_WAIT_MS
        } else {
            POOL_WAIT_MS
        }
        val queue = wsPool
        if (usePool && poolRunning.get() && queue != null && poolProfileKey == profilePoolKey(profile)) {
            while (true) {
                val ws = queue.poll() ?: break
                if (isPooledWsFresh(ws)) {
                    return ws to true
                }
                runCatching { ws.socket.close() }
            }
            runCatching { queue.poll(waitMs, TimeUnit.MILLISECONDS) }
                .getOrNull()
                ?.let { ws ->
                    if (isPooledWsFresh(ws)) {
                        return ws to true
                    }
                    runCatching { ws.socket.close() }
                }
        }
        return connectRawWs(profile) to false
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
            handshakeAmir(
                rawWs = rawWs,
                profile = profile,
                targetHost = targetHost,
                targetPort = targetPort,
                countAsActiveTunnel = countAsActiveTunnel,
                initialPayload = initialPayload
            )
        } catch (e: Exception) {
            runCatching { rawWs.socket.close() }
            if (fromPool) {
                val fresh = connectRawWs(profile)
                try {
                    handshakeAmir(
                        rawWs = fresh,
                        profile = profile,
                        targetHost = targetHost,
                        targetPort = targetPort,
                        countAsActiveTunnel = countAsActiveTunnel,
                        initialPayload = initialPayload
                    )
                } catch (retryErr: Exception) {
                    runCatching { fresh.socket.close() }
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

    fun measureRealDelay(profile: VpnProfile, timeoutMs: Int = 8_000): Result<PingResult> {
        return TunnelDiagnostics.measureRealDelay(
            profile = profile,
            connectedSocksPort = null,
            timeoutMs = timeoutMs,
            upstreamProxy = upstreamProxy,
            tlsFragment = tlsFragment,
            sniSpoof = sniSpoof
        )
    }

    private fun connectRawWs(profile: VpnProfile): PreWarmedWs {
        val normalizedUrl = AmirConfigCodec.normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val uri = URI(normalizedUrl)
        val isTls = uri.scheme.equals("wss", true) || uri.scheme.equals("https", true)
        val urlHost = uri.host?.takeIf { it.isNotBlank() }
            ?: profile.workerHost.trim()
                .removePrefix("https://").removePrefix("http://")
                .removePrefix("wss://").removePrefix("ws://")
                .substringBefore('/').substringBefore(':')
        val workerHost = profile.workerHost.trim()
            .removePrefix("https://").removePrefix("http://")
            .removePrefix("wss://").removePrefix("ws://")
            .substringBefore('/').substringBefore(':')
            .trimEnd('.')
            .ifEmpty { urlHost }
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

        var cleanError: Exception? = null
        if (profile.useCleanIp && cleanIps.isNotEmpty()) {
            val ordered = orderBaselineIps(cleanIps).take(MAX_PARALLEL_RACE_CANDIDATES)
            try {
                val (_, wonWs) = raceCandidatesParallel(
                    candidates = ordered,
                    staggerMs = RACE_STAGGER_MS,
                    maxConcurrency = MAX_PARALLEL_RACE_CANDIDATES,
                    onWinnerRtt = { ip, rttMs -> recordBaselineIpRtt(ip, rttMs) },
                    onFailure = { ip -> penalizeBaselineIp(ip) },
                    closeUnused = { ws -> runCatching { ws.socket.close() } }
                ) { cleanIp, cancelSignal, registerSocket ->
                    if (cancelSignal.get()) throw IOException("Race already won")
                    dialWsEndpoint(
                        dialHost = cleanIp,
                        workerHost = workerHost,
                        port = port,
                        pathAndQuery = pathAndQuery,
                        isTls = isTls,
                        subprotocol = subproto,
                        connectTimeoutMs = connectTimeoutMs,
                        viaCleanIp = true,
                        routeLabel = "Clean IP ($cleanIp)",
                        registerSocket = registerSocket
                    )
                }
                return wonWs
            } catch (e: Exception) {
                cleanError = e
            }
        }

        if (!upstreamProxy.isUsable) {
            val allAddrs = runCatching { resolveAllHostsCached(urlHost) }.getOrNull().orEmpty()
            if (allAddrs.isNotEmpty()) {
                val rawDirectIps = buildList {
                    allAddrs.filterIsInstance<Inet4Address>().forEach { addr ->
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank() && ip !in this) add(ip)
                    }
                    allAddrs.filterIsInstance<Inet6Address>().forEach { addr ->
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank() && ip !in this) add(ip)
                    }
                }.take(4)
                val orderedDirectIps = orderBaselineIps(rawDirectIps)

                try {
                    val (_, wonWs) = raceCandidatesParallel(
                        candidates = orderedDirectIps,
                        staggerMs = RACE_STAGGER_MS,
                        maxConcurrency = 4,
                        onWinnerRtt = { ip, rttMs -> recordBaselineIpRtt(ip, rttMs) },
                        onFailure = { ip -> penalizeBaselineIp(ip) },
                        closeUnused = { ws -> runCatching { ws.socket.close() } }
                    ) { ip, cancelSignal, registerSocket ->
                        if (cancelSignal.get()) throw IOException("Race already won")
                        dialWsEndpoint(
                            dialHost = ip,
                            workerHost = workerHost,
                            port = port,
                            pathAndQuery = pathAndQuery,
                            isTls = isTls,
                            subprotocol = subproto,
                            connectTimeoutMs = connectTimeoutMs,
                            viaCleanIp = false,
                            routeLabel = "Direct ($workerHost)",
                            registerSocket = registerSocket
                        )
                    }
                    return wonWs
                } catch (lastDirectErr: Exception) {
                    if (cleanError != null) {
                        throw IOException(
                            "CleanIP failed (${cleanError.message}); Direct failed (${lastDirectErr.message})",
                            lastDirectErr
                        )
                    }
                    throw lastDirectErr
                }
            }
        }

        return try {
            dialWsEndpoint(
                dialHost = urlHost,
                workerHost = workerHost,
                port = port,
                pathAndQuery = pathAndQuery,
                isTls = isTls,
                subprotocol = subproto,
                connectTimeoutMs = connectTimeoutMs,
                viaCleanIp = false,
                routeLabel = "Direct ($workerHost)"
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

    private fun buildSniAttemptPlan(workerHost: String, isTls: Boolean): List<SniAttempt> {
        val cleanWorker = workerHost.trim().trimEnd('.')
        val lowerWorker = cleanWorker.lowercase()
        if (!isTls || !sniSpoof.isUsable) {
            return listOf(
                SniAttempt(
                    kind = SniAttemptKind.DIRECT,
                    sniHost = cleanWorker,
                    useSurgicalSplit = false,
                    cacheKey = null,
                    badge = ""
                )
            )
        }

        val attempts = ArrayList<SniAttempt>(3)
        val requestedSni = sniSpoof.resolvedSniHost()

        // Stage 1: Custom spoofed SNI (works on same-zone custom domains, CF SaaS/fallback origins, CDNs)
        if (requestedSni.isNotEmpty() && !requestedSni.equals(lowerWorker, ignoreCase = true)) {
            val key1 = "custom|$lowerWorker|$requestedSni"
            if (!isSniStageRejected(key1)) {
                attempts.add(
                    SniAttempt(
                        kind = SniAttemptKind.CUSTOM_SPOOF,
                        sniHost = requestedSni,
                        useSurgicalSplit = false,
                        cacheKey = key1,
                        badge = "SNI $requestedSni"
                    )
                )
            }
        }

        // Stage 2: Same-zone wildcard sibling subdomain (e.g. www.<parent>) + surgical SNI split
        val sameZoneSni = SniSpoofConfig.deriveSameZoneSpoofHost(lowerWorker)
        if (sameZoneSni != null &&
            !sameZoneSni.equals(requestedSni, ignoreCase = true) &&
            !sameZoneSni.equals(lowerWorker, ignoreCase = true)
        ) {
            val key2 = "zone|$lowerWorker|$sameZoneSni"
            if (!isSniStageRejected(key2)) {
                attempts.add(
                    SniAttempt(
                        kind = SniAttemptKind.SAME_ZONE_SPOOF,
                        sniHost = sameZoneSni,
                        useSurgicalSplit = !tlsFragment.isUsable,
                        cacheKey = key2,
                        badge = "SNI $sameZoneSni"
                    )
                )
            }
        }

        // Stage 3: Cloudflare-safe RFC 4343 case-mutated SNI + surgical ClientHello SNI split (zero 421)
        val mutatedSni = if (SniSpoofConfig.isValidHost(lowerWorker)) {
            SniSpoofConfig.mutateSniCase(lowerWorker)
        } else {
            cleanWorker
        }
        attempts.add(
            SniAttempt(
                kind = SniAttemptKind.SPLIT_CASE_SPOOF,
                sniHost = mutatedSni,
                useSurgicalSplit = !tlsFragment.isUsable,
                cacheKey = null,
                badge = "SNI Split"
            )
        )
        return attempts
    }

    private fun dialWsEndpoint(
        dialHost: String,
        workerHost: String,
        port: Int,
        pathAndQuery: String,
        isTls: Boolean,
        subprotocol: String,
        connectTimeoutMs: Int,
        viaCleanIp: Boolean,
        routeLabel: String,
        registerSocket: ((Socket) -> Unit)? = null
    ): PreWarmedWs {
        if (isTls && sniSpoof.isUsable && !upstreamProxy.isUsable) {
            runCatching { resolveHostCached(dialHost) }.getOrNull()?.let { addr ->
                SniDecoyBuilder.maybeFireAsync(
                    address = addr,
                    port = port,
                    fakeSni = sniSpoof.resolvedSniHost(),
                    socketProtector = socketProtector
                )
            }
        }
        val attempts = buildSniAttemptPlan(workerHost = workerHost, isTls = isTls)
        var lastError: Exception? = null

        for ((index, attempt) in attempts.withIndex()) {
            val hasNextStage = index < attempts.lastIndex
            var tcpConnected = false
            var tlsHandshakeCompleted = false
            try {
                return dialSingleWsAttempt(
                    dialHost = dialHost,
                    workerHost = workerHost,
                    port = port,
                    pathAndQuery = pathAndQuery,
                    isTls = isTls,
                    subprotocol = subprotocol,
                    connectTimeoutMs = connectTimeoutMs,
                    viaCleanIp = viaCleanIp,
                    routeLabel = routeLabel,
                    attempt = attempt,
                    registerSocket = registerSocket,
                    onTcpConnected = { tcpConnected = true },
                    onTlsHandshakeCompleted = { tlsHandshakeCompleted = true }
                )
            } catch (e: Exception) {
                lastError = e
                val isTlsStageRejection = tcpConnected && !tlsHandshakeCompleted &&
                    (e is SSLException || e is EOFException)
                val isSniStageMismatch = hasNextStage &&
                    (attempt.kind == SniAttemptKind.CUSTOM_SPOOF || attempt.kind == SniAttemptKind.SAME_ZONE_SPOOF) &&
                    (e is SniSpoofRejectedException || isTlsStageRejection)

                if (isSniStageMismatch) {
                    attempt.cacheKey?.let { markSniStageRejected(it) }
                    val reason = if (e is SniSpoofRejectedException) "HTTP ${e.statusCode}" else e.javaClass.simpleName
                    val nextBadge = attempts[index + 1].badge
                    logSniFallbackOnce(
                        key = "${attempt.cacheKey ?: attempt.sniHost}->$nextBadge",
                        message = "SNI ${attempt.sniHost} rejected ($reason) for $workerHost — auto-switching to $nextBadge"
                    )
                    continue
                }
                throw e
            }
        }
        throw lastError ?: IOException("WebSocket dial failed for $workerHost")
    }

    private fun dialSingleWsAttempt(
        dialHost: String,
        workerHost: String,
        port: Int,
        pathAndQuery: String,
        isTls: Boolean,
        subprotocol: String,
        connectTimeoutMs: Int,
        viaCleanIp: Boolean,
        routeLabel: String,
        attempt: SniAttempt,
        registerSocket: ((Socket) -> Unit)? = null,
        onTcpConnected: () -> Unit,
        onTlsHandshakeCompleted: () -> Unit
    ): PreWarmedWs {
        val rawSocket = Socket()
        var activeSocket: Socket = rawSocket
        try {
            registerSocket?.invoke(rawSocket)
            socketProtector?.invoke(rawSocket)
            rawSocket.tcpNoDelay = true
            rawSocket.keepAlive = true
            runCatching { rawSocket.receiveBufferSize = SOCKET_BUFFER_BYTES }
            runCatching { rawSocket.sendBufferSize = SOCKET_BUFFER_BYTES }
            runCatching { rawSocket.trafficClass = 0x10 } // IPTOS_LOWDELAY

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
            onTcpConnected()

            val cleanWorkerHost = workerHost.trim().trimEnd('.').lowercase()
            val effectiveSni = attempt.sniHost.trim().trimEnd('.')

            if (isTls) {
                val isHostnameSni = effectiveSni.isNotEmpty() &&
                    AmirProtocol.parseIpv4Literal(effectiveSni) == null &&
                    AmirProtocol.parseIpv6Literal(effectiveSni) == null
                val useEngineSocket = tlsFragment.isUsable || attempt.useSurgicalSplit

                if (useEngineSocket) {
                    val fragCfg = if (tlsFragment.isUsable) tlsFragment else SURGICAL_SNI_FRAGMENT_CONFIG
                    val fragTls = TlsFragmentEngineSocket(
                        rawSocket = rawSocket,
                        sslContext = activeSslContext,
                        sniHost = effectiveSni,
                        port = port,
                        fragmentConfig = fragCfg,
                        verifyHostname = isHostnameSni,
                        verifyHost = effectiveSni.lowercase(),
                        fallbackVerifyHost = cleanWorkerHost,
                        surgicalSniSplit = !tlsFragment.isUsable && attempt.useSurgicalSplit
                    )
                    activeSocket = fragTls
                    fragTls.tcpNoDelay = true
                    fragTls.soTimeout = connectTimeoutMs
                    fragTls.startHandshake()
                } else {
                    val sslSocket = sslSocketFactory.createSocket(rawSocket, effectiveSni.lowercase(), port, true) as SSLSocket
                    activeSocket = sslSocket
                    sslSocket.tcpNoDelay = true
                    sslSocket.soTimeout = connectTimeoutMs
                    val needsDualVerify = isHostnameSni &&
                        cleanWorkerHost.isNotEmpty() &&
                        !effectiveSni.equals(cleanWorkerHost, ignoreCase = true)
                    val params = sslSocket.sslParameters
                    if (isHostnameSni) {
                        runCatching { params.serverNames = listOf(SNIHostName(effectiveSni)) }
                        if (!needsDualVerify) {
                            params.endpointIdentificationAlgorithm = "HTTPS"
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        params.applicationProtocols = arrayOf("http/1.1")
                    }
                    sslSocket.sslParameters = params
                    sslSocket.startHandshake()
                    if (needsDualVerify) {
                        val verified = TlsFragmentEngineSocket.verifyPeerHostname(effectiveSni.lowercase(), sslSocket.session) ||
                            TlsFragmentEngineSocket.verifyPeerHostname(cleanWorkerHost, sslSocket.session)
                        if (!verified) {
                            throw SSLPeerUnverifiedException(
                                "TLS certificate hostname mismatch for $effectiveSni / $cleanWorkerHost"
                            )
                        }
                    }
                }
            }
            onTlsHandshakeCompleted()

            val input = BufferedInputStream(activeSocket.getInputStream(), INPUT_BUFFER_BYTES)
            val rawOutput = activeSocket.getOutputStream()
            // Always send the real Worker domain in the encrypted HTTP Host header so Cloudflare
            // routes the request to the Worker even when TLS ClientHello SNI is spoofed.
            val hostHeader = if ((isTls && port == 443) || (!isTls && port == 80)) {
                workerHost
            } else {
                "$workerHost:$port"
            }

            val wsKeyBytes = ByteArray(16).also { ThreadLocalRandom.current().nextBytes(it) }
            val wsKey = encodeBase64NoWrap(wsKeyBytes)
            val req = buildString(256) {
                append("GET ").append(pathAndQuery).append(" HTTP/1.1\r\n")
                append("Host: ").append(hostHeader).append("\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                if (subprotocol.isNotBlank()) {
                    append("Sec-WebSocket-Protocol: ").append(subprotocol).append("\r\n")
                }
                append("User-Agent: Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36\r\n")
                append("\r\n")
            }
            rawOutput.write(req.toByteArray(Charsets.US_ASCII))
            rawOutput.flush()

            val statusLine = readHttpLine(input)
            if (statusLine == null) {
                throw IOException("Empty WebSocket upgrade response")
            }
            val statusCode = parseHttpStatusCode(statusLine)
            if (statusCode != 101) {
                if ((attempt.kind == SniAttemptKind.CUSTOM_SPOOF || attempt.kind == SniAttemptKind.SAME_ZONE_SPOOF) &&
                    (statusCode == 421 || statusCode == 403)
                ) {
                    throw SniSpoofRejectedException(statusCode, "WebSocket upgrade rejected: $statusLine")
                }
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
            val expectedAccept = encodeBase64NoWrap(
                MessageDigest.getInstance("SHA-1").digest((wsKey + WS_GUID).toByteArray(Charsets.US_ASCII))
            )
            if (acceptHeader != null && acceptHeader != expectedAccept) {
                throw IOException("Invalid Sec-WebSocket-Accept header")
            }

            val finalLabel = buildString {
                append(routeLabel)
                if (upstreamProxy.isUsable) append(" • ").append(upstreamProxy.type.displayName).append(" Upstream")
                if (isTls && tlsFragment.isUsable) append(" • Frag")
                if (attempt.badge.isNotEmpty()) append(" • ").append(attempt.badge)
            }

            return PreWarmedWs(
                socket = activeSocket,
                input = input,
                rawOutput = rawOutput,
                viaCleanIp = viaCleanIp,
                routeLabel = finalLabel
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

    private fun encodeBase64NoWrap(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i++].toInt() and 0xFF
            val has1 = i < data.size
            val b1 = if (has1) data[i++].toInt() and 0xFF else 0
            val has2 = i < data.size
            val b2 = if (has2) data[i++].toInt() and 0xFF else 0
            out.append(alphabet[b0 ushr 2])
            out.append(alphabet[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            out.append(if (has1) alphabet[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
            out.append(if (has2) alphabet[b2 and 0x3F] else '=')
        }
        return out.toString()
    }
}
