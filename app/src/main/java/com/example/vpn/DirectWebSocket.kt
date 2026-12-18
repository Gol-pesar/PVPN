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
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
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
    private val onSubnetStall: ((String) -> Unit)? = null,
    private val h2Stream: NovaHttp2Stream? = null,
    private val rftpStream: RftpMuxStream? = null
) {
    private val closed = AtomicBoolean(false)
    private val countedAsTunnel = AtomicBoolean(false)
    private val dropReported = AtomicBoolean(false)
    private val stallPingSent = AtomicBoolean(false)
    private val stallReported = AtomicBoolean(false)
    private val writeLock = Any()
    private var txFrameBuf = ByteArray(16_384)
    private var outgoingDataWrites = 0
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
        get() = !closed.get() && (rftpStream?.isOpen ?: !socket.isClosed)

    fun hasBufferedInput(): Boolean =
        rftpStream?.hasBufferedInput() ?: runCatching { input.available() > 0 }.getOrDefault(false)

    fun setReadTimeout(timeoutMs: Int) {
        val rftp = rftpStream
        if (rftp != null) {
            rftp.setReadTimeout(timeoutMs)
        } else {
            runCatching { socket.soTimeout = timeoutMs }
        }
    }

    internal fun pingRftpCarrier(timeoutMs: Long = 3_000L): Long? = rftpStream?.pingCarrier(timeoutMs)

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
        val rftp = rftpStream
        if (rftp != null) {
            val ok = rftp.sendPlaintext(data, offset, length)
            if (ok) {
                sessionTxBytes += length
                txSinceLastRx += length
            } else {
                reportUnexpectedDrop()
                close()
            }
            return ok
        }
        val h2 = h2Stream
        if (h2 != null) {
            return try {
                val enc = AmirProtocol.xorCopy(data, offset, length, key)
                h2.writeFramedMessage(enc, 0, enc.size)
                sessionTxBytes += length
                txSinceLastRx += length
                VpnStateStore.addTx(length.toLong())
                true
            } catch (_: IOException) {
                reportUnexpectedDrop()
                close()
                false
            }
        }
        val ghostActive = webCamouflage.effectiveGhostTlsMorphing
        val writeIndex = outgoingDataWrites++
        val rng = ThreadLocalRandom.current()

        // Ghost-Framing Anti-TLS-in-TLS Shatter:
        // The first 4 writes of a tunnel carry the inner TLS ClientHello (~517B) & Finished (~100B).
        // Splitting them asymmetrically AND coalescing RFC 6455 unsolicited PONG chaff (0x8A) into
        // the exact same TLS write buffer obliterates TLS-in-TLS packet-size fingerprinting with 0ms delay!
        if (ghostActive && writeIndex < 4 && length in 32..2_048) {
            val splitAt = rng.nextInt(maxOf(10, length / 4), maxOf(11, (length * 3) / 4))
            val chaff1 = WebCamouflageEngine.buildGhostPongChaff(frameCount = 1, minPayloadLen = 28, maxPayloadLen = 114)
            val chaff2 = WebCamouflageEngine.buildGhostPongChaff(frameCount = 1, minPayloadLen = 20, maxPayloadLen = 96)
            return try {
                writeFrameLocked(
                    opcode = 0x2,
                    src = data,
                    srcOff = offset,
                    length = splitAt,
                    amirKey = key,
                    flushAfterWrite = true,
                    trailingChaff = chaff1
                )
                writeFrameLocked(
                    opcode = 0x2,
                    src = data,
                    srcOff = offset + splitAt,
                    length = length - splitAt,
                    amirKey = key,
                    flushAfterWrite = true,
                    trailingChaff = chaff2
                )
                sessionTxBytes += length
                txSinceLastRx += length
                VpnStateStore.addTx(length.toLong())
                true
            } catch (_: IOException) {
                reportUnexpectedDrop()
                close()
                return false
            }
        }

        var pos = offset
        val end = offset + length
        var uploadBurstSincePace = 0
        while (pos < end) {
            if (closed.get()) return false
            val remaining = end - pos
            val chunkLen = WebCamouflageEngine.pickFrameChunkSize(remaining, webCamouflage)
            val isLastChunk = (pos + chunkLen) >= end
            // When MSS Upload Shield is active, flush each MSS-aligned chunk individually and
            // gently micro-pace (1ms every 32 KB) so BoringSSL doesn't blast carrier upload burst policers.
            val shouldFlush = isLastChunk || webCamouflage.effectiveMssUploadShield
            val chaff = if (ghostActive && (writeIndex < 4 || rng.nextInt(6) == 0)) {
                WebCamouflageEngine.buildGhostPongChaff(frameCount = 1, minPayloadLen = 18, maxPayloadLen = 88)
            } else {
                null
            }
            try {
                writeFrameLocked(
                    opcode = 0x2,
                    src = data,
                    srcOff = pos,
                    length = chunkLen,
                    amirKey = key,
                    flushAfterWrite = shouldFlush,
                    trailingChaff = chaff
                )
                sessionTxBytes += chunkLen
                txSinceLastRx += chunkLen
                VpnStateStore.addTx(chunkLen.toLong())
                if (webCamouflage.effectiveMssUploadShield && !isLastChunk) {
                    uploadBurstSincePace += chunkLen
                    if (uploadBurstSincePace >= 32_768) {
                        uploadBurstSincePace = 0
                        runCatching { Thread.sleep(1L) }
                    }
                }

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
        val rftp = rftpStream
        val data = if (rftp != null) {
            rftp.readPlaintext()
        } else {
            readBinaryMessage(decryptWithKey = key)
        }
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
        val h2 = h2Stream
        if (h2 != null) {
            h2.writeFramedMessage(payload, 0, payload.size)
            return
        }
        val leadingChaff = if (webCamouflage.effectiveGhostTlsMorphing) {
            // Morph the telltale 35-60B AMIR init packet into a random 200-460B TLS record
            // by prepending 1-3 RFC 6455 unsolicited PONG frames in the exact same write syscall!
            val count = ThreadLocalRandom.current().nextInt(1, 4)
            WebCamouflageEngine.buildGhostPongChaff(frameCount = count, minPayloadLen = 36, maxPayloadLen = 118)
        } else {
            null
        }
        writeFrameLocked(
            opcode = 0x2,
            src = payload,
            srcOff = 0,
            length = payload.size,
            amirKey = null,
            flushAfterWrite = true,
            leadingChaff = leadingChaff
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
        flushAfterWrite: Boolean = false,
        leadingChaff: ByteArray? = null,
        trailingChaff: ByteArray? = null
    ) {
        synchronized(writeLock) {
            if (closed.get()) throw IOException("WebSocket closed")
            val leadLen = leadingChaff?.size ?: 0
            val trailLen = trailingChaff?.size ?: 0
            val headerLen = when {
                length < 126 -> 2 + 4
                length <= 65_535 -> 4 + 4
                else -> 10 + 4
            }
            val totalLen = leadLen + headerLen + length + trailLen
            if (txFrameBuf.size < totalLen) {
                val targetSize = maxOf(totalLen, minOf(txFrameBuf.size * 2, 512 + AmirProtocol.CHUNK_SIZE))
                txFrameBuf = ByteArray(targetSize)
            }
            val buf = txFrameBuf
            var p = 0
            if (leadLen > 0 && leadingChaff != null) {
                System.arraycopy(leadingChaff, 0, buf, 0, leadLen)
                p = leadLen
            }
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
                p += length
            }
            if (trailLen > 0 && trailingChaff != null) {
                System.arraycopy(trailingChaff, 0, buf, p, trailLen)
            }
            rawOutput.write(buf, 0, totalLen)
            if (flushAfterWrite) {
                rawOutput.flush()
            }
        }
    }

    private fun readBinaryMessage(decryptWithKey: ByteArray?): ByteArray? {
        val h2 = h2Stream
        if (h2 != null) {
            val payload = h2.readFramedMessage() ?: return null
            if (decryptWithKey != null && payload.isNotEmpty()) {
                AmirProtocol.xorInPlace(payload, 0, payload.size, decryptWithKey)
                VpnStateStore.addRx(payload.size.toLong())
            }
            return payload
        }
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
            if (rftpStream != null) {
                rftpStream.close()
            } else if (h2Stream != null) {
                h2Stream.sendRstAndClose()
            } else {
                runCatching { socket.close() }
            }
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
    val h2Stream: NovaHttp2Stream? = null,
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
        // Always-on lightweight EWMA RTT cache (1:1 with Rust clean_ip_rtt_ms) so even OFF mode
        // remembers fast Clean IPs / DNS edges and NEVER wastes 5s retrying a dead IP #0!
        private val baselineIpRttMs = ConcurrentHashMap<String, Long>()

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
        private val mirrorDecoyExecutor = Executors.newFixedThreadPool(
            2,
            ThreadFactory { r ->
                Thread(r, "palang-mirror-decoy").apply { isDaemon = true }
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
    private val rftpCarriers = CopyOnWriteArrayList<RftpMuxCarrier>()
    private val rftpCarrierCursor = AtomicInteger(0)
    private val rftpDialLock = Any()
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

        // RFTPv1 multiplexes dozens of streams over 1-2 live binary WebSocket carriers:
        // pre-warming persistent carriers gives 0ms TCP + 0ms TLS + 0ms WS upgrade on every flow!
        if (profile.protocol.isRftpV1) {
            val carrierTarget = if (webCamouflage.effectiveHydraStriping) 2 else 1
            for (idx in 0 until carrierTarget) {
                val hydraSlot = if (webCamouflage.effectiveHydraStriping) idx else null
                val t = Thread({
                    if (idx > 0) {
                        try {
                            Thread.sleep(220L * idx)
                        } catch (_: InterruptedException) {
                            return@Thread
                        }
                    }
                    if (!poolRunning.get()) return@Thread
                    runCatching {
                        synchronized(rftpDialLock) {
                            if (!poolRunning.get()) return@synchronized
                            if (rftpCarriers.count { it.isAlive } >= carrierTarget) return@synchronized
                            val carrier = dialRftpCarrier(profile, preferredHydraSlot = hydraSlot)
                            if (poolRunning.get()) {
                                rftpCarriers.add(carrier)
                            } else {
                                carrier.close()
                            }
                        }
                    }
                }, "palang-rftp-warm-${idx + 1}").apply {
                    isDaemon = true
                    start()
                }
                poolThreads.add(t)
            }
            return
        }

        val count = poolSize.coerceAtLeast(1)
        val queue = LinkedBlockingQueue<PreWarmedWs>(count)
        wsPool = queue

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
        val carriersSnapshot = rftpCarriers.toList()
        rftpCarriers.clear()
        for (carrier in carriersSnapshot) {
            runCatching { carrier.close() }
        }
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
        for (carrier in rftpCarriers) {
            val ip = carrier.dialIp
            if (ip != null && AntiDpiFlowGuard.subnetKey(ip) == subnetKey) {
                rftpCarriers.remove(carrier)
                runCatching { carrier.close() }
            }
        }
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
        return "${profile.id}|${profile.protocol.id}|${profile.proxyIp}|${profile.workerUrl}|${profile.workerHost}|${profile.useCleanIp}|${profile.cleanIp}|${upstreamProxy.enabled}|${upstreamProxy.type.id}|${upstreamProxy.host}|${upstreamProxy.port}|${frag.enabled}|${frag.mode.id}|${frag.lengthMin}-${frag.lengthMax}|${frag.intervalMinMs}-${frag.intervalMaxMs}|${camo.enabled}|${camo.level.id}|${camo.sendCoverTraffic}|${camo.shapePackets}|${camo.recycleIdlePool}|${camo.sniSurgicalSplit}|${camo.forceSniSplit}|${camo.hedgedRace}|${camo.subnetDiversity}|${camo.ipv6Escape}|${camo.adaptiveIpQuarantine}|${camo.hydraEdgeStriping}|${camo.mssUploadShield}|${camo.sameSocketWebPrelude}|${camo.ghostTlsMorphing}|${camo.zapretByte1Split}|${camo.cfMultiPortHop}|${camo.novaHttp2Stream}|${camo.hybridTcpDesync}|${camo.speedtestTlsMimic}|${camo.caseMutatedSni}|${camo.enableDirectFronting}|${camo.resolvedFrontingSni()}|${camo.normalizedCoverPath()}"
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

    private fun dialRftpCarrier(profile: VpnProfile, preferredHydraSlot: Int? = null): RftpMuxCarrier {
        val rawWs = connectRawWs(profile, preferredHydraSlot = preferredHydraSlot)
        return RftpMuxCarrier(
            socket = rawWs.socket,
            input = rawWs.input,
            rawOutput = rawWs.rawOutput,
            viaCleanIp = rawWs.viaCleanIp,
            routeLabel = "${rawWs.routeLabel} • RFTPv1",
            dialIp = rawWs.dialIp,
            enablePadding = true,
            onCarrierDead = { dead -> rftpCarriers.remove(dead) }
        )
    }

    private fun acquireRftpCarrier(profile: VpnProfile): Pair<RftpMuxCarrier, Boolean> {
        val alive = rftpCarriers.filter { it.isAlive }
        if (alive.isNotEmpty()) {
            val picked = alive[Math.floorMod(rftpCarrierCursor.getAndIncrement(), alive.size)]
            return picked to true
        }
        synchronized(rftpDialLock) {
            val recheck = rftpCarriers.filter { it.isAlive }
            if (recheck.isNotEmpty()) {
                return recheck[Math.floorMod(rftpCarrierCursor.getAndIncrement(), recheck.size)] to true
            }
            val fresh = dialRftpCarrier(profile)
            if (poolRunning.get() && poolProfileKey == profilePoolKey(profile)) {
                rftpCarriers.add(fresh)
            }
            return fresh to false
        }
    }

    private fun openRftpTunnel(
        profile: VpnProfile,
        targetHost: String,
        targetPort: Int,
        countAsActiveTunnel: Boolean,
        usePool: Boolean,
        initialPayload: ByteArray
    ): DirectAmirSession {
        val secret = profile.uuid.trim()
        val proxyIp = profile.proxyIp.trim()
        if (!usePool || !poolRunning.get() || poolProfileKey != profilePoolKey(profile)) {
            val dedicated = dialRftpCarrier(profile)
            return try {
                val stream = dedicated.openStream(
                    secret = secret,
                    targetHost = targetHost,
                    targetPort = targetPort,
                    proxyIp = proxyIp,
                    initialPayload = initialPayload,
                    ackTimeoutMs = ACK_TIMEOUT_MS.toLong(),
                    closeCarrierOnStreamClose = true
                )
                wrapRftpSession(dedicated, stream, countAsActiveTunnel)
            } catch (e: Exception) {
                dedicated.close()
                throw e
            }
        }

        val (carrier, fromPool) = acquireRftpCarrier(profile)
        return try {
            val stream = carrier.openStream(
                secret = secret,
                targetHost = targetHost,
                targetPort = targetPort,
                proxyIp = proxyIp,
                initialPayload = initialPayload,
                ackTimeoutMs = ACK_TIMEOUT_MS.toLong(),
                closeCarrierOnStreamClose = false
            )
            wrapRftpSession(carrier, stream, countAsActiveTunnel)
        } catch (e: Exception) {
            if (!carrier.isAlive) {
                rftpCarriers.remove(carrier)
                runCatching { carrier.close() }
            }
            if (fromPool) {
                val fresh = synchronized(rftpDialLock) {
                    val created = dialRftpCarrier(profile)
                    if (poolRunning.get() && poolProfileKey == profilePoolKey(profile)) {
                        rftpCarriers.add(created)
                    }
                    created
                }
                val stream = fresh.openStream(
                    secret = secret,
                    targetHost = targetHost,
                    targetPort = targetPort,
                    proxyIp = proxyIp,
                    initialPayload = initialPayload,
                    ackTimeoutMs = ACK_TIMEOUT_MS.toLong(),
                    closeCarrierOnStreamClose = false
                )
                wrapRftpSession(fresh, stream, countAsActiveTunnel)
            } else {
                throw e
            }
        }
    }

    private fun wrapRftpSession(
        carrier: RftpMuxCarrier,
        stream: RftpMuxStream,
        countAsActiveTunnel: Boolean
    ): DirectAmirSession {
        val dummyIn = BufferedInputStream(ByteArray(0).inputStream())
        val dummyOut = ByteArrayOutputStream(0)
        val session = DirectAmirSession(
            socket = Socket(),
            input = dummyIn,
            rawOutput = dummyOut,
            key = stream.cipher.key,
            viaCleanIp = carrier.viaCleanIp,
            routeLabel = carrier.routeLabel,
            webCamouflage = webCamouflage,
            dialIp = carrier.dialIp,
            onSubnetStall = { subnet -> evictPoolBySubnet(subnet) },
            rftpStream = stream
        )
        if (countAsActiveTunnel) {
            session.markActiveTunnel()
        }
        return session
    }

    fun openTunnel(
        profile: VpnProfile,
        targetHost: String,
        targetPort: Int,
        countAsActiveTunnel: Boolean = true,
        usePool: Boolean = true,
        initialPayload: ByteArray = ByteArray(0)
    ): DirectAmirSession {
        if (profile.protocol.isRftpV1) {
            return openRftpTunnel(
                profile = profile,
                targetHost = targetHost,
                targetPort = targetPort,
                countAsActiveTunnel = countAsActiveTunnel,
                usePool = usePool,
                initialPayload = initialPayload
            )
        }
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
        val isRftp = profile.protocol.isRftpV1
        val subprotos = profile.subprotocolList
        val subproto = when {
            isRftp -> RftpProtocol.RFTP_SUBPROTOCOL
            isAmir2 -> if (subprotos.size == 1) subprotos.first() else AmirProtocol.AMIR2_SUBPROTOCOL
            else -> subprotos[rng.nextInt(subprotos.size)]
        }
        val connectTimeoutMs = if (isAmir2 || isRftp) AmirProtocol.AMIR2_CONNECT_TIMEOUT_MS else CONNECT_TIMEOUT_MS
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
                        staggerMs = webCamouflage.raceStaggerMs,
                        preferredHydraSlot = preferredHydraSlot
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
                // Fast RTT-ordered sequential baseline (1:1 with Rust clean_ip_rtt_ms):
                // even when Anti-DPI is OFF, fastest working Clean IP is always tried first
                // and dead IPs are penalized so no flow wastes 5s on a blocked Clean IP #0!
                val ordered = if (webCamouflage.effectiveAdaptiveQuarantine) {
                    AntiDpiFlowGuard.orderEndpoints(
                        cleanIps = cleanIps,
                        adaptiveGuard = true,
                        spreadLoad = webCamouflage.isActive
                    )
                } else {
                    orderBaselineIps(cleanIps)
                }
                val tries = ordered.take(6)
                for ((idx, cleanIp) in tries.withIndex()) {
                    val startNs = System.nanoTime()
                    val stepTimeout = if (tries.size > 1 && idx < tries.lastIndex) {
                        minOf(connectTimeoutMs, 3_000)
                    } else {
                        connectTimeoutMs
                    }
                    try {
                        val ws = dialWsEndpoint(
                            dialHost = cleanIp,
                            sniHost = sniHost,
                            port = port,
                            pathAndQuery = pathAndQuery,
                            isTls = isTls,
                            subprotocol = subproto,
                            connectTimeoutMs = stepTimeout,
                            viaCleanIp = true,
                            routeLabel = "Clean IP ($cleanIp)"
                        )
                        val dialMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        recordBaselineIpRtt(cleanIp, dialMs)
                        if (webCamouflage.effectiveAdaptiveQuarantine) {
                            AntiDpiFlowGuard.recordSuccess(cleanIp, dialMs)
                        }
                        return ws
                    } catch (e: Exception) {
                        penalizeBaselineIp(cleanIp)
                        if (webCamouflage.effectiveAdaptiveQuarantine) {
                            AntiDpiFlowGuard.recordDialFailure(cleanIp, true)
                        }
                        cleanError = e
                    }
                }
            }
        }

        // Direct Worker / Custom Domain path:
        // Resolve ALL A + AAAA DNS records so both ON mode (hedged race) AND OFF mode (RTT-sorted)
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
                // OFF-mode multi-IP resilience: prefer IPv4 records sorted by observed RTT,
                // then IPv6 records, trying up to 4 distinct resolved edge IPs before failing.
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

                var lastDirectErr: Exception? = null
                for ((idx, ip) in orderedDirectIps.withIndex()) {
                    val startNs = System.nanoTime()
                    val stepTimeout = if (orderedDirectIps.size > 1 && idx < orderedDirectIps.lastIndex) {
                        minOf(connectTimeoutMs, 3_000)
                    } else {
                        connectTimeoutMs
                    }
                    try {
                        val ws = dialWsEndpoint(
                            dialHost = ip,
                            sniHost = sniHost,
                            port = port,
                            pathAndQuery = pathAndQuery,
                            isTls = isTls,
                            subprotocol = subproto,
                            connectTimeoutMs = stepTimeout,
                            viaCleanIp = false,
                            routeLabel = "Direct ($sniHost)"
                        )
                        val dialMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        recordBaselineIpRtt(ip, dialMs)
                        return ws
                    } catch (e: Exception) {
                        penalizeBaselineIp(ip)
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
        staggerMs: Long,
        preferredHydraSlot: Int? = null
    ): PreWarmedWs {
        val multiPortActive = webCamouflage.effectiveCfMultiPortHop && !upstreamProxy.isUsable
        val racePorts = if (preferredHydraSlot != null && candidates.size == 1) {
            listOf(
                AntiDpiFlowGuard.pickHopPortForSlot(
                    slotIndex = preferredHydraSlot,
                    defaultPort = port,
                    multiPortEnabled = multiPortActive,
                    isTls = isTls,
                    viaCleanIp = viaCleanIp
                )
            )
        } else if (preferredHydraSlot != null) {
            val primaryPort = AntiDpiFlowGuard.pickHopPortForSlot(
                slotIndex = preferredHydraSlot,
                defaultPort = port,
                multiPortEnabled = multiPortActive,
                isTls = isTls,
                viaCleanIp = viaCleanIp
            )
            val rest = AntiDpiFlowGuard.pickHopPortsForRace(
                defaultPort = port,
                count = candidates.size,
                multiPortEnabled = multiPortActive,
                isTls = isTls,
                viaCleanIp = viaCleanIp
            )
            buildList(candidates.size) {
                add(primaryPort)
                for (i in 1 until candidates.size) {
                    add(if (i == 1) port else rest.getOrElse(i) { port })
                }
            }
        } else {
            AntiDpiFlowGuard.pickHopPortsForRace(
                defaultPort = port,
                count = candidates.size,
                multiPortEnabled = multiPortActive,
                isTls = isTls,
                viaCleanIp = viaCleanIp
            )
        }

        if (candidates.size == 1) {
            val ip = candidates.first()
            val dialPort = racePorts.first()
            val startNs = System.nanoTime()
            return try {
                val ws = dialWsEndpoint(
                    dialHost = ip,
                    sniHost = sniHost,
                    port = dialPort,
                    pathAndQuery = pathAndQuery,
                    isTls = isTls,
                    subprotocol = subprotocol,
                    connectTimeoutMs = connectTimeoutMs,
                    viaCleanIp = viaCleanIp,
                    routeLabel = buildEndpointRouteLabel(ip, dialPort, viaCleanIp, sniHost)
                )
                val dialMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                AntiDpiFlowGuard.recordSuccess(ip, dialMs)
                AntiDpiFlowGuard.recordPortSuccess(dialPort)
                if (AntiDpiFlowGuard.isIpv6Literal(ip)) VpnStateStore.recordIpv6Escape()
                ws
            } catch (e: Exception) {
                AntiDpiFlowGuard.recordDialFailure(ip, webCamouflage.effectiveAdaptiveQuarantine)
                AntiDpiFlowGuard.recordPortFailure(dialPort)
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

        fun launchRacer(idx: Int, ip: String, dialPort: Int) {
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
                        port = dialPort,
                        pathAndQuery = pathAndQuery,
                        isTls = isTls,
                        subprotocol = subprotocol,
                        connectTimeoutMs = connectTimeoutMs,
                        viaCleanIp = viaCleanIp,
                        routeLabel = buildEndpointRouteLabel(ip, dialPort, viaCleanIp, sniHost)
                    )
                    val dialMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    AntiDpiFlowGuard.recordSuccess(ip, dialMs)
                    AntiDpiFlowGuard.recordPortSuccess(dialPort)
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
                        AntiDpiFlowGuard.recordPortFailure(dialPort)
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
            launchRacer(idx, ip, racePorts.getOrElse(idx) { port })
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

    private fun buildEndpointRouteLabel(ip: String, port: Int, viaCleanIp: Boolean, sniHost: String): String {
        val isV6 = AntiDpiFlowGuard.isIpv6Literal(ip)
        val portSuffix = if (port != 443 && port != 80) ":$port" else ""
        return when {
            isV6 && viaCleanIp -> "IPv6 Escape ($ip$portSuffix)"
            isV6 -> "Direct IPv6 ($sniHost$portSuffix)"
            viaCleanIp -> "Clean IP ($ip$portSuffix)"
            else -> "Direct ($sniHost$portSuffix)"
        }
    }

    private fun isLikelySniDpiFailure(e: Throwable): Boolean {
        return e is SocketException ||
            e is EOFException ||
            e is SSLHandshakeException ||
            e is SocketTimeoutException
    }

    /**
     * Async Speedtest Mirror-Decoy Warmup (0ms VPN dial latency):
     * At most once per 90s per Cloudflare /24 subnet, opens a real TLSv1.3
     * (`TLS_AES_128_GCM_SHA256`, `http/1.1` ALPN) `GET /` request to `www.speedtest.net`
     * (or the user's decoy SNI) on the EXACT same Cloudflare Clean IP — validating the real
     * Google Trust Services WE1 certificate and reading `HTTP/1.1 200 OK` so the carrier sees
     * authentic whitelisted Speedtest traffic on `(clientIP -> cleanIP:443)`.
     */
    private fun triggerSpeedtestMirrorDecoy(
        cleanIp: String,
        decoyHost: String,
        port: Int,
        timeoutMs: Int
    ) {
        if (cleanIp.isBlank() || cleanIp == "127.0.0.1" || cleanIp == "::1" || cleanIp.equals("localhost", true)) {
            return
        }
        if (upstreamProxy.isUsable) return
        if (!AntiDpiFlowGuard.tryClaimMirrorDecoySlot(cleanIp)) return

        mirrorDecoyExecutor.execute {
            val raw = Socket()
            var ssl: SSLSocket? = null
            try {
                socketProtector?.invoke(raw)
                raw.tcpNoDelay = true
                val safeTimeout = timeoutMs.coerceIn(1_500, 4_000)
                val addr = resolveHostCached(cleanIp)
                raw.connect(InetSocketAddress(addr, port), safeTimeout)
                raw.soTimeout = safeTimeout

                val cleanDecoy = decoyHost.trim().trimEnd('.').lowercase()
                val wireDecoySni = if (webCamouflage.effectiveCaseMutatedSni) {
                    ChromeTlsProfile.mutateSniCase(cleanDecoy)
                } else {
                    cleanDecoy
                }
                val s = sslSocketFactory.createSocket(raw, cleanDecoy, port, true) as SSLSocket
                ssl = s
                s.tcpNoDelay = true
                s.soTimeout = safeTimeout
                ChromeTlsProfile.applyTo(s, strictTls13Speedtest = true)
                val params = s.sslParameters
                runCatching { params.serverNames = listOf(SNIHostName(wireDecoySni)) }
                if (wireDecoySni == cleanDecoy) {
                    params.endpointIdentificationAlgorithm = "HTTPS"
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    params.applicationProtocols = arrayOf("http/1.1")
                }
                s.sslParameters = params
                s.startHandshake()
                if (wireDecoySni != cleanDecoy) {
                    val ok = HttpsURLConnection.getDefaultHostnameVerifier().verify(cleanDecoy, s.session)
                    if (!ok) return@execute
                }

                val persona = WebCamouflageEngine.pickPersona()
                val req = buildString(256) {
                    append("GET / HTTP/1.1\r\n")
                    append("Host: ").append(cleanDecoy).append("\r\n")
                    append("User-Agent: ").append(persona.userAgent).append("\r\n")
                    append("Accept: text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8\r\n")
                    append("Accept-Language: ").append(persona.acceptLanguage).append("\r\n")
                    append("Accept-Encoding: gzip, deflate\r\n")
                    append("Connection: keep-alive\r\n")
                    append("\r\n")
                }
                val out = s.getOutputStream()
                out.write(req.toByteArray(Charsets.US_ASCII))
                out.flush()
                val inp = BufferedInputStream(s.getInputStream(), 2048)
                val status = readHttpLine(inp)
                if (status != null && status.startsWith("HTTP/1.")) {
                    // Drain response headers briefly so Cloudflare finishes transmitting the head
                    var lines = 0
                    while (lines < 32) {
                        val h = readHttpLine(inp) ?: break
                        if (h.isEmpty()) break
                        lines++
                    }
                    VpnStateStore.recordCoverSession()
                }
            } catch (_: Exception) {
                // Silent best-effort background warmup; never impacts VPN connectivity.
            } finally {
                runCatching { ssl?.close() }
                runCatching { raw.close() }
            }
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
        routeLabel: String,
        forceSurgicalSni: Boolean = false,
        allowAutoSniRetry: Boolean = true,
        allowWebPrelude: Boolean = true,
        allowH2Stream: Boolean = true,
        allowDirectFronting: Boolean = true
    ): PreWarmedWs {
        val rawSocket = Socket()
        var activeSocket: Socket = rawSocket
        val sniHostKey = "$sniHost:$port"
        var usedSurgicalSni = false
        var usedWebPrelude = false
        val useDirectFronting = allowDirectFronting &&
            webCamouflage.effectiveDirectFronting &&
            !AntiDpiFlowGuard.isFrontingUnsupported(sniHostKey)
        val wantH2Stream = allowH2Stream &&
            subprotocol != RftpProtocol.RFTP_SUBPROTOCOL &&
            webCamouflage.effectiveNovaHttp2Stream &&
            !AntiDpiFlowGuard.isH2StreamUnsupported(sniHost)
        val strictSpeedtestTls = webCamouflage.effectiveSpeedtestTlsMimic
        var negotiatedH2 = false
        try {
            socketProtector?.invoke(rawSocket)
            // Keep Android Linux kernel TCP buffer auto-tuning enabled (never hardcode SO_SNDBUF/SO_RCVBUF!)
            rawSocket.tcpNoDelay = true
            rawSocket.keepAlive = true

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
                val baseTargetSni = if (useDirectFronting) {
                    webCamouflage.resolvedFrontingSni()
                } else {
                    cleanSni
                }
                val isHostnameSni = baseTargetSni.isNotEmpty() &&
                    AmirProtocol.parseIpv4Literal(baseTargetSni) == null &&
                    AmirProtocol.parseIpv6Literal(baseTargetSni) == null
                val verifyTargetHost = baseTargetSni.lowercase()
                val wireSni = if (isHostnameSni && webCamouflage.effectiveCaseMutatedSni) {
                    ChromeTlsProfile.mutateSniCase(baseTargetSni)
                } else {
                    baseTargetSni
                }
                val shouldSurgicalSplit = forceSurgicalSni ||
                    webCamouflage.effectiveForceSniSplit ||
                    (webCamouflage.effectiveAutoSniSplit && AntiDpiFlowGuard.isSniSplitRequired(sniHostKey))
                val useEngine = tlsFragment.isUsable || shouldSurgicalSplit
                if (useEngine) {
                    usedSurgicalSni = !tlsFragment.isUsable && shouldSurgicalSplit
                    // Zapret 1+SNI Desync (5) vs Chameleon 4-Cut (4) vs Strict 3-Cut (3) vs Balanced 2-Cut (2)
                    val chameleonRecords = when {
                        webCamouflage.effectiveZapretByte1Split -> 5
                        webCamouflage.level == WebCamouflageLevel.WARFARE -> 4
                        webCamouflage.level == WebCamouflageLevel.STRICT -> 3
                        else -> 2
                    }
                    val fragTls = TlsFragmentEngineSocket(
                        rawSocket = rawSocket,
                        sslContext = sharedSslContext,
                        sniHost = wireSni,
                        port = port,
                        fragmentConfig = tlsFragment,
                        surgicalSniSplit = usedSurgicalSni,
                        surgicalRecordCount = chameleonRecords,
                        hybridTcpDesync = webCamouflage.effectiveHybridTcpDesync,
                        chromeTlsAlignment = webCamouflage.isActive,
                        advertiseH2Alpn = wantH2Stream,
                        verifyHost = verifyTargetHost,
                        strictTls13Speedtest = strictSpeedtestTls
                    )
                    activeSocket = fragTls
                    fragTls.tcpNoDelay = true
                    fragTls.soTimeout = connectTimeoutMs
                    fragTls.startHandshake()
                    negotiatedH2 = wantH2Stream && fragTls.negotiatedApplicationProtocol == "h2"
                } else {
                    // Full-speed native Android BoringSSL SSLSocket (zero Java buffer copies!)
                    val sslSocket = sslSocketFactory.createSocket(rawSocket, verifyTargetHost, port, true) as SSLSocket
                    activeSocket = sslSocket
                    sslSocket.tcpNoDelay = true
                    sslSocket.soTimeout = connectTimeoutMs
                    if (webCamouflage.isActive || strictSpeedtestTls) {
                        ChromeTlsProfile.applyTo(sslSocket, strictTls13Speedtest = strictSpeedtestTls)
                    }
                    val params = sslSocket.sslParameters
                    val needsManualVerify = isHostnameSni && wireSni != verifyTargetHost
                    if (isHostnameSni) {
                        runCatching { params.serverNames = listOf(SNIHostName(wireSni)) }
                        if (!needsManualVerify) {
                            params.endpointIdentificationAlgorithm = "HTTPS"
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        params.applicationProtocols = if (wantH2Stream) {
                            arrayOf("h2", "http/1.1")
                        } else {
                            arrayOf("http/1.1")
                        }
                    }
                    sslSocket.sslParameters = params
                    try {
                        sslSocket.startHandshake()
                        if (needsManualVerify) {
                            val verified = HttpsURLConnection.getDefaultHostnameVerifier()
                                .verify(verifyTargetHost, sslSocket.session)
                            if (!verified) {
                                throw SSLPeerUnverifiedException("TLS certificate hostname mismatch for $verifyTargetHost")
                            }
                        }
                        if (wantH2Stream && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            negotiatedH2 = runCatching { sslSocket.applicationProtocol }.getOrNull() == "h2"
                        }
                    } catch (tlsErr: Exception) {
                        if (useDirectFronting) {
                            AntiDpiFlowGuard.markFrontingUnsupported(sniHostKey, true)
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
                                forceSurgicalSni = forceSurgicalSni,
                                allowAutoSniRetry = allowAutoSniRetry,
                                allowWebPrelude = allowWebPrelude,
                                allowH2Stream = allowH2Stream,
                                allowDirectFronting = false
                            )
                        }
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
                                allowAutoSniRetry = false,
                                allowWebPrelude = allowWebPrelude,
                                allowH2Stream = allowH2Stream,
                                allowDirectFronting = false
                            )
                        }
                        throw tlsErr
                    }
                }
            }

            val input = BufferedInputStream(activeSocket.getInputStream(), INPUT_BUFFER_BYTES)
            val rawOutput = activeSocket.getOutputStream()
            val hostHeader = if ((isTls && port == 443) || (!isTls && port == 80)) sniHost else "$sniHost:$port"
            val persona = WebCamouflageEngine.pickPersona()

            // NOVA HTTP/2 Full-Duplex X-STREAM (ALPN h2, ZERO WebSocket!):
            // Runs when TLS negotiated `h2` (or plaintext loopback with novaHttp2Stream enabled).
            // Self-healing: if Worker does not expose POST /api/v2/stream yet, caches host as
            // h2StreamUnsupported for 15 min and transparently redials over WebSocket!
            if (wantH2Stream && (negotiatedH2 || !isTls)) {
                try {
                    val h2 = NovaHttp2Stream.openStream(
                        socket = activeSocket,
                        input = input,
                        rawOutput = rawOutput,
                        hostHeader = hostHeader,
                        isTls = isTls,
                        persona = persona,
                        ghostPadding = webCamouflage.effectiveGhostTlsMorphing
                    )
                    val h2Label = when {
                        useDirectFronting -> "$withFragLabel • Fronting+H2"
                        usedSurgicalSni -> "$withFragLabel • NOVA H2+Desync"
                        else -> "$withFragLabel • NOVA H2 X-Stream"
                    }
                    if (isTls && viaCleanIp && strictSpeedtestTls && !useDirectFronting) {
                        triggerSpeedtestMirrorDecoy(dialHost, webCamouflage.resolvedFrontingSni(), port, connectTimeoutMs)
                    }
                    return PreWarmedWs(
                        socket = activeSocket,
                        input = input,
                        rawOutput = rawOutput,
                        viaCleanIp = viaCleanIp,
                        routeLabel = h2Label,
                        dialIp = if (viaCleanIp || AntiDpiFlowGuard.isIpv6Literal(dialHost) || AmirProtocol.parseIpv4Literal(dialHost) != null) dialHost else null,
                        h2Stream = h2
                    )
                } catch (_: NovaHttp2UnsupportedException) {
                    if (useDirectFronting) {
                        AntiDpiFlowGuard.markFrontingUnsupported(sniHostKey, true)
                    } else {
                        AntiDpiFlowGuard.markH2StreamUnsupported(sniHost, true)
                    }
                    runCatching { activeSocket.close() }
                    runCatching { rawSocket.close() }
                    return dialWsEndpoint(
                        dialHost = dialHost,
                        sniHost = sniHost,
                        port = port,
                        pathAndQuery = pathAndQuery,
                        isTls = isTls,
                        subprotocol = subprotocol,
                        connectTimeoutMs = connectTimeoutMs,
                        viaCleanIp = viaCleanIp,
                        routeLabel = routeLabel,
                        forceSurgicalSni = forceSurgicalSni,
                        allowAutoSniRetry = allowAutoSniRetry,
                        allowWebPrelude = allowWebPrelude,
                        allowH2Stream = if (useDirectFronting) allowH2Stream else false,
                        allowDirectFronting = false
                    )
                }
            }

            // Trojan-Web Same-Socket HTTP Prelude:
            // Fetch a real Chrome `GET / HTTP/1.1` (keep-alive) on this EXACT TLS socket first so
            // DPI classifies the TCP flow as genuine web browsing before `Upgrade: websocket`.
            // Self-healing: if the origin replies `Connection: close` or rejects the follow-up upgrade,
            // cache `preludeUnsupported` for 15 min and transparently redial without prelude!
            if (allowWebPrelude &&
                webCamouflage.effectiveSameSocketWebPrelude &&
                !AntiDpiFlowGuard.isWebPreludeUnsupported(sniHostKey)
            ) {
                val preludeOk = runCatching {
                    WebCamouflageEngine.performSameSocketWebPrelude(
                        input = input,
                        rawOutput = rawOutput,
                        hostHeader = hostHeader,
                        camouflage = webCamouflage,
                        persona = persona
                    )
                }.getOrDefault(false)

                if (preludeOk) {
                    usedWebPrelude = true
                    VpnStateStore.recordCoverSession()
                } else {
                    if (useDirectFronting) {
                        AntiDpiFlowGuard.markFrontingUnsupported(sniHostKey, true)
                    } else {
                        AntiDpiFlowGuard.markWebPreludeUnsupported(sniHostKey, true)
                    }
                    runCatching { activeSocket.close() }
                    runCatching { rawSocket.close() }
                    return dialWsEndpoint(
                        dialHost = dialHost,
                        sniHost = sniHost,
                        port = port,
                        pathAndQuery = pathAndQuery,
                        isTls = isTls,
                        subprotocol = subprotocol,
                        connectTimeoutMs = connectTimeoutMs,
                        viaCleanIp = viaCleanIp,
                        routeLabel = routeLabel,
                        forceSurgicalSni = forceSurgicalSni,
                        allowAutoSniRetry = allowAutoSniRetry,
                        allowWebPrelude = if (useDirectFronting) allowWebPrelude else false,
                        allowH2Stream = allowH2Stream,
                        allowDirectFronting = false
                    )
                }
            }

            val wsKeyBytes = ByteArray(16).also { ThreadLocalRandom.current().nextBytes(it) }
            val wsKey = encodeBase64NoWrap(wsKeyBytes)
            val req = WebCamouflageEngine.buildWsUpgradeRequest(
                pathAndQuery = pathAndQuery,
                hostHeader = hostHeader,
                isTls = isTls,
                wsKey = wsKey,
                subprotocol = subprotocol,
                camouflage = webCamouflage,
                persona = persona,
                afterPrelude = usedWebPrelude
            )
            rawOutput.write(req.toByteArray(Charsets.US_ASCII))
            rawOutput.flush()

            val statusLine = readHttpLine(input)
            if (statusLine == null || !statusLine.contains(" 101")) {
                if (useDirectFronting) {
                    // Self-healing Direct Decoy-SNI Fronting fallback:
                    // Free *.workers.dev rejects cross-account fronting with HTTP 403/421.
                    // Cache frontingUnsupported for 15 min and transparently redial with
                    // Case-Mutated Split-SNI + Mirror-Decoy so the user sees ZERO errors!
                    AntiDpiFlowGuard.markFrontingUnsupported(sniHostKey, true)
                    runCatching { activeSocket.close() }
                    runCatching { rawSocket.close() }
                    return dialWsEndpoint(
                        dialHost = dialHost,
                        sniHost = sniHost,
                        port = port,
                        pathAndQuery = pathAndQuery,
                        isTls = isTls,
                        subprotocol = subprotocol,
                        connectTimeoutMs = connectTimeoutMs,
                        viaCleanIp = viaCleanIp,
                        routeLabel = routeLabel,
                        forceSurgicalSni = forceSurgicalSni,
                        allowAutoSniRetry = allowAutoSniRetry,
                        allowWebPrelude = allowWebPrelude,
                        allowH2Stream = allowH2Stream,
                        allowDirectFronting = false
                    )
                }
                if (usedWebPrelude) {
                    // Origin did not allow HTTP keep-alive -> WS Upgrade on the same socket;
                    // cache and immediately redial cleanly without prelude (0 user-facing errors!).
                    AntiDpiFlowGuard.markWebPreludeUnsupported(sniHostKey, true)
                    runCatching { activeSocket.close() }
                    runCatching { rawSocket.close() }
                    return dialWsEndpoint(
                        dialHost = dialHost,
                        sniHost = sniHost,
                        port = port,
                        pathAndQuery = pathAndQuery,
                        isTls = isTls,
                        subprotocol = subprotocol,
                        connectTimeoutMs = connectTimeoutMs,
                        viaCleanIp = viaCleanIp,
                        routeLabel = routeLabel,
                        forceSurgicalSni = forceSurgicalSni,
                        allowAutoSniRetry = allowAutoSniRetry,
                        allowWebPrelude = false,
                        allowH2Stream = allowH2Stream,
                        allowDirectFronting = false
                    )
                }
                if (statusLine == null) {
                    throw IOException("Empty WebSocket upgrade response")
                } else {
                    throw IOException("WebSocket upgrade rejected: $statusLine")
                }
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

            if (isTls && viaCleanIp && strictSpeedtestTls && !useDirectFronting) {
                triggerSpeedtestMirrorDecoy(dialHost, webCamouflage.resolvedFrontingSni(), port, connectTimeoutMs)
            }

            val effectiveRouteLabel = when {
                useDirectFronting -> "$withFragLabel • Fronting(${webCamouflage.resolvedFrontingSni()})"
                usedWebPrelude && usedSurgicalSni -> "$withFragLabel • Trojan-Web+SNI"
                usedWebPrelude && strictSpeedtestTls -> "$withFragLabel • TLS1.3-Mimic+Web"
                usedWebPrelude && webCamouflage.effectiveGhostTlsMorphing -> "$withFragLabel • Trojan-Web+Ghost"
                usedWebPrelude -> "$withFragLabel • Trojan-Web"
                usedSurgicalSni && webCamouflage.effectiveZapretByte1Split -> "$withFragLabel • Zapret-1+SNI"
                usedSurgicalSni && webCamouflage.effectiveMssUploadShield -> "$withFragLabel • Chameleon+MSS"
                usedSurgicalSni -> "$withFragLabel • Chameleon-SNI"
                strictSpeedtestTls && webCamouflage.effectiveGhostTlsMorphing -> "$withFragLabel • TLS1.3-Mimic+Ghost"
                webCamouflage.effectiveGhostTlsMorphing -> "$withFragLabel • Ghost+Hydra"
                webCamouflage.isActive && webCamouflage.effectiveHydraStriping -> "$withFragLabel • Hydra"
                webCamouflage.isActive -> "$withFragLabel • Anti-DPI"
                else -> withFragLabel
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
            if (useDirectFronting) {
                AntiDpiFlowGuard.markFrontingUnsupported(sniHostKey, true)
                return dialWsEndpoint(
                    dialHost = dialHost,
                    sniHost = sniHost,
                    port = port,
                    pathAndQuery = pathAndQuery,
                    isTls = isTls,
                    subprotocol = subprotocol,
                    connectTimeoutMs = connectTimeoutMs,
                    viaCleanIp = viaCleanIp,
                    routeLabel = routeLabel,
                    forceSurgicalSni = forceSurgicalSni,
                    allowAutoSniRetry = allowAutoSniRetry,
                    allowWebPrelude = allowWebPrelude,
                    allowH2Stream = allowH2Stream,
                    allowDirectFronting = false
                )
            }
            if (usedWebPrelude) {
                AntiDpiFlowGuard.markWebPreludeUnsupported(sniHostKey, true)
                return dialWsEndpoint(
                    dialHost = dialHost,
                    sniHost = sniHost,
                    port = port,
                    pathAndQuery = pathAndQuery,
                    isTls = isTls,
                    subprotocol = subprotocol,
                    connectTimeoutMs = connectTimeoutMs,
                    viaCleanIp = viaCleanIp,
                    routeLabel = routeLabel,
                    forceSurgicalSni = forceSurgicalSni,
                    allowAutoSniRetry = allowAutoSniRetry,
                    allowWebPrelude = false,
                    allowH2Stream = allowH2Stream,
                    allowDirectFronting = false
                )
            }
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
            onSubnetStall = { subnetKey -> evictPoolBySubnet(subnetKey) },
            h2Stream = rawWs.h2Stream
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
