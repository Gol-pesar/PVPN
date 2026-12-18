package com.example.vpn

import com.example.data.VpnStateStore
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * RFTPv1 — Multiplexed Binary Framing Protocol over Binary WebSocket (wss://):
 *
 * Exact 10-byte wire header:
 *   [0]    version    (u8 = 0x01)
 *   [1]    type       (u8: OPEN=1, ACK=2, DATA=3, FIN=4, RST=5, PING=6, PONG=7)
 *   [2]    flags      (u8: FLAG_PADDED=0x01)
 *   [3..6] streamId   (u32 BE; 0 = carrier PING/PONG, odd 1,3,5... = client streams)
 *   [7..8] payloadLen (u16 BE)
 *   [9]    padLen     (u8; trailing random padding bytes when FLAG_PADDED is set)
 *
 * Per-stream cryptography:
 *   - Fresh 16-byte random nonce per stream.
 *   - Stream key = SHA-256(nonce) (32 bytes).
 *   - Independent txOffset and rxOffset XOR keystreams prevent any cross-stream byte drift
 *     while multiple streams multiplex concurrently over a single warm WebSocket carrier.
 *   - OPEN carries HMAC-SHA256(secret, nonce)[0..15] so the Worker rejects unauthorized callers.
 */
object RftpProtocol {
    const val VERSION: Int = 0x01
    const val HEADER_SIZE: Int = 10

    const val TYPE_OPEN: Int = 1
    const val TYPE_ACK: Int = 2
    const val TYPE_DATA: Int = 3
    const val TYPE_FIN: Int = 4
    const val TYPE_RST: Int = 5
    const val TYPE_PING: Int = 6
    const val TYPE_PONG: Int = 7

    const val FLAG_PADDED: Int = 0x01

    const val NONCE_SIZE: Int = 16
    const val AUTH_TAG_SIZE: Int = 16
    const val ACK_OK: Int = 0x00

    // Balanced chunk ceiling so large uploads never cause head-of-line starvation on sibling streams.
    const val MAX_DATA_CHUNK: Int = 32_768
    const val MAX_FRAME_PAYLOAD: Int = 65_535
    const val RFTP_SUBPROTOCOL: String = "rftp-v1"

    private val secureRng = SecureRandom()

    data class Frame(
        val version: Int,
        val type: Int,
        val flags: Int,
        val streamId: Int,
        val payload: ByteArray,
        val padLen: Int
    ) {
        val isPadded: Boolean get() = (flags and FLAG_PADDED) != 0
    }

    data class OpenPayload(
        val nonce: ByteArray,
        val authTag: ByteArray,
        val targetHost: String,
        val targetPort: Int,
        val proxyIp: String
    )

    class StreamXorCipher(val key: ByteArray) {
        init {
            require(key.size == 32) { "RFTPv1 stream key must be 32 bytes (SHA-256)" }
        }

        private var txOffset: Long = 0L
        private var rxOffset: Long = 0L

        val currentTxOffset: Long get() = txOffset
        val currentRxOffset: Long get() = rxOffset

        @Synchronized
        fun xorTxCopy(src: ByteArray, offset: Int = 0, length: Int = src.size - offset): ByteArray {
            val out = ByteArray(length)
            var pos = txOffset
            val k = key
            for (i in 0 until length) {
                out[i] = (src[offset + i].toInt() xor k[(pos and 31L).toInt()].toInt()).toByte()
                pos++
            }
            txOffset = pos
            return out
        }

        @Synchronized
        fun xorRxInPlace(buf: ByteArray, offset: Int = 0, length: Int = buf.size - offset) {
            var pos = rxOffset
            val k = key
            for (i in 0 until length) {
                buf[offset + i] = (buf[offset + i].toInt() xor k[(pos and 31L).toInt()].toInt()).toByte()
                pos++
            }
            rxOffset = pos
        }
    }

    fun generateNonce(): ByteArray {
        val n = ByteArray(NONCE_SIZE)
        secureRng.nextBytes(n)
        return n
    }

    fun deriveStreamKey(nonce: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(nonce)
    }

    fun computeOpenAuthTag(secret: String, nonce: ByteArray): ByteArray {
        val full = AmirProtocol.hmacSha256(secret.trim().toByteArray(Charsets.UTF_8), nonce)
        return full.copyOfRange(0, AUTH_TAG_SIZE)
    }

    fun encodeOpenPayload(
        nonce: ByteArray,
        authTag: ByteArray,
        targetHost: String,
        targetPort: Int,
        proxyIp: String = ""
    ): ByteArray {
        require(nonce.size == NONCE_SIZE) { "Nonce must be $NONCE_SIZE bytes" }
        require(authTag.size == AUTH_TAG_SIZE) { "Auth tag must be $AUTH_TAG_SIZE bytes" }
        val hostBytes = targetHost.trim().toByteArray(Charsets.UTF_8)
        require(hostBytes.size in 1..255) { "Invalid RFTPv1 target host length: ${hostBytes.size}" }
        val proxyBytes = proxyIp.trim().toByteArray(Charsets.UTF_8)
        require(proxyBytes.size <= 255) { "Invalid RFTPv1 proxy IP length: ${proxyBytes.size}" }

        val out = ByteArray(NONCE_SIZE + AUTH_TAG_SIZE + 2 + 1 + hostBytes.size + 1 + proxyBytes.size)
        var p = 0
        System.arraycopy(nonce, 0, out, p, NONCE_SIZE)
        p += NONCE_SIZE
        System.arraycopy(authTag, 0, out, p, AUTH_TAG_SIZE)
        p += AUTH_TAG_SIZE
        out[p++] = ((targetPort ushr 8) and 0xFF).toByte()
        out[p++] = (targetPort and 0xFF).toByte()
        out[p++] = (hostBytes.size and 0xFF).toByte()
        System.arraycopy(hostBytes, 0, out, p, hostBytes.size)
        p += hostBytes.size
        out[p++] = (proxyBytes.size and 0xFF).toByte()
        if (proxyBytes.isNotEmpty()) {
            System.arraycopy(proxyBytes, 0, out, p, proxyBytes.size)
        }
        return out
    }

    fun decodeOpenPayload(payload: ByteArray): OpenPayload? {
        if (payload.size < NONCE_SIZE + AUTH_TAG_SIZE + 4) return null
        var p = 0
        val nonce = payload.copyOfRange(p, p + NONCE_SIZE)
        p += NONCE_SIZE
        val authTag = payload.copyOfRange(p, p + AUTH_TAG_SIZE)
        p += AUTH_TAG_SIZE
        val port = ((payload[p].toInt() and 0xFF) shl 8) or (payload[p + 1].toInt() and 0xFF)
        p += 2
        val hostLen = payload[p++].toInt() and 0xFF
        if (hostLen <= 0 || p + hostLen + 1 > payload.size) return null
        val host = String(payload, p, hostLen, Charsets.UTF_8)
        p += hostLen
        val proxyLen = payload[p++].toInt() and 0xFF
        if (p + proxyLen > payload.size) return null
        val proxyIp = if (proxyLen > 0) String(payload, p, proxyLen, Charsets.UTF_8) else ""
        return OpenPayload(
            nonce = nonce,
            authTag = authTag,
            targetHost = host,
            targetPort = port,
            proxyIp = proxyIp
        )
    }

    fun encodeFrame(
        type: Int,
        flags: Int,
        streamId: Int,
        payload: ByteArray = ByteArray(0),
        padLen: Int = 0
    ): ByteArray {
        val safePayloadLen = payload.size
        require(safePayloadLen <= MAX_FRAME_PAYLOAD) { "RFTPv1 payload exceeds $MAX_FRAME_PAYLOAD bytes" }
        val effectivePadLen = padLen.coerceIn(0, 255)
        val effectiveFlags = if (effectivePadLen > 0) (flags or FLAG_PADDED) else (flags and FLAG_PADDED.inv())

        val raw = ByteArray(HEADER_SIZE + safePayloadLen + effectivePadLen)
        raw[0] = (VERSION and 0xFF).toByte()
        raw[1] = (type and 0xFF).toByte()
        raw[2] = (effectiveFlags and 0xFF).toByte()
        raw[3] = ((streamId ushr 24) and 0xFF).toByte()
        raw[4] = ((streamId ushr 16) and 0xFF).toByte()
        raw[5] = ((streamId ushr 8) and 0xFF).toByte()
        raw[6] = (streamId and 0xFF).toByte()
        raw[7] = ((safePayloadLen ushr 8) and 0xFF).toByte()
        raw[8] = (safePayloadLen and 0xFF).toByte()
        raw[9] = (effectivePadLen and 0xFF).toByte()

        if (safePayloadLen > 0) {
            System.arraycopy(payload, 0, raw, HEADER_SIZE, safePayloadLen)
        }
        if (effectivePadLen > 0) {
            val rng = ThreadLocalRandom.current()
            var i = HEADER_SIZE + safePayloadLen
            val end = raw.size
            while (i < end) {
                raw[i++] = rng.nextInt().toByte()
            }
        }
        return raw
    }

    fun decodeFrame(raw: ByteArray): Frame? {
        if (raw.size < HEADER_SIZE) return null
        val version = raw[0].toInt() and 0xFF
        if (version != VERSION) return null
        val type = raw[1].toInt() and 0xFF
        val flags = raw[2].toInt() and 0xFF
        val streamId = ((raw[3].toInt() and 0xFF) shl 24) or
            ((raw[4].toInt() and 0xFF) shl 16) or
            ((raw[5].toInt() and 0xFF) shl 8) or
            (raw[6].toInt() and 0xFF)
        val payloadLen = ((raw[7].toInt() and 0xFF) shl 8) or (raw[8].toInt() and 0xFF)
        val padLen = if ((flags and FLAG_PADDED) != 0) (raw[9].toInt() and 0xFF) else 0

        if (HEADER_SIZE + payloadLen + padLen > raw.size) return null
        val payload = if (payloadLen > 0) {
            raw.copyOfRange(HEADER_SIZE, HEADER_SIZE + payloadLen)
        } else {
            ByteArray(0)
        }
        return Frame(
            version = version,
            type = type,
            flags = flags,
            streamId = streamId,
            payload = payload,
            padLen = padLen
        )
    }

    internal fun pickAdaptivePadLen(type: Int, payloadLen: Int, paddingEnabled: Boolean): Int {
        if (!paddingEnabled) return 0
        val rng = ThreadLocalRandom.current()
        return when (type) {
            TYPE_OPEN -> rng.nextInt(24, 96)
            TYPE_PING, TYPE_PONG -> rng.nextInt(16, 64)
            TYPE_DATA -> when {
                payloadLen < 256 -> rng.nextInt(16, 80)
                payloadLen <= 1_400 -> rng.nextInt(8, 40)
                else -> 0
            }
            else -> 0
        }
    }
}

/**
 * Live multiplexed RFTPv1 carrier over a single RFC 6455 binary WebSocket (`wss://`).
 * Multiple concurrent [RftpMuxStream]s share this carrier with independent stream keys,
 * independent TX/RX XOR offsets, per-stream FIN/RST isolation, and carrier-level PING/PONG.
 */
class RftpMuxCarrier(
    private val socket: Socket,
    private val input: BufferedInputStream,
    private val rawOutput: OutputStream,
    val viaCleanIp: Boolean,
    val routeLabel: String,
    val dialIp: String? = null,
    private val enablePadding: Boolean = true,
    private val onCarrierDead: ((RftpMuxCarrier) -> Unit)? = null
) {
    companion object {
        private const val HEARTBEAT_INTERVAL_MS = 20_000L
        private const val IDLE_DEATH_TIMEOUT_MS = 60_000L
        private const val STREAM_QUEUE_CAPACITY = 128
        internal val EOF_SENTINEL = ByteArray(0)
    }

    private val closed = AtomicBoolean(false)
    private val writeLock = Any()
    private val nextStreamId = AtomicInteger(1)
    private val streams = ConcurrentHashMap<Int, RftpMuxStream>()
    private val lastActivityAtMs = AtomicLong(System.currentTimeMillis())
    private val lastPongAtMs = AtomicLong(System.currentTimeMillis())
    private val pendingPingLatch = ConcurrentHashMap<Int, CountDownLatch>()
    private val pingSeq = AtomicInteger(1)
    private var wsTxBuf = ByteArray(16_384)

    val isAlive: Boolean get() = !closed.get() && !socket.isClosed
    val activeStreamCount: Int get() = streams.size
    val lastPongTimestampMs: Long get() = lastPongAtMs.get()

    private val readerThread: Thread = Thread({
        readerLoop()
    }, "palang-rftp-rx").apply {
        isDaemon = true
        start()
    }

    private val heartbeatThread: Thread = Thread({
        heartbeatLoop()
    }, "palang-rftp-ping").apply {
        isDaemon = true
        start()
    }

    fun openStream(
        secret: String,
        targetHost: String,
        targetPort: Int,
        proxyIp: String = "",
        initialPayload: ByteArray = ByteArray(0),
        ackTimeoutMs: Long = 6_000L,
        closeCarrierOnStreamClose: Boolean = false
    ): RftpMuxStream {
        if (!isAlive) throw IOException("RFTPv1 carrier is closed")
        val streamId = nextStreamId.getAndAdd(2) and 0x7FFFFFFF
        val nonce = RftpProtocol.generateNonce()
        val key = RftpProtocol.deriveStreamKey(nonce)
        val authTag = RftpProtocol.computeOpenAuthTag(secret, nonce)
        val cipher = RftpProtocol.StreamXorCipher(key)
        val stream = RftpMuxStream(
            carrier = this,
            streamId = streamId,
            cipher = cipher,
            closeCarrierOnClose = closeCarrierOnStreamClose
        )
        streams[streamId] = stream
        try {
            val openPayload = RftpProtocol.encodeOpenPayload(
                nonce = nonce,
                authTag = authTag,
                targetHost = targetHost,
                targetPort = targetPort,
                proxyIp = proxyIp
            )
            sendRftpFrame(
                type = RftpProtocol.TYPE_OPEN,
                streamId = streamId,
                payload = openPayload
            )
            stream.awaitAck(ackTimeoutMs)
            if (initialPayload.isNotEmpty()) {
                if (!stream.sendPlaintext(initialPayload, 0, initialPayload.size)) {
                    throw IOException("RFTPv1 initial payload write failed")
                }
            }
            return stream
        } catch (e: Exception) {
            streams.remove(streamId)
            stream.markDeadLocally()
            throw e
        }
    }

    fun sendPingAndWait(timeoutMs: Long = 3_000L): Long {
        if (!isAlive) throw IOException("RFTPv1 carrier closed")
        val token = pingSeq.getAndIncrement()
        val latch = CountDownLatch(1)
        pendingPingLatch[token] = latch
        val payload = byteArrayOf(
            ((token ushr 24) and 0xFF).toByte(),
            ((token ushr 16) and 0xFF).toByte(),
            ((token ushr 8) and 0xFF).toByte(),
            (token and 0xFF).toByte()
        )
        val startNs = System.nanoTime()
        try {
            sendRftpFrame(type = RftpProtocol.TYPE_PING, streamId = 0, payload = payload)
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                throw SocketTimeoutException("RFTPv1 PING timeout after ${timeoutMs}ms")
            }
            return ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        } finally {
            pendingPingLatch.remove(token)
        }
    }

    internal fun sendRftpFrame(
        type: Int,
        streamId: Int,
        payload: ByteArray = ByteArray(0),
        forcePadLen: Int? = null
    ) {
        val padLen = forcePadLen ?: RftpProtocol.pickAdaptivePadLen(type, payload.size, enablePadding)
        val flags = if (padLen > 0) RftpProtocol.FLAG_PADDED else 0
        val wire = RftpProtocol.encodeFrame(
            type = type,
            flags = flags,
            streamId = streamId,
            payload = payload,
            padLen = padLen
        )
        writeWsFrameLocked(opcode = 0x2, data = wire, length = wire.size)
    }

    internal fun removeStream(streamId: Int) {
        streams.remove(streamId)
    }

    private fun writeWsFrameLocked(opcode: Int, data: ByteArray, length: Int) {
        synchronized(writeLock) {
            if (closed.get()) throw IOException("RFTPv1 carrier closed")
            val headerLen = when {
                length < 126 -> 2 + 4
                length <= 65_535 -> 4 + 4
                else -> 10 + 4
            }
            val totalLen = headerLen + length
            if (wsTxBuf.size < totalLen) {
                wsTxBuf = ByteArray(maxOf(totalLen, wsTxBuf.size * 2))
            }
            val buf = wsTxBuf
            var p = 0
            buf[p++] = (0x80 or (opcode and 0x0F)).toByte()
            when {
                length < 126 -> buf[p++] = (0x80 or length).toByte()
                length <= 65_535 -> {
                    buf[p++] = (0x80 or 126).toByte()
                    buf[p++] = ((length ushr 8) and 0xFF).toByte()
                    buf[p++] = (length and 0xFF).toByte()
                }
                else -> {
                    buf[p++] = (0x80 or 127).toByte()
                    val l = length.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        buf[p++] = ((l ushr shift) and 0xFF).toByte()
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
                    src = data,
                    srcOff = 0,
                    dst = buf,
                    dstOff = p,
                    length = length,
                    amirKey = null,
                    m0 = m0,
                    m1 = m1,
                    m2 = m2,
                    m3 = m3
                )
            }
            rawOutput.write(buf, 0, totalLen)
            rawOutput.flush()
        }
    }

    private fun readerLoop() {
        try {
            runCatching { socket.soTimeout = 0 }
            while (!closed.get()) {
                val msg = readWsBinaryMessage() ?: break
                lastActivityAtMs.set(System.currentTimeMillis())
                val frame = RftpProtocol.decodeFrame(msg) ?: continue
                dispatchFrame(frame)
            }
        } catch (_: Exception) {
        } finally {
            close()
        }
    }

    private fun dispatchFrame(frame: RftpProtocol.Frame) {
        when (frame.type) {
            RftpProtocol.TYPE_ACK -> {
                val stream = streams[frame.streamId] ?: return
                val status = if (frame.payload.isNotEmpty()) frame.payload[0].toInt() and 0xFF else 0xFF
                val reason = if (frame.payload.size > 1) {
                    String(frame.payload, 1, frame.payload.size - 1, Charsets.UTF_8)
                } else {
                    ""
                }
                stream.onAck(status == RftpProtocol.ACK_OK, reason)
                if (status != RftpProtocol.ACK_OK) {
                    streams.remove(frame.streamId)
                }
            }
            RftpProtocol.TYPE_DATA -> {
                val stream = streams[frame.streamId] ?: return
                if (frame.payload.isEmpty()) return
                val decrypted = frame.payload.copyOf()
                stream.cipher.xorRxInPlace(decrypted, 0, decrypted.size)
                VpnStateStore.addRx(decrypted.size.toLong())
                if (!stream.enqueueIncoming(decrypted)) {
                    // Slow/stalled single stream backpressure protection: RST only this stream, never block siblings!
                    streams.remove(frame.streamId)
                    stream.onRemoteReset()
                    runCatching { sendRftpFrame(RftpProtocol.TYPE_RST, frame.streamId) }
                }
            }
            RftpProtocol.TYPE_FIN -> {
                val stream = streams.remove(frame.streamId) ?: return
                stream.onRemoteFin()
            }
            RftpProtocol.TYPE_RST -> {
                val stream = streams.remove(frame.streamId) ?: return
                stream.onRemoteReset()
            }
            RftpProtocol.TYPE_PING -> {
                runCatching {
                    sendRftpFrame(
                        type = RftpProtocol.TYPE_PONG,
                        streamId = 0,
                        payload = frame.payload
                    )
                }
            }
            RftpProtocol.TYPE_PONG -> {
                lastPongAtMs.set(System.currentTimeMillis())
                if (frame.payload.size >= 4) {
                    val token = ((frame.payload[0].toInt() and 0xFF) shl 24) or
                        ((frame.payload[1].toInt() and 0xFF) shl 16) or
                        ((frame.payload[2].toInt() and 0xFF) shl 8) or
                        (frame.payload[3].toInt() and 0xFF)
                    pendingPingLatch.remove(token)?.countDown()
                }
            }
        }
    }

    private fun heartbeatLoop() {
        try {
            while (!closed.get()) {
                Thread.sleep(HEARTBEAT_INTERVAL_MS)
                if (closed.get()) break
                val silentMs = System.currentTimeMillis() - lastActivityAtMs.get()
                if (silentMs > IDLE_DEATH_TIMEOUT_MS) {
                    close()
                    break
                }
                val token = pingSeq.getAndIncrement()
                val payload = byteArrayOf(
                    ((token ushr 24) and 0xFF).toByte(),
                    ((token ushr 16) and 0xFF).toByte(),
                    ((token ushr 8) and 0xFF).toByte(),
                    (token and 0xFF).toByte()
                )
                try {
                    sendRftpFrame(type = RftpProtocol.TYPE_PING, streamId = 0, payload = payload)
                } catch (_: IOException) {
                    close()
                    break
                }
            }
        } catch (_: InterruptedException) {
        }
    }

    private fun readWsBinaryMessage(): ByteArray? {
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
            if (len < 0L || len > 4L * 1024L * 1024L) {
                throw IOException("Invalid RFTPv1 WS frame length: $len")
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
                0x9 -> runCatching { writeWsFrameLocked(0xA, payload, payloadLen) }
                0xA -> {}
                0x2, 0x0 -> {
                    if (fin && fragmented == null) {
                        return payload
                    }
                    val acc = fragmented ?: ByteArrayOutputStream(maxOf(payloadLen * 2, 4096)).also {
                        fragmented = it
                    }
                    acc.write(payload)
                    if (fin) return acc.toByteArray()
                }
            }
        }
        return null
    }

    private fun readByteOrEof(): Int {
        val v = input.read()
        if (v == -1) throw EOFException("RFTPv1 WebSocket EOF")
        return v
    }

    private fun readFully(dst: ByteArray, length: Int) {
        var off = 0
        while (off < length) {
            val n = input.read(dst, off, length - off)
            if (n <= 0) throw EOFException("RFTPv1 WebSocket payload EOF")
            off += n
        }
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            heartbeatThread.interrupt()
            runCatching { socket.close() }
            for (latch in pendingPingLatch.values) {
                latch.countDown()
            }
            pendingPingLatch.clear()
            for (s in streams.values) {
                s.onCarrierClosed()
            }
            streams.clear()
            onCarrierDead?.invoke(this)
        }
    }
}

/**
 * Single logical multiplexed stream inside an [RftpMuxCarrier].
 */
class RftpMuxStream internal constructor(
    private val carrier: RftpMuxCarrier,
    val streamId: Int,
    internal val cipher: RftpProtocol.StreamXorCipher,
    private val closeCarrierOnClose: Boolean = false
) {
    private val closed = AtomicBoolean(false)
    private val remoteEnded = AtomicBoolean(false)
    private val ackLatch = CountDownLatch(1)
    @Volatile
    private var ackOk: Boolean = false
    @Volatile
    private var ackError: String = ""
    @Volatile
    private var readTimeoutMs: Int = 0
    private val rxQueue = LinkedBlockingQueue<ByteArray>(128)

    val isOpen: Boolean
        get() = !closed.get() && carrier.isAlive

    fun hasBufferedInput(): Boolean = rxQueue.isNotEmpty()

    fun setReadTimeout(timeoutMs: Int) {
        readTimeoutMs = timeoutMs.coerceAtLeast(0)
    }

    internal fun onAck(ok: Boolean, reason: String) {
        ackOk = ok
        ackError = reason
        ackLatch.countDown()
    }

    internal fun awaitAck(timeoutMs: Long) {
        if (!ackLatch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            throw SocketTimeoutException("RFTPv1 ACK timeout for stream #$streamId")
        }
        if (!ackOk) {
            throw IOException(
                ackError.ifBlank { "RFTPv1 Worker rejected stream #$streamId" }
            )
        }
    }

    internal fun enqueueIncoming(chunk: ByteArray): Boolean {
        if (closed.get() || remoteEnded.get()) return true
        return try {
            rxQueue.offer(chunk, 2_000L, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            false
        }
    }

    internal fun onRemoteFin() {
        if (remoteEnded.compareAndSet(false, true)) {
            rxQueue.offer(RftpMuxCarrier.EOF_SENTINEL)
        }
    }

    internal fun onRemoteReset() {
        remoteEnded.set(true)
        ackOk = false
        if (ackError.isBlank()) ackError = "Stream reset by RFTPv1 Worker (RST)"
        ackLatch.countDown()
        rxQueue.offer(RftpMuxCarrier.EOF_SENTINEL)
    }

    internal fun onCarrierClosed() {
        remoteEnded.set(true)
        ackOk = false
        if (ackError.isBlank()) ackError = "RFTPv1 WebSocket carrier closed"
        ackLatch.countDown()
        rxQueue.offer(RftpMuxCarrier.EOF_SENTINEL)
    }

    internal fun markDeadLocally() {
        closed.set(true)
        remoteEnded.set(true)
        ackLatch.countDown()
        rxQueue.offer(RftpMuxCarrier.EOF_SENTINEL)
    }

    fun sendPlaintext(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Boolean {
        if (closed.get() || !carrier.isAlive || length <= 0) return false
        var pos = offset
        val end = offset + length
        return try {
            while (pos < end) {
                if (closed.get() || !carrier.isAlive) return false
                val chunkLen = minOf(end - pos, RftpProtocol.MAX_DATA_CHUNK)
                val encrypted = cipher.xorTxCopy(data, pos, chunkLen)
                carrier.sendRftpFrame(
                    type = RftpProtocol.TYPE_DATA,
                    streamId = streamId,
                    payload = encrypted
                )
                VpnStateStore.addTx(chunkLen.toLong())
                pos += chunkLen
            }
            true
        } catch (_: IOException) {
            close()
            false
        }
    }

    fun readPlaintext(): ByteArray? {
        if (closed.get() && rxQueue.isEmpty()) return null
        return try {
            val item = if (readTimeoutMs > 0) {
                rxQueue.poll(readTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
                    ?: throw SocketTimeoutException("RFTPv1 stream #$streamId read timeout")
            } else {
                rxQueue.take()
            }
            if (item === RftpMuxCarrier.EOF_SENTINEL) null else item
        } catch (_: InterruptedException) {
            null
        }
    }

    internal fun pingCarrier(timeoutMs: Long = 3_000L): Long = carrier.sendPingAndWait(timeoutMs)

    fun close() {
        if (closed.compareAndSet(false, true)) {
            carrier.removeStream(streamId)
            if (carrier.isAlive) {
                runCatching {
                    carrier.sendRftpFrame(type = RftpProtocol.TYPE_FIN, streamId = streamId)
                }
            }
            rxQueue.offer(RftpMuxCarrier.EOF_SENTINEL)
            if (closeCarrierOnClose) {
                carrier.close()
            }
        }
    }
}
