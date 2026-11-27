package com.example.vpn

import android.os.ParcelFileDescriptor
import android.os.Process
import com.example.data.VpnStateStore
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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Clean, zero-bloat TUN-to-DirectAmirSession TCP & DNS bridge:
 * - Dedicated OS high-priority TUN reader & writer threads
 * - Direct BoringSSL WebSocket per TCP flow with true synchronous kernel backpressure
 * - On-demand reusable TCP DNS tunnels (8.8.8.8:53) with 10-minute cache + query coalescing
 * - Proper RFC 7323 WScale=6 + RFC 793 Window Update handling + instant QUIC UDP:443 -> TCP fallback
 */
class TunBridge(
    private val tunFd: ParcelFileDescriptor,
    private val profile: VpnProfile,
    private val dialer: DirectAmirDialer,
    private val scope: CoroutineScope
) {
    companion object {
        const val TUN_MTU = 4096
        private const val TCP_MSS = 4000
        private const val LOCAL_WSCALE = 6
        private const val UPSTREAM_WINDOW_TARGET = 1024 * 1024 // 1 MB active uplink buffer
        private const val MAX_IN_FLIGHT_BYTES = 1024 * 1024 // 1 MB active downlink window
        private const val UPSTREAM_COALESCE_BYTES = 65_536 // 64 KB coalesced upload frames
        private const val MAX_PACKET_SIZE = 32_768
        private const val SESSION_IDLE_TIMEOUT_MS = 120_000L
        private const val DNS_CACHE_TTL_MS = 600_000L
        private const val DNS_POOL_MAX = 4
        private const val DNS_POOL_IDLE_MS = 25_000L
        private const val BASE_RTO_MS = 150L
        private const val MAX_RTO_MS = 2_500L
        private const val MAX_RETRANSMITS = 8
        private const val MAX_OOO_SEGMENTS = 96

        private val CF_DNS_1 = (1 shl 24) or (1 shl 16) or (1 shl 8) or 1 // 1.1.1.1
        private val CF_DNS_2 = (1 shl 24) or 1 // 1.0.0.1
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

    private data class CachedDns(val response: ByteArray, val expiresAtMs: Long)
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
        @Volatile var amirSession: DirectAmirSession? = null
        @Volatile var readerJob: Job? = null
        @Volatile var writerJob: Job? = null

        val lock = Any()
        val unacked = ArrayDeque<SentSeg>()
        var unackedBytes: Int = 0
        val sendQueue = ArrayDeque<ByteArray>()
        val oooBuffer = TreeMap<Long, ByteArray>()

        val upstreamQueuedBytes = AtomicInteger(0)
        val lastAdvertisedWin = AtomicInteger(UPSTREAM_WINDOW_TARGET)
        val windowWakeup = Channel<Unit>(Channel.CONFLATED)
        val upstreamChannel = Channel<ByteArray>(Channel.UNLIMITED)
    }

    private val random = SecureRandom()
    private val running = AtomicBoolean(false)
    private val tunInput = FileInputStream(tunFd.fileDescriptor)
    private val tunOutput = FileOutputStream(tunFd.fileDescriptor)
    private val tunWriteQueue = ArrayBlockingQueue<ByteArray>(8192)

    private val sessions = ConcurrentHashMap<FlowKey, TcpSession>()
    private val ipToDomain = ConcurrentHashMap<String, String>()
    private val dnsCache = ConcurrentHashMap<String, CachedDns>()
    private val inFlightDns = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()
    private val dnsTunnelPool = ConcurrentLinkedDeque<PooledDnsTunnel>()
    private val lastWarnLogMs = AtomicLong(0L)

    private var readerThread: Thread? = null
    private var writerThread: Thread? = null
    private var timerJob: Job? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        VpnStateStore.log(LogLevel.SUCCESS, "TUN", "Direct BoringSSL TUN engine active (MTU $TUN_MTU)")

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

        timerJob = scope.launch(Dispatchers.IO) {
            var tick = 0
            while (isActive && running.get()) {
                delay(60L)
                tick++
                val now = System.currentTimeMillis()
                for (s in sessions.values) {
                    tickSessionTimers(s, now)
                }
                if (tick % 100 == 0) {
                    pruneIdleDnsTunnels(now)
                }
                if (tick % 500 == 0) {
                    dnsCache.entries.removeIf { it.value.expiresAtMs < now }
                }
            }
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        timerJob?.cancel()
        readerThread?.interrupt()
        writerThread?.interrupt()
        tunWriteQueue.clear()
        for (s in sessions.values) {
            s.upstreamChannel.close()
            s.windowWakeup.close()
            s.amirSession?.close()
            s.readerJob?.cancel()
            s.writerJob?.cancel()
        }
        sessions.clear()
        inFlightDns.clear()
        while (true) {
            val d = dnsTunnelPool.pollFirst() ?: break
            d.session.close()
        }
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
                    scope.launch(Dispatchers.IO) { handleDns(udp, query) }
                } else {
                    enqueueTunWrite(PacketCodec.buildIcmpPortUnreachable(buf, ip))
                }
            }
        }
    }

    private suspend fun handleDns(udp: PacketCodec.UdpPacket, query: ByteArray) {
        val q = PacketCodec.parseDnsQuestion(query)
        if (q != null && q.qType == 28) {
            sendDnsReply(udp, PacketCodec.buildEmptyDnsNoErrorResponse(query, q.questionEndOffset))
            return
        }

        val cacheKey = q?.let { "${it.qName.lowercase()}:${it.qType}" }
        val now = System.currentTimeMillis()
        if (cacheKey != null) {
            val cached = dnsCache[cacheKey]
            if (cached != null && cached.expiresAtMs > now) {
                sendDnsReply(udp, PacketCodec.patchDnsTransactionId(cached.response, q.transactionId))
                return
            }
        }

        val response: ByteArray? = if (cacheKey != null) {
            val existing = inFlightDns[cacheKey]
            if (existing != null) {
                existing.await()?.let { PacketCodec.patchDnsTransactionId(it, q.transactionId) }
            } else {
                val deferred = CompletableDeferred<ByteArray?>()
                val raced = inFlightDns.putIfAbsent(cacheKey, deferred)
                if (raced != null) {
                    raced.await()?.let { PacketCodec.patchDnsTransactionId(it, q.transactionId) }
                } else {
                    try {
                        val res = resolveDnsOverTcpTunnel(query)
                        if (res != null) {
                            for ((ipStr, domain) in PacketCodec.extractDnsARecords(res)) {
                                ipToDomain[ipStr] = domain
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
            resolveDnsOverTcpTunnel(query)
        }

        if (response != null) {
            sendDnsReply(udp, response)
        } else {
            logWarnRateLimited("DNS", "Lookup failed for ${q?.qName ?: "unknown"}")
        }
    }

    private fun resolveDnsOverTcpTunnel(query: ByteArray): ByteArray? {
        val cfgDns = profile.dnsServer.trim()
        val dnsHost = if (cfgDns.isEmpty() || cfgDns == "1.1.1.1" || cfgDns == "1.0.0.1") "8.8.8.8" else cfgDns
        val framed = ByteArray(2 + query.size)
        framed[0] = ((query.size ushr 8) and 0xFF).toByte()
        framed[1] = (query.size and 0xFF).toByte()
        System.arraycopy(query, 0, framed, 2, query.size)

        // Try reusing a warm on-demand DNS TCP tunnel first (1 RTT!), then open fresh once if stale
        for (attempt in 0..1) {
            val pooled = if (attempt == 0) pollReusableDnsTunnel() else null
            val session = pooled ?: runCatching {
                dialer.openTunnel(profile, dnsHost, 53, countAsActiveTunnel = false)
            }.getOrNull() ?: return null

            try {
                if (!session.sendPlaintext(framed)) {
                    session.close()
                    continue
                }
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
                        returnReusableDnsTunnel(session)
                        return bytes.copyOfRange(2, 2 + expectedLen)
                    }
                }
                session.close()
            } catch (_: Exception) {
                session.close()
            }
        }
        return null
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

        if (isRst) {
            sessions[key]?.let { closeSession(it, sendRst = false) }
            return
        }

        if (isSyn && !isAck) {
            if ((key.remoteIp == CF_DNS_1 || key.remoteIp == CF_DNS_2) &&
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

            val existing = sessions[key]
            if (existing != null) {
                synchronized(existing.lock) {
                    if (existing.state == TcpState.SYN_SENT) {
                        existing.unacked.peekFirst()?.let { sendSeg(existing, it) }
                    }
                }
                return
            }

            val remoteIpStr = PacketCodec.ipToString(key.remoteIp)
            val targetHost = ipToDomain[remoteIpStr] ?: remoteIpStr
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

            // Optimistic 0ms SYN-ACK so app sends TLS ClientHello while Worker WebSocket dials in parallel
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

            scope.launch(Dispatchers.IO) { connectSession(session) }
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

        // 1. Peer ACK & Window Update handling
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
                    drainDownstreamLocked(session)
                    if (session.sendQueue.size < 96) wakeDown = true
                    if (session.serverFinQueued && session.unacked.isEmpty() && session.clientFinReceived) {
                        closeNow = true
                    }
                } else if (adv == 0L && scaledWin > prevWin) {
                    // RFC 793 Window Update: resume sending immediately, never treat as DupACK
                    session.dupAckCount = 0
                    drainDownstreamLocked(session)
                    if (session.sendQueue.size < 96) wakeDown = true
                } else if (adv == 0L && scaledWin == prevWin && tcp.payloadLength == 0 && !isFin && session.unacked.isNotEmpty()) {
                    session.dupAckCount++
                    if (session.dupAckCount == 3) {
                        session.unacked.peekFirst()?.let { head ->
                            head.sentAtMs = System.currentTimeMillis()
                            sendSeg(session, head)
                        }
                    }
                }
            }
            if (wakeDown) session.windowWakeup.trySend(Unit)
            if (closeNow) {
                closeSession(session, sendRst = false)
                return
            }
        }

        // 2. Incoming upstream payload from app -> TUN
        if (tcp.payloadLength > 0 && !session.clientFinReceived) {
            val ordered = mutableListOf<ByteArray>()
            synchronized(session.lock) {
                val diff = PacketCodec.seqDiff(tcp.seqNum, session.clientNextSeq)
                if (diff == 0L) {
                    ordered.add(rawBuf.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength))
                    session.clientNextSeq = PacketCodec.wrapUInt32(session.clientNextSeq + tcp.payloadLength)
                    flushOooLocked(session, ordered)
                } else if (diff < 0L && (diff + tcp.payloadLength) > 0L) {
                    val skip = (-diff).toInt()
                    val fresh = tcp.payloadLength - skip
                    ordered.add(rawBuf.copyOfRange(tcp.payloadOffset + skip, tcp.payloadOffset + tcp.payloadLength))
                    session.clientNextSeq = PacketCodec.wrapUInt32(session.clientNextSeq + fresh)
                    flushOooLocked(session, ordered)
                } else if (diff > 0L && session.oooBuffer.size < MAX_OOO_SEGMENTS) {
                    session.oooBuffer[tcp.seqNum] =
                        rawBuf.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength)
                }
            }

            for (chunk in ordered) {
                session.upstreamQueuedBytes.addAndGet(chunk.size)
                session.upstreamChannel.trySend(chunk)
            }
            sendAck(session)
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
                if (session.serverFinQueued && session.unacked.isEmpty()) closeNow = true
            }
            sendAck(session)
            session.upstreamChannel.close()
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
        try {
            val ws = dialer.openTunnel(profile, session.targetHost, session.key.remotePort)
            synchronized(session.lock) {
                if (session.state == TcpState.CLOSED || !running.get()) {
                    ws.close()
                    return
                }
                session.amirSession = ws
            }

            // Upstream coroutine: coalesces bursts up to 64 KB, writes directly into BoringSSL socket.
            // Because ws.sendPlaintext() is synchronous against kernel TCP, upstreamQueuedBytes
            // accurately reflects in-flight upload pressure with ZERO async queue lag!
            session.writerJob = scope.launch(Dispatchers.IO) {
                val batchBuf = ByteArrayOutputStream(UPSTREAM_COALESCE_BYTES)
                try {
                    for (first in session.upstreamChannel) {
                        if (!running.get() || session.state == TcpState.CLOSED) break
                        var taken = first.size
                        val second = session.upstreamChannel.tryReceive().getOrNull()
                        val ok = if (second == null) {
                            ws.sendPlaintext(first, 0, first.size)
                        } else {
                            batchBuf.reset()
                            batchBuf.write(first)
                            batchBuf.write(second)
                            taken += second.size
                            while (batchBuf.size() < UPSTREAM_COALESCE_BYTES) {
                                val next = session.upstreamChannel.tryReceive().getOrNull() ?: break
                                batchBuf.write(next)
                                taken += next.size
                            }
                            val merged = batchBuf.toByteArray()
                            ws.sendPlaintext(merged, 0, merged.size)
                        }

                        session.upstreamQueuedBytes.addAndGet(-taken)
                        if (!ok) {
                            closeSession(session, sendRst = true)
                            break
                        }
                        session.lastActivityMs = System.currentTimeMillis()
                        maybeSendWindowUpdate(session)
                    }
                } catch (_: Exception) {
                    closeSession(session, sendRst = true)
                }
            }

            // Downstream coroutine: tight blocking read from BoringSSL -> batched TUN emission
            session.readerJob = scope.launch(Dispatchers.IO) {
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
                            mustWait = session.sendQueue.size >= 128
                        }
                        if (mustWait) {
                            while (running.get() && session.state != TcpState.CLOSED) {
                                val qSize = synchronized(session.lock) { session.sendQueue.size }
                                if (qSize < 64) break
                                val woke = withTimeoutOrNull(250L) {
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
                            drainDownstreamLocked(session)
                        }
                    }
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
        val winLimit = session.peerWindow.coerceIn(TCP_MSS, MAX_IN_FLIGHT_BYTES)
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
        synchronized(session.lock) {
            if (session.state == TcpState.CLOSED) {
                sessions.remove(session.key, session)
                return
            }
            if ((now - session.lastActivityMs) > SESSION_IDLE_TIMEOUT_MS) {
                abort = true
            } else if (session.unacked.isNotEmpty()) {
                val head = session.unacked.peekFirst()
                if (head != null) {
                    val rto = (BASE_RTO_MS shl head.retries.coerceAtMost(4)).coerceAtMost(MAX_RTO_MS)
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
            }
        }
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
        if ((prev < TCP_MSS * 4 && avail >= TCP_MSS * 16) || (avail - prev) >= UPSTREAM_WINDOW_TARGET / 4) {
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
        session.windowWakeup.close()
        session.upstreamChannel.close()
        rst?.let { enqueueTunWrite(it) }
        session.amirSession?.close()
        session.readerJob?.cancel()
        session.writerJob?.cancel()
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
