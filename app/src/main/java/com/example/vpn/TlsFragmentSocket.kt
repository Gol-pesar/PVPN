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
import java.util.concurrent.atomic.AtomicBoolean
import com.example.data.VpnStateStore
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import kotlin.random.Random

/**
 * Aligns Android BoringSSL / JSSE TLS protocol and cipher suite lists to Chrome Mobile (Android)
 * and Speedtest.net's exact unthrottled Cloudflare wire fingerprint:
 *   - Protocol: `TLSv1.3` (falls back gracefully to TLSv1.2 on Android API 24-28)
 *   - Primary Cipher: `TLS_AES_128_GCM_SHA256`
 *   - Case-Mutated SNI (e.g. `Www.speedtest.net` / `WoRkErS.dEv`) to bypass exact-case DPI matchers
 */
object ChromeTlsProfile {
    private val PREFERRED_PROTOCOLS = listOf("TLSv1.3", "TLSv1.2")
    private val SPEEDTEST_TLS13_PROTOCOLS = listOf("TLSv1.3")

    // Exact Chrome 132-135 Android cipher suite priority order (TLS 1.3 + modern AEAD TLS 1.2)
    private val CHROME_CIPHER_SUITES = listOf(
        "TLS_AES_128_GCM_SHA256",
        "TLS_AES_256_GCM_SHA384",
        "TLS_CHACHA20_POLY1305_SHA256",
        "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
        "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
        "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384",
        "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
        "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256",
        "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256"
    )

    // Speedtest TLSv1.3 wire profile: pins TLS_AES_128_GCM_SHA256 first (identical to captured trace)
    private val SPEEDTEST_TLS13_CIPHERS = listOf(
        "TLS_AES_128_GCM_SHA256",
        "TLS_AES_256_GCM_SHA384",
        "TLS_CHACHA20_POLY1305_SHA256"
    )

    fun selectProtocols(
        supported: Array<String>,
        strictTls13Speedtest: Boolean = false
    ): Array<String> {
        val supSet = supported.toHashSet()
        if (strictTls13Speedtest && "TLSv1.3" in supSet) {
            return SPEEDTEST_TLS13_PROTOCOLS.toTypedArray()
        }
        val picked = PREFERRED_PROTOCOLS.filter { it in supSet }
        return if (picked.isNotEmpty()) picked.toTypedArray() else supported
    }

    fun selectCipherSuites(
        supported: Array<String>,
        strictTls13Speedtest: Boolean = false
    ): Array<String> {
        val supSet = supported.toHashSet()
        if (strictTls13Speedtest) {
            val tls13Picked = SPEEDTEST_TLS13_CIPHERS.filter { it in supSet }
            if (tls13Picked.isNotEmpty()) {
                // Keep TLS 1.3 suites strictly first (TLS_AES_128_GCM_SHA256 at index 0),
                // appending modern ECDHE fallbacks only if the peer/platform lacks TLSv1.3.
                val extra = CHROME_CIPHER_SUITES.filter { it in supSet && it !in tls13Picked }
                return (tls13Picked + extra).toTypedArray()
            }
        }
        val picked = CHROME_CIPHER_SUITES.filter { it in supSet }
        return if (picked.isNotEmpty()) picked.toTypedArray() else supported
    }

    /**
     * Randomizes ASCII letter casing of a DNS hostname (e.g., `Www.speedtest.net`,
     * `mYwOrKeR.sUb.WoRkErS.dEv`). RFC 6066 / Cloudflare routes SNI case-insensitively,
     * while literal case-sensitive DPI substring filters (e.g. matching `.workers.dev`) miss it.
     */
    fun mutateSniCase(host: String, random: Random = Random.Default): String {
        val clean = host.trim().trimEnd('.')
        if (clean.isEmpty() ||
            AmirProtocol.parseIpv4Literal(clean) != null ||
            AmirProtocol.parseIpv6Literal(clean) != null
        ) {
            return clean
        }
        val chars = clean.toCharArray()
        val letterIndices = ArrayList<Int>(chars.size)
        for (i in chars.indices) {
            val c = chars[i]
            if (c in 'a'..'z' || c in 'A'..'Z') {
                letterIndices.add(i)
                chars[i] = if (random.nextBoolean()) c.uppercaseChar() else c.lowercaseChar()
            }
        }
        if (letterIndices.size >= 2) {
            // Always guarantee at least 1 uppercase and 1 lowercase letter AND that the output
            // differs from the original all-lowercase string (like `Www.speedtest.net`).
            val firstIdx = letterIndices.first()
            chars[firstIdx] = chars[firstIdx].uppercaseChar()
            val lastIdx = letterIndices.last()
            chars[lastIdx] = chars[lastIdx].lowercaseChar()
            val candidate = String(chars)
            if (candidate == clean) {
                val midIdx = letterIndices[letterIndices.size / 2]
                chars[midIdx] = if (chars[midIdx].isLowerCase()) {
                    chars[midIdx].uppercaseChar()
                } else {
                    chars[midIdx].lowercaseChar()
                }
            }
        }
        return String(chars)
    }

    fun applyTo(engine: SSLEngine, strictTls13Speedtest: Boolean = false) {
        runCatching {
            engine.enabledProtocols = selectProtocols(engine.supportedProtocols, strictTls13Speedtest)
        }
        runCatching {
            engine.enabledCipherSuites = selectCipherSuites(engine.supportedCipherSuites, strictTls13Speedtest)
        }
    }

    fun applyTo(socket: SSLSocket, strictTls13Speedtest: Boolean = false) {
        runCatching {
            socket.enabledProtocols = selectProtocols(socket.supportedProtocols, strictTls13Speedtest)
        }
        runCatching {
            socket.enabledCipherSuites = selectCipherSuites(socket.supportedCipherSuites, strictTls13Speedtest)
        }
    }
}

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
    private val surgicalSniSplit: Boolean = false,
    private val surgicalRecordCount: Int = 2,
    private val hybridTcpDesync: Boolean = false,
    private val random: Random = Random.Default,
    private val sleepFn: (Long) -> Unit = { ms -> if (ms > 0L) Thread.sleep(ms) },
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

        if (surgicalSniSplit && !cfg.isUsable) {
            writeSurgicalSniFragmented(b, off, len)
            return
        }

        when (cfg.mode) {
            TlsFragmentMode.TLS_HELLO -> writeTlsHelloFragmented(b, off, len)
            TlsFragmentMode.TCP_SEGMENT -> writeTcpSegmentFragmented(b, off, len)
        }
    }

    /**
     * Surgical Anti-DPI SNI Split: locates the exact SNI hostname byte range inside the TLS
     * ClientHello handshake payload and emits just 2 or 3 clean, valid TLS Handshake records
     * sliced right through the middle of the domain name (defeating SNI DPI without triggering
     * anomaly rules for 25+ tiny fragments).
     */
    private fun writeSurgicalSniFragmented(b: ByteArray, off: Int, len: Int) {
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
        if (recordLen <= 8 || 5 + recordLen > len) {
            out.write(b, off, len)
            out.flush()
            passthrough = true
            return
        }

        val payloadStart = off + 5
        val cuts = computeSurgicalSplitPoints(
            buf = b,
            payloadStart = payloadStart,
            recordLen = recordLen,
            targetRecords = surgicalRecordCount,
            random = random
        )

        var cursor = 0
        for (idx in 0..cuts.size) {
            val segEnd = if (idx < cuts.size) cuts[idx] else recordLen
            val chunkSize = segEnd - cursor
            if (chunkSize <= 0) continue

            // Atomic single-write TLS record: header(5) + payload(chunkSize) sent in ONE write()
            // syscall so TCP_NODELAY emits ONE clean segment per TLS record (never an anomalous 5B segment).
            // When Hybrid Record+TCP Double-Desync is enabled, the mid-SNI TLS record is additionally
            // sliced into 2 TCP segments (first segment > 5 bytes so never a bare header write) to
            // defeat BOTH TLS-record parsers AND TCP-segment SNI extractors simultaneously!
            val recordPkt = ByteArray(5 + chunkSize)
            recordPkt[0] = TLS_CONTENT_TYPE_HANDSHAKE.toByte()
            recordPkt[1] = versionMajor
            recordPkt[2] = versionMinor
            recordPkt[3] = ((chunkSize ushr 8) and 0xFF).toByte()
            recordPkt[4] = (chunkSize and 0xFF).toByte()
            System.arraycopy(b, payloadStart + cursor, recordPkt, 5, chunkSize)
            if (hybridTcpDesync && idx >= 1 && recordPkt.size >= 16) {
                val tcpCut = random.nextInt(7, recordPkt.size - 4)
                out.write(recordPkt, 0, tcpCut)
                out.flush()
                sleepFn(random.nextInt(1, 3).toLong())
                out.write(recordPkt, tcpCut, recordPkt.size - tcpCut)
                out.flush()
            } else {
                out.write(recordPkt)
                out.flush()
            }

            cursor = segEnd
            if (cursor < recordLen) {
                val jitterMs = random.nextInt(1, 4).toLong()
                sleepFn(jitterMs)
            }
        }

        val consumed = 5 + recordLen
        if (consumed < len) {
            out.write(b, off + consumed, len - consumed)
            out.flush()
        }

        VpnStateStore.recordSniSplit()
        passthrough = true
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

        // Split the TLS Handshake payload into valid multiple atomic TLS Handshake records.
        val payloadStart = off + 5
        var cursor = 0

        while (cursor < recordLen) {
            val remaining = recordLen - cursor
            val chunkSize = pickChunkSize(remaining)
            val recordPkt = ByteArray(5 + chunkSize)
            recordPkt[0] = TLS_CONTENT_TYPE_HANDSHAKE.toByte()
            recordPkt[1] = versionMajor
            recordPkt[2] = versionMinor
            recordPkt[3] = ((chunkSize ushr 8) and 0xFF).toByte()
            recordPkt[4] = (chunkSize and 0xFF).toByte()
            System.arraycopy(b, payloadStart + cursor, recordPkt, 5, chunkSize)

            out.write(recordPkt)
            out.flush()

            cursor += chunkSize
            if (cursor < recordLen) {
                val delay = pickDelayMs()
                if (delay > 0L) sleepFn(delay)
            }
        }

        val consumed = 5 + recordLen
        if (consumed < len) {
            out.write(b, off + consumed, len - consumed)
            out.flush()
        }

        // Once the ClientHello record has been fragmented, pass all subsequent writes through directly.
        passthrough = true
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
         * Parses a TLS ClientHello handshake payload and returns the `[start, end)` byte offset
         * range of the SNI hostname relative to [payloadStart], or `null` if not found.
         */
        fun findSniHostnameRange(buf: ByteArray, payloadStart: Int, recordLen: Int): IntRange? {
            if (recordLen < 42 || payloadStart + recordLen > buf.size) return null
            if ((buf[payloadStart].toInt() and 0xFF) != TLS_HANDSHAKE_CLIENT_HELLO) return null

            val limit = payloadStart + recordLen
            var p = payloadStart + 4 // skip type(1) + length(3)
            p += 2 + 32 // skip client_version(2) + random(32)
            if (p >= limit) return null

            val sessionIdLen = buf[p++].toInt() and 0xFF
            p += sessionIdLen
            if (p + 2 > limit) return null

            val cipherSuitesLen = ((buf[p].toInt() and 0xFF) shl 8) or (buf[p + 1].toInt() and 0xFF)
            p += 2 + cipherSuitesLen
            if (p + 1 > limit) return null

            val compLen = buf[p++].toInt() and 0xFF
            p += compLen
            if (p + 2 > limit) return null

            val extTotalLen = ((buf[p].toInt() and 0xFF) shl 8) or (buf[p + 1].toInt() and 0xFF)
            p += 2
            val extEnd = minOf(p + extTotalLen, limit)

            while (p + 4 <= extEnd) {
                val extType = ((buf[p].toInt() and 0xFF) shl 8) or (buf[p + 1].toInt() and 0xFF)
                val extLen = ((buf[p + 2].toInt() and 0xFF) shl 8) or (buf[p + 3].toInt() and 0xFF)
                p += 4
                val nextExt = p + extLen
                if (nextExt > extEnd) break

                if (extType == TLS_EXT_SERVER_NAME && extLen >= 5) {
                    val listLen = ((buf[p].toInt() and 0xFF) shl 8) or (buf[p + 1].toInt() and 0xFF)
                    var sp = p + 2
                    val listEnd = minOf(sp + listLen, nextExt)
                    while (sp + 3 <= listEnd) {
                        val nameType = buf[sp].toInt() and 0xFF
                        val nameLen = ((buf[sp + 1].toInt() and 0xFF) shl 8) or (buf[sp + 2].toInt() and 0xFF)
                        sp += 3
                        if (sp + nameLen > listEnd) break
                        if (nameType == 0 && nameLen > 0) {
                            val relStart = sp - payloadStart
                            return relStart until (relStart + nameLen)
                        }
                        sp += nameLen
                    }
                }
                p = nextExt
            }
            return null
        }

        /**
         * Computes 1 to 3 sorted split offsets inside a TLS ClientHello payload:
         * - `targetRecords == 2`: Surgical 2-record split directly through the middle of the SNI hostname.
         * - `targetRecords >= 3` (Chameleon Multi-Cut): Adds a randomized pre-SNI cut (inside cipher/header)
         *   plus 1 or 2 randomized cuts inside the SNI hostname so DPI sees shifting 3-4 record boundaries
         *   on every connection, with zero overhead after ClientHello completes.
         */
        fun computeSurgicalSplitPoints(
            buf: ByteArray,
            payloadStart: Int,
            recordLen: Int,
            targetRecords: Int = 2,
            random: Random = Random.Default
        ): List<Int> {
            val sniRange = findSniHostnameRange(buf, payloadStart, recordLen)
            if (sniRange == null) {
                val fallbackCut = (recordLen / 3).coerceIn(16, (recordLen - 8).coerceAtLeast(16))
                return if (fallbackCut in 1 until recordLen) listOf(fallbackCut) else emptyList()
            }
            val start = sniRange.first
            val end = sniRange.last + 1 // exclusive
            val sniLen = end - start
            if (sniLen < 2) {
                return if (start in 1 until recordLen) listOf(start) else emptyList()
            }
            if (targetRecords >= 5 && sniLen >= 4) {
                // Zapret / GoodbyeDPI 1+SNI Desync:
                // Record #1 carries ONLY byte 0 (or bytes 0..1) of the ClientHello header, breaking
                // DPI parsers that require handshake-type + length + SNI inside TCP segment #1,
                // followed by randomized cuts right across the SNI hostname itself.
                val byte1Cut = random.nextInt(1, 3).coerceAtMost((start - 1).coerceAtLeast(1))
                val mid = (start + maxOf(1, sniLen / 2)).coerceIn(start + 1, end - 1)
                val cuts = mutableListOf(byte1Cut, mid)
                if (sniLen >= 7) {
                    val c1 = (start + random.nextInt(1, maxOf(2, sniLen / 3 + 1))).coerceIn(start + 1, end - 2)
                    val c2 = (c1 + random.nextInt(2, maxOf(3, (end - c1) - 1))).coerceIn(c1 + 1, end - 1)
                    return listOf(byte1Cut, c1, c2).distinct().sorted()
                }
                return cuts.distinct().sorted()
            }
            if (targetRecords >= 4 && sniLen >= 6 && start >= 32) {
                val preMax = (start - 6).coerceAtLeast(24)
                val preCut = random.nextInt(20, maxOf(21, minOf(preMax, 64)))
                val third = (sniLen / 3).coerceAtLeast(2)
                val c1 = (start + random.nextInt(1, third + 1)).coerceIn(start + 1, end - 2)
                val c2 = (c1 + random.nextInt(2, maxOf(3, (end - c1) - 1))).coerceIn(c1 + 1, end - 1)
                return listOf(preCut, c1, c2).distinct().sorted()
            }
            if (targetRecords >= 3 && sniLen >= 6) {
                val third = (sniLen / 3).coerceAtLeast(2)
                val c1 = (start + random.nextInt(1, third + 1)).coerceIn(start + 1, end - 2)
                val c2 = (c1 + random.nextInt(2, maxOf(3, (end - c1) - 1))).coerceIn(c1 + 1, end - 1)
                return listOf(c1, c2)
            }
            val lo = (start + maxOf(1, sniLen / 4)).coerceIn(start + 1, end - 1)
            val hi = (end - maxOf(1, sniLen / 4)).coerceIn(lo, end - 1)
            val cut = if (lo == hi) lo else random.nextInt(lo, hi + 1)
            return listOf(cut)
        }
    }
}

/**
 * Pure [SSLEngine]-backed TLS socket that fragments the outgoing ClientHello / initial TCP writes
 * directly on the connected [rawSocket] stream before completing TLS encryption.
 *
 * Why SSLEngine instead of wrapping `Socket()` inside `SSLSocketFactory.createSocket(...)`:
 * On Android (Conscrypt / BoringSSL), `OpenSSLSocketFactoryImpl.createSocket(Socket, ...)` inspects
 * `Socket.getFileDescriptor$()` on the outer `Socket` subclass. A custom `Socket()` wrapper exposes
 * an unconnected/closed `SocketImpl` FD, causing Conscrypt to create a `ConscryptFileDescriptorSocket`
 * and fail immediately with `SocketException: Socket is closed`.
 *
 * Driving [SSLEngine] directly over `rawSocket`'s streams avoids Conscrypt's FD-extraction path
 * completely, guarantees real wire-level ClientHello fragmentation on every Android version/OEM,
 * and switches to direct zero-fragmentation BoringSSL encryption immediately after handshake.
 */
class TlsFragmentEngineSocket(
    private val rawSocket: Socket,
    sslContext: SSLContext,
    sniHost: String,
    port: Int,
    fragmentConfig: TlsFragmentConfig,
    verifyHostname: Boolean = true,
    surgicalSniSplit: Boolean = false,
    surgicalRecordCount: Int = 2,
    hybridTcpDesync: Boolean = false,
    chromeTlsAlignment: Boolean = false,
    advertiseH2Alpn: Boolean = false,
    verifyHost: String = sniHost,
    strictTls13Speedtest: Boolean = false,
    random: Random = Random.Default,
    sleepFn: (Long) -> Unit = { ms -> if (ms > 0L) Thread.sleep(ms) }
) : Socket(null as SocketImpl?) {

    private val rawIn: InputStream = rawSocket.getInputStream()
    private val rawOut: OutputStream = rawSocket.getOutputStream()
    private val fragOut: TlsFragmentOutputStream = TlsFragmentOutputStream(
        delegate = rawOut,
        config = fragmentConfig,
        surgicalSniSplit = surgicalSniSplit,
        surgicalRecordCount = surgicalRecordCount,
        hybridTcpDesync = hybridTcpDesync,
        random = random,
        sleepFn = sleepFn
    )
    private val engine: SSLEngine
    private val wrapLock = Any()
    private val unwrapLock = Any()
    private val closed = AtomicBoolean(false)
    private val cleanVerifyHost: String = verifyHost.trim().trimEnd('.').lowercase()
    private val needsManualHostnameVerify: Boolean

    @Volatile
    private var handshakeComplete = false

    // Invariant: netInBuf is ALWAYS kept in READ mode between unwrap calls
    // (position..limit = unread ciphertext bytes). Compacted ONLY when needed before reading
    // from rawIn, eliminating 48 KB array-shift copies on every single 16 KB TLS record!
    private var netInBuf: ByteBuffer
    private var netOutBuf: ByteBuffer
    private var appInBuf: ByteBuffer
    private val readScratch = ByteArray(65_536)

    // Plaintext staging buffer for InputStream.read()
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
        needsManualHostnameVerify = verifyHostname && isHostnameSni && wireSni != peerVerifyHost

        engine = sslContext.createSSLEngine(peerVerifyHost.ifEmpty { null }, port).apply {
            useClientMode = true
            if (chromeTlsAlignment || strictTls13Speedtest) {
                ChromeTlsProfile.applyTo(this, strictTls13Speedtest = strictTls13Speedtest)
            }
            val params = sslParameters
            if (isHostnameSni) {
                runCatching { params.serverNames = listOf(SNIHostName(wireSni)) }
            }
            if (verifyHostname && !needsManualHostnameVerify) {
                params.endpointIdentificationAlgorithm = "HTTPS"
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                params.applicationProtocols = if (advertiseH2Alpn) {
                    arrayOf("h2", "http/1.1")
                } else {
                    arrayOf("http/1.1")
                }
            }
            sslParameters = params
        }
        val packetSize = maxOf(engine.session.packetBufferSize, 32_768)
        val appSize = maxOf(engine.session.applicationBufferSize, 32_768)
        netInBuf = ByteBuffer.allocate(packetSize * 2).apply { limit(0) }
        netOutBuf = ByteBuffer.allocate(packetSize)
        appInBuf = ByteBuffer.allocate(appSize)
    }

    val negotiatedApplicationProtocol: String?
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { engine.applicationProtocol }.getOrNull()?.takeIf { it.isNotBlank() }
        } else {
            null
        }

    /**
     * Performs the full TLS handshake while fragmenting the initial ClientHello / TCP packets.
     */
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
        if (needsManualHostnameVerify && cleanVerifyHost.isNotEmpty()) {
            val verified = HttpsURLConnection.getDefaultHostnameVerifier()
                .verify(cleanVerifyHost, engine.session)
            if (!verified) {
                runCatching { close() }
                throw SSLPeerUnverifiedException("TLS certificate hostname mismatch for $cleanVerifyHost")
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

    /**
     * Reads at least 1 encrypted byte from [rawIn] into [netInBuf] (kept in READ mode:
     * position..limit = unread ciphertext). Compacts ONLY when tail space is exhausted,
     * eliminating O(N^2) buffer copies during high-speed downloads!
     */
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
                        SSLEngineResult.Status.OK -> {
                            // Loop back: if decrypted bytes were stashed we return immediately;
                            // otherwise (e.g. TLS 1.3 NewSessionTicket) keep unwrapping.
                        }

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
                                // Handshake is complete; write encrypted application records directly
                                // with zero fragmentation overhead.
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
    }
}
