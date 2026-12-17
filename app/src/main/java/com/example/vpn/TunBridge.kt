package com.example.vpn

import android.os.ParcelFileDescriptor
import android.os.Process
import com.example.data.VpnStateStore
import com.example.model.LogLevel
import com.example.model.VpnProfile
import kotlinx.coroutines.CoroutineScope
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramSocket
import java.security.SecureRandom
import java.util.ArrayDeque
import java.util.TreeMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Direct Zero-DNS TUN-to-AMIR WebSocket engine (Kotlin fallback mirroring Rust TunEngine):
 * - Direct TUN -> DirectAmirDialer (eliminates 127.0.0.1 loopback double-hop bufferbloat)
 * - Tight 256 KB TCP windows + 32 KB WS upload frames + paced 48-seg /dev/tun drain
 * - Half-close safe upload: keeps WebSocket open on client FIN so HTTP 200 OK arrives cleanly
 * - Zero VPN DNS server; TLS SNI / HTTP Host sniffing upgrades HTTPS/HTTP & poisoned IPs to domain
 */
class TunBridge(
    private val tunFd: ParcelFileDescriptor,
    private val profile: VpnProfile,
    private val dialer: DirectAmirDialer,
    private val udpProtector: (DatagramSocket) -> Boolean = { true },
    private val bypassIran: Boolean = false,
    private val socketProtector: (java.net.Socket) -> Boolean = { WorkerVpnService.protectSocket(it) },
    @Suppress("UNUSED_PARAMETER") private val scope: CoroutineScope
) {
    companion object {
        const val TUN_MTU = 1500
        private const val TCP_MSS = 1460
        private const val LOCAL_WSCALE = 7
        private const val UPSTREAM_WINDOW_TARGET = 256 * 1024
        private const val MAX_IN_FLIGHT_BYTES = 256 * 1024
        private const val MAX_BURST_SEGS = 48
        private const val UPSTREAM_COALESCE_BYTES = AmirProtocol.UPLOAD_CHUNK
        private const val SEND_QUEUE_PAUSE_SEGS = 256
        private const val SEND_QUEUE_RESUME_SEGS = 128
        private const val SEND_QUEUE_WAKE_SEGS = 192
        private const val MAX_PACKET_SIZE = 32_768
        private const val SESSION_IDLE_TIMEOUT_MS = 120_000L
        private const val BASE_RTO_MS = 40L
        private const val MAX_RTO_MS = 1_500L
        private const val MAX_RETRANSMITS = 10
        private const val MAX_OOO_SEGMENTS = 256
        private const val DNS_CACHE_TTL_MS = 120_000L
        private const val DNS_CACHE_MAX_ENTRIES = 1024
        private const val DNS_TCP_TIMEOUT_MS = 4_000
        private val DNS_UPSTREAMS = arrayOf("8.8.8.8", "8.8.4.4", "9.9.9.9")
    }

    private data class CachedDnsEntry(
        val response: ByteArray,
        val expiresAtMs: Long
    )

    private data class FlowKey(
        val clientIp: Int,
        val clientPort: Int,
        val remoteIp: Int,
        val remotePort: Int
    )

    private enum class TcpState { SYN_SENT, ESTABLISHED, CLOSING, CLOSED }

    private data class SentSeg(
        val seq: Long,
        val flags: Int,
        val data: ByteArray,
        val mssOption: Int? = null,
        val wscaleOption: Int? = null,
        var sentAtMs: Long = System.currentTimeMillis(),
        var retries: Int = 0
    ) {
        val seqLen: Long
            get() {
                var n = data.size.toLong()
                if ((flags and PacketCodec.TCP_SYN) != 0) n += 1L
                if ((flags and PacketCodec.TCP_FIN) != 0) n += 1L
                return n
            }
    }

    private inner class TcpSession(
        val key: FlowKey,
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
        @Volatile var inFastRecovery: Boolean = false
        @Volatile var recoverySeq: Long = serverSeq
        @Volatile var unackedRxPkts: Int = 0
        @Volatile var tunnelChannel: ProxyTunnelChannel? = null
        @Volatile var connectFuture: Future<*>? = null
        @Volatile var readerFuture: Future<*>? = null
        @Volatile var writerFuture: Future<*>? = null

        val lock = Any()
        val windowMonitor = Object()
        val unacked = ArrayDeque<SentSeg>()
        var unackedBytes: Int = 0
        val sendQueue = ArrayDeque<ByteArray>()
        val oooBuffer = TreeMap<Long, ByteArray>()

        val upstreamQueuedBytes = AtomicInteger(0)
        val lastAdvertisedWin = AtomicInteger(UPSTREAM_WINDOW_TARGET)
        val upstreamQueue = LinkedBlockingQueue<ByteArray>()
        val upstreamClosed = AtomicBoolean(false)
    }

    private val random = SecureRandom()
    private val running = AtomicBoolean(false)
    private val tunInput = FileInputStream(tunFd.fileDescriptor)
    private val tunOutput = FileOutputStream(tunFd.fileDescriptor)
    private val tunWriteQueue = ArrayBlockingQueue<ByteArray>(16384)
    private val sessions = ConcurrentHashMap<FlowKey, TcpSession>()
    private val dnsCache = ConcurrentHashMap<String, CachedDnsEntry>()
    private val dnsTunnelLock = Any()
    @Volatile private var dnsTunnelSession: DirectAmirSession? = null
    private val threadCounter = AtomicInteger(1)

    private var ioExecutor: ExecutorService? = null
    private var readerThread: Thread? = null
    private var writerThread: Thread? = null
    private var timerThread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return

        ioExecutor = Executors.newCachedThreadPool(ThreadFactory { r ->
            Thread(r, "palang-tun-io-${threadCounter.getAndIncrement()}").apply { isDaemon = true }
        })

        VpnStateStore.log(
            LogLevel.SUCCESS,
            "TUN",
            "Encrypted DNS TUN active (MTU $TUN_MTU, MSS $TCP_MSS, 256 KB paced window)"
        )

        writerThread = Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY) }
            while (running.get()) {
                try {
                    val pkt = tunWriteQueue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                    tunOutput.write(pkt)
                } catch (_: InterruptedException) {
                    if (!running.get()) break
                } catch (_: IOException) {
                    if (!running.get()) break
                }
            }
        }, "palang-tun-tx").apply {
            isDaemon = true
            start()
        }

        readerThread = Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY) }
            val buf = ByteArray(MAX_PACKET_SIZE)
            while (running.get()) {
                val len = try {
                    tunInput.read(buf)
                } catch (_: IOException) {
                    if (!running.get()) break
                    continue
                }
                if (len <= 0) continue
                onRawPacket(buf, len)
            }
        }, "palang-tun-rx").apply {
            isDaemon = true
            start()
        }

        timerThread = Thread({
            while (running.get()) {
                try {
                    Thread.sleep(25L)
                } catch (_: InterruptedException) {
                    if (!running.get()) break
                }
                val now = System.currentTimeMillis()
                for (s in sessions.values) {
                    tickSessionTimers(s, now)
                }
            }
        }, "palang-tun-timer").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        timerThread?.interrupt()
        readerThread?.interrupt()
        writerThread?.interrupt()
        tunWriteQueue.clear()
        for (s in sessions.values) {
            s.upstreamClosed.set(true)
            s.upstreamQueue.offer(ByteArray(0))
            synchronized(s.windowMonitor) { s.windowMonitor.notifyAll() }
            runCatching { s.tunnelChannel?.close() }
            s.connectFuture?.cancel(true)
            s.readerFuture?.cancel(true)
            s.writerFuture?.cancel(true)
        }
        sessions.clear()
        dnsCache.clear()
        synchronized(dnsTunnelLock) {
            runCatching { dnsTunnelSession?.close() }
            dnsTunnelSession = null
        }
        ioExecutor?.shutdownNow()
        ioExecutor = null
        runCatching { tunInput.close() }
        runCatching { tunOutput.close() }
    }

    private fun onRawPacket(buf: ByteArray, len: Int) {
        val ip = PacketCodec.parseIpv4Header(buf, len) ?: return
        when (ip.protocol) {
            PacketCodec.PROTO_TCP -> {
                val tcp = PacketCodec.parseTcp(buf, ip) ?: return
                onTcpPacket(buf, tcp)
            }
            PacketCodec.PROTO_UDP -> {
                val udp = PacketCodec.parseUdp(buf, ip) ?: return
                if (udp.dstPort == 53 && udp.payloadLength > 0) {
                    val query = buf.copyOfRange(udp.payloadOffset, udp.payloadOffset + udp.payloadLength)
                    ioExecutor?.execute { resolveUdpDnsViaTunnel(udp, query) }
                } else {
                    enqueueTunWrite(PacketCodec.buildIcmpPortUnreachable(buf, ip))
                }
            }
        }
    }

    /**
     * Resolves UDP:53 DNS queries through the encrypted AMIR/AMIR2 tunnel via RFC 1035 DNS-over-TCP
     * to public non-Cloudflare DNS resolvers (8.8.8.8 -> 8.8.4.4 -> 9.9.9.9).
     * Eliminates ISP DNS hijacking (10.10.34.x) that triggers Chrome's Local Network Access prompt.
     */
    private fun resolveUdpDnsViaTunnel(udp: PacketCodec.UdpPacket, query: ByteArray) {
        val question = PacketCodec.parseDnsQuestion(query)
        if (question != null) {
            // Suppress IPv6 AAAA (28) and HTTPS/SVCB (65) records immediately (IPv4 TCP TUN)
            // to prevent carrier IPv6 hints and QUIC/HTTP3 UDP fallback delays in Chrome.
            if (question.qType == 28 || question.qType == 65) {
                val emptyResp = PacketCodec.buildEmptyDnsNoErrorResponse(query, question.questionEndOffset)
                sendDnsUdpReply(udp, emptyResp)
                return
            }

            val cacheKey = "${question.qName.lowercase()}:${question.qType}"
            val cached = dnsCache[cacheKey]
            if (cached != null) {
                if (System.currentTimeMillis() < cached.expiresAtMs) {
                    sendDnsUdpReply(udp, PacketCodec.patchDnsTransactionId(cached.response, question.transactionId))
                    return
                } else {
                    dnsCache.remove(cacheKey, cached)
                }
            }
        }

        // RFC 1035 TCP DNS framing: [2-byte big-endian length][query]
        val tcpFrame = ByteArray(2 + query.size)
        tcpFrame[0] = ((query.size ushr 8) and 0xFF).toByte()
        tcpFrame[1] = (query.size and 0xFF).toByte()
        System.arraycopy(query, 0, tcpFrame, 2, query.size)

        var resolved: ByteArray? = queryPersistentDnsTunnel(tcpFrame)
        if (resolved == null) {
            for (dnsHost in DNS_UPSTREAMS) {
                if (!running.get()) return
                var ws: DirectAmirSession? = null
                try {
                    ws = dialer.openTunnel(
                        profile = profile,
                        targetHost = dnsHost,
                        targetPort = 53,
                        countAsActiveTunnel = false,
                        usePool = false
                    )
                    ws.setReadTimeout(DNS_TCP_TIMEOUT_MS)
                    val ans = exchangeDnsTcpFrame(ws, tcpFrame)
                    if (ans != null) {
                        resolved = ans
                        // Promote this healthy TCP:53 tunnel to our keep-alive DNS lane
                        synchronized(dnsTunnelLock) {
                            if (dnsTunnelSession == null || dnsTunnelSession?.isOpen != true) {
                                dnsTunnelSession = ws
                                ws = null
                            }
                        }
                        break
                    }
                } catch (_: Exception) {
                } finally {
                    runCatching { ws?.close() }
                }
            }
        }

        val finalResp = resolved ?: return
        val maxUdpPayload = TUN_MTU - 28
        if (finalResp.size > maxUdpPayload) {
            // Signal TC=1 (truncated) so Android netd retries over TCP:53 through our tunnel
            val qEnd = question?.questionEndOffset ?: minOf(query.size, 512)
            val truncated = PacketCodec.buildEmptyDnsNoErrorResponse(query, qEnd)
            if (truncated.size >= 12) {
                truncated[2] = (truncated[2].toInt() or 0x02).toByte()
            }
            sendDnsUdpReply(udp, truncated)
            return
        }

        if (question != null &&
            finalResp.size >= 12 &&
            (finalResp[2].toInt() and 0x02) == 0 &&
            (finalResp[3].toInt() and 0x0F) == 0
        ) {
            if (dnsCache.size >= DNS_CACHE_MAX_ENTRIES) {
                dnsCache.clear()
            }
            val cacheKey = "${question.qName.lowercase()}:${question.qType}"
            dnsCache[cacheKey] = CachedDnsEntry(
                response = finalResp,
                expiresAtMs = System.currentTimeMillis() + DNS_CACHE_TTL_MS
            )
        }
        sendDnsUdpReply(udp, finalResp)
    }

    private fun queryPersistentDnsTunnel(tcpFrame: ByteArray): ByteArray? {
        synchronized(dnsTunnelLock) {
            val existing = dnsTunnelSession ?: return null
            if (!existing.isOpen) {
                dnsTunnelSession = null
                return null
            }
            return try {
                existing.setReadTimeout(DNS_TCP_TIMEOUT_MS)
                val ans = exchangeDnsTcpFrame(existing, tcpFrame)
                if (ans == null) {
                    runCatching { existing.close() }
                    dnsTunnelSession = null
                }
                ans
            } catch (_: Exception) {
                runCatching { existing.close() }
                dnsTunnelSession = null
                null
            }
        }
    }

    private fun exchangeDnsTcpFrame(ws: DirectAmirSession, tcpFrame: ByteArray): ByteArray? {
        if (!ws.sendPlaintext(tcpFrame, 0, tcpFrame.size)) return null
        val acc = ByteArrayOutputStream(512)
        var expectedLen = -1
        while (running.get() && acc.size() < 8192) {
            val chunk = ws.readPlaintext() ?: break
            if (chunk.isEmpty()) continue
            acc.write(chunk)
            val cur = acc.toByteArray()
            if (expectedLen < 0 && cur.size >= 2) {
                expectedLen = ((cur[0].toInt() and 0xFF) shl 8) or (cur[1].toInt() and 0xFF)
                if (expectedLen <= 0 || expectedLen > 4096) break
            }
            if (expectedLen > 0 && cur.size >= 2 + expectedLen) {
                return cur.copyOfRange(2, 2 + expectedLen)
            }
        }
        return null
    }

    private fun sendDnsUdpReply(udp: PacketCodec.UdpPacket, dnsPayload: ByteArray) {
        enqueueTunWrite(
            PacketCodec.buildUdpPacket(
                srcIp = udp.ip.dstIp,
                dstIp = udp.ip.srcIp,
                srcPort = udp.dstPort,
                dstPort = udp.srcPort,
                payload = dnsPayload
            )
        )
    }

    private fun onTcpPacket(rawBuf: ByteArray, tcp: PacketCodec.TcpPacket) {
        val key = FlowKey(tcp.ip.srcIp, tcp.srcPort, tcp.ip.dstIp, tcp.dstPort)
        val isSyn = (tcp.flags and PacketCodec.TCP_SYN) != 0
        val isAck = (tcp.flags and PacketCodec.TCP_ACK) != 0
        val isFin = (tcp.flags and PacketCodec.TCP_FIN) != 0
        val isRst = (tcp.flags and PacketCodec.TCP_RST) != 0
        val isPsh = (tcp.flags and PacketCodec.TCP_PSH) != 0

        if (isRst) {
            sessions[key]?.let { closeSession(it, sendRst = false) }
            return
        }

        if (isSyn && !isAck) {
            val existing = sessions[key]
            if (existing != null) {
                synchronized(existing.lock) {
                    if (existing.state == TcpState.SYN_SENT) {
                        existing.unacked.peekFirst()?.let { sendSeg(existing, it) }
                    }
                }
                return
            }

            val clientWScale = tcp.windowScaleOption
            val session = TcpSession(
                key = key,
                initialClientSeq = tcp.seqNum,
                initialPeerWindow = tcp.window,
                peerWindowScale = clientWScale ?: 0,
                localWindowScale = if (clientWScale != null) LOCAL_WSCALE else 0
            )
            if (sessions.putIfAbsent(key, session) != null) return

            synchronized(session.lock) {
                val synAck = SentSeg(
                    seq = session.serverSeq,
                    flags = PacketCodec.TCP_SYN or PacketCodec.TCP_ACK,
                    data = ByteArray(0),
                    mssOption = TCP_MSS,
                    wscaleOption = if (clientWScale != null) LOCAL_WSCALE else null
                )
                session.serverSeq = PacketCodec.wrapUInt32(session.serverSeq + 1L)
                session.unacked.addLast(synAck)
                sendSeg(session, synAck)
            }

            session.connectFuture = ioExecutor?.submit { connectSession(session) }
            return
        }

        val session = sessions[key]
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

        if (isAck) {
            var closeNow = false
            var wakeDown = false
            synchronized(session.lock) {
                val prevWin = session.peerWindow
                val scaledWin = (tcp.window shl session.peerWindowScale).coerceIn(0, MAX_IN_FLIGHT_BYTES)
                session.peerWindow = scaledWin
                val adv = PacketCodec.seqDiff(tcp.ackNum, session.peerAck)
                if (adv > 0L) {
                    session.peerAck = tcp.ackNum
                    session.dupAckCount = 0
                    if (session.state == TcpState.SYN_SENT) {
                        session.state = TcpState.ESTABLISHED
                    }
                    while (session.unacked.isNotEmpty()) {
                        val head = session.unacked.peekFirst() ?: break
                        val endSeq = PacketCodec.wrapUInt32(head.seq + head.seqLen)
                        if (PacketCodec.seqDiff(session.peerAck, endSeq) >= 0L) {
                            session.unacked.removeFirst()
                            session.unackedBytes = (session.unackedBytes - head.data.size).coerceAtLeast(0)
                        } else {
                            break
                        }
                    }
                    if (session.inFastRecovery) {
                        if (PacketCodec.seqDiff(session.peerAck, session.recoverySeq) >= 0L) {
                            session.inFastRecovery = false
                        } else {
                            session.unacked.peekFirst()?.let { head ->
                                head.sentAtMs = System.currentTimeMillis()
                                sendSeg(session, head)
                            }
                        }
                    }
                    drainDownstreamLocked(session)
                    if (session.sendQueue.size < SEND_QUEUE_WAKE_SEGS) wakeDown = true
                    if (session.serverFinQueued && session.unacked.isEmpty() && session.clientFinReceived) {
                        closeNow = true
                    }
                } else if (adv == 0L && scaledWin > prevWin) {
                    session.dupAckCount = 0
                    drainDownstreamLocked(session)
                    if (session.sendQueue.size < SEND_QUEUE_WAKE_SEGS) wakeDown = true
                } else if (adv == 0L && scaledWin == prevWin && tcp.payloadLength == 0 && !isFin && session.unacked.isNotEmpty()) {
                    session.dupAckCount++
                    if (session.dupAckCount == 3) {
                        session.inFastRecovery = true
                        session.recoverySeq = session.serverSeq
                        session.unacked.peekFirst()?.let { head ->
                            head.sentAtMs = System.currentTimeMillis()
                            sendSeg(session, head)
                        }
                    }
                }
            }
            if (wakeDown) {
                synchronized(session.windowMonitor) { session.windowMonitor.notifyAll() }
            }
            if (closeNow) {
                closeSession(session, sendRst = false)
                return
            }
        }

        if (tcp.payloadLength > 0 && !session.clientFinReceived) {
            val ordered = ArrayList<ByteArray>(2)
            var mustAckNow = false
            synchronized(session.lock) {
                val diff = PacketCodec.seqDiff(tcp.seqNum, session.clientNextSeq)
                if (diff == 0L) {
                    ordered.add(rawBuf.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength))
                    session.clientNextSeq = PacketCodec.wrapUInt32(session.clientNextSeq + tcp.payloadLength)
                    flushOooLocked(session, ordered)
                    session.unackedRxPkts++
                    if (isPsh || tcp.payloadLength < TCP_MSS || session.unackedRxPkts >= 2 || session.oooBuffer.isNotEmpty()) {
                        mustAckNow = true
                        session.unackedRxPkts = 0
                    }
                } else if (diff < 0L && (diff + tcp.payloadLength) > 0L) {
                    val skip = (-diff).toInt()
                    val fresh = tcp.payloadLength - skip
                    ordered.add(rawBuf.copyOfRange(tcp.payloadOffset + skip, tcp.payloadOffset + tcp.payloadLength))
                    session.clientNextSeq = PacketCodec.wrapUInt32(session.clientNextSeq + fresh)
                    flushOooLocked(session, ordered)
                    mustAckNow = true
                    session.unackedRxPkts = 0
                } else if (diff > 0L && session.oooBuffer.size < MAX_OOO_SEGMENTS) {
                    session.oooBuffer[tcp.seqNum] =
                        rawBuf.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength)
                    mustAckNow = true
                    session.unackedRxPkts = 0
                } else {
                    mustAckNow = true
                }
            }

            for (i in 0 until ordered.size) {
                val chunk = ordered[i]
                session.upstreamQueuedBytes.addAndGet(chunk.size)
                session.upstreamQueue.offer(chunk)
            }
            if (mustAckNow) {
                sendAck(session)
            }
        }

        if (isFin) {
            var closeNow = false
            synchronized(session.lock) {
                val end = PacketCodec.wrapUInt32(tcp.seqNum + tcp.payloadLength + 1L)
                if (PacketCodec.seqDiff(end, session.clientNextSeq) > 0L) {
                    session.clientNextSeq = end
                }
                session.clientFinReceived = true
                session.unackedRxPkts = 0
                if (session.serverFinQueued && session.unacked.isEmpty()) closeNow = true
            }
            sendAck(session)
            session.upstreamClosed.set(true)
            session.upstreamQueue.offer(ByteArray(0))
            if (closeNow) closeSession(session, sendRst = false)
        }
    }

    private fun flushOooLocked(session: TcpSession, out: MutableList<ByteArray>) {
        while (session.oooBuffer.isNotEmpty()) {
            val next = session.oooBuffer.remove(session.clientNextSeq) ?: break
            out.add(next)
            session.clientNextSeq = PacketCodec.wrapUInt32(session.clientNextSeq + next.size)
        }
    }

    private fun connectSession(session: TcpSession) {
        val pool = ioExecutor ?: return
        try {
            val remoteIp = session.key.remoteIp
            val remotePort = session.key.remotePort
            val poisoned = PacketCodec.isPrivateOrPoisonedIp(remoteIp)
            val shouldSniff = poisoned || remotePort == 443 || remotePort == 80 || remotePort == 8080 || remotePort == 8443

            var targetHost = PacketCodec.ipToString(remoteIp)
            var initialPayload: ByteArray? = null
            if (shouldSniff) {
                val waitMs = if (poisoned) 120L else 20L
                val first = session.upstreamQueue.poll(waitMs, TimeUnit.MILLISECONDS)
                if (first != null) {
                    if (first.isEmpty() && session.upstreamClosed.get()) {
                        closeSession(session, sendRst = false)
                        return
                    }
                    val sniffed = PacketCodec.extractTlsSni(first) ?: PacketCodec.extractHttpHost(first)
                    if (sniffed != null) targetHost = sniffed
                    initialPayload = first
                }
            }

            val channel: ProxyTunnelChannel = if (bypassIran && IranBypassRules.shouldBypassHost(targetHost)) {
                DirectSocketTunnelChannel.open(targetHost, remotePort, socketProtector)
            } else {
                DirectAmirTunnelChannel(dialer.openTunnel(profile, targetHost, remotePort))
            }
            synchronized(session.lock) {
                if (session.state == TcpState.CLOSED || !running.get()) {
                    runCatching { channel.close() }
                    return
                }
                session.tunnelChannel = channel
            }

            // Upstream writer: direct TUN -> AMIR WS (or bypassed socket) with coalescing & true end-to-end TCP window
            session.writerFuture = pool.submit {
                val batchBuf = ByteArrayOutputStream(AmirProtocol.MAX_CHUNK)
                try {
                    if (initialPayload != null) {
                        batchBuf.reset()
                        batchBuf.write(initialPayload)
                        var taken = initialPayload.size
                        var sawClose = false
                        val targetChunk = AmirProtocol.randomChunkSize()
                        while (batchBuf.size() < targetChunk) {
                            val next = session.upstreamQueue.poll() ?: break
                            if (next.isEmpty() && session.upstreamClosed.get()) {
                                sawClose = true
                                break
                            }
                            batchBuf.write(next)
                            taken += next.size
                        }
                        val payload = batchBuf.toByteArray()
                        if (!channel.write(payload, 0, payload.size)) {
                            closeSession(session, sendRst = true)
                            return@submit
                        }
                        session.upstreamQueuedBytes.addAndGet(-taken)
                        session.lastActivityMs = System.currentTimeMillis()
                        maybeSendWindowUpdate(session)
                        if (sawClose) return@submit
                    }

                    while (running.get() && session.state != TcpState.CLOSED && channel.isOpen) {
                        val first = session.upstreamQueue.take()
                        if (first.isEmpty() && session.upstreamClosed.get()) break
                        if (!running.get() || session.state == TcpState.CLOSED) break

                        var taken = first.size
                        val second = session.upstreamQueue.poll()
                        if (second == null || (second.isEmpty() && session.upstreamClosed.get())) {
                            if (!channel.write(first, 0, first.size)) {
                                closeSession(session, sendRst = true)
                                break
                            }
                            session.upstreamQueuedBytes.addAndGet(-taken)
                            if (second != null) break
                        } else {
                            batchBuf.reset()
                            batchBuf.write(first)
                            batchBuf.write(second)
                            taken += second.size
                            var sawClose = false
                            val targetChunk = AmirProtocol.randomChunkSize()
                            while (batchBuf.size() < targetChunk) {
                                val next = session.upstreamQueue.poll() ?: break
                                if (next.isEmpty() && session.upstreamClosed.get()) {
                                    sawClose = true
                                    break
                                }
                                batchBuf.write(next)
                                taken += next.size
                            }
                            val payload = batchBuf.toByteArray()
                            if (!channel.write(payload, 0, payload.size)) {
                                closeSession(session, sendRst = true)
                                break
                            }
                            session.upstreamQueuedBytes.addAndGet(-taken)
                            if (sawClose) break
                        }
                        session.lastActivityMs = System.currentTimeMillis()
                        maybeSendWindowUpdate(session)
                    }
                    // Do NOT close channel on client TCP FIN — keep downstream open so HTTP 200 OK arrives!
                } catch (_: InterruptedException) {
                } catch (_: Exception) {
                    closeSession(session, sendRst = true)
                }
            }

            // Downstream reader: direct AMIR WS (or bypassed socket) -> 1460-byte TCP segments -> paced /dev/tun drain
            session.readerFuture = pool.submit {
                try {
                    while (running.get() && session.state != TcpState.CLOSED && channel.isOpen) {
                        val data = channel.read() ?: break
                        if (data.isEmpty()) continue
                        session.lastActivityMs = System.currentTimeMillis()

                        var mustWait = false
                        synchronized(session.lock) {
                            var off = 0
                            while (off < data.size) {
                                val sliceLen = minOf(TCP_MSS, data.size - off)
                                session.sendQueue.addLast(data.copyOfRange(off, off + sliceLen))
                                off += sliceLen
                            }
                            drainDownstreamLocked(session)
                            mustWait = session.sendQueue.size >= SEND_QUEUE_PAUSE_SEGS
                        }
                        if (mustWait) {
                            synchronized(session.windowMonitor) {
                                while (running.get() && session.state != TcpState.CLOSED) {
                                    val qSize = synchronized(session.lock) { session.sendQueue.size }
                                    if (qSize < SEND_QUEUE_RESUME_SEGS) break
                                    session.windowMonitor.wait(100L)
                                }
                            }
                        }
                    }

                    synchronized(session.lock) {
                        if (running.get() && session.state != TcpState.CLOSED && !session.serverFinQueued) {
                            session.serverFinQueued = true
                            session.state = TcpState.CLOSING
                            drainDownstreamLocked(session)
                        }
                    }
                } catch (_: InterruptedException) {
                } catch (_: Exception) {
                    if (running.get() && session.state != TcpState.CLOSED) {
                        closeSession(session, sendRst = true)
                    }
                } finally {
                    runCatching { channel.close() }
                }
            }
        } catch (_: Exception) {
            if (running.get()) {
                closeSession(session, sendRst = true)
            }
        }
    }

    private fun drainDownstreamLocked(session: TcpSession) {
        if (session.state == TcpState.CLOSED || session.state == TcpState.SYN_SENT) return
        val windowLimit = minOf(session.peerWindow, MAX_IN_FLIGHT_BYTES)
        var emitted = 0
        while (session.sendQueue.isNotEmpty() && session.unackedBytes < windowLimit && emitted < MAX_BURST_SEGS) {
            val payload = session.sendQueue.removeFirst()
            emitted++
            val isEndOfBurst = session.sendQueue.isEmpty() ||
                emitted >= MAX_BURST_SEGS ||
                (session.unackedBytes + payload.size) >= windowLimit
            val flags = if (isEndOfBurst) PacketCodec.TCP_PSH or PacketCodec.TCP_ACK else PacketCodec.TCP_ACK
            val seg = SentSeg(seq = session.serverSeq, flags = flags, data = payload)
            session.serverSeq = PacketCodec.wrapUInt32(session.serverSeq + payload.size)
            session.unacked.addLast(seg)
            session.unackedBytes += payload.size
            sendSeg(session, seg)
        }
        if (session.serverFinQueued && session.sendQueue.isEmpty()) {
            val hasFin = session.unacked.any { (it.flags and PacketCodec.TCP_FIN) != 0 }
            if (!hasFin) {
                val finSeg = SentSeg(
                    seq = session.serverSeq,
                    flags = PacketCodec.TCP_FIN or PacketCodec.TCP_ACK,
                    data = ByteArray(0)
                )
                session.serverSeq = PacketCodec.wrapUInt32(session.serverSeq + 1L)
                session.unacked.addLast(finSeg)
                sendSeg(session, finSeg)
            }
        }
    }

    private fun tickSessionTimers(session: TcpSession, now: Long) {
        var shouldClose = false
        var wakeDown = false
        synchronized(session.lock) {
            if (session.state == TcpState.CLOSED) return
            if (now - session.lastActivityMs > SESSION_IDLE_TIMEOUT_MS) {
                shouldClose = true
            } else {
                if (session.unackedRxPkts > 0) {
                    session.unackedRxPkts = 0
                    sendAckLocked(session)
                }
                if (session.sendQueue.isNotEmpty() && session.unackedBytes < minOf(session.peerWindow, MAX_IN_FLIGHT_BYTES)) {
                    drainDownstreamLocked(session)
                    if (session.sendQueue.size < SEND_QUEUE_WAKE_SEGS) wakeDown = true
                }
                val head = session.unacked.peekFirst()
                if (head != null) {
                    val rto = minOf(BASE_RTO_MS shl minOf(head.retries, 5), MAX_RTO_MS)
                    if (now - head.sentAtMs >= rto) {
                        if (head.retries >= MAX_RETRANSMITS) {
                            shouldClose = true
                        } else {
                            head.retries++
                            head.sentAtMs = now
                            sendSeg(session, head)
                        }
                    }
                } else if (session.sendQueue.isNotEmpty() && session.peerWindow == 0 && (now - session.lastActivityMs) >= 250L) {
                    session.lastActivityMs = now
                    sendAckLocked(session)
                }
            }
        }
        if (wakeDown) {
            synchronized(session.windowMonitor) { session.windowMonitor.notifyAll() }
        }
        if (shouldClose) closeSession(session, sendRst = false)
    }

    private fun computeAdvertisedWindow(session: TcpSession, isSynAck: Boolean): Int {
        if (isSynAck) return 65535
        val avail = (UPSTREAM_WINDOW_TARGET - session.upstreamQueuedBytes.get()).coerceAtLeast(0)
        session.lastAdvertisedWin.set(avail)
        return (avail ushr session.localWindowScale).coerceIn(0, 65535)
    }

    private fun maybeSendWindowUpdate(session: TcpSession) {
        synchronized(session.lock) {
            if (session.state != TcpState.ESTABLISHED || session.clientFinReceived) return
            val prev = session.lastAdvertisedWin.get()
            val avail = (UPSTREAM_WINDOW_TARGET - session.upstreamQueuedBytes.get()).coerceAtLeast(0)
            if ((prev < TCP_MSS * 8 && avail >= TCP_MSS * 16) || (avail - prev) >= 32 * 1024) {
                sendAckLocked(session)
            }
        }
    }

    private fun sendSeg(session: TcpSession, seg: SentSeg) {
        val isSynAck = (seg.flags and PacketCodec.TCP_SYN) != 0
        val win = computeAdvertisedWindow(session, isSynAck)
        enqueueTunWrite(
            PacketCodec.buildTcpPacket(
                srcIp = session.key.remoteIp,
                dstIp = session.key.clientIp,
                srcPort = session.key.remotePort,
                dstPort = session.key.clientPort,
                seqNum = seg.seq,
                ackNum = session.clientNextSeq,
                flags = seg.flags,
                window = win,
                payload = seg.data,
                mssOption = seg.mssOption,
                windowScaleOption = seg.wscaleOption
            )
        )
    }

    private fun sendAck(session: TcpSession) {
        synchronized(session.lock) { sendAckLocked(session) }
    }

    private fun sendAckLocked(session: TcpSession) {
        if (session.state == TcpState.CLOSED) return
        val win = computeAdvertisedWindow(session, isSynAck = false)
        enqueueTunWrite(
            PacketCodec.buildTcpPacket(
                srcIp = session.key.remoteIp,
                dstIp = session.key.clientIp,
                srcPort = session.key.remotePort,
                dstPort = session.key.clientPort,
                seqNum = session.serverSeq,
                ackNum = session.clientNextSeq,
                flags = PacketCodec.TCP_ACK,
                window = win
            )
        )
    }

    private fun closeSession(session: TcpSession, sendRst: Boolean) {
        var shouldSendRst = false
        var rstSeq = 0L
        var rstAck = 0L
        synchronized(session.lock) {
            if (session.state == TcpState.CLOSED) return
            session.state = TcpState.CLOSED
            if (sendRst && running.get()) {
                shouldSendRst = true
                rstSeq = session.serverSeq
                rstAck = session.clientNextSeq
            }
            session.sendQueue.clear()
            session.unacked.clear()
            session.unackedBytes = 0
            session.oooBuffer.clear()
        }
        sessions.remove(session.key, session)
        session.upstreamClosed.set(true)
        session.upstreamQueue.offer(ByteArray(0))
        synchronized(session.windowMonitor) { session.windowMonitor.notifyAll() }
        runCatching { session.tunnelChannel?.close() }
        session.tunnelChannel = null
        session.connectFuture?.cancel(true)
        session.readerFuture?.cancel(true)
        session.writerFuture?.cancel(true)

        if (shouldSendRst) {
            enqueueTunWrite(
                PacketCodec.buildTcpPacket(
                    srcIp = session.key.remoteIp,
                    dstIp = session.key.clientIp,
                    srcPort = session.key.remotePort,
                    dstPort = session.key.clientPort,
                    seqNum = rstSeq,
                    ackNum = rstAck,
                    flags = PacketCodec.TCP_RST or PacketCodec.TCP_ACK,
                    window = 0
                )
            )
        }
    }

    private fun enqueueTunWrite(packet: ByteArray) {
        if (!running.get()) return
        tunWriteQueue.offer(packet)
    }
}
