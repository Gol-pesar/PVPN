package com.example.vpn

import com.example.model.TlsFragmentConfig
import com.example.model.TlsFragmentMode
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketAddress
import java.nio.channels.SocketChannel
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
) : FilterOutputStream(delegate) {

    private val cfg: TlsFragmentConfig = config.normalized()
    private var passthrough: Boolean = !cfg.isUsable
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
            // Not a TLS handshake record (or already past it): pass through directly.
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

        // Split the TLS Handshake payload into valid multiple TLS Handshake records.
        val payloadStart = off + 5
        var cursor = 0
        val header = ByteArray(5)
        header[0] = TLS_CONTENT_TYPE_HANDSHAKE.toByte()
        header[1] = versionMajor
        header[2] = versionMinor

        while (cursor < recordLen) {
            val remaining = recordLen - cursor
            val chunkSize = pickChunkSize(remaining)
            header[3] = ((chunkSize ushr 8) and 0xFF).toByte()
            header[4] = (chunkSize and 0xFF).toByte()

            out.write(header, 0, 5)
            out.write(b, payloadStart + cursor, chunkSize)
            out.flush()

            cursor += chunkSize
            if (cursor < recordLen) {
                val delay = pickDelayMs()
                if (delay > 0L) sleepFn(delay)
            }
        }

        // Write any trailing bytes after this record unmodified.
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
        private const val MAX_TCP_FRAGMENT_WRITES = 3
    }
}

/**
 * Delegating [Socket] wrapper that exposes [TlsFragmentOutputStream] for [getOutputStream]
 * while keeping TCP_NODELAY enabled so fragmented writes are flushed as distinct TCP packets.
 */
class TlsFragmentSocket(
    private val delegate: Socket,
    private val config: TlsFragmentConfig,
) : Socket() {

    init {
        runCatching { delegate.tcpNoDelay = true }
    }

    private val wrappedOutput: OutputStream by lazy {
        TlsFragmentOutputStream(delegate.getOutputStream(), config)
    }

    override fun getOutputStream(): OutputStream = wrappedOutput
    override fun getInputStream(): InputStream = delegate.getInputStream()

    override fun connect(endpoint: SocketAddress?) = delegate.connect(endpoint)
    override fun connect(endpoint: SocketAddress?, timeout: Int) = delegate.connect(endpoint, timeout)
    override fun bind(bindpoint: SocketAddress?) = delegate.bind(bindpoint)
    override fun getInetAddress(): InetAddress? = delegate.inetAddress
    override fun getLocalAddress(): InetAddress = delegate.localAddress
    override fun getPort(): Int = delegate.port
    override fun getLocalPort(): Int = delegate.localPort
    override fun getRemoteSocketAddress(): SocketAddress? = delegate.remoteSocketAddress
    override fun getLocalSocketAddress(): SocketAddress? = delegate.localSocketAddress
    override fun getChannel(): SocketChannel? = delegate.channel
    override fun setTcpNoDelay(on: Boolean) { delegate.tcpNoDelay = on }
    override fun getTcpNoDelay(): Boolean = delegate.tcpNoDelay
    override fun setSoLinger(on: Boolean, linger: Int) = delegate.setSoLinger(on, linger)
    override fun getSoLinger(): Int = delegate.soLinger
    override fun sendUrgentData(data: Int) = delegate.sendUrgentData(data)
    override fun setOOBInline(on: Boolean) { delegate.oobInline = on }
    override fun getOOBInline(): Boolean = delegate.oobInline
    override fun setSoTimeout(timeout: Int) { delegate.soTimeout = timeout }
    override fun getSoTimeout(): Int = delegate.soTimeout
    override fun setSendBufferSize(size: Int) { delegate.sendBufferSize = size }
    override fun getSendBufferSize(): Int = delegate.sendBufferSize
    override fun setReceiveBufferSize(size: Int) { delegate.receiveBufferSize = size }
    override fun getReceiveBufferSize(): Int = delegate.receiveBufferSize
    override fun setKeepAlive(on: Boolean) { delegate.keepAlive = on }
    override fun getKeepAlive(): Boolean = delegate.keepAlive
    override fun setTrafficClass(tc: Int) { delegate.trafficClass = tc }
    override fun getTrafficClass(): Int = delegate.trafficClass
    override fun setReuseAddress(on: Boolean) { delegate.reuseAddress = on }
    override fun getReuseAddress(): Boolean = delegate.reuseAddress
    override fun close() = delegate.close()
    override fun shutdownInput() = delegate.shutdownInput()
    override fun shutdownOutput() = delegate.shutdownOutput()
    override fun isConnected(): Boolean = delegate.isConnected
    override fun isBound(): Boolean = delegate.isBound
    override fun isClosed(): Boolean = delegate.isClosed
    override fun isInputShutdown(): Boolean = delegate.isInputShutdown
    override fun isOutputShutdown(): Boolean = delegate.isOutputShutdown
    override fun setPerformancePreferences(connectionTime: Int, latency: Int, bandwidth: Int) =
        delegate.setPerformancePreferences(connectionTime, latency, bandwidth)
    override fun toString(): String = "TlsFragmentSocket($delegate)"
}
