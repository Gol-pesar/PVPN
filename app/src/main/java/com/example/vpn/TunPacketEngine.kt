package com.example.vpn

import android.os.ParcelFileDescriptor
import com.example.data.VpnRuntimeStore
import com.example.model.LogLevel
import com.example.model.VpnProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.SecureRandom
import java.util.ArrayDeque
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * High-speed user-space TUN packet engine:
 * - 4096-byte TUN MTU (4000-byte TCP MSS) for 3x fewer syscalls & packet headers.
 * - Optimistic 0ms local SYN-ACK with RFC 7323 TCP Window Scaling (up to 256 KB in-flight window).
 * - Non-blocking TUN read loop decoupled from TUN writes (dedicated tunWriterJob) and WS sends.
 * - Zero-sleep event-driven window wakeup (Channel.CONFLATED) + Fast Retransmit + RTO timer.
 * - Coalesced DNS-over-HTTPS via persistent Worker SOCKS5 tunnel + 5-minute DNS cache.
 * - Instant ICMP Port Unreachable for QUIC (UDP:443) -> immediate TCP fallback.
 */
class TunPacketEngine(
    private val tunFd: ParcelFileDescriptor,
    private val profile: VpnProfile,
    private val tunnelClient: WorkerTunnelClient,
    private val scope: CoroutineScope
) {
    companion object {
        const val TUN_MTU = 4096
        private const val TCP_MSS = 4000
        private const val LOCAL_WSCALE = 4 // Advertise 65535 << 4 (~1 MB) receive window
        private const val MAX_IN_FLIGHT_BYTES = 256 * 1024
        private const val MAX_PACKET_SIZE = 32_768
        private const val SESSION_IDLE_TIMEOUT_MS = 120_000L
        private const val DNS_TIMEOUT_MS = 6_000L
        private const val DNS_CACHE_TTL_MS = 300_000L // 5 minutes
        private const val BASE_RTO_MS = 300L
        private const val MAX_RTO_MS = 3_500L
        private const val MAX_RETRANSMITS = 8
        private const val MAX_OOO_SEGMENTS = 48
        private val DNS_MSG_MEDIA_TYPE = "application/dns-message".toMediaType()
    }

    private data class TcpFlowKey(
        val clientIp: Int,
        val clientPort: Int,
        val remoteIp: Int,
        val remotePort: Int
    )

    private enum class TcpState {
        SYN_SENT,
        ESTABLISHED,
        CLOSING,
        CLOSED
    }

    private data class SentSegment(
        val seq: Long,
        val flags: Int,
        val data: ByteArray,
        val mssOption: Int? = null,
        val wscaleOption: Int? = null,
        var sentAtMs: Long = System.currentTimeMillis(),
        var retries: Int = 0
    ) {
        val seqLength: Long
            get() {
                var len = data.size.toLong()
                if ((flags and PacketCodec.TCP_SYN) != 0) len += 1L
                if ((flags and PacketCodec.TCP_FIN) != 0) len += 1L
                return len
            }
    }

    private data class CachedDns(
        val response: ByteArray,
        val expiresAtMs: Long
    )

    private inner class TcpSession(
        val key: TcpFlowKey,
        val targetHost: String,
        initialClientSeq: Long,
        initialPeerWindow: Int,
        val peerWindowScale: Int
    ) {
        @Volatile var state: TcpState = TcpState.SYN_SENT
        @Volatile var serverSeq: Long = (random.nextInt().toLong() and 0x7FFFFFFFL) + 1000L
        @Volatile var peerAck: Long = serverSeq
        @Volatile var peerWindow: Int = initialPeerWindow.coerceAtLeast(TCP_MSS)
        @Volatile var clientNextSeq: Long = PacketCodec.wrapUInt32(initialClientSeq + 1L)
        @Volatile var lastActivityMs: Long = System.currentTimeMillis()
        @Volatile var clientFinReceived: Boolean = false
        @Volatile var serverFinQueued: Boolean = false
        @Volatile var dupAckCount: Int = 0
        @Volatile var workerSession: WorkerTunnelSession? = null
        @Volatile var readerJob: Job? = null
        @Volatile var writerJob: Job? = null

        val lock = Any()
        val unackedSegments = ArrayDeque<SentSegment>()
        var unackedBytes: Int = 0
        val sendQueue = ArrayDeque<ByteArray>()
        val oooBuffer = TreeMap<Long, ByteArray>()

        // Zero-latency event-driven signals (no delay() polling!)
        val windowWakeup = Channel<Unit>(Channel.CONFLATED)
        val upstreamChannel = Channel<ByteArray>(capacity = 128)
    }

    private val random = SecureRandom()
    private val running = AtomicBoolean(false)
    private val tunInput = FileInputStream(tunFd.fileDescriptor)
    private val tunOutput = FileOutputStream(tunFd.fileDescriptor)
    private val tunWriteChannel = Channel<ByteArray>(capacity = 2048)

    private val tcpSessions = ConcurrentHashMap<TcpFlowKey, TcpSession>()
    private val ipToDomainCache = ConcurrentHashMap<String, String>()
    private val dnsCache = ConcurrentHashMap<String, CachedDns>()
    private val inFlightDns = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()
    private val lastErrorLogMs = AtomicLong(0L)

    // Pooled DNS-over-HTTPS client routed through our local SOCKS5 -> Worker WebSocket tunnel
    private val dohClient: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", profile.socksPort)))
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                return listOf(
                    InetAddress.getByAddress(hostname, byteArrayOf(8, 8, 8, 8)),
                    InetAddress.getByAddress(hostname, byteArrayOf(8, 8, 4, 4))
                )
            }
        })
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .build()

    private var readLoopJob: Job? = null
    private var writeLoopJob: Job? = null
    private var timerLoopJob: Job? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        VpnRuntimeStore.log(
            LogLevel.SUCCESS,
            "TUN",
            "Turbo TUN active (MTU $TUN_MTU, WScale, 0ms SYN-ACK, Pooled WS + DoH)"
        )

        // Dedicated non-blocking TUN writer coroutine (single writer, zero lock contention)
        writeLoopJob = scope.launch(Dispatchers.IO) {
            try {
                for (pkt in tunWriteChannel) {
                    if (!running.get()) break
                    try {
                        tunOutput.write(pkt)
                    } catch (_: IOException) {
                        if (!running.get()) break
                    }
                }
            } catch (_: Exception) {
                // Shutdown
            }
        }

        // Dedicated non-blocking TUN reader coroutine
        readLoopJob = scope.launch(Dispatchers.IO) {
            val packet = ByteArray(MAX_PACKET_SIZE)
            while (isActive && running.get()) {
                val len = try {
                    tunInput.read(packet)
                } catch (_: IOException) {
                    if (!running.get()) break
                    delay(5)
                    continue
                }
                if (len <= 0) continue
                handleRawPacket(packet, len)
            }
        }

        // Retransmission & cleanup timer loop
        timerLoopJob = scope.launch(Dispatchers.IO) {
            var tickCount = 0
            while (isActive && running.get()) {
                delay(150L)
                tickCount++
                val now = System.currentTimeMillis()
                for (session in tcpSessions.values) {
                    processSessionTimers(session, now)
                }
                if (tickCount % 200 == 0) {
                    dnsCache.entries.removeIf { it.value.expiresAtMs < now }
                }
            }
        }

        // Pre-warm the DoH HTTP/2 connection so the very first DNS query is instant
        scope.launch(Dispatchers.IO) {
            runCatching {
                val warmupReq = Request.Builder()
                    .url("https://dns.google/dns-query?name=google.com&type=A")
                    .header("Accept", "application/dns-json")
                    .get()
                    .build()
                dohClient.newCall(warmupReq).execute().close()
            }
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        readLoopJob?.cancel()
        timerLoopJob?.cancel()
        tunWriteChannel.close()
        writeLoopJob?.cancel()
        for (session in tcpSessions.values) {
            session.upstreamChannel.close()
            session.windowWakeup.close()
            session.workerSession?.close()
            session.readerJob?.cancel()
            session.writerJob?.cancel()
        }
        tcpSessions.clear()
        inFlightDns.clear()
        runCatching { dohClient.dispatcher.executorService.shutdown() }
        runCatching { dohClient.connectionPool.evictAll() }
        runCatching { tunInput.close() }
        runCatching { tunOutput.close() }
    }

    private fun handleRawPacket(buf: ByteArray, len: Int) {
        val ip = PacketCodec.parseIpv4Header(buf, len) ?: return
        when (ip.protocol) {
            PacketCodec.PROTO_TCP -> {
                val tcp = PacketCodec.parseTcp(buf, ip) ?: return
                handleTcpPacket(buf, tcp)
            }
            PacketCodec.PROTO_UDP -> {
                val udp = PacketCodec.parseUdp(buf, ip) ?: return
                if (udp.dstPort == 53 && udp.payloadLength > 0) {
                    val query = buf.copyOfRange(udp.payloadOffset, udp.payloadOffset + udp.payloadLength)
                    scope.launch(Dispatchers.IO) {
                        handleDnsQuery(udp, query)
                    }
                } else {
                    // Instant ICMP Port Unreachable so QUIC (UDP:443) falls back to TCP in <1ms
                    enqueueTunWrite(PacketCodec.buildIcmpPortUnreachable(buf, ip))
                }
            }
        }
    }

    private suspend fun handleDnsQuery(udp: PacketCodec.UdpPacket, query: ByteArray) {
        val question = PacketCodec.parseDnsQuestion(query)

        // Return empty NOERROR for AAAA (IPv6, type 28) in IPv4-only VPN mode
        if (question != null && question.qType == 28) {
            sendDnsReply(udp, PacketCodec.buildEmptyDnsNoErrorResponse(query, question.questionEndOffset))
            return
        }

        val cacheKey = question?.let { "${it.qName.lowercase()}:${it.qType}" }
        val now = System.currentTimeMillis()
        if (cacheKey != null) {
            val cached = dnsCache[cacheKey]
            if (cached != null && cached.expiresAtMs > now) {
                sendDnsReply(udp, PacketCodec.patchDnsTransactionId(cached.response, question.transactionId))
                return
            }
        }

        // Coalesce concurrent identical DNS queries into a single upstream DoH call
        val response: ByteArray? = if (cacheKey != null) {
            val existing = inFlightDns[cacheKey]
            if (existing != null) {
                existing.await()?.let { PacketCodec.patchDnsTransactionId(it, question.transactionId) }
            } else {
                val deferred = CompletableDeferred<ByteArray?>()
                val raced = inFlightDns.putIfAbsent(cacheKey, deferred)
                if (raced != null) {
                    raced.await()?.let { PacketCodec.patchDnsTransactionId(it, question.transactionId) }
                } else {
                    try {
                        val res = resolveDnsUpstream(query)
                        if (res != null) {
                            val mappings = PacketCodec.extractDnsARecords(res)
                            for ((ipStr, domain) in mappings) {
                                ipToDomainCache[ipStr] = domain
                            }
                            dnsCache[cacheKey] = CachedDns(res, System.currentTimeMillis() + DNS_CACHE_TTL_MS)
                        }
                        deferred.complete(res)
                        res
                    } catch (_: Throwable) {
                        deferred.complete(null)
                        null
                    } finally {
                        inFlightDns.remove(cacheKey, deferred)
                    }
                }
            }
        } else {
            resolveDnsUpstream(query)
        }

        if (response == null) {
            logRateLimited(LogLevel.WARN, "DNS", "Lookup failed for ${question?.qName ?: "unknown"}")
            return
        }
        sendDnsReply(udp, response)
    }

    private suspend fun resolveDnsUpstream(query: ByteArray): ByteArray? {
        return resolveViaDohOverWorker(query) ?: resolveViaTcpOverWorker(query)
    }

    private fun resolveViaDohOverWorker(query: ByteArray): ByteArray? {
        return try {
            val req = Request.Builder()
                .url("https://dns.google/dns-query")
                .header("Accept", "application/dns-message")
                .post(query.toRequestBody(DNS_MSG_MEDIA_TYPE))
                .build()
            dohClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.bytes()?.takeIf { it.size >= 12 } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun resolveViaTcpOverWorker(query: ByteArray): ByteArray? {
        val configured = profile.dnsServer.trim()
        val dnsHost = if (configured.isEmpty() || configured == "1.1.1.1" || configured == "1.0.0.1") {
            "8.8.8.8"
        } else {
            configured
        }
        var session: WorkerTunnelSession? = null
        return try {
            session = tunnelClient.openTunnel(
                profile = profile,
                targetHost = dnsHost,
                targetPort = 53,
                countAsActiveTunnel = false
            )
            val framed = ByteArray(2 + query.size)
            framed[0] = ((query.size ushr 8) and 0xFF).toByte()
            framed[1] = (query.size and 0xFF).toByte()
            System.arraycopy(query, 0, framed, 2, query.size)
            if (!session.sendPlaintext(framed)) return null

            withTimeoutOrNull(DNS_TIMEOUT_MS) {
                val acc = ByteArrayOutputStream()
                var expectedLen = -1
                for (chunk in session.incomingPlaintext) {
                    acc.write(chunk)
                    val current = acc.toByteArray()
                    if (expectedLen < 0 && current.size >= 2) {
                        expectedLen = ((current[0].toInt() and 0xFF) shl 8) or (current[1].toInt() and 0xFF)
                    }
                    if (expectedLen > 0 && current.size >= expectedLen + 2) {
                        return@withTimeoutOrNull current.copyOfRange(2, 2 + expectedLen)
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            session?.close()
        }
    }

    private fun sendDnsReply(udp: PacketCodec.UdpPacket, dnsResponse: ByteArray) {
        enqueueTunWrite(
            PacketCodec.buildUdpPacket(
                srcIp = udp.ip.dstIp,
                dstIp = udp.ip.srcIp,
                srcPort = udp.dstPort,
                dstPort = udp.srcPort,
                payload = dnsResponse
            )
        )
    }

    private fun handleTcpPacket(rawBuf: ByteArray, tcp: PacketCodec.TcpPacket) {
        val key = TcpFlowKey(
            clientIp = tcp.ip.srcIp,
            clientPort = tcp.srcPort,
            remoteIp = tcp.ip.dstIp,
            remotePort = tcp.dstPort
        )
        val isSyn = (tcp.flags and PacketCodec.TCP_SYN) != 0
        val isAck = (tcp.flags and PacketCodec.TCP_ACK) != 0
        val isFin = (tcp.flags and PacketCodec.TCP_FIN) != 0
        val isRst = (tcp.flags and PacketCodec.TCP_RST) != 0

        if (isRst) {
            tcpSessions[key]?.let { closeTcpSession(it, sendRst = false) }
            return
        }

        if (isSyn && !isAck) {
            val existing = tcpSessions[key]
            if (existing != null) {
                synchronized(existing.lock) {
                    if (existing.state == TcpState.SYN_SENT) {
                        existing.unackedSegments.peekFirst()?.let { transmitSegment(existing, it) }
                    }
                }
                return
            }

            val remoteIpStr = PacketCodec.ipToString(key.remoteIp)
            val targetHost = ipToDomainCache[remoteIpStr] ?: remoteIpStr
            val clientWScale = tcp.windowScaleOption
            val session = TcpSession(
                key = key,
                targetHost = targetHost,
                initialClientSeq = tcp.seqNum,
                initialPeerWindow = tcp.window,
                peerWindowScale = clientWScale ?: 0
            )
            if (tcpSessions.putIfAbsent(key, session) != null) return

            // OPTIMISTIC 0ms SYN-ACK: let Android immediately send TLS ClientHello while Worker connects in parallel!
            synchronized(session.lock) {
                val synAckSeg = SentSegment(
                    seq = session.serverSeq,
                    flags = PacketCodec.TCP_SYN or PacketCodec.TCP_ACK,
                    data = ByteArray(0),
                    mssOption = TCP_MSS,
                    wscaleOption = if (clientWScale != null) LOCAL_WSCALE else null
                )
                session.serverSeq = PacketCodec.wrapUInt32(session.serverSeq + 1L)
                session.unackedSegments.addLast(synAckSeg)
                transmitSegment(session, synAckSeg)
            }

            scope.launch(Dispatchers.IO) {
                openWorkerForTcpSession(session)
            }
            return
        }

        val session = tcpSessions[key]
        if (session == null) {
            enqueueTunWrite(
                PacketCodec.buildTcpPacket(
                    srcIp = key.remoteIp,
                    dstIp = key.clientIp,
                    srcPort = key.remotePort,
                    dstPort = key.clientPort,
                    seqNum = tcp.ackNum,
                    ackNum = PacketCodec.wrapUInt32(tcp.seqNum + tcp.payloadLength + if (isFin) 1 else 0),
                    flags = PacketCodec.TCP_RST or PacketCodec.TCP_ACK
                )
            )
            return
        }

        session.lastActivityMs = System.currentTimeMillis()

        // 1. Process peer ACK & scaled Window -> release unacked bytes and instantly wake downstream sender
        if (isAck) {
            var shouldCloseFully = false
            var wakeDownstream = false
            synchronized(session.lock) {
                val scaledWin = (tcp.window shl session.peerWindowScale).coerceIn(0, MAX_IN_FLIGHT_BYTES)
                session.peerWindow = scaledWin
                val ackAdvance = PacketCodec.seqDiff(tcp.ackNum, session.peerAck)
                if (ackAdvance > 0L) {
                    session.peerAck = tcp.ackNum
                    session.dupAckCount = 0
                    if (session.state == TcpState.SYN_SENT) {
                        session.state = TcpState.ESTABLISHED
                    }
                    while (session.unackedSegments.isNotEmpty()) {
                        val head = session.unackedSegments.peekFirst() ?: break
                        val segEnd = PacketCodec.wrapUInt32(head.seq + head.seqLength)
                        if (PacketCodec.seqDiff(session.peerAck, segEnd) >= 0L) {
                            session.unackedSegments.removeFirst()
                            session.unackedBytes = (session.unackedBytes - head.data.size).coerceAtLeast(0)
                        } else {
                            break
                        }
                    }
                    drainSendQueueLocked(session)
                    if (session.sendQueue.size < 32) {
                        wakeDownstream = true
                    }
                    if (session.serverFinQueued && session.unackedSegments.isEmpty() && session.clientFinReceived) {
                        shouldCloseFully = true
                    }
                } else if (ackAdvance == 0L && tcp.payloadLength == 0 && !isFin && session.unackedSegments.isNotEmpty()) {
                    session.dupAckCount++
                    if (session.dupAckCount == 3) {
                        val head = session.unackedSegments.peekFirst()
                        if (head != null) {
                            head.sentAtMs = System.currentTimeMillis()
                            transmitSegment(session, head)
                        }
                    }
                }
            }
            if (wakeDownstream) {
                session.windowWakeup.trySend(Unit)
            }
            if (shouldCloseFully) {
                closeTcpSession(session, sendRst = false)
                return
            }
        }

        // 2. Process incoming upstream payload (buffered cleanly in upstreamChannel so TUN read loop never blocks!)
        if (tcp.payloadLength > 0 && !session.clientFinReceived) {
            val orderedChunks = mutableListOf<ByteArray>()
            synchronized(session.lock) {
                val diff = PacketCodec.seqDiff(tcp.seqNum, session.clientNextSeq)
                if (diff == 0L) {
                    orderedChunks.add(rawBuf.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength))
                    session.clientNextSeq = PacketCodec.wrapUInt32(session.clientNextSeq + tcp.payloadLength)
                    flushOooBufferLocked(session, orderedChunks)
                } else if (diff < 0L && (diff + tcp.payloadLength) > 0L) {
                    val skip = (-diff).toInt()
                    val freshLen = tcp.payloadLength - skip
                    orderedChunks.add(rawBuf.copyOfRange(tcp.payloadOffset + skip, tcp.payloadOffset + tcp.payloadLength))
                    session.clientNextSeq = PacketCodec.wrapUInt32(session.clientNextSeq + freshLen)
                    flushOooBufferLocked(session, orderedChunks)
                } else if (diff > 0L && session.oooBuffer.size < MAX_OOO_SEGMENTS) {
                    session.oooBuffer[tcp.seqNum] =
                        rawBuf.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength)
                }
            }

            sendBareAck(session)

            for (chunk in orderedChunks) {
                if (!session.upstreamChannel.trySend(chunk).isSuccess) {
                    closeTcpSession(session, sendRst = true)
                    return
                }
            }
        }

        // 3. Process client FIN (proper TCP half-close)
        if (isFin) {
            var shouldCloseNow = false
            synchronized(session.lock) {
                val expectedEnd = PacketCodec.wrapUInt32(tcp.seqNum + tcp.payloadLength + 1L)
                if (PacketCodec.seqDiff(expectedEnd, session.clientNextSeq) > 0L) {
                    session.clientNextSeq = expectedEnd
                }
                session.clientFinReceived = true
                if (session.serverFinQueued && session.unackedSegments.isEmpty()) {
                    shouldCloseNow = true
                }
            }
            sendBareAck(session)
            session.upstreamChannel.close()
            if (shouldCloseNow) {
                closeTcpSession(session, sendRst = false)
            }
        }
    }

    private fun flushOooBufferLocked(session: TcpSession, out: MutableList<ByteArray>) {
        while (session.oooBuffer.isNotEmpty()) {
            val next = session.oooBuffer.remove(session.clientNextSeq) ?: break
            out.add(next)
            session.clientNextSeq = PacketCodec.wrapUInt32(session.clientNextSeq + next.size)
        }
    }

    private suspend fun openWorkerForTcpSession(session: TcpSession) {
        try {
            val ws = tunnelClient.openTunnel(
                profile = profile,
                targetHost = session.targetHost,
                targetPort = session.key.remotePort
            )
            synchronized(session.lock) {
                if (session.state == TcpState.CLOSED || !running.get()) {
                    ws.close()
                    return
                }
                session.workerSession = ws
            }

            // Upstream writer coroutine: coalesces queued TCP segments into randomized 32KB-64KB WS frames
            session.writerJob = scope.launch(Dispatchers.IO) {
                val batchBuf = ByteArrayOutputStream(WorkerProtocol.MAX_CHUNK_SIZE)
                try {
                    for (first in session.upstreamChannel) {
                        if (!running.get() || session.state == TcpState.CLOSED) break
                        batchBuf.reset()
                        batchBuf.write(first)
                        val targetLen = WorkerProtocol.randomChunkSize()
                        while (batchBuf.size() < targetLen) {
                            val next = session.upstreamChannel.tryReceive().getOrNull() ?: break
                            batchBuf.write(next)
                        }
                        val payload = batchBuf.toByteArray()
                        if (!ws.sendPlaintext(payload, payload.size)) {
                            closeTcpSession(session, sendRst = true)
                            break
                        }
                    }
                } catch (_: Exception) {
                    closeTcpSession(session, sendRst = true)
                }
            }

            // Downstream reader coroutine: zero-sleep event-driven paced TCP emission into TUN!
            session.readerJob = scope.launch(Dispatchers.IO) {
                try {
                    for (chunk in ws.incomingPlaintext) {
                        if (!running.get() || session.state == TcpState.CLOSED) break
                        if (chunk.isEmpty()) continue
                        session.lastActivityMs = System.currentTimeMillis()

                        var offset = 0
                        while (offset < chunk.size && running.get() && session.state != TcpState.CLOSED) {
                            val sliceLen = minOf(TCP_MSS, chunk.size - offset)
                            val slice = chunk.copyOfRange(offset, offset + sliceLen)
                            var mustWait = false
                            synchronized(session.lock) {
                                session.sendQueue.addLast(slice)
                                drainSendQueueLocked(session)
                                mustWait = session.sendQueue.size >= 48
                            }
                            if (mustWait) {
                                // Instant event-driven wakeup when Android ACKs packets (0ms polling delay!)
                                while (running.get() && session.state != TcpState.CLOSED) {
                                    val qSize = synchronized(session.lock) { session.sendQueue.size }
                                    if (qSize < 24) break
                                    val woke = withTimeoutOrNull(1_500L) {
                                        session.windowWakeup.receive()
                                    }
                                    if (woke == null && session.state == TcpState.CLOSED) break
                                }
                            }
                            offset += sliceLen
                        }
                    }

                    // Remote closed cleanly: queue FIN/ACK after remaining data drains
                    synchronized(session.lock) {
                        if (running.get() && session.state != TcpState.CLOSED && !session.serverFinQueued) {
                            session.serverFinQueued = true
                            session.state = TcpState.CLOSING
                            drainSendQueueLocked(session)
                        }
                    }
                } catch (_: Exception) {
                    closeTcpSession(session, sendRst = true)
                }
            }
        } catch (e: Exception) {
            logRateLimited(LogLevel.WARN, "TCP", "Connect ${session.targetHost}:${session.key.remotePort} failed: ${e.message}")
            closeTcpSession(session, sendRst = true)
        }
    }

    private fun drainSendQueueLocked(session: TcpSession) {
        if (session.state == TcpState.CLOSED || session.state == TcpState.SYN_SENT) return
        val windowLimit = session.peerWindow.coerceIn(TCP_MSS, MAX_IN_FLIGHT_BYTES)
        while (session.sendQueue.isNotEmpty() && session.unackedBytes < windowLimit) {
            val payload = session.sendQueue.removeFirst()
            val seg = SentSegment(
                seq = session.serverSeq,
                flags = PacketCodec.TCP_PSH or PacketCodec.TCP_ACK,
                data = payload
            )
            session.serverSeq = PacketCodec.wrapUInt32(session.serverSeq + payload.size)
            session.unackedSegments.addLast(seg)
            session.unackedBytes += payload.size
            transmitSegment(session, seg)
        }
        if (session.serverFinQueued && session.sendQueue.isEmpty()) {
            val alreadyHasFin = session.unackedSegments.any { (it.flags and PacketCodec.TCP_FIN) != 0 }
            if (!alreadyHasFin) {
                val finSeg = SentSegment(
                    seq = session.serverSeq,
                    flags = PacketCodec.TCP_FIN or PacketCodec.TCP_ACK,
                    data = ByteArray(0)
                )
                session.serverSeq = PacketCodec.wrapUInt32(session.serverSeq + 1L)
                session.unackedSegments.addLast(finSeg)
                transmitSegment(session, finSeg)
            }
        }
    }

    private fun processSessionTimers(session: TcpSession, now: Long) {
        var shouldAbort = false
        synchronized(session.lock) {
            if (session.state == TcpState.CLOSED) {
                tcpSessions.remove(session.key, session)
                return
            }
            if ((now - session.lastActivityMs) > SESSION_IDLE_TIMEOUT_MS) {
                shouldAbort = true
            } else if (session.unackedSegments.isNotEmpty()) {
                val head = session.unackedSegments.peekFirst()
                if (head != null) {
                    val rto = (BASE_RTO_MS shl head.retries.coerceAtMost(4)).coerceAtMost(MAX_RTO_MS)
                    if ((now - head.sentAtMs) >= rto) {
                        if (head.retries >= MAX_RETRANSMITS) {
                            shouldAbort = true
                        } else {
                            head.retries++
                            head.sentAtMs = now
                            transmitSegment(session, head)
                        }
                    }
                }
            }
        }
        if (shouldAbort) {
            closeTcpSession(session, sendRst = false)
        }
    }

    private fun transmitSegment(session: TcpSession, seg: SentSegment) {
        val pkt = PacketCodec.buildTcpPacket(
            srcIp = session.key.remoteIp,
            dstIp = session.key.clientIp,
            srcPort = session.key.remotePort,
            dstPort = session.key.clientPort,
            seqNum = seg.seq,
            ackNum = session.clientNextSeq,
            flags = seg.flags,
            payload = seg.data,
            mssOption = seg.mssOption,
            windowScaleOption = seg.wscaleOption
        )
        enqueueTunWrite(pkt)
    }

    private fun sendBareAck(session: TcpSession) {
        val pkt = synchronized(session.lock) {
            PacketCodec.buildTcpPacket(
                srcIp = session.key.remoteIp,
                dstIp = session.key.clientIp,
                srcPort = session.key.remotePort,
                dstPort = session.key.clientPort,
                seqNum = session.serverSeq,
                ackNum = session.clientNextSeq,
                flags = PacketCodec.TCP_ACK
            )
        }
        enqueueTunWrite(pkt)
    }

    private fun closeTcpSession(session: TcpSession, sendRst: Boolean) {
        val rstPkt: ByteArray? = synchronized(session.lock) {
            if (session.state == TcpState.CLOSED) return
            session.state = TcpState.CLOSED
            session.sendQueue.clear()
            session.unackedSegments.clear()
            session.oooBuffer.clear()
            if (sendRst && running.get()) {
                PacketCodec.buildTcpPacket(
                    srcIp = session.key.remoteIp,
                    dstIp = session.key.clientIp,
                    srcPort = session.key.remotePort,
                    dstPort = session.key.clientPort,
                    seqNum = session.serverSeq,
                    ackNum = session.clientNextSeq,
                    flags = PacketCodec.TCP_RST or PacketCodec.TCP_ACK
                )
            } else {
                null
            }
        }
        tcpSessions.remove(session.key, session)
        session.windowWakeup.close()
        session.upstreamChannel.close()
        rstPkt?.let { enqueueTunWrite(it) }
        session.workerSession?.close()
        session.readerJob?.cancel()
        session.writerJob?.cancel()
    }

    private fun enqueueTunWrite(packet: ByteArray) {
        if (!running.get()) return
        tunWriteChannel.trySend(packet)
    }

    private fun logRateLimited(level: LogLevel, tag: String, msg: String) {
        val now = System.currentTimeMillis()
        val prev = lastErrorLogMs.get()
        if ((now - prev) >= 2_500L && lastErrorLogMs.compareAndSet(prev, now)) {
            VpnRuntimeStore.log(level, tag, msg)
        }
    }
}
