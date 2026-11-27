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
import java.security.SecureRandom
import java.util.ArrayDeque
import java.util.TreeMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * High-speed SOCKS5-style TUN-to-AMIR TCP bridge:
 * - 0ms Fake-IP DNS (198.18.0.0/15): apps get instant A replies and connect straight through
 *   the Worker by domain name (atyp=2), identical to Telegram SOCKS5 (atyp=3) with zero DNS RTT!
 * - Unbounded cached thread pool for blocking socket I/O (eliminates Dispatchers.IO 64-thread deadlock)
 * - Dedicated 25ms TCP retransmit timer with NewReno Fast Recovery & 40ms local TUN RTO
 * - Zero-window safe downstream + delayed-ACK coalesced upload + MTU 1500 / MSS 1460 / 256 KB MAX_CHUNK
 */
class TunBridge(
    private val tunFd: ParcelFileDescriptor,
    private val profile: VpnProfile,
    private val dialer: DirectAmirDialer,
    @Suppress("UNUSED_PARAMETER") private val scope: CoroutineScope
) {
    companion object {
        const val TUN_MTU = 1500
        private const val TCP_MSS = 1460
        private const val LOCAL_WSCALE = 7
        private const val UPSTREAM_WINDOW_TARGET = 2 * 1024 * 1024 // 2 MB active uplink TCP window
        private const val MAX_IN_FLIGHT_BYTES = 2 * 1024 * 1024 // 2 MB active downlink TCP window
        private const val UPSTREAM_COALESCE_BYTES = AmirProtocol.MAX_CHUNK // 256 KB coalesced upload frames
        private const val SEND_QUEUE_PAUSE_SEGS = 512
        private const val SEND_QUEUE_RESUME_SEGS = 256
        private const val SEND_QUEUE_WAKE_SEGS = 384
        private const val MAX_PACKET_SIZE = 32_768
        private const val SESSION_IDLE_TIMEOUT_MS = 120_000L
        private const val DNS_POOL_MAX = 4
        private const val DNS_POOL_IDLE_MS = 25_000L
        private const val BASE_RTO_MS = 40L // Local /dev/tun RTT is <1ms
        private const val MAX_RTO_MS = 1_500L
        private const val MAX_RETRANSMITS = 10
        private const val MAX_OOO_SEGMENTS = 256

        // RFC 2544 Fake-IP pool: 198.18.0.10 .. 198.19.254.254 (~130,000 domains)
        private const val FAKE_IP_BASE = (198 shl 24) or (18 shl 16) or 10
        private const val FAKE_IP_SPAN = 130_000
        private const val FAKE_IP_MASK = 0xFFFE0000.toInt()
        private const val FAKE_IP_NET = (198 shl 24) or (18 shl 16)
    }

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

    private data class PooledDnsTunnel(val session: DirectAmirSession, val lastUsedMs: Long)

    private inner class TcpSession(
        val key: FlowKey,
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
        @Volatile var inFastRecovery: Boolean = false
        @Volatile var recoverySeq: Long = serverSeq
        @Volatile var unackedRxPkts: Int = 0
        @Volatile var amirSession: DirectAmirSession? = null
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
    private val domainToFakeIp = ConcurrentHashMap<String, Int>()
    private val fakeIpToDomain = ConcurrentHashMap<Int, String>()
    private val nextFakeIpOffset = AtomicInteger(0)
    private val dnsTunnelPool = ConcurrentLinkedDeque<PooledDnsTunnel>()
    private val lastWarnLogMs = AtomicLong(0L)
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
            "SOCKS5-mode TUN active (0ms Fake-IP DNS, MTU $TUN_MTU, MSS $TCP_MSS, Chunk ${AmirProtocol.MAX_CHUNK / 1024}KB)"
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

        // Dedicated non-starvable 25ms TCP timer thread
        timerThread = Thread({
            var tick = 0
            while (running.get()) {
                try {
                    Thread.sleep(25L)
                } catch (_: InterruptedException) {
                    if (!running.get()) break
                }
                tick++
                val now = System.currentTimeMillis()
                for (s in sessions.values) {
                    tickSessionTimers(s, now)
                }
                if (tick % 400 == 0) {
                    pruneIdleDnsTunnels(now)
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
            s.amirSession?.close()
            s.connectFuture?.cancel(true)
            s.readerFuture?.cancel(true)
            s.writerFuture?.cancel(true)
        }
        sessions.clear()
        while (true) {
            val d = dnsTunnelPool.pollFirst() ?: break
            d.session.close()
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
                    handleDnsFast(udp, query)
                } else {
                    // Instant ICMP Port Unreachable forces QUIC/HTTP3 (UDP:443) onto fast TCP immediately
                    enqueueTunWrite(PacketCodec.buildIcmpPortUnreachable(buf, ip))
                }
            }
        }
    }

    /**
     * 0ms Fake-IP DNS responder:
     * - A (1): assigns 198.18.x.x instantaneously -> TCP SYN dials Worker by domain (like SOCKS5!)
     * - AAAA (28), HTTPS (65), SVCB (64): instant empty NOERROR (zero IPv6/QUIC DNS delay)
     * - Other record types (TXT/MX/SRV/PTR): resolved over reusable TCP DNS tunnel
     */
    private fun handleDnsFast(udp: PacketCodec.UdpPacket, query: ByteArray) {
        val q = PacketCodec.parseDnsQuestion(query)
        if (q != null) {
            when (q.qType) {
                1 -> { // A record -> 0ms Fake-IP!
                    val domain = q.qName.trim().trimEnd('.').lowercase()
                    if (domain.isNotEmpty()) {
                        val fakeIp = allocateFakeIp(domain)
                        val reply = PacketCodec.buildDnsFakeIpResponse(
                            query = query,
                            questionEndOffset = q.questionEndOffset,
                            ipv4 = fakeIp,
                            ttlSeconds = 1
                        )
                        sendDnsReply(udp, reply)
                        return
                    }
                }
                28, 64, 65 -> { // AAAA / SVCB / HTTPS -> instant empty NOERROR
                    sendDnsReply(udp, PacketCodec.buildEmptyDnsNoErrorResponse(query, q.questionEndOffset))
                    return
                }
            }
        }
        // Rare non-A DNS record (TXT/SRV/MX/PTR) -> resolve asynchronously via TCP tunnel
        ioExecutor?.execute {
            val response = resolveDnsOverTcpTunnel(query)
            if (response != null) {
                sendDnsReply(udp, response)
            } else {
                logWarnRateLimited("DNS", "Lookup failed for ${q?.qName ?: "unknown"}")
            }
        }
    }

    private fun allocateFakeIp(domain: String): Int {
        domainToFakeIp[domain]?.let { return it }
        synchronized(domainToFakeIp) {
            domainToFakeIp[domain]?.let { return it }
            val offset = (nextFakeIpOffset.getAndIncrement() and 0x7FFFFFFF) % FAKE_IP_SPAN
            val ip = FAKE_IP_BASE + offset
            fakeIpToDomain[ip]?.let { oldDomain -> domainToFakeIp.remove(oldDomain, ip) }
            domainToFakeIp[domain] = ip
            fakeIpToDomain[ip] = domain
            return ip
        }
    }

    private fun isFakeIp(ip: Int): Boolean = (ip and FAKE_IP_MASK) == FAKE_IP_NET

    private fun resolveDnsOverTcpTunnel(query: ByteArray): ByteArray? {
        val framed = ByteArray(2 + query.size)
        framed[0] = ((query.size ushr 8) and 0xFF).toByte()
        framed[1] = (query.size and 0xFF).toByte()
        System.arraycopy(query, 0, framed, 2, query.size)

        val pooled = pollReusableDnsTunnel()
        if (pooled != null) {
            val res = exchangeTcpDns(pooled, framed)
            if (res != null) {
                returnReusableDnsTunnel(pooled)
                return res
            }
            pooled.close()
        }

        // Cloudflare Workers allows dialing 8.8.8.8:53 reliably (1.1.1.1 is blocked as self-IP by CF Workers)
        val session = runCatching {
            dialer.openTunnel(profile, "8.8.8.8", 53, countAsActiveTunnel = false)
        }.getOrNull() ?: return null
        val res = exchangeTcpDns(session, framed)
        if (res != null) {
            returnReusableDnsTunnel(session)
            return res
        }
        session.close()
        return null
    }

    private fun exchangeTcpDns(session: DirectAmirSession, framed: ByteArray): ByteArray? {
        return try {
            if (!session.sendPlaintext(framed)) return null
            val acc = ByteArrayOutputStream(512)
            var expectedLen = -1
            while (running.get()) {
                val chunk = session.readPlaintext() ?: break
                if (chunk.isEmpty()) continue
                acc.write(chunk)
                val bytes = acc.toByteArray()
                if (expectedLen < 0 && bytes.size >= 2) {
                    expectedLen = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                }
                if (expectedLen > 0 && bytes.size >= expectedLen + 2) {
                    return bytes.copyOfRange(2, 2 + expectedLen)
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun pollReusableDnsTunnel(): DirectAmirSession? {
        val now = System.currentTimeMillis()
        while (true) {
            val item = dnsTunnelPool.pollFirst() ?: return null
            if (!item.session.isOpen || (now - item.lastUsedMs) > DNS_POOL_IDLE_MS) {
                item.session.close()
                continue
            }
            return item.session
        }
    }

    private fun returnReusableDnsTunnel(session: DirectAmirSession) {
        if (!running.get() || !session.isOpen || dnsTunnelPool.size >= DNS_POOL_MAX) {
            session.close()
            return
        }
        dnsTunnelPool.addFirst(PooledDnsTunnel(session, System.currentTimeMillis()))
    }

    private fun pruneIdleDnsTunnels(now: Long) {
        val it = dnsTunnelPool.iterator()
        while (it.hasNext()) {
            val item = it.next()
            if (!item.session.isOpen || (now - item.lastUsedMs) > DNS_POOL_IDLE_MS) {
                it.remove()
                item.session.close()
            }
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

            // Resolve Fake-IP -> exact domain name (same as SOCKS5 atyp=3), or use literal IP (like Telegram DCs)
            val targetHost = if (isFakeIp(key.remoteIp)) {
                fakeIpToDomain[key.remoteIp] ?: run {
                    // Stale Fake-IP from a previous VPN session -> reset immediately so app re-queries DNS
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
            } else {
                PacketCodec.ipToString(key.remoteIp)
            }

            val clientWScale = tcp.windowScaleOption
            val session = TcpSession(
                key = key,
                targetHost = targetHost,
                initialClientSeq = tcp.seqNum,
                initialPeerWindow = tcp.window,
                peerWindowScale = clientWScale ?: 0,
                localWindowScale = if (clientWScale != null) LOCAL_WSCALE else 0
            )
            if (sessions.putIfAbsent(key, session) != null) return

            // 0ms optimistic SYN-ACK so app sends TLS ClientHello/MTProto while AMIR dials in parallel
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

        // 1. Peer ACK, Window Update, & NewReno Fast Recovery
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
                    // NewReno partial ACK handling: immediately retransmit next lost segment without waiting for RTO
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
                    // RFC 793 Window Update: resume sending immediately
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

        // 2. Incoming upstream payload from app -> TUN (with RFC 5681 ACK coalescing)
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
                    mustAckNow = true // DupACK immediately triggers fast recovery on sender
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

        // 3. Client FIN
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
            val ws = dialer.openTunnel(profile, session.targetHost, session.key.remotePort)
            synchronized(session.lock) {
                if (session.state == TcpState.CLOSED || !running.get()) {
                    ws.close()
                    return
                }
                session.amirSession = ws
            }

            // Upstream worker: coalesces bursts up to 256 KB, writes straight to BoringSSL socket
            session.writerFuture = pool.submit {
                val batchBuf = ByteArrayOutputStream(minOf(UPSTREAM_COALESCE_BYTES, 65_536))
                try {
                    while (running.get() && session.state != TcpState.CLOSED) {
                        val first = session.upstreamQueue.take()
                        if (first.isEmpty() && session.upstreamClosed.get()) break
                        if (!running.get() || session.state == TcpState.CLOSED) break

                        var taken = first.size
                        val second = session.upstreamQueue.poll()
                        val ok = if (second == null) {
                            ws.sendPlaintext(first, 0, first.size)
                        } else if (second.isEmpty() && session.upstreamClosed.get()) {
                            ws.sendPlaintext(first, 0, first.size)
                        } else {
                            batchBuf.reset()
                            batchBuf.write(first)
                            batchBuf.write(second)
                            taken += second.size
                            var sawClose = false
                            while (batchBuf.size() < UPSTREAM_COALESCE_BYTES) {
                                val next = session.upstreamQueue.poll() ?: break
                                if (next.isEmpty() && session.upstreamClosed.get()) {
                                    sawClose = true
                                    break
                                }
                                batchBuf.write(next)
                                taken += next.size
                            }
                            val merged = batchBuf.toByteArray()
                            val sent = ws.sendPlaintext(merged, 0, merged.size)
                            if (sawClose) {
                                session.upstreamQueuedBytes.addAndGet(-taken)
                                if (!sent) closeSession(session, sendRst = true)
                                break
                            }
                            sent
                        }

                        session.upstreamQueuedBytes.addAndGet(-taken)
                        if (!ok) {
                            closeSession(session, sendRst = true)
                            break
                        }
                        session.lastActivityMs = System.currentTimeMillis()
                        maybeSendWindowUpdate(session)
                    }
                } catch (_: InterruptedException) {
                } catch (_: Exception) {
                    closeSession(session, sendRst = true)
                }
            }

            // Downstream worker: tight blocking read from BoringSSL -> zero-delay TUN emission
            session.readerFuture = pool.submit {
                try {
                    while (running.get() && session.state != TcpState.CLOSED) {
                        val chunk = ws.readPlaintext() ?: break
                        if (chunk.isEmpty()) continue
                        session.lastActivityMs = System.currentTimeMillis()

                        var mustWait = false
                        synchronized(session.lock) {
                            var off = 0
                            while (off < chunk.size) {
                                val sliceLen = minOf(TCP_MSS, chunk.size - off)
                                val slice = if (off == 0 && sliceLen == chunk.size) {
                                    chunk
                                } else {
                                    chunk.copyOfRange(off, off + sliceLen)
                                }
                                session.sendQueue.addLast(slice)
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
                    closeSession(session, sendRst = true)
                }
            }
        } catch (e: Exception) {
            logWarnRateLimited("TCP", "${session.targetHost}:${session.key.remotePort}: ${e.message}")
            closeSession(session, sendRst = true)
        }
    }

    private fun drainDownstreamLocked(session: TcpSession) {
        if (session.state == TcpState.CLOSED || session.state == TcpState.SYN_SENT) return
        val winLimit = session.peerWindow.coerceIn(0, MAX_IN_FLIGHT_BYTES)
        while (session.sendQueue.isNotEmpty() && session.unackedBytes < winLimit) {
            val payload = session.sendQueue.removeFirst()
            val isEnd = session.sendQueue.isEmpty() || (session.unackedBytes + payload.size) >= winLimit
            val flags = if (isEnd) (PacketCodec.TCP_PSH or PacketCodec.TCP_ACK) else PacketCodec.TCP_ACK
            val seg = SentSeg(seq = session.serverSeq, flags = flags, data = payload)
            session.serverSeq = PacketCodec.wrapUInt32(session.serverSeq + payload.size)
            session.unacked.addLast(seg)
            session.unackedBytes += payload.size
            sendSeg(session, seg)
        }
        if (session.serverFinQueued && session.sendQueue.isEmpty()) {
            val hasFin = session.unacked.any { (it.flags and PacketCodec.TCP_FIN) != 0 }
            if (!hasFin) {
                val fin = SentSeg(
                    seq = session.serverSeq,
                    flags = PacketCodec.TCP_FIN or PacketCodec.TCP_ACK,
                    data = ByteArray(0)
                )
                session.serverSeq = PacketCodec.wrapUInt32(session.serverSeq + 1L)
                session.unacked.addLast(fin)
                sendSeg(session, fin)
            }
        }
    }

    private fun tickSessionTimers(session: TcpSession, now: Long) {
        var abort = false
        var flushPendingAck = false
        synchronized(session.lock) {
            if (session.state == TcpState.CLOSED) {
                sessions.remove(session.key, session)
                return
            }
            if ((now - session.lastActivityMs) > SESSION_IDLE_TIMEOUT_MS) {
                abort = true
            } else {
                // Flush any single delayed upload ACK within 25ms
                if (session.unackedRxPkts > 0) {
                    session.unackedRxPkts = 0
                    flushPendingAck = true
                }
                if (session.unacked.isNotEmpty()) {
                    val head = session.unacked.peekFirst()
                    if (head != null) {
                        val rto = (BASE_RTO_MS shl head.retries.coerceAtMost(5)).coerceAtMost(MAX_RTO_MS)
                        if ((now - head.sentAtMs) >= rto) {
                            if (head.retries >= MAX_RETRANSMITS) {
                                abort = true
                            } else {
                                head.retries++
                                head.sentAtMs = now
                                sendSeg(session, head)
                            }
                        }
                    }
                } else if (session.sendQueue.isNotEmpty() && session.peerWindow == 0 && (now - session.lastActivityMs) >= 250L) {
                    // Zero-window probe: nudge Android kernel to send a Window Update
                    session.lastActivityMs = now
                    flushPendingAck = true
                }
            }
        }
        if (flushPendingAck && !abort) sendAck(session)
        if (abort) closeSession(session, sendRst = false)
    }

    private fun computeWindowField(session: TcpSession, isSynAck: Boolean): Int {
        if (isSynAck) return 65535
        val avail = (UPSTREAM_WINDOW_TARGET - session.upstreamQueuedBytes.get().coerceAtLeast(0)).coerceAtLeast(0)
        session.lastAdvertisedWin.set(avail)
        return (avail ushr session.localWindowScale).coerceIn(0, 65535)
    }

    private fun maybeSendWindowUpdate(session: TcpSession) {
        if (session.state != TcpState.ESTABLISHED || session.clientFinReceived) return
        val prev = session.lastAdvertisedWin.get()
        val avail = (UPSTREAM_WINDOW_TARGET - session.upstreamQueuedBytes.get().coerceAtLeast(0)).coerceAtLeast(0)
        if ((prev < TCP_MSS * 16 && avail >= TCP_MSS * 64) || (avail - prev) >= UPSTREAM_WINDOW_TARGET / 8) {
            sendAck(session)
        }
    }

    private fun sendSeg(session: TcpSession, seg: SentSeg) {
        val isSynAck = (seg.flags and PacketCodec.TCP_SYN) != 0
        enqueueTunWrite(
            PacketCodec.buildTcpPacket(
                srcIp = session.key.remoteIp,
                dstIp = session.key.clientIp,
                srcPort = session.key.remotePort,
                dstPort = session.key.clientPort,
                seqNum = seg.seq,
                ackNum = session.clientNextSeq,
                flags = seg.flags,
                window = computeWindowField(session, isSynAck),
                payload = seg.data,
                mssOption = seg.mssOption,
                windowScaleOption = seg.wscaleOption
            )
        )
    }

    private fun sendAck(session: TcpSession) {
        val pkt = synchronized(session.lock) {
            PacketCodec.buildTcpPacket(
                srcIp = session.key.remoteIp,
                dstIp = session.key.clientIp,
                srcPort = session.key.remotePort,
                dstPort = session.key.clientPort,
                seqNum = session.serverSeq,
                ackNum = session.clientNextSeq,
                flags = PacketCodec.TCP_ACK,
                window = computeWindowField(session, isSynAck = false)
            )
        }
        enqueueTunWrite(pkt)
    }

    private fun closeSession(session: TcpSession, sendRst: Boolean) {
        val rst = synchronized(session.lock) {
            if (session.state == TcpState.CLOSED) return
            session.state = TcpState.CLOSED
            session.sendQueue.clear()
            session.unacked.clear()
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
            } else null
        }
        sessions.remove(session.key, session)
        session.upstreamClosed.set(true)
        session.upstreamQueue.offer(ByteArray(0))
        synchronized(session.windowMonitor) { session.windowMonitor.notifyAll() }
        rst?.let { enqueueTunWrite(it) }
        session.amirSession?.close()
        session.connectFuture?.cancel(true)
        session.readerFuture?.cancel(true)
        session.writerFuture?.cancel(true)
    }

    private fun enqueueTunWrite(packet: ByteArray) {
        if (!running.get()) return
        if (tunWriteQueue.offer(packet)) return
        if (Thread.currentThread() !== readerThread) {
            runCatching { tunWriteQueue.offer(packet, 40L, TimeUnit.MILLISECONDS) }
        }
    }

    private fun logWarnRateLimited(tag: String, msg: String) {
        val now = System.currentTimeMillis()
        val prev = lastWarnLogMs.get()
        if ((now - prev) >= 2_500L && lastWarnLogMs.compareAndSet(prev, now)) {
            VpnStateStore.log(LogLevel.WARN, tag, msg)
        }
    }
}
