package com.example.vpn

import android.os.ParcelFileDescriptor
import android.os.Process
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
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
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
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * High-priority, ultra-low-latency AMIR TUN packet engine:
 * - Dedicated OS high-priority threads (THREAD_PRIORITY_URGENT_DISPLAY) for TUN read & write (zero thread-pool starvation!)
 * - 4096-byte TUN MTU (4000-byte TCP MSS) + RFC 7323 WScale=6 (4 MB receive window, 512 KB in-flight)
 * - Optimistic 0ms SYN-ACK + zero-copy single-segment upstream path + zero-sleep event-driven window wakeup
 * - High-concurrency DoH over persistent AMIR SOCKS5 (64/host, 10-min cache, 20s keepalive, coalesced queries)
 * - Instant TCP RST for Cloudflare DoT/DNS (1.1.1.1/1.0.0.1:53,853) + ICMP Port Unreachable for QUIC UDP:443
 */
class TunPacketEngine(
    private val tunFd: ParcelFileDescriptor,
    private val profile: VpnProfile,
    private val tunnelClient: WorkerTunnelClient,
    private val scope: CoroutineScope
) {
    companion object {
        const val TUN_MTU = 9000
        private const val TCP_MSS = 8900
        private const val LOCAL_WSCALE = 7 // Shift up to 8 MB; dynamically advertised up to UPSTREAM_WINDOW_TARGET
        private const val UPSTREAM_WINDOW_TARGET = 2 * 1024 * 1024 // 2 MB active uplink pipe for high-BDP uploads
        private const val WS_MAX_QUEUE_BYTES = 2L * 1024L * 1024L
        private const val UPSTREAM_COALESCE_TARGET = 131_072 // 128 KB WebSocket frames for bulk uploads
        private const val MAX_IN_FLIGHT_BYTES = 2 * 1024 * 1024 // 2 MB downstream TCP in-flight window
        private const val MAX_PACKET_SIZE = 32_768
        private const val SESSION_IDLE_TIMEOUT_MS = 120_000L
        private const val DNS_TIMEOUT_MS = 3_000L
        private const val DNS_CACHE_TTL_MS = 600_000L // 10 minutes
        private const val BASE_RTO_MS = 100L
        private const val MAX_RTO_MS = 2_000L
        private const val MAX_RETRANSMITS = 8
        private const val MAX_OOO_SEGMENTS = 128
        private val DNS_MSG_MEDIA_TYPE = "application/dns-message".toMediaType()

        private val CF_DNS_IP_1 = (1 shl 24) or (1 shl 16) or (1 shl 8) or 1 // 1.1.1.1
        private val CF_DNS_IP_2 = (1 shl 24) or 1 // 1.0.0.1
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
        val peerWindowScale: Int,
        val localWindowScale: Int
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

        val upstreamQueuedBytes = java.util.concurrent.atomic.AtomicInteger(0)
        val lastAdvertisedWindowBytes = java.util.concurrent.atomic.AtomicInteger(UPSTREAM_WINDOW_TARGET)
        val windowWakeup = Channel<Unit>(Channel.CONFLATED)
        val upstreamChannel = Channel<ByteArray>(Channel.UNLIMITED)
    }

    private val random = SecureRandom()
    private val running = AtomicBoolean(false)
    private val tunInput = FileInputStream(tunFd.fileDescriptor)
    private val tunOutput = FileOutputStream(tunFd.fileDescriptor)
    private val tunWriteQueue = ArrayBlockingQueue<ByteArray>(8192)

    private val tcpSessions = ConcurrentHashMap<TcpFlowKey, TcpSession>()
    private val ipToDomainCache = ConcurrentHashMap<String, String>()
    private val dnsCache = ConcurrentHashMap<String, CachedDns>()
    private val inFlightDns = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()
    private val lastErrorLogMs = AtomicLong(0L)

    // High-concurrency pooled DoH client through AMIR SOCKS5 (64/host, 2.5s fast timeout)
    private val dohDispatcher = Dispatcher().apply {
        maxRequests = 64
        maxRequestsPerHost = 64
    }

    private val dohClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(dohDispatcher)
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", profile.socksPort)))
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                return listOf(
                    InetAddress.getByAddress(hostname, byteArrayOf(8, 8, 8, 8)),
                    InetAddress.getByAddress(hostname, byteArrayOf(8, 8, 4, 4))
                )
            }
        })
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(2500, TimeUnit.MILLISECONDS)
        .writeTimeout(2500, TimeUnit.MILLISECONDS)
        .build()

    private var readerThread: Thread? = null
    private var writerThread: Thread? = null
    private var timerLoopJob: Job? = null
    private var dohKeepaliveJob: Job? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        VpnRuntimeStore.log(
            LogLevel.SUCCESS,
            "AMIR",
            "Turbo TUN active (MTU $TUN_MTU, WScale=6, Priority IO, 10x WS Pool + DoH)"
        )

        // Dedicated OS-level high-priority TUN writer thread (zero coroutine dispatcher jitter!)
        writerThread = Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY) }
            while (running.get()) {
                try {
                    val pkt = tunWriteQueue.poll(250, TimeUnit.MILLISECONDS) ?: continue
                    tunOutput.write(pkt)
                } catch (_: InterruptedException) {
                    if (!running.get()) break
                } catch (_: IOException) {
                    if (!running.get()) break
                }
            }
        }, "png-tun-writer").apply {
            isDaemon = true
            start()
        }

        // Dedicated OS-level high-priority TUN reader thread
        readerThread = Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY) }
            val packet = ByteArray(MAX_PACKET_SIZE)
            while (running.get()) {
                val len = try {
                    tunInput.read(packet)
                } catch (_: IOException) {
                    if (!running.get()) break
                    continue
                }
                if (len <= 0) continue
                handleRawPacket(packet, len)
            }
        }, "png-tun-reader").apply {
            isDaemon = true
            start()
        }

        // Fast retransmission, window-update & cleanup timer (30ms tick for local TUN)
        timerLoopJob = scope.launch(Dispatchers.IO) {
            var tickCount = 0
            while (isActive && running.get()) {
                delay(30L)
                tickCount++
                val now = System.currentTimeMillis()
                for (session in tcpSessions.values) {
                    processSessionTimers(session, now)
                }
                if (tickCount % 1000 == 0) {
                    dnsCache.entries.removeIf { it.value.expiresAtMs < now }
                }
            }
        }

        // Pre-warm and keep the pooled DoH HTTP/2 connection hot every 20s
        dohKeepaliveJob = scope.launch(Dispatchers.IO) {
            while (isActive && running.get()) {
                runCatching {
                    val warmupReq = Request.Builder()
                        .url("https://dns.google/dns-query?name=google.com&type=A")
                        .header("Accept", "application/dns-json")
                        .get()
                        .build()
                    dohClient.newCall(warmupReq).execute().close()
                }
                delay(20_000L)
            }
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        timerLoopJob?.cancel()
        dohKeepaliveJob?.cancel()
        readerThread?.interrupt()
        writerThread?.interrupt()
        tunWriteQueue.clear()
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
                    scope.launch {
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
            // Fast-fail Cloudflare DoT/DNS TCP (1.1.1.1/1.0.0.1:53,853) so Android/Chrome instantly uses our fast UDP DNS
            if ((key.remoteIp == CF_DNS_IP_1 || key.remoteIp == CF_DNS_IP_2) &&
                (key.remotePort == 53 || key.remotePort == 853)
            ) {
                enqueueTunWrite(
                    PacketCodec.buildTcpPacket(
                        srcIp = key.remoteIp,
                        dstIp = key.clientIp,
                        srcPort = key.remotePort,
                        dstPort = key.clientPort,
                        seqNum = 0L,
                        ackNum = PacketCodec.wrapUInt32(tcp.seqNum + 1L),
                        flags = PacketCodec.TCP_RST or PacketCodec.TCP_ACK
                    )
                )
                return
            }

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
                peerWindowScale = clientWScale ?: 0,
                localWindowScale = if (clientWScale != null) LOCAL_WSCALE else 0
            )
            if (tcpSessions.putIfAbsent(key, session) != null) return

            // OPTIMISTIC 0ms SYN-ACK so Android sends ClientHello in parallel with AMIR Worker handshake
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

            scope.launch {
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
                val oldPeerWindow = session.peerWindow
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
                    if (session.sendQueue.size < 192) {
                        wakeDownstream = true
                    }
                    if (session.serverFinQueued && session.unackedSegments.isEmpty() && session.clientFinReceived) {
                        shouldCloseFully = true
                    }
                } else if (ackAdvance == 0L && scaledWin > oldPeerWindow) {
                    // Pure TCP Window Update (RFC 793): immediately resume draining downstream queue!
                    session.dupAckCount = 0
                    drainSendQueueLocked(session)
                    if (session.sendQueue.size < 192) {
                        wakeDownstream = true
                    }
                } else if (ackAdvance == 0L && scaledWin == oldPeerWindow && tcp.payloadLength == 0 && !isFin && session.unackedSegments.isNotEmpty()) {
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

        // 2. Process incoming upstream payload (buffered cleanly in upstreamChannel so TUN reader never blocks)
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

            for (chunk in orderedChunks) {
                session.upstreamQueuedBytes.addAndGet(chunk.size)
                session.upstreamChannel.trySend(chunk)
            }

            // Advertise true dynamic TCP receive window (reflecting queued + WS bytes) AFTER accounting new chunks
            sendBareAck(session)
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

            // High-throughput upstream writer:
            // - 0ms latency for single packets (no artificial sleep!)
            // - Instant zero-wait coalescing up to 128 KB during bulk uploads
            // - Fast 10ms window-reopen polling whenever uplink window was tightened (eliminates Zero-Window stalls!)
            session.writerJob = scope.launch {
                val batchBuf = ByteArrayOutputStream(UPSTREAM_COALESCE_TARGET)
                try {
                    while (running.get() && session.state != TcpState.CLOSED) {
                        val first = if (session.lastAdvertisedWindowBytes.get() < (UPSTREAM_WINDOW_TARGET / 2)) {
                            val polled = withTimeoutOrNull(10L) {
                                session.upstreamChannel.receiveCatching()
                            }
                            if (polled == null) {
                                maybeSendWindowUpdate(session)
                                continue
                            }
                            polled.getOrNull() ?: break
                        } else {
                            session.upstreamChannel.receiveCatching().getOrNull() ?: break
                        }

                        if (!running.get() || session.state == TcpState.CLOSED) break
                        var takenBytes = first.size
                        val second = session.upstreamChannel.tryReceive().getOrNull()

                        val payload: ByteArray
                        val payloadLen: Int
                        if (second == null) {
                            payload = first
                            payloadLen = first.size
                        } else {
                            batchBuf.reset()
                            batchBuf.write(first)
                            batchBuf.write(second)
                            takenBytes += second.size
                            while (batchBuf.size() < UPSTREAM_COALESCE_TARGET) {
                                val next = session.upstreamChannel.tryReceive().getOrNull() ?: break
                                batchBuf.write(next)
                                takenBytes += next.size
                            }
                            payload = batchBuf.toByteArray()
                            payloadLen = payload.size
                        }

                        session.upstreamQueuedBytes.addAndGet(-takenBytes)

                        if (!ws.awaitSendCapacity(WS_MAX_QUEUE_BYTES)) {
                            closeTcpSession(session, sendRst = true)
                            break
                        }

                        if (!ws.sendPlaintext(payload, payloadLen, inPlace = true)) {
                            closeTcpSession(session, sendRst = true)
                            break
                        }

                        session.lastActivityMs = System.currentTimeMillis()
                        maybeSendWindowUpdate(session)
                    }
                } catch (_: Exception) {
                    closeTcpSession(session, sendRst = true)
                }
            }

            // Downstream reader coroutine: batch-enqueued, zero-sleep event-driven TCP emission into TUN
            session.readerJob = scope.launch {
                try {
                    for (chunk in ws.incomingPlaintext) {
                        if (!running.get() || session.state == TcpState.CLOSED) break
                        if (chunk.isEmpty()) continue
                        session.lastActivityMs = System.currentTimeMillis()

                        var mustWait = false
                        synchronized(session.lock) {
                            var offset = 0
                            while (offset < chunk.size) {
                                val sliceLen = minOf(TCP_MSS, chunk.size - offset)
                                val slice = if (offset == 0 && sliceLen == chunk.size) {
                                    chunk
                                } else {
                                    chunk.copyOfRange(offset, offset + sliceLen)
                                }
                                session.sendQueue.addLast(slice)
                                offset += sliceLen
                            }
                            drainSendQueueLocked(session)
                            mustWait = session.sendQueue.size >= 256
                        }
                        if (mustWait) {
                            while (running.get() && session.state != TcpState.CLOSED) {
                                val qSize = synchronized(session.lock) { session.sendQueue.size }
                                if (qSize < 128) break
                                val woke = withTimeoutOrNull(200L) {
                                    session.windowWakeup.receive()
                                }
                                if (woke == null && session.state == TcpState.CLOSED) break
                            }
                        }
                    }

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
            val isBurstEnd = session.sendQueue.isEmpty() || (session.unackedBytes + payload.size) >= windowLimit
            val flags = if (isBurstEnd) (PacketCodec.TCP_PSH or PacketCodec.TCP_ACK) else PacketCodec.TCP_ACK
            val seg = SentSegment(
                seq = session.serverSeq,
                flags = flags,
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
        } else if (session.state == TcpState.ESTABLISHED) {
            // Proactively emit a Window Update ACK whenever WS uplink drains after a tight window
            maybeSendWindowUpdate(session)
        }
    }

    private fun computeAvailableRecvBytes(session: TcpSession): Int {
        val wsQueued = session.workerSession?.queueSize()?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0
        val inPipe = session.upstreamQueuedBytes.get().coerceAtLeast(0) + wsQueued
        return (UPSTREAM_WINDOW_TARGET - inPipe).coerceAtLeast(0)
    }

    private fun computeAdvertisedWindowField(session: TcpSession, isSynAck: Boolean): Int {
        if (isSynAck) {
            // RFC 7323: SYN-ACK window field is never scaled
            return 65535
        }
        val available = computeAvailableRecvBytes(session)
        session.lastAdvertisedWindowBytes.set(available)
        return (available ushr session.localWindowScale).coerceIn(0, 65535)
    }

    private fun maybeSendWindowUpdate(session: TcpSession) {
        if (session.state != TcpState.ESTABLISHED || session.clientFinReceived) return
        val prev = session.lastAdvertisedWindowBytes.get()
        val nowAvail = computeAvailableRecvBytes(session)
        val reopenedFromZero = prev < (TCP_MSS * 2) && nowAvail >= (TCP_MSS * 8)
        val significantGrowth = (nowAvail - prev) >= (UPSTREAM_WINDOW_TARGET / 4)
        if (reopenedFromZero || significantGrowth) {
            sendBareAck(session)
        }
    }

    private fun transmitSegment(session: TcpSession, seg: SentSegment) {
        val isSynAck = (seg.flags and PacketCodec.TCP_SYN) != 0
        val pkt = PacketCodec.buildTcpPacket(
            srcIp = session.key.remoteIp,
            dstIp = session.key.clientIp,
            srcPort = session.key.remotePort,
            dstPort = session.key.clientPort,
            seqNum = seg.seq,
            ackNum = session.clientNextSeq,
            flags = seg.flags,
            window = computeAdvertisedWindowField(session, isSynAck),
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
                flags = PacketCodec.TCP_ACK,
                window = computeAdvertisedWindowField(session, isSynAck = false)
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
        if (tunWriteQueue.offer(packet)) return
        if (Thread.currentThread() !== readerThread) {
            runCatching { tunWriteQueue.offer(packet, 50L, TimeUnit.MILLISECONDS) }
        }
    }

    private fun logRateLimited(level: LogLevel, tag: String, msg: String) {
        val now = System.currentTimeMillis()
        val prev = lastErrorLogMs.get()
        if ((now - prev) >= 2_500L && lastErrorLogMs.compareAndSet(prev, now)) {
            VpnRuntimeStore.log(level, tag, msg)
        }
    }
}
