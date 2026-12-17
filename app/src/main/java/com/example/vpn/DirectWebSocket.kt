package com.example.vpn

import android.os.Build
import com.example.data.VpnStateStore
import com.example.model.AmirConfigCodec
import com.example.model.AmirProtocolType
import com.example.model.PingResult
import com.example.model.TlsFragmentConfig
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import com.example.model.WebCamouflageConfig
import com.example.model.WebCamouflageLevel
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
import java.net.SocketException
import java.net.SocketTimeoutException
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
import javax.net.ssl.SSLHandshakeException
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
    val routeLabel: String,
    private val webCamouflage: WebCamouflageConfig = WebCamouflageConfig(),
    private val dialIp: String? = null,
    private val onSubnetStall: ((String) -> Unit)? = null
) {
    private val closed = AtomicBoolean(false)
    private val countedAsTunnel = AtomicBoolean(false)
    private val dropReported = AtomicBoolean(false)
    private val stallPingSent = AtomicBoolean(false)
    private val stallReported = AtomicBoolean(false)
    private val writeLock = Any()
    private var txFrameBuf = ByteArray(16_384)
    private val openedAtMs = System.currentTimeMillis()
    @Volatile
    private var lastRxAtMs = openedAtMs
    @Volatile
    private var sessionTxBytes = 0L
    @Volatile
    private var sessionRxBytes = 0L
    @Volatile
    private var txSinceLastRx = 0L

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

    private fun reportUnexpectedDrop() {
        if (dropReported.compareAndSet(false, true)) {
            AntiDpiFlowGuard.recordMidStreamDrop(
                ip = dialIp,
                sessionAgeMs = System.currentTimeMillis() - openedAtMs,
                bytesTransferred = sessionTxBytes + sessionRxBytes,
                adaptiveGuard = webCamouflage.effectiveAdaptiveQuarantine
            )
        }
    }

    fun sendPlaintext(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Boolean {
        if (closed.get() || length <= 0) return false
        var pos = offset
        val end = offset + length
        while (pos < end) {
            if (closed.get()) return false
            val remaining = end - pos
            val chunkLen = WebCamouflageEngine.pickFrameChunkSize(remaining, webCamouflage)
            val isLastChunk = (pos + chunkLen) >= end
            // When MSS Upload Shield is active, flush each MSS-aligned chunk individually so
            // BoringSSL doesn't coalesce giant upload bursts that trigger asymmetric ISP tail-drop.
            val shouldFlush = isLastChunk || webCamouflage.effectiveMssUploadShield
            try {
                writeFrameLocked(
                    opcode = 0x2,
                    src = data,
                    srcOff = pos,
                    length = chunkLen,
                    amirKey = key,
                    flushAfterWrite = shouldFlush
                )
                sessionTxBytes += chunkLen
                txSinceLastRx += chunkLen
                VpnStateStore.addTx(chunkLen.toLong())

                // Active Mid-Stream Stall-Breaker:
                // 1) After >=32 KB TX with 0 RX for >=3.5s -> inject a tiny WS PING to probe liveness.
                // 2) After >=64 KB TX with 0 RX for >=7.0s -> quarantine this /24 subnet & evict
                //    pooled idle sockets on the same degraded /24 so new flows move immediately!
                if (webCamouflage.isActive && txSinceLastRx >= 32_768L) {
                    val silentMs = System.currentTimeMillis() - lastRxAtMs
                    if (silentMs >= 3_500L && stallPingSent.compareAndSet(false, true)) {
                        val pingLen = ThreadLocalRandom.current().nextInt(12, 36)
                        writeRawWireLocked(
                            WebCamouflageEngine.buildMaskedControlFrame(0x9, pingLen),
                            flush = true
                        )
                    }
                    if (txSinceLastRx >= 65_536L &&
                        silentMs >= 7_000L &&
                        stallReported.compareAndSet(false, true)
                    ) {
                        val quarantined = AntiDpiFlowGuard.recordStallEvent(
                            ip = dialIp,
                            reason = "upload stall ${silentMs / 1000}s (${txSinceLastRx / 1024}KB TX, 0 RX)",
                            adaptiveGuard = webCamouflage.effectiveAdaptiveQuarantine
                        )
                        if (quarantined && !dialIp.isNullOrBlank()) {
                            onSubnetStall?.invoke(AntiDpiFlowGuard.subnetKey(dialIp))
                        }
                    }
                }
            } catch (_: IOException) {
                reportUnexpectedDrop()
                close()
                return false
            }
            pos += chunkLen
        }
        return true
    }

    fun readPlaintext(): ByteArray? = try {
        val data = readBinaryMessage(decryptWithKey = key)
        if (data == null && !closed.get()) {
            reportUnexpectedDrop()
        } else if (data != null) {
            sessionRxBytes += data.size
            txSinceLastRx = 0L
            lastRxAtMs = System.currentTimeMillis()
            stallPingSent.set(false)
            stallReported.set(false)
        }
        data
    } catch (e: IOException) {
        if (!closed.get()) {
            reportUnexpectedDrop()
        }
        throw e
    }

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

    private fun writeRawWireLocked(bytes: ByteArray, flush: Boolean = true) {
        synchronized(writeLock) {
            if (closed.get()) throw IOException("WebSocket closed")
            rawOutput.write(bytes)
            if (flush) rawOutput.flush()
        }
    }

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
            if (webCamouflage.effectiveAdaptiveQuarantine) {
                val totalBytes = sessionTxBytes + sessionRxBytes
                val elapsed = (System.currentTimeMillis() - openedAtMs).coerceAtLeast(1L)
                AntiDpiFlowGuard.recordThroughputSample(
                    ip = dialIp,
                    bytesTransferred = totalBytes,
                    durationMs = elapsed,
                    adaptiveGuard = true
                )
            }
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
    val dialIp: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Direct BoringSSL AMIR dialer with pre-warmed WebSocket connection pool,
 * optional TLS ClientHello / TCP fragmentation, and Web Browsing Simulation camouflage.
 */
class DirectAmirDialer(
    private val socketProtector: ((Socket) -> Boolean)? = { WorkerVpnService.protectSocket(it) },
    private val upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
    private val tlsFragment: TlsFragmentConfig = TlsFragmentConfig(),
    private val webCamouflage: WebCamouflageConfig = WebCamouflageConfig()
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
        private val raceExecutor = Executors.newCachedThreadPool(
            ThreadFactory { r ->
                Thread(r, "palang-phantom-race").apply { isDaemon = true }
            }
        )
        private val nat64DnsExecutor = Executors.newCachedThreadPool(
            ThreadFactory { r ->
                Thread(r, "palang-nat64-dns").apply { isDaemon = true }
            }
        )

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
    private var wsPool: LinkedBlockingQueue<PreWarmedWs>? = null
    private val poolRunning = AtomicBoolean(false)
    private val poolThreads = CopyOnWriteArrayList<Thread>()
    @Volatile
    private var poolProfileKey: String? = null
    @Volatile
    private var coverScheduler: WebCamouflageCoverScheduler? = null

    fun startPool(
        profile: VpnProfile,
        poolSize: Int = if (webCamouflage.isActive) {
            webCamouflage.preferredPoolSize
        } else if (profile.protocol.isV2Family) {
            AmirProtocol.AMIR2_WS_POOL_SIZE
        } else {
            AmirProtocol.WS_POOL_SIZE
        }
    ) {
        stopPool()
        val count = poolSize.coerceAtLeast(1)
        val queue = LinkedBlockingQueue<PreWarmedWs>(count)
        wsPool = queue
        poolProfileKey = profilePoolKey(profile)
        poolRunning.set(true)

        if (webCamouflage.isActive && webCamouflage.sendCoverTraffic) {
            coverScheduler = WebCamouflageCoverScheduler(
                profile = profile,
                camouflage = webCamouflage,
                sslContext = sharedSslContext,
                tlsFragment = tlsFragment,
                upstreamProxy = upstreamProxy,
                socketProtector = socketProtector
            ).also { it.start() }
        }

        val retryBackoffMs = if (profile.protocol.isV2Family) {
            AmirProtocol.AMIR2_POOL_RETRY_MS
        } else {
            POOL_RETRY_MS
        }

        for (idx in 1..count) {
            val hydraSlot = if (webCamouflage.effectiveHydraStriping) (idx - 1) else null
            val t = Thread({
                val initialStagger = WebCamouflageEngine.poolStaggerDelayMs(idx, webCamouflage)
                if (initialStagger > 0L) {
                    try {
                        Thread.sleep(initialStagger)
                    } catch (_: InterruptedException) {
                        return@Thread
                    }
                }
                while (poolRunning.get()) {
                    try {
                        val ws = connectRawWs(profile, preferredHydraSlot = hydraSlot)
                        if (!poolRunning.get()) {
                            runCatching { ws.socket.close() }
                            break
                        }
                        var enqueued = false
                        while (poolRunning.get() && !enqueued) {
                            if (isPoolSocketExpired(ws)) {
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
        coverScheduler?.stop()
        coverScheduler = null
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

    private fun evictPoolBySubnet(subnetKey: String) {
        val queue = wsPool ?: return
        val kept = ArrayList<PreWarmedWs>(8)
        while (true) {
            val ws = queue.poll() ?: break
            val wsIp = ws.dialIp
            if (wsIp != null && AntiDpiFlowGuard.subnetKey(wsIp) == subnetKey) {
                runCatching { ws.socket.close() }
            } else {
                kept.add(ws)
            }
        }
        for (ws in kept) {
            if (!queue.offer(ws)) {
                runCatching { ws.socket.close() }
            }
        }
    }

    private fun isPoolSocketExpired(ws: PreWarmedWs): Boolean {
        if (!webCamouflage.isActive || !webCamouflage.recycleIdlePool) return false
        return (System.currentTimeMillis() - ws.createdAtMs) > webCamouflage.maxPoolAgeMs
    }

    private fun profilePoolKey(profile: VpnProfile): String {
        val frag = tlsFragment.normalized()
        val camo = webCamouflage
        return "${profile.id}|${profile.protocol.id}|${profile.proxyIp}|${profile.workerUrl}|${profile.workerHost}|${profile.useCleanIp}|${profile.cleanIp}|${upstreamProxy.enabled}|${upstreamProxy.type.id}|${upstreamProxy.host}|${upstreamProxy.port}|${frag.enabled}|${frag.mode.id}|${frag.lengthMin}-${frag.lengthMax}|${frag.intervalMinMs}-${frag.intervalMaxMs}|${camo.enabled}|${camo.level.id}|${camo.sendCoverTraffic}|${camo.shapePackets}|${camo.recycleIdlePool}|${camo.sniSurgicalSplit}|${camo.forceSniSplit}|${camo.hedgedRace}|${camo.subnetDiversity}|${camo.ipv6Escape}|${camo.adaptiveIpQuarantine}|${camo.hydraEdgeStriping}|${camo.mssUploadShield}|${camo.normalizedCoverPath()}"
    }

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
                if (!ws.socket.isClosed && !isPoolSocketExpired(ws)) {
                    return ws to true
                }
                runCatching { ws.socket.close() }
            }
            runCatching { queue.poll(waitMs, TimeUnit.MILLISECONDS) }
                .getOrNull()
                ?.let { ws ->
                    if (!ws.socket.isClosed && !isPoolSocketExpired(ws)) {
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

    private fun connectRawWs(profile: VpnProfile, preferredHydraSlot: Int? = null): PreWarmedWs {
        val normalizedUrl = AmirConfigCodec.normalizeWorkerUrl(profile.workerUrl, profile.workerHost)
        val uri = URI(normalizedUrl)
        val isTls = uri.scheme.equals("wss", true) || uri.scheme.equals("https", true)
        val urlHost = uri.host?.takeIf { it.isNotBlank() }
            ?: profile.workerHost.trim()
                .removePrefix("https://").removePrefix("http://")
                .removePrefix("wss://").removePrefix("ws://")
                .substringBefore('/').substringBefore(':')
        val sniHost = profile.workerHost.trim()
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
            if (preferredHydraSlot != null && webCamouflage.effectiveHydraStriping) {
                val slotCandidates = AntiDpiFlowGuard.pickHydraSlotCandidates(
                    slotIndex = preferredHydraSlot,
                    userCleanIps = cleanIps,
                    includeDiverseCfPool = webCamouflage.effectiveSubnetDiversity,
                    includeIpv6 = webCamouflage.effectiveIpv6Escape && !upstreamProxy.isUsable,
                    adaptiveGuard = webCamouflage.effectiveAdaptiveQuarantine,
                    maxCount = webCamouflage.raceConcurrency
                )
                try {
                    return raceDialEndpoints(
                        candidates = slotCandidates,
                        sniHost = sniHost,
                        port = port,
                        pathAndQuery = pathAndQuery,
                        isTls = isTls,
                        subprotocol = subproto,
                        connectTimeoutMs = connectTimeoutMs,
                        viaCleanIp = true,
                        staggerMs = webCamouflage.raceStaggerMs
                    )
                } catch (e: Exception) {
                    cleanError = e
                }
            } else if (webCamouflage.effectiveHedgedRace) {
                val raceCandidates = AntiDpiFlowGuard.buildDiverseRaceCandidates(
                    userCleanIps = cleanIps,
                    includeDiverseCfPool = webCamouflage.effectiveSubnetDiversity,
                    includeIpv6 = webCamouflage.effectiveIpv6Escape && !upstreamProxy.isUsable,
                    adaptiveGuard = webCamouflage.effectiveAdaptiveQuarantine,
                    maxCount = webCamouflage.raceConcurrency
                )
                try {
                    return raceDialEndpoints(
                        candidates = raceCandidates,
                        sniHost = sniHost,
                        port = port,
                        pathAndQuery = pathAndQuery,
                        isTls = isTls,
                        subprotocol = subproto,
                        connectTimeoutMs = connectTimeoutMs,
                        viaCleanIp = true,
                        staggerMs = webCamouflage.raceStaggerMs
                    )
                } catch (e: Exception) {
                    cleanError = e
                }
            } else {
                // Pure untouched sequential baseline when Anti-DPI is OFF or racing is disabled:
                // try up to 6 configured Clean IPs so one filtered IP never breaks OFF mode!
                val ordered = if (webCamouflage.effectiveAdaptiveQuarantine) {
                    AntiDpiFlowGuard.orderEndpoints(
                        cleanIps = cleanIps,
                        adaptiveGuard = true,
                        spreadLoad = webCamouflage.isActive
                    )
                } else {
                    cleanIps
                }
                for (cleanIp in ordered.take(6)) {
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
                            routeLabel = "Clean IP ($cleanIp)"
                        )
                        if (webCamouflage.effectiveAdaptiveQuarantine) {
                            val dialMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                            AntiDpiFlowGuard.recordSuccess(cleanIp, dialMs)
                        }
                        return ws
                    } catch (e: Exception) {
                        if (webCamouflage.effectiveAdaptiveQuarantine) {
                            AntiDpiFlowGuard.recordDialFailure(cleanIp, true)
                        }
                        cleanError = e
                    }
                }
            }
        }

        // Direct Worker / Custom Domain path:
        // Resolve ALL A + AAAA DNS records so both ON mode (hedged race) AND OFF mode (sequential)
        // never get stuck on a single unreachable IPv6 or blocked IPv4 returned as record #0!
        if (!upstreamProxy.isUsable) {
            val allAddrs = runCatching { resolveAllHostsCached(urlHost) }.getOrNull().orEmpty()
            if (webCamouflage.effectiveHedgedRace) {
                val directIps = buildList {
                    if (webCamouflage.effectiveIpv6Escape && AntiDpiFlowGuard.isIpv6EscapeCandidate()) {
                        allAddrs.filterIsInstance<Inet6Address>().firstOrNull()?.hostAddress?.let { add(it) }
                    }
                    allAddrs.filterIsInstance<Inet4Address>().forEach { addr ->
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank() && ip !in this) add(ip)
                    }
                    allAddrs.filterIsInstance<Inet6Address>().forEach { addr ->
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank() && ip !in this) add(ip)
                    }
                }.take(webCamouflage.raceConcurrency)

                if (directIps.size >= 2) {
                    return try {
                        raceDialEndpoints(
                            candidates = directIps,
                            sniHost = sniHost,
                            port = port,
                            pathAndQuery = pathAndQuery,
                            isTls = isTls,
                            subprotocol = subproto,
                            connectTimeoutMs = connectTimeoutMs,
                            viaCleanIp = false,
                            staggerMs = webCamouflage.raceStaggerMs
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
            } else if (allAddrs.isNotEmpty()) {
                // OFF-mode multi-IP resilience: prefer IPv4 records first, then IPv6 records,
                // trying up to 4 distinct resolved edge IPs before failing.
                val orderedDirectIps = buildList {
                    allAddrs.filterIsInstance<Inet4Address>().forEach { addr ->
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank() && ip !in this) add(ip)
                    }
                    allAddrs.filterIsInstance<Inet6Address>().forEach { addr ->
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank() && ip !in this) add(ip)
                    }
                }.take(4)

                var lastDirectErr: Exception? = null
                for (ip in orderedDirectIps) {
                    try {
                        return dialWsEndpoint(
                            dialHost = ip,
                            sniHost = sniHost,
                            port = port,
                            pathAndQuery = pathAndQuery,
                            isTls = isTls,
                            subprotocol = subproto,
                            connectTimeoutMs = connectTimeoutMs,
                            viaCleanIp = false,
                            routeLabel = "Direct ($sniHost)"
                        )
                    } catch (e: Exception) {
                        lastDirectErr = e
                    }
                }
                if (lastDirectErr != null) {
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
                sniHost = sniHost,
                port = port,
                pathAndQuery = pathAndQuery,
                isTls = isTls,
                subprotocol = subproto,
                connectTimeoutMs = connectTimeoutMs,
                viaCleanIp = false,
                routeLabel = "Direct ($sniHost)"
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

    /**
     * Phantom Staggered Multi-Prefix Hedged Racing:
     * Launches Racer #0 immediately, then launches additional racers on DISTINCT /24 subnets
     * (and/or IPv6 Escape Hatch) every [staggerMs] until the first racer completes TCP+TLS+WS 101.
     * Losing racers close immediately with zero socket leaks.
     */
    private fun raceDialEndpoints(
        candidates: List<String>,
        sniHost: String,
        port: Int,
        pathAndQuery: String,
        isTls: Boolean,
        subprotocol: String,
        connectTimeoutMs: Int,
        viaCleanIp: Boolean,
        staggerMs: Long
    ): PreWarmedWs {
        if (candidates.size == 1) {
            val ip = candidates.first()
            val startNs = System.nanoTime()
            return try {
                val ws = dialWsEndpoint(
                    dialHost = ip,
                    sniHost = sniHost,
                    port = port,
                    pathAndQuery = pathAndQuery,
                    isTls = isTls,
                    subprotocol = subprotocol,
                    connectTimeoutMs = connectTimeoutMs,
                    viaCleanIp = viaCleanIp,
                    routeLabel = buildEndpointRouteLabel(ip, viaCleanIp, sniHost)
                )
                val dialMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                AntiDpiFlowGuard.recordSuccess(ip, dialMs)
                if (AntiDpiFlowGuard.isIpv6Literal(ip)) VpnStateStore.recordIpv6Escape()
                ws
            } catch (e: Exception) {
                AntiDpiFlowGuard.recordDialFailure(ip, webCamouflage.effectiveAdaptiveQuarantine)
                throw e
            }
        }

        val winnerRef = AtomicReference<PreWarmedWs?>(null)
        val winnerIdxRef = AtomicInteger(-1)
        val lastErrorRef = AtomicReference<Exception?>(null)
        val finishedCount = AtomicInteger(0)
        val totalToLaunch = candidates.size
        val doneLatch = CountDownLatch(1)
        val cancelled = AtomicBoolean(false)

        fun launchRacer(idx: Int, ip: String) {
            raceExecutor.execute {
                if (cancelled.get() || winnerRef.get() != null) {
                    if (finishedCount.incrementAndGet() >= totalToLaunch) doneLatch.countDown()
                    return@execute
                }
                val startNs = System.nanoTime()
                try {
                    val ws = dialWsEndpoint(
                        dialHost = ip,
                        sniHost = sniHost,
                        port = port,
                        pathAndQuery = pathAndQuery,
                        isTls = isTls,
                        subprotocol = subprotocol,
                        connectTimeoutMs = connectTimeoutMs,
                        viaCleanIp = viaCleanIp,
                        routeLabel = buildEndpointRouteLabel(ip, viaCleanIp, sniHost)
                    )
                    val dialMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    AntiDpiFlowGuard.recordSuccess(ip, dialMs)
                    if (winnerRef.compareAndSet(null, ws)) {
                        winnerIdxRef.set(idx)
                        cancelled.set(true)
                        if (idx > 0) VpnStateStore.recordHedgedWin()
                        if (AntiDpiFlowGuard.isIpv6Literal(ip)) VpnStateStore.recordIpv6Escape()
                        doneLatch.countDown()
                    } else {
                        runCatching { ws.socket.close() }
                    }
                } catch (e: Exception) {
                    if (!cancelled.get()) {
                        AntiDpiFlowGuard.recordDialFailure(ip, webCamouflage.effectiveAdaptiveQuarantine)
                        lastErrorRef.set(e)
                    }
                } finally {
                    if (finishedCount.incrementAndGet() >= totalToLaunch) {
                        doneLatch.countDown()
                    }
                }
            }
        }

        val safeStagger = staggerMs.coerceIn(80L, 1_000L)
        for ((idx, ip) in candidates.withIndex()) {
            if (winnerRef.get() != null) break
            launchRacer(idx, ip)
            if (idx < candidates.lastIndex) {
                try {
                    if (doneLatch.await(safeStagger, TimeUnit.MILLISECONDS)) {
                        if (winnerRef.get() != null) break
                    }
                } catch (ie: InterruptedException) {
                    cancelled.set(true)
                    Thread.currentThread().interrupt()
                    throw IOException("Phantom race interrupted", ie)
                }
            }
        }

        if (winnerRef.get() == null) {
            try {
                doneLatch.await((connectTimeoutMs + 1_500L), TimeUnit.MILLISECONDS)
            } catch (ie: InterruptedException) {
                cancelled.set(true)
                Thread.currentThread().interrupt()
                throw IOException("Phantom race interrupted", ie)
            }
        }
        cancelled.set(true)

        return winnerRef.get()
            ?: throw (lastErrorRef.get() ?: IOException("All ${candidates.size} raced endpoints failed"))
    }

    private fun buildEndpointRouteLabel(ip: String, viaCleanIp: Boolean, sniHost: String): String {
        val isV6 = AntiDpiFlowGuard.isIpv6Literal(ip)
        return when {
            isV6 && viaCleanIp -> "IPv6 Escape ($ip)"
            isV6 -> "Direct IPv6 ($sniHost)"
            viaCleanIp -> "Clean IP ($ip)"
            else -> "Direct ($sniHost)"
        }
    }

    private fun isLikelySniDpiFailure(e: Throwable): Boolean {
        return e is SocketException ||
            e is EOFException ||
            e is SSLHandshakeException ||
            e is SocketTimeoutException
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
        routeLabel: String,
        forceSurgicalSni: Boolean = false,
        allowAutoSniRetry: Boolean = true
    ): PreWarmedWs {
        val rawSocket = Socket()
        var activeSocket: Socket = rawSocket
        val sniHostKey = "$sniHost:$port"
        var usedSurgicalSni = false
        try {
            socketProtector?.invoke(rawSocket)
            rawSocket.tcpNoDelay = true
            rawSocket.keepAlive = true
            // High-BDP TCP socket buffer tuning for high-RTT mobile links (prevents TCP window starvation)
            runCatching {
                rawSocket.sendBufferSize = 262_144
                rawSocket.receiveBufferSize = 524_288
            }

            val baseRoute = if (upstreamProxy.isUsable) {
                "$routeLabel • ${upstreamProxy.type.displayName} Upstream"
            } else {
                routeLabel
            }
            val withFragLabel = if (isTls && tlsFragment.isUsable) {
                "$baseRoute • Frag"
            } else {
                baseRoute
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
                val isHostnameSni = cleanSni.isNotEmpty() &&
                    AmirProtocol.parseIpv4Literal(cleanSni) == null &&
                    AmirProtocol.parseIpv6Literal(cleanSni) == null
                val shouldSurgicalSplit = forceSurgicalSni ||
                    webCamouflage.effectiveForceSniSplit ||
                    (webCamouflage.effectiveAutoSniSplit && AntiDpiFlowGuard.isSniSplitRequired(sniHostKey))
                val useEngine = tlsFragment.isUsable || shouldSurgicalSplit
                if (useEngine) {
                    usedSurgicalSni = !tlsFragment.isUsable && shouldSurgicalSplit
                    // Chameleon Multi-Cut: WARFARE uses 4 shifting TLS records (pre-SNI + 2 intra-SNI),
                    // STRICT uses 3 records, BALANCED uses 2 surgical records.
                    val chameleonRecords = when (webCamouflage.level) {
                        WebCamouflageLevel.WARFARE -> 4
                        WebCamouflageLevel.STRICT -> 3
                        else -> 2
                    }
                    val fragTls = TlsFragmentEngineSocket(
                        rawSocket = rawSocket,
                        sslContext = sharedSslContext,
                        sniHost = cleanSni,
                        port = port,
                        fragmentConfig = tlsFragment,
                        surgicalSniSplit = usedSurgicalSni,
                        surgicalRecordCount = chameleonRecords,
                        chromeTlsAlignment = false
                    )
                    activeSocket = fragTls
                    fragTls.tcpNoDelay = true
                    fragTls.soTimeout = connectTimeoutMs
                    fragTls.startHandshake()
                } else {
                    // Full-speed native Android BoringSSL SSLSocket (zero Java buffer copies!)
                    val sslSocket = sslSocketFactory.createSocket(rawSocket, cleanSni, port, true) as SSLSocket
                    activeSocket = sslSocket
                    sslSocket.tcpNoDelay = true
                    sslSocket.soTimeout = connectTimeoutMs
                    val params = sslSocket.sslParameters
                    if (isHostnameSni) {
                        runCatching { params.serverNames = listOf(SNIHostName(cleanSni)) }
                        params.endpointIdentificationAlgorithm = "HTTPS"
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        params.applicationProtocols = arrayOf("http/1.1")
                    }
                    sslSocket.sslParameters = params
                    try {
                        sslSocket.startHandshake()
                    } catch (tlsErr: Exception) {
                        if (webCamouflage.effectiveAutoSniSplit &&
                            allowAutoSniRetry &&
                            isLikelySniDpiFailure(tlsErr)
                        ) {
                            AntiDpiFlowGuard.markSniSplitRequired(sniHostKey, true)
                            runCatching { sslSocket.close() }
                            runCatching { rawSocket.close() }
                            return dialWsEndpoint(
                                dialHost = dialHost,
                                sniHost = sniHost,
                                port = port,
                                pathAndQuery = pathAndQuery,
                                isTls = true,
                                subprotocol = subprotocol,
                                connectTimeoutMs = connectTimeoutMs,
                                viaCleanIp = viaCleanIp,
                                routeLabel = routeLabel,
                                forceSurgicalSni = true,
                                allowAutoSniRetry = false
                            )
                        }
                        throw tlsErr
                    }
                }
            }

            val effectiveRouteLabel = when {
                usedSurgicalSni && webCamouflage.effectiveMssUploadShield -> "$withFragLabel • Chameleon+MSS"
                usedSurgicalSni -> "$withFragLabel • Chameleon-SNI"
                webCamouflage.isActive && webCamouflage.effectiveHydraStriping -> "$withFragLabel • Hydra"
                webCamouflage.isActive && webCamouflage.effectiveHedgedRace -> "$withFragLabel • Phantom"
                webCamouflage.isActive -> "$withFragLabel • Anti-DPI"
                else -> withFragLabel
            }

            val input = BufferedInputStream(activeSocket.getInputStream(), INPUT_BUFFER_BYTES)
            val rawOutput = activeSocket.getOutputStream()
            val hostHeader = if ((isTls && port == 443) || (!isTls && port == 80)) sniHost else "$sniHost:$port"
            val persona = WebCamouflageEngine.pickPersona()

            val wsKeyBytes = ByteArray(16).also { ThreadLocalRandom.current().nextBytes(it) }
            val wsKey = encodeBase64NoWrap(wsKeyBytes)
            val req = WebCamouflageEngine.buildWsUpgradeRequest(
                pathAndQuery = pathAndQuery,
                hostHeader = hostHeader,
                isTls = isTls,
                wsKey = wsKey,
                subprotocol = subprotocol,
                camouflage = webCamouflage,
                persona = persona
            )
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
            val expectedAccept = encodeBase64NoWrap(
                MessageDigest.getInstance("SHA-1").digest((wsKey + WS_GUID).toByteArray(Charsets.US_ASCII))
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
                dialIp = if (viaCleanIp || AntiDpiFlowGuard.isIpv6Literal(dialHost) || AmirProtocol.parseIpv4Literal(dialHost) != null) dialHost else null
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
            routeLabel = effectiveRoute,
            webCamouflage = webCamouflage,
            dialIp = rawWs.dialIp,
            onSubnetStall = { subnetKey -> evictPoolBySubnet(subnetKey) }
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
