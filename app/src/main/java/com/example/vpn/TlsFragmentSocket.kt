package com.example.vpn

import android.os.Build
import com.example.model.TlsFragmentConfig
import com.example.model.TlsFragmentMode
import java.io.EOFException
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketImpl
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import kotlin.random.Random

/**
 * OutputStream wrapper that fragments the initial TLS ClientHello (or initial TCP writes)
 * to bypass SNI-based DPI filtering, then passes all subsequent traffic through at full speed.
 *
 * Modes:
 * - [TlsFragmentMode.TLS_HELLO]: Parses a TLS Handshake record (`0x16 0x03 ...`) on the first
 *   write and splits its handshake payload into multiple valid TLS Handshake records, each
 *   sized randomly in `[lengthMin..lengthMax]` with a flush + random delay `[intervalMinMs..intervalMaxMs]`
 *   between chunks. All subsequent records (e.g., Application Data `0x17`) bypass fragmentation.
 * - [TlsFragmentMode.TCP_SEGMENT]: Splits the first few outgoing TCP writes (up to 3 writes)
 *   into raw chunks of `[lengthMin..lengthMax]` bytes with flush + delay between chunks, then
 *   switches to zero-overhead passthrough.
 */
class TlsFragmentOutputStream(
    delegate: OutputStream,
    config: TlsFragmentConfig,
    private val random: Random = Random.Default,
    private val sleepFn: (Long) -> Unit = { ms -> if (ms > 0L) Thread.sleep(ms) },
    private val surgicalSniSplit: Boolean = false
) : FilterOutputStream(delegate) {

    private val cfg: TlsFragmentConfig = config.normalized()
    private var passthrough: Boolean = !cfg.isUsable && !surgicalSniSplit
    private var tcpWritesFragmented: Int = 0

    override fun write(b: Int) {
        if (passthrough) {
            out.write(b)
        } else {
            write(byteArrayOf(b.toByte()), 0, 1)
        }
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        if (passthrough) {
            out.write(b, off, len)
            return
        }

        if (surgicalSniSplit) {
            writeTlsHelloFragmented(b, off, len)
            return
        }

        when (cfg.mode) {
            TlsFragmentMode.TLS_HELLO -> writeTlsHelloFragmented(b, off, len)
            TlsFragmentMode.TCP_SEGMENT -> writeTcpSegmentFragmented(b, off, len)
        }
    }

    private fun writeTlsHelloFragmented(b: ByteArray, off: Int, len: Int) {
        // TLS record header: [contentType=0x16 (Handshake), major=0x03, minor=0x00..0x04, lenHi, lenLo]
        val isTlsHandshake = len >= 5 &&
            (b[off].toInt() and 0xFF) == TLS_CONTENT_TYPE_HANDSHAKE &&
            (b[off + 1].toInt() and 0xFF) == TLS_MAJOR_VERSION_3

        if (!isTlsHandshake) {
            out.write(b, off, len)
            return
        }

        val versionMajor = b[off + 1]
        val versionMinor = b[off + 2]
        val recordLen = ((b[off + 3].toInt() and 0xFF) shl 8) or (b[off + 4].toInt() and 0xFF)

        if (recordLen <= 0) {
            out.write(b, off, len)
            passthrough = true
            return
        }

        if (5 + recordLen > len) {
            // Partial record write: fragment raw bytes safely so we don't corrupt record framing.
            fragmentRawBytes(b, off, len)
            passthrough = true
            return
        }

        val payloadStart = off + 5
        if (surgicalSniSplit) {
            val cutPoints = computeSurgicalCutPoints(b, payloadStart, recordLen)
            var cursor = 0
            for (endOffset in cutPoints) {
                val chunkSize = (endOffset - cursor).coerceAtLeast(1)
                writeHandshakeRecord(versionMajor, versionMinor, b, payloadStart + cursor, chunkSize)
                cursor += chunkSize
                if (cursor < recordLen) {
                    val delay = pickDelayMs()
                    if (delay > 0L) sleepFn(delay)
                }
            }
        } else {
            var cursor = 0
            while (cursor < recordLen) {
                val remaining = recordLen - cursor
                val chunkSize = pickChunkSize(remaining)
                writeHandshakeRecord(versionMajor, versionMinor, b, payloadStart + cursor, chunkSize)
                cursor += chunkSize
                if (cursor < recordLen) {
                    val delay = pickDelayMs()
                    if (delay > 0L) sleepFn(delay)
                }
            }
        }

        val consumed = 5 + recordLen
        if (consumed < len) {
            out.write(b, off + consumed, len - consumed)
            out.flush()
        }

        passthrough = true
    }

    private fun writeHandshakeRecord(
        versionMajor: Byte,
        versionMinor: Byte,
        src: ByteArray,
        srcOff: Int,
        chunkSize: Int
    ) {
        val recordPkt = ByteArray(5 + chunkSize)
        recordPkt[0] = TLS_CONTENT_TYPE_HANDSHAKE.toByte()
        recordPkt[1] = versionMajor
        recordPkt[2] = versionMinor
        recordPkt[3] = ((chunkSize ushr 8) and 0xFF).toByte()
        recordPkt[4] = (chunkSize and 0xFF).toByte()
        System.arraycopy(src, srcOff, recordPkt, 5, chunkSize)
        out.write(recordPkt)
        out.flush()
    }

    private fun computeSurgicalCutPoints(b: ByteArray, payloadStart: Int, recordLen: Int): List<Int> {
        if (recordLen <= 2) return listOf(recordLen)
        val sniRange = findSniHostnameRange(b, payloadStart, recordLen)
        if (sniRange != null) {
            val sniLen = sniRange.last - sniRange.first + 1
            if (sniLen >= 6) {
                val cut1 = (sniRange.first + sniLen / 3).coerceIn(1, recordLen - 2)
                val cut2 = (sniRange.first + (sniLen * 2) / 3).coerceIn(cut1 + 1, recordLen - 1)
                return listOf(cut1, cut2, recordLen)
            }
            if (sniLen >= 2) {
                val cut1 = (sniRange.first + 1).coerceIn(1, recordLen - 1)
                return listOf(cut1, recordLen)
            }
        }
        val cut1 = (recordLen / 3).coerceIn(1, recordLen - 2)
        val cut2 = ((recordLen * 2) / 3).coerceIn(cut1 + 1, recordLen - 1)
        return listOf(cut1, cut2, recordLen)
    }

    private fun writeTcpSegmentFragmented(b: ByteArray, off: Int, len: Int) {
        fragmentRawBytes(b, off, len)
        tcpWritesFragmented++
        if (tcpWritesFragmented >= MAX_TCP_FRAGMENT_WRITES) {
            passthrough = true
        }
    }

    private fun fragmentRawBytes(b: ByteArray, off: Int, len: Int) {
        var cursor = 0
        while (cursor < len) {
            val remaining = len - cursor
            val chunkSize = pickChunkSize(remaining)
            out.write(b, off + cursor, chunkSize)
            out.flush()

            cursor += chunkSize
            if (cursor < len) {
                val delay = pickDelayMs()
                if (delay > 0L) sleepFn(delay)
            }
        }
    }

    private fun pickChunkSize(remaining: Int): Int {
        val min = cfg.lengthMin.coerceAtLeast(1)
        val max = cfg.lengthMax.coerceAtLeast(min)
        val chosen = if (min == max) min else random.nextInt(min, max + 1)
        return chosen.coerceAtMost(remaining).coerceAtLeast(1)
    }

    private fun pickDelayMs(): Long {
        val min = cfg.intervalMinMs.coerceAtLeast(0)
        val max = cfg.intervalMaxMs.coerceAtLeast(min)
        if (max <= 0) return 0L
        return if (min == max) min.toLong() else random.nextInt(min, max + 1).toLong()
    }

    companion object {
        private const val TLS_CONTENT_TYPE_HANDSHAKE = 0x16
        private const val TLS_MAJOR_VERSION_3 = 0x03
        private const val TLS_HANDSHAKE_CLIENT_HELLO = 0x01
        private const val TLS_EXT_SERVER_NAME = 0x0000
        private const val MAX_TCP_FRAGMENT_WRITES = 3

        /**
         * Locates the SNI hostname byte range inside a TLS ClientHello handshake payload
         * (offsets relative to [payloadStart], inclusive). Returns null if absent or truncated.
         */
        internal fun findSniHostnameRange(buf: ByteArray, payloadStart: Int, recordLen: Int): IntRange? {
            if (recordLen < 42 || payloadStart < 0 || payloadStart + recordLen > buf.size) return null
            val limit = payloadStart + recordLen
            var pos = payloadStart
            if ((buf[pos].toInt() and 0xFF) != TLS_HANDSHAKE_CLIENT_HELLO) return null
            pos += 4 // Handshake type (1) + length (3)
            pos += 2 + 32 // client_version (2) + random (32)
            if (pos >= limit) return null

            val sessionIdLen = buf[pos].toInt() and 0xFF
            pos += 1 + sessionIdLen
            if (pos + 2 > limit) return null

            val cipherSuitesLen = ((buf[pos].toInt() and 0xFF) shl 8) or (buf[pos + 1].toInt() and 0xFF)
            pos += 2 + cipherSuitesLen
            if (pos + 1 > limit) return null

            val compressionLen = buf[pos].toInt() and 0xFF
            pos += 1 + compressionLen
            if (pos + 2 > limit) return null

            val extensionsLen = ((buf[pos].toInt() and 0xFF) shl 8) or (buf[pos + 1].toInt() and 0xFF)
            pos += 2
            val extensionsEnd = (pos + extensionsLen).coerceAtMost(limit)

            while (pos + 4 <= extensionsEnd) {
                val extType = ((buf[pos].toInt() and 0xFF) shl 8) or (buf[pos + 1].toInt() and 0xFF)
                val extLen = ((buf[pos + 2].toInt() and 0xFF) shl 8) or (buf[pos + 3].toInt() and 0xFF)
                pos += 4
                val extEnd = (pos + extLen).coerceAtMost(extensionsEnd)
                if (extType == TLS_EXT_SERVER_NAME && pos + 2 <= extEnd) {
                    val listLen = ((buf[pos].toInt() and 0xFF) shl 8) or (buf[pos + 1].toInt() and 0xFF)
                    var listPos = pos + 2
                    val listEnd = (listPos + listLen).coerceAtMost(extEnd)
                    while (listPos + 3 <= listEnd) {
                        val nameType = buf[listPos].toInt() and 0xFF
                        val nameLen = ((buf[listPos + 1].toInt() and 0xFF) shl 8) or (buf[listPos + 2].toInt() and 0xFF)
                        listPos += 3
                        if (nameType == 0 && nameLen > 0 && listPos + nameLen <= listEnd) {
                            val relStart = listPos - payloadStart
                            return relStart until (relStart + nameLen)
                        }
                        listPos += nameLen
                    }
                }
                pos = extEnd
            }
            return null
        }
    }
}

/**
 * Pure [SSLEngine]-backed TLS socket that fragments the outgoing ClientHello / initial TCP writes
 * directly on the connected [rawSocket] stream before completing TLS encryption.
 * Supports optional SNI Spoof by setting [sniHost] in ClientHello and verifying against
 * [verifyHost] (or [fallbackVerifyHost] if the server returns the origin certificate).
 */
class TlsFragmentEngineSocket(
    private val rawSocket: Socket,
    sslContext: SSLContext,
    sniHost: String,
    port: Int,
    fragmentConfig: TlsFragmentConfig,
    verifyHostname: Boolean = true,
    verifyHost: String = sniHost,
    fallbackVerifyHost: String = "",
    surgicalSniSplit: Boolean = false,
    random: Random = Random.Default,
    sleepFn: (Long) -> Unit = { ms -> if (ms > 0L) Thread.sleep(ms) }
) : Socket(null as SocketImpl?) {

    private val rawIn: InputStream = rawSocket.getInputStream()
    private val rawOut: OutputStream = rawSocket.getOutputStream()
    private val fragOut: TlsFragmentOutputStream = TlsFragmentOutputStream(
        delegate = rawOut,
        config = fragmentConfig,
        random = random,
        sleepFn = sleepFn,
        surgicalSniSplit = surgicalSniSplit
    )
    private val engine: SSLEngine
    private val wrapLock = Any()
    private val unwrapLock = Any()
    private val closed = AtomicBoolean(false)
    private val cleanVerifyHost: String = verifyHost.trim().trimEnd('.').lowercase()
    private val cleanFallbackVerifyHost: String = fallbackVerifyHost.trim().trimEnd('.').lowercase()
    private val needsManualHostnameVerify: Boolean

    @Volatile
    private var handshakeComplete = false

    private var netInBuf: ByteBuffer
    private var netOutBuf: ByteBuffer
    private var appInBuf: ByteBuffer
    private val readScratch = ByteArray(65_536)

    private var decrypted = ByteArray(65_536)
    private var decryptedPos = 0
    private var decryptedLimit = 0

    private val tlsInputStream = EngineInputStream()
    private val tlsOutputStream = EngineOutputStream()

    init {
        runCatching { rawSocket.tcpNoDelay = true }
        val wireSni = sniHost.trim().trimEnd('.')
        val peerVerifyHost = cleanVerifyHost.ifEmpty { wireSni.lowercase() }
        val isHostnameSni = wireSni.isNotEmpty() &&
            AmirProtocol.parseIpv4Literal(wireSni) == null &&
            AmirProtocol.parseIpv6Literal(wireSni) == null
        val hasDistinctFallback = cleanFallbackVerifyHost.isNotEmpty() &&
            !cleanFallbackVerifyHost.equals(peerVerifyHost, ignoreCase = true)
        needsManualHostnameVerify = verifyHostname && isHostnameSni &&
            (!wireSni.equals(peerVerifyHost, ignoreCase = true) || hasDistinctFallback)

        engine = sslContext.createSSLEngine(peerVerifyHost.ifEmpty { null }, port).apply {
            useClientMode = true
            val params = sslParameters
            if (isHostnameSni) {
                runCatching { params.serverNames = listOf(SNIHostName(wireSni)) }
            }
            if (verifyHostname && !needsManualHostnameVerify) {
                params.endpointIdentificationAlgorithm = "HTTPS"
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                params.applicationProtocols = arrayOf("http/1.1")
            }
            sslParameters = params
        }
        val packetSize = maxOf(engine.session.packetBufferSize, 32_768)
        val appSize = maxOf(engine.session.applicationBufferSize, 32_768)
        netInBuf = ByteBuffer.allocate(packetSize * 2).apply { limit(0) }
        netOutBuf = ByteBuffer.allocate(packetSize)
        appInBuf = ByteBuffer.allocate(appSize)
    }

    fun startHandshake() {
        if (handshakeComplete) return
        engine.beginHandshake()
        var hsStatus = engine.handshakeStatus

        while (hsStatus != SSLEngineResult.HandshakeStatus.FINISHED &&
            hsStatus != SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING
        ) {
            if (closed.get() || rawSocket.isClosed) {
                throw IOException("Socket closed during TLS handshake")
            }
            when (hsStatus) {
                SSLEngineResult.HandshakeStatus.NEED_TASK -> {
                    runDelegatedTasks()
                    hsStatus = engine.handshakeStatus
                }

                SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                    hsStatus = wrapHandshakeLocked()
                }

                SSLEngineResult.HandshakeStatus.NEED_UNWRAP -> {
                    hsStatus = unwrapHandshakeLocked()
                }

                else -> {
                    hsStatus = engine.handshakeStatus
                }
            }
        }
        if (needsManualHostnameVerify && (cleanVerifyHost.isNotEmpty() || cleanFallbackVerifyHost.isNotEmpty())) {
            val verified = (cleanVerifyHost.isNotEmpty() && verifyPeerHostname(cleanVerifyHost, engine.session)) ||
                (cleanFallbackVerifyHost.isNotEmpty() && verifyPeerHostname(cleanFallbackVerifyHost, engine.session))
            if (!verified) {
                runCatching { close() }
                val expectedDesc = if (cleanFallbackVerifyHost.isNotEmpty() && cleanFallbackVerifyHost != cleanVerifyHost) {
                    "$cleanVerifyHost / $cleanFallbackVerifyHost"
                } else {
                    cleanVerifyHost
                }
                throw SSLPeerUnverifiedException("TLS certificate hostname mismatch for $expectedDesc")
            }
        }
        handshakeComplete = true
    }

    private fun runDelegatedTasks() {
        while (true) {
            val task = engine.delegatedTask ?: break
            task.run()
        }
    }

    private fun wrapHandshakeLocked(): SSLEngineResult.HandshakeStatus {
        synchronized(wrapLock) {
            while (true) {
                netOutBuf.clear()
                val res = engine.wrap(EMPTY_BUF, netOutBuf)
                when (res.status) {
                    SSLEngineResult.Status.OK -> {
                        val produced = netOutBuf.position()
                        if (produced > 0) {
                            fragOut.write(netOutBuf.array(), 0, produced)
                            fragOut.flush()
                        }
                        return res.handshakeStatus
                    }

                    SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                        val target = maxOf(netOutBuf.capacity() * 2, engine.session.packetBufferSize + 4096)
                        netOutBuf = ByteBuffer.allocate(target)
                    }

                    SSLEngineResult.Status.CLOSED -> {
                        val produced = netOutBuf.position()
                        if (produced > 0) {
                            runCatching {
                                rawOut.write(netOutBuf.array(), 0, produced)
                                rawOut.flush()
                            }
                        }
                        throw EOFException("TLS engine closed during handshake wrap")
                    }

                    SSLEngineResult.Status.BUFFER_UNDERFLOW -> {
                        return res.handshakeStatus
                    }
                }
            }
        }
    }

    private fun unwrapHandshakeLocked(): SSLEngineResult.HandshakeStatus {
        synchronized(unwrapLock) {
            if (!netInBuf.hasRemaining()) {
                if (!readMoreEncrypted()) {
                    throw EOFException("Peer closed connection during TLS handshake")
                }
            }
            while (true) {
                appInBuf.clear()
                val res = engine.unwrap(netInBuf, appInBuf)

                if (appInBuf.position() > 0) {
                    stashDecrypted(appInBuf)
                }

                when (res.status) {
                    SSLEngineResult.Status.OK -> {
                        return res.handshakeStatus
                    }

                    SSLEngineResult.Status.BUFFER_UNDERFLOW -> {
                        if (!readMoreEncrypted()) {
                            throw EOFException("Unexpected EOF during TLS handshake")
                        }
                    }

                    SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                        val target = maxOf(appInBuf.capacity() * 2, engine.session.applicationBufferSize + 4096)
                        appInBuf = ByteBuffer.allocate(target)
                    }

                    SSLEngineResult.Status.CLOSED -> {
                        throw EOFException("TLS peer closed connection during handshake")
                    }
                }
            }
        }
    }

    private fun readMoreEncrypted(): Boolean {
        val unread = netInBuf.remaining()
        if (unread == 0) {
            netInBuf.clear()
            netInBuf.limit(0)
        } else if (netInBuf.capacity() - netInBuf.limit() < 8_192) {
            if (netInBuf.position() > 0) {
                netInBuf.compact()
                netInBuf.flip()
            }
            if (netInBuf.capacity() - netInBuf.limit() < 8_192) {
                val newCap = maxOf(netInBuf.capacity() * 2, engine.session.packetBufferSize * 2)
                val grown = ByteBuffer.allocate(newCap)
                grown.put(netInBuf)
                grown.flip()
                netInBuf = grown
            }
        }
        val tailSpace = netInBuf.capacity() - netInBuf.limit()
        val maxRead = minOf(tailSpace, readScratch.size)
        val n = rawIn.read(readScratch, 0, maxRead)
        if (n <= 0) return false
        val readPos = netInBuf.position()
        val oldLimit = netInBuf.limit()
        netInBuf.limit(oldLimit + n)
        netInBuf.position(oldLimit)
        netInBuf.put(readScratch, 0, n)
        netInBuf.position(readPos)
        return true
    }

    private fun stashDecrypted(src: ByteBuffer) {
        val count = src.position()
        if (count <= 0) return
        val existing = decryptedLimit - decryptedPos
        if (existing == 0) {
            decryptedPos = 0
            decryptedLimit = 0
        } else if (decryptedPos > 0 && decrypted.size - decryptedLimit < count) {
            System.arraycopy(decrypted, decryptedPos, decrypted, 0, existing)
            decryptedPos = 0
            decryptedLimit = existing
        }
        if (decrypted.size - decryptedLimit < count) {
            val newSize = maxOf(decrypted.size * 2, decryptedLimit + count)
            decrypted = decrypted.copyOf(newSize)
        }
        src.flip()
        src.get(decrypted, decryptedLimit, count)
        decryptedLimit += count
        src.clear()
    }

    private fun wrapPostHandshakeControl() {
        synchronized(wrapLock) {
            var guard = 0
            while (guard++ < 8 && engine.handshakeStatus == SSLEngineResult.HandshakeStatus.NEED_WRAP) {
                netOutBuf.clear()
                val res = engine.wrap(EMPTY_BUF, netOutBuf)
                if (res.status == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                    netOutBuf = ByteBuffer.allocate(maxOf(netOutBuf.capacity() * 2, engine.session.packetBufferSize + 4096))
                    continue
                }
                val produced = netOutBuf.position()
                if (produced > 0) {
                    rawOut.write(netOutBuf.array(), 0, produced)
                    rawOut.flush()
                }
                if (res.handshakeStatus == SSLEngineResult.HandshakeStatus.NEED_TASK) {
                    runDelegatedTasks()
                }
                if (res.status == SSLEngineResult.Status.CLOSED) break
            }
        }
    }

    private inner class EngineInputStream : InputStream() {
        private val singleByte = ByteArray(1)

        override fun available(): Int = synchronized(unwrapLock) {
            (decryptedLimit - decryptedPos).coerceAtLeast(0)
        }

        override fun read(): Int {
            val n = read(singleByte, 0, 1)
            return if (n <= 0) -1 else (singleByte[0].toInt() and 0xFF)
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            synchronized(unwrapLock) {
                while (true) {
                    val avail = decryptedLimit - decryptedPos
                    if (avail > 0) {
                        val toCopy = minOf(len, avail)
                        System.arraycopy(decrypted, decryptedPos, b, off, toCopy)
                        decryptedPos += toCopy
                        if (decryptedPos == decryptedLimit) {
                            decryptedPos = 0
                            decryptedLimit = 0
                        }
                        return toCopy
                    }

                    if (closed.get() || rawSocket.isClosed) return -1

                    if (!netInBuf.hasRemaining()) {
                        if (!readMoreEncrypted()) return -1
                    }

                    appInBuf.clear()
                    val res = engine.unwrap(netInBuf, appInBuf)

                    if (appInBuf.position() > 0) {
                        stashDecrypted(appInBuf)
                    }

                    when (res.handshakeStatus) {
                        SSLEngineResult.HandshakeStatus.NEED_TASK -> runDelegatedTasks()
                        SSLEngineResult.HandshakeStatus.NEED_WRAP -> wrapPostHandshakeControl()
                        else -> Unit
                    }

                    when (res.status) {
                        SSLEngineResult.Status.OK -> Unit

                        SSLEngineResult.Status.BUFFER_UNDERFLOW -> {
                            if (!readMoreEncrypted()) {
                                return if (decryptedLimit > decryptedPos) continue else -1
                            }
                        }

                        SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                            val target = maxOf(appInBuf.capacity() * 2, engine.session.applicationBufferSize + 4096)
                            appInBuf = ByteBuffer.allocate(target)
                        }

                        SSLEngineResult.Status.CLOSED -> {
                            if (decryptedLimit > decryptedPos) continue
                            return -1
                        }
                    }
                }
            }
        }

        override fun close() {
            this@TlsFragmentEngineSocket.close()
        }
    }

    private inner class EngineOutputStream : OutputStream() {
        private val singleByte = ByteArray(1)

        override fun write(b: Int) {
            singleByte[0] = b.toByte()
            write(singleByte, 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len <= 0) return
            synchronized(wrapLock) {
                if (closed.get() || rawSocket.isClosed) {
                    throw IOException("TLS socket is closed")
                }
                val src = ByteBuffer.wrap(b, off, len)
                while (src.hasRemaining()) {
                    netOutBuf.clear()
                    val res = engine.wrap(src, netOutBuf)
                    when (res.status) {
                        SSLEngineResult.Status.OK -> {
                            val produced = netOutBuf.position()
                            if (produced > 0) {
                                rawOut.write(netOutBuf.array(), 0, produced)
                            }
                            if (res.handshakeStatus == SSLEngineResult.HandshakeStatus.NEED_TASK) {
                                runDelegatedTasks()
                            }
                        }

                        SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                            val target = maxOf(netOutBuf.capacity() * 2, engine.session.packetBufferSize + 4096)
                            netOutBuf = ByteBuffer.allocate(target)
                        }

                        SSLEngineResult.Status.CLOSED -> {
                            throw IOException("TLS engine is closed")
                        }

                        SSLEngineResult.Status.BUFFER_UNDERFLOW -> {
                            throw IOException("Unexpected BUFFER_UNDERFLOW during TLS wrap")
                        }
                    }
                }
            }
        }

        override fun flush() {
            synchronized(wrapLock) {
                if (!closed.get() && !rawSocket.isClosed) {
                    rawOut.flush()
                }
            }
        }

        override fun close() {
            this@TlsFragmentEngineSocket.close()
        }
    }

    override fun getInputStream(): InputStream = tlsInputStream
    override fun getOutputStream(): OutputStream = tlsOutputStream

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            if (handshakeComplete) {
                runCatching {
                    synchronized(wrapLock) {
                        engine.closeOutbound()
                        if (!rawSocket.isClosed && rawSocket.isConnected) {
                            netOutBuf.clear()
                            val res = engine.wrap(EMPTY_BUF, netOutBuf)
                            val produced = netOutBuf.position()
                            if (produced > 0 && res.status != SSLEngineResult.Status.BUFFER_OVERFLOW) {
                                rawOut.write(netOutBuf.array(), 0, produced)
                                rawOut.flush()
                            }
                        }
                    }
                }
            }
            runCatching { rawSocket.close() }
        }
    }

    override fun connect(endpoint: SocketAddress?) = rawSocket.connect(endpoint)
    override fun connect(endpoint: SocketAddress?, timeout: Int) = rawSocket.connect(endpoint, timeout)
    override fun bind(bindpoint: SocketAddress?) = rawSocket.bind(bindpoint)
    override fun getInetAddress(): InetAddress? = rawSocket.inetAddress
    override fun getLocalAddress(): InetAddress = rawSocket.localAddress
    override fun getPort(): Int = rawSocket.port
    override fun getLocalPort(): Int = rawSocket.localPort
    override fun getRemoteSocketAddress(): SocketAddress? = rawSocket.remoteSocketAddress
    override fun getLocalSocketAddress(): SocketAddress? = rawSocket.localSocketAddress
    override fun getChannel(): SocketChannel? = rawSocket.channel
    override fun setTcpNoDelay(on: Boolean) { rawSocket.tcpNoDelay = on }
    override fun getTcpNoDelay(): Boolean = rawSocket.tcpNoDelay
    override fun setSoLinger(on: Boolean, linger: Int) = rawSocket.setSoLinger(on, linger)
    override fun getSoLinger(): Int = rawSocket.soLinger
    override fun sendUrgentData(data: Int) = rawSocket.sendUrgentData(data)
    override fun setOOBInline(on: Boolean) { rawSocket.oobInline = on }
    override fun getOOBInline(): Boolean = rawSocket.oobInline
    override fun setSoTimeout(timeout: Int) { rawSocket.soTimeout = timeout }
    override fun getSoTimeout(): Int = rawSocket.soTimeout
    override fun setSendBufferSize(size: Int) { rawSocket.sendBufferSize = size }
    override fun getSendBufferSize(): Int = rawSocket.sendBufferSize
    override fun setReceiveBufferSize(size: Int) { rawSocket.receiveBufferSize = size }
    override fun getReceiveBufferSize(): Int = rawSocket.receiveBufferSize
    override fun setKeepAlive(on: Boolean) { rawSocket.keepAlive = on }
    override fun getKeepAlive(): Boolean = rawSocket.keepAlive
    override fun setTrafficClass(tc: Int) { rawSocket.trafficClass = tc }
    override fun getTrafficClass(): Int = rawSocket.trafficClass
    override fun setReuseAddress(on: Boolean) { rawSocket.reuseAddress = on }
    override fun getReuseAddress(): Boolean = rawSocket.reuseAddress
    override fun shutdownInput() = rawSocket.shutdownInput()
    override fun shutdownOutput() = rawSocket.shutdownOutput()
    override fun isConnected(): Boolean = rawSocket.isConnected
    override fun isBound(): Boolean = rawSocket.isBound
    override fun isClosed(): Boolean = closed.get() || rawSocket.isClosed
    override fun isInputShutdown(): Boolean = rawSocket.isInputShutdown
    override fun isOutputShutdown(): Boolean = rawSocket.isOutputShutdown
    override fun setPerformancePreferences(connectionTime: Int, latency: Int, bandwidth: Int) =
        rawSocket.setPerformancePreferences(connectionTime, latency, bandwidth)
    override fun toString(): String = "TlsFragmentEngineSocket($rawSocket)"

    companion object {
        private val EMPTY_BUF: ByteBuffer = ByteBuffer.allocate(0)

        /**
         * Verifies [hostname] against the CA-validated peer certificate in [session].
         * Delegates first to Android's platform HostnameVerifier, with RFC 6125 X.509 SAN
         * fallback so dual-host SNI verification works consistently on both Android and JVM.
         */
        internal fun verifyPeerHostname(hostname: String, session: SSLSession): Boolean {
            val cleanHost = hostname.trim().trimEnd('.').lowercase()
            if (cleanHost.isEmpty()) return false
            if (runCatching { HttpsURLConnection.getDefaultHostnameVerifier().verify(cleanHost, session) }.getOrDefault(false)) {
                return true
            }
            val cert = runCatching { session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
                ?: return false
            val dnsSans = runCatching {
                cert.subjectAlternativeNames
                    ?.mapNotNull { entry ->
                        if (entry.size >= 2 && entry[0] == 2) entry[1] as? String else null
                    }
                    .orEmpty()
            }.getOrDefault(emptyList())
            if (dnsSans.isNotEmpty()) {
                return dnsSans.any { matchesDnsPattern(cleanHost, it) }
            }
            val cn = Regex("""(?:^|,)\s*CN=([^,]+)""", RegexOption.IGNORE_CASE)
                .find(cert.subjectX500Principal.name)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?: return false
            return matchesDnsPattern(cleanHost, cn)
        }

        internal fun matchesDnsPattern(host: String, rawPattern: String): Boolean {
            val pattern = rawPattern.trim().trimEnd('.').lowercase()
            if (pattern.isEmpty()) return false
            if (!pattern.contains('*')) return host == pattern
            if (!pattern.startsWith("*.") || pattern.indexOf('*', startIndex = 1) >= 0) return false
            val suffix = pattern.substring(2)
            if (!suffix.contains('.')) return false
            if (!host.endsWith(".$suffix")) return false
            val prefix = host.removeSuffix(".$suffix")
            return prefix.isNotEmpty() && !prefix.contains('.')
        }
    }
}
