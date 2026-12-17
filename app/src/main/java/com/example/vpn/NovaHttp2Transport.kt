package com.example.vpn

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.Socket
import java.util.concurrent.ThreadLocalRandom

/**
 * Thrown when a Worker does not expose the NOVA X-STREAM HTTP/2 endpoint yet so the dialer can
 * cache the host and transparently fall back to WebSocket + Multi-Port Hopping with zero errors.
 */
class NovaHttp2UnsupportedException(message: String) : IOException(message)

/**
 * NOVA HTTP/2 Full-Duplex X-STREAM Transport (RFC 7540 + RFC 7541):
 *
 * Why this revolutionizes Cloudflare Worker censorship circumvention:
 * 1. Negotiates real `ALPN: ["h2", "http/1.1"]` in TLS ClientHello — 100% identical to Google Chrome
 *    (eliminating the `ALPN: http/1.1`-only anomaly that ISP DPIs use to flag WebSocket VPNs!).
 * 2. Sends Chrome's exact HTTP/2 SETTINGS (`INITIAL_WINDOW_SIZE = 6291456`) + `WINDOW_UPDATE`
 *    and opens a standard `POST /api/v2/stream` stream (`content-type: application/octet-stream`).
 * 3. ZERO `Upgrade: websocket` and ZERO `101 Switching Protocols` on the wire!
 * 4. Bidirectional encrypted AMIR frames travel inside RFC 7540 `DATA` frames with 4-byte length
 *    prefixes, plus RFC 7540 `PADDED` (0x08) random padding on the first 6 writes to obliterate
 *    TLS-in-TLS packet-size fingerprinting with zero artificial sleeps!
 */
class NovaHttp2Stream(
    private val socket: Socket,
    private val input: BufferedInputStream,
    private val rawOutput: OutputStream,
    private val streamId: Int = 1,
    private val ghostPadding: Boolean = true
) {
    private val writeLock = Any()
    private var maxRemoteFrameSize: Int = 16_384
    private var rxAccumulatedForWindow: Int = 0
    private var streamRxBuffer = ByteArray(0)
    private var streamRxPos = 0
    private var streamRxLimit = 0
    private var outgoingFrameIndex = 0
    @Volatile
    private var remoteEndStream = false

    fun writeFramedMessage(payload: ByteArray, offset: Int = 0, length: Int = payload.size - offset) {
        if (length <= 0) return
        val framed = ByteArray(4 + length)
        framed[0] = ((length ushr 24) and 0xFF).toByte()
        framed[1] = ((length ushr 16) and 0xFF).toByte()
        framed[2] = ((length ushr 8) and 0xFF).toByte()
        framed[3] = (length and 0xFF).toByte()
        System.arraycopy(payload, offset, framed, 4, length)
        writeDataBytes(framed, 0, framed.size)
    }

    fun writeDataBytes(data: ByteArray, offset: Int = 0, length: Int = data.size - offset) {
        synchronized(writeLock) {
            var pos = offset
            val end = offset + length
            val rng = ThreadLocalRandom.current()
            while (pos < end) {
                val frameIdx = outgoingFrameIndex++
                val applyPad = ghostPadding && frameIdx < 6
                val padLen = if (applyPad) rng.nextInt(24, 112) else 0
                val maxChunk = (maxRemoteFrameSize - (if (applyPad) padLen + 1 else 0)).coerceAtLeast(1_024)
                val chunk = minOf(maxChunk, end - pos)
                val totalPayload = chunk + if (applyPad) (1 + padLen) else 0
                val flags = if (applyPad) FLAG_PADDED else 0

                val out = ByteArray(9 + totalPayload)
                writeFrameHeader(out, 0, totalPayload, TYPE_DATA, flags, streamId)
                var w = 9
                if (applyPad) {
                    out[w++] = padLen.toByte()
                }
                System.arraycopy(data, pos, out, w, chunk)
                w += chunk
                if (applyPad && padLen > 0) {
                    // RFC 7540 §6.1: Padding octets MUST be set to zero when sending
                    // (randomness comes from randomized padLen morphing TLS record size!)
                    // Zero-initialized by ByteArray allocation.
                }
                rawOutput.write(out, 0, out.size)
                pos += chunk
            }
            rawOutput.flush()
        }
    }

    fun readFramedMessage(): ByteArray? {
        val lenBuf = ByteArray(4)
        if (!readStreamExact(lenBuf, 0, 4)) return null
        val msgLen = ((lenBuf[0].toInt() and 0xFF) shl 24) or
            ((lenBuf[1].toInt() and 0xFF) shl 16) or
            ((lenBuf[2].toInt() and 0xFF) shl 8) or
            (lenBuf[3].toInt() and 0xFF)
        if (msgLen <= 0 || msgLen > MAX_AMIR_MESSAGE_BYTES) {
            throw IOException("Invalid NOVA X-STREAM frame length: $msgLen")
        }
        val msg = ByteArray(msgLen)
        if (!readStreamExact(msg, 0, msgLen)) return null
        return msg
    }

    fun sendRstAndClose() {
        runCatching {
            synchronized(writeLock) {
                val rst = ByteArray(13)
                writeFrameHeader(rst, 0, 4, TYPE_RST_STREAM, 0, streamId)
                // Error code 0 = NO_ERROR
                rawOutput.write(rst)
                rawOutput.flush()
            }
        }
        runCatching { socket.close() }
    }

    private fun readStreamExact(dest: ByteArray, off: Int, len: Int): Boolean {
        var filled = 0
        while (filled < len) {
            val avail = streamRxLimit - streamRxPos
            if (avail > 0) {
                val take = minOf(avail, len - filled)
                System.arraycopy(streamRxBuffer, streamRxPos, dest, off + filled, take)
                streamRxPos += take
                filled += take
                continue
            }
            if (remoteEndStream) return false
            if (!pumpNextDataFrame()) return false
        }
        return true
    }

    private fun pumpNextDataFrame(): Boolean {
        while (true) {
            val frame = readRawFrame(input) ?: return false
            when (frame.type) {
                TYPE_DATA -> {
                    if (frame.streamId != streamId) continue
                    val payload = stripPadding(frame.payload, frame.flags)
                    if ((frame.flags and FLAG_END_STREAM) != 0) {
                        remoteEndStream = true
                    }
                    // Replenish HTTP/2 flow control window promptly for full wire throughput
                    if (frame.payload.isNotEmpty()) {
                        rxAccumulatedForWindow += frame.payload.size
                        if (rxAccumulatedForWindow >= WINDOW_UPDATE_THRESHOLD) {
                            val inc = rxAccumulatedForWindow
                            rxAccumulatedForWindow = 0
                            sendWindowUpdates(inc)
                        }
                    }
                    if (payload.isNotEmpty()) {
                        streamRxBuffer = payload
                        streamRxPos = 0
                        streamRxLimit = payload.size
                        return true
                    }
                    if (remoteEndStream) return false
                }
                TYPE_SETTINGS -> {
                    handleServerSettings(frame)
                }
                TYPE_PING -> {
                    if ((frame.flags and FLAG_ACK) == 0 && frame.payload.size == 8) {
                        sendPingAck(frame.payload)
                    }
                }
                TYPE_WINDOW_UPDATE -> {
                    // Peer granted more TX credit; continue reading
                }
                TYPE_RST_STREAM -> {
                    if (frame.streamId == streamId) {
                        remoteEndStream = true
                        return false
                    }
                }
                TYPE_GOAWAY -> {
                    remoteEndStream = true
                    return false
                }
                TYPE_HEADERS -> {
                    if (frame.streamId == streamId && (frame.flags and FLAG_END_STREAM) != 0) {
                        remoteEndStream = true
                        return false
                    }
                }
            }
        }
    }

    private fun handleServerSettings(frame: H2Frame) {
        if ((frame.flags and FLAG_ACK) != 0) return
        var i = 0
        while (i + 6 <= frame.payload.size) {
            val id = ((frame.payload[i].toInt() and 0xFF) shl 8) or (frame.payload[i + 1].toInt() and 0xFF)
            val value = ((frame.payload[i + 2].toInt() and 0xFF) shl 24) or
                ((frame.payload[i + 3].toInt() and 0xFF) shl 16) or
                ((frame.payload[i + 4].toInt() and 0xFF) shl 8) or
                (frame.payload[i + 5].toInt() and 0xFF)
            if (id == SETTING_MAX_FRAME_SIZE && value in 16_384..16_777_215) {
                maxRemoteFrameSize = minOf(value, 32_768)
            }
            i += 6
        }
        synchronized(writeLock) {
            val ack = ByteArray(9)
            writeFrameHeader(ack, 0, 0, TYPE_SETTINGS, FLAG_ACK, 0)
            rawOutput.write(ack)
            rawOutput.flush()
        }
    }

    private fun sendPingAck(opaque8: ByteArray) {
        synchronized(writeLock) {
            val ack = ByteArray(17)
            writeFrameHeader(ack, 0, 8, TYPE_PING, FLAG_ACK, 0)
            System.arraycopy(opaque8, 0, ack, 9, 8)
            rawOutput.write(ack)
            rawOutput.flush()
        }
    }

    private fun sendWindowUpdates(increment: Int) {
        if (increment <= 0) return
        synchronized(writeLock) {
            val pkt = ByteArray(26)
            // Connection-level (stream 0) WINDOW_UPDATE
            writeFrameHeader(pkt, 0, 4, TYPE_WINDOW_UPDATE, 0, 0)
            writeInt31(pkt, 9, increment)
            // Stream-level WINDOW_UPDATE
            writeFrameHeader(pkt, 13, 4, TYPE_WINDOW_UPDATE, 0, streamId)
            writeInt31(pkt, 22, increment)
            rawOutput.write(pkt)
            rawOutput.flush()
        }
    }

    companion object {
        const val XSTREAM_PATH = "/api/v2/stream"
        const val XSTREAM_HEADER_NAME = "x-palang-stream"
        private const val MAX_AMIR_MESSAGE_BYTES = 4 * 1024 * 1024
        private const val CHROME_INITIAL_WINDOW = 6_291_456
        private const val CHROME_CONN_WINDOW_INC = 15_663_105
        private const val WINDOW_UPDATE_THRESHOLD = 65_536

        private val H2_CLIENT_PREFACE = "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".toByteArray(Charsets.US_ASCII)

        const val TYPE_DATA = 0x0
        const val TYPE_HEADERS = 0x1
        const val TYPE_RST_STREAM = 0x3
        const val TYPE_SETTINGS = 0x4
        const val TYPE_PING = 0x6
        const val TYPE_GOAWAY = 0x7
        const val TYPE_WINDOW_UPDATE = 0x8

        const val FLAG_ACK = 0x1
        const val FLAG_END_STREAM = 0x1
        const val FLAG_END_HEADERS = 0x4
        const val FLAG_PADDED = 0x8

        private const val SETTING_HEADER_TABLE_SIZE = 0x1
        private const val SETTING_ENABLE_PUSH = 0x2
        private const val SETTING_INITIAL_WINDOW_SIZE = 0x4
        private const val SETTING_MAX_FRAME_SIZE = 0x5
        private const val SETTING_MAX_HEADER_LIST_SIZE = 0x6

        internal data class H2Frame(
            val type: Int,
            val flags: Int,
            val streamId: Int,
            val payload: ByteArray
        )

        /**
         * Opens a full-duplex HTTP/2 POST stream (`POST /api/v2/stream`) over an already-connected
         * TLS (`ALPN: h2`) or loopback socket and validates the Worker's `200 OK` + `x-palang-stream: 1`.
         */
        fun openStream(
            socket: Socket,
            input: BufferedInputStream,
            rawOutput: OutputStream,
            hostHeader: String,
            isTls: Boolean,
            persona: WebCamouflageEngine.BrowserPersona,
            ghostPadding: Boolean,
            path: String = XSTREAM_PATH
        ): NovaHttp2Stream {
            val h2 = NovaHttp2Stream(
                socket = socket,
                input = input,
                rawOutput = rawOutput,
                streamId = 1,
                ghostPadding = ghostPadding
            )

            // 1. Coalesce Preface + Chrome SETTINGS + Connection WINDOW_UPDATE + Stream-1 POST HEADERS
            val out = ByteArrayOutputStream(512)
            out.write(H2_CLIENT_PREFACE)

            // Chrome-matched SETTINGS frame (4 settings = 24 bytes)
            val settingsPayload = ByteArray(24)
            writeSetting(settingsPayload, 0, SETTING_HEADER_TABLE_SIZE, 65_536)
            writeSetting(settingsPayload, 6, SETTING_ENABLE_PUSH, 0)
            writeSetting(settingsPayload, 12, SETTING_INITIAL_WINDOW_SIZE, CHROME_INITIAL_WINDOW)
            writeSetting(settingsPayload, 18, SETTING_MAX_HEADER_LIST_SIZE, 262_144)
            val settingsHdr = ByteArray(9)
            writeFrameHeader(settingsHdr, 0, settingsPayload.size, TYPE_SETTINGS, 0, 0)
            out.write(settingsHdr)
            out.write(settingsPayload)

            // Chrome connection WINDOW_UPDATE (+15 MB)
            val wuFrame = ByteArray(13)
            writeFrameHeader(wuFrame, 0, 4, TYPE_WINDOW_UPDATE, 0, 0)
            writeInt31(wuFrame, 9, CHROME_CONN_WINDOW_INC)
            out.write(wuFrame)

            // Stream 1 HEADERS (POST /api/v2/stream, END_HEADERS only — keep request stream OPEN for full-duplex!)
            val headerBlock = encodeRequestHeaders(
                hostHeader = hostHeader,
                path = path,
                isTls = isTls,
                persona = persona
            )
            val headersHdr = ByteArray(9)
            writeFrameHeader(headersHdr, 0, headerBlock.size, TYPE_HEADERS, FLAG_END_HEADERS, 1)
            out.write(headersHdr)
            out.write(headerBlock)

            rawOutput.write(out.toByteArray())
            rawOutput.flush()

            // 2. Read server frames until Stream 1 response HEADERS arrive
            var framesChecked = 0
            while (framesChecked < 24) {
                framesChecked++
                val frame = readRawFrame(input)
                    ?: throw NovaHttp2UnsupportedException("EOF waiting for HTTP/2 response HEADERS")
                when (frame.type) {
                    TYPE_SETTINGS -> h2.handleServerSettings(frame)
                    TYPE_PING -> if ((frame.flags and FLAG_ACK) == 0 && frame.payload.size == 8) {
                        h2.sendPingAck(frame.payload)
                    }
                    TYPE_WINDOW_UPDATE -> Unit
                    TYPE_GOAWAY, TYPE_RST_STREAM -> {
                        throw NovaHttp2UnsupportedException("Server closed HTTP/2 stream (type=${frame.type})")
                    }
                    TYPE_HEADERS -> {
                        if (frame.streamId != 1) continue
                        val hdrBytes = stripPadding(frame.payload, frame.flags)
                        val parsed = decodeMinimalResponseHeaders(hdrBytes)
                        val status = parsed[":status"] ?: ""
                        val streamHeader = parsed[XSTREAM_HEADER_NAME]
                        if (status != "200" || streamHeader != "1") {
                            throw NovaHttp2UnsupportedException(
                                "Worker does not support NOVA X-STREAM (status=$status, header=$streamHeader)"
                            )
                        }
                        if ((frame.flags and FLAG_END_STREAM) != 0) {
                            throw NovaHttp2UnsupportedException("Worker ended HTTP/2 stream prematurely")
                        }
                        return h2
                    }
                }
            }
            throw NovaHttp2UnsupportedException("No HTTP/2 response HEADERS received")
        }

        internal fun encodeRequestHeaders(
            hostHeader: String,
            path: String,
            isTls: Boolean,
            persona: WebCamouflageEngine.BrowserPersona
        ): ByteArray {
            val b = ByteArrayOutputStream(256)
            // Static Table Indexed: :method POST (index 3 -> 0x83)
            b.write(0x83)
            // Static Table Indexed: :scheme https (index 7 -> 0x87) or http (index 6 -> 0x86)
            b.write(if (isTls) 0x87 else 0x86)
            // Literal without indexing, indexed name :authority (index 1)
            writeLiteralIndexedName(b, 1, hostHeader)
            // Literal without indexing, indexed name :path (index 4)
            writeLiteralIndexedName(b, 4, path)
            // content-type (index 31)
            writeLiteralIndexedName(b, 31, "application/octet-stream")
            // user-agent (index 58)
            writeLiteralIndexedName(b, 58, persona.userAgent)
            // accept-language (index 17)
            writeLiteralIndexedName(b, 17, persona.acceptLanguage)
            // Custom headers (literal new name)
            val schemeStr = if (isTls) "https" else "http"
            writeLiteralNewName(b, "origin", "$schemeStr://$hostHeader")
            writeLiteralNewName(b, "cache-control", "no-cache")
            writeLiteralNewName(b, XSTREAM_HEADER_NAME, "1")
            return b.toByteArray()
        }

        internal fun decodeMinimalResponseHeaders(block: ByteArray): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            var i = 0
            while (i < block.size) {
                val b = block[i].toInt() and 0xFF
                when {
                    // Indexed Header Field (1xxxxxxx)
                    (b and 0x80) != 0 -> {
                        val (idx, next) = readHpackInt(block, i, 7)
                        i = next
                        when (idx) {
                            8 -> map[":status"] = "200"
                            9 -> map[":status"] = "204"
                            10 -> map[":status"] = "206"
                            11 -> map[":status"] = "304"
                            12 -> map[":status"] = "400"
                            13 -> map[":status"] = "404"
                            14 -> map[":status"] = "500"
                        }
                    }
                    // Dynamic Table Size Update (001xxxxx)
                    (b and 0xE0) == 0x20 -> {
                        val (_, next) = readHpackInt(block, i, 5)
                        i = next
                    }
                    // Literal Header Field with Incremental Indexing (01xxxxxx) or without/never (0000xxxx / 0001xxxx)
                    else -> {
                        val prefixBits = if ((b and 0xC0) == 0x40) 6 else 4
                        val (nameIdx, afterNameIdx) = readHpackInt(block, i, prefixBits)
                        i = afterNameIdx
                        val name = if (nameIdx == 0) {
                            val (s, next) = readHpackString(block, i)
                            i = next
                            s.lowercase()
                        } else {
                            staticTableName(nameIdx)
                        }
                        if (i >= block.size) break
                        val (value, afterVal) = readHpackString(block, i)
                        i = afterVal
                        if (name.isNotEmpty()) {
                            map[name] = value
                        }
                    }
                }
            }
            return map
        }

        private fun staticTableName(idx: Int): String = when (idx) {
            8, 9, 10, 11, 12, 13, 14 -> ":status"
            31 -> "content-type"
            28 -> "content-length"
            else -> ""
        }

        private fun writeLiteralIndexedName(out: ByteArrayOutputStream, nameIdx: Int, value: String) {
            // 0000xxxx (Literal Header Field without Indexing, 4-bit prefix)
            writeHpackInt(out, 0x00, 4, nameIdx)
            writeHpackRawString(out, value)
        }

        private fun writeLiteralNewName(out: ByteArrayOutputStream, name: String, value: String) {
            out.write(0x00)
            writeHpackRawString(out, name)
            writeHpackRawString(out, value)
        }

        private fun writeHpackRawString(out: ByteArrayOutputStream, str: String) {
            val bytes = str.toByteArray(Charsets.US_ASCII)
            writeHpackInt(out, 0x00, 7, bytes.size)
            out.write(bytes)
        }

        private fun writeHpackInt(out: ByteArrayOutputStream, prefixByte: Int, prefixBits: Int, value: Int) {
            val maxPrefix = (1 shl prefixBits) - 1
            if (value < maxPrefix) {
                out.write(prefixByte or value)
                return
            }
            out.write(prefixByte or maxPrefix)
            var rem = value - maxPrefix
            while (rem >= 128) {
                out.write((rem and 0x7F) or 0x80)
                rem = rem ushr 7
            }
            out.write(rem)
        }

        private fun readHpackInt(buf: ByteArray, start: Int, prefixBits: Int): Pair<Int, Int> {
            val mask = (1 shl prefixBits) - 1
            var value = (buf[start].toInt() and 0xFF) and mask
            var pos = start + 1
            if (value < mask) return value to pos
            var shift = 0
            while (pos < buf.size) {
                val b = buf[pos++].toInt() and 0xFF
                value += (b and 0x7F) shl shift
                if ((b and 0x80) == 0) break
                shift += 7
            }
            return value to pos
        }

        private fun readHpackString(buf: ByteArray, start: Int): Pair<String, Int> {
            if (start >= buf.size) return "" to start
            val isHuffman = ((buf[start].toInt() and 0xFF) and 0x80) != 0
            val (len, dataStart) = readHpackInt(buf, start, 7)
            val end = (dataStart + len).coerceAtMost(buf.size)
            val raw = buf.copyOfRange(dataStart, end)
            val str = if (isHuffman) {
                HpackHuffman.decode(raw)
            } else {
                String(raw, Charsets.US_ASCII)
            }
            return str to end
        }

        private fun stripPadding(payload: ByteArray, flags: Int): ByteArray {
            if ((flags and FLAG_PADDED) == 0) return payload
            if (payload.isEmpty()) return ByteArray(0)
            val padLen = payload[0].toInt() and 0xFF
            val dataLen = payload.size - 1 - padLen
            if (dataLen <= 0) return ByteArray(0)
            return payload.copyOfRange(1, 1 + dataLen)
        }

        internal fun readRawFrame(input: BufferedInputStream): H2Frame? {
            val hdr = ByteArray(9)
            if (!readExactBytes(input, hdr, 0, 9)) return null
            val len = ((hdr[0].toInt() and 0xFF) shl 16) or
                ((hdr[1].toInt() and 0xFF) shl 8) or
                (hdr[2].toInt() and 0xFF)
            val type = hdr[3].toInt() and 0xFF
            val flags = hdr[4].toInt() and 0xFF
            val streamId = ((hdr[5].toInt() and 0x7F) shl 24) or
                ((hdr[6].toInt() and 0xFF) shl 16) or
                ((hdr[7].toInt() and 0xFF) shl 8) or
                (hdr[8].toInt() and 0xFF)
            if (len > 1_048_576) throw IOException("Oversized HTTP/2 frame: $len")
            val payload = ByteArray(len)
            if (len > 0 && !readExactBytes(input, payload, 0, len)) {
                throw EOFException("Truncated HTTP/2 frame payload")
            }
            return H2Frame(type, flags, streamId, payload)
        }

        private fun readExactBytes(input: BufferedInputStream, dest: ByteArray, off: Int, len: Int): Boolean {
            var filled = 0
            while (filled < len) {
                val n = input.read(dest, off + filled, len - filled)
                if (n <= 0) return false
                filled += n
            }
            return true
        }

        internal fun writeFrameHeader(
            buf: ByteArray,
            off: Int,
            len: Int,
            type: Int,
            flags: Int,
            streamId: Int
        ) {
            buf[off] = ((len ushr 16) and 0xFF).toByte()
            buf[off + 1] = ((len ushr 8) and 0xFF).toByte()
            buf[off + 2] = (len and 0xFF).toByte()
            buf[off + 3] = (type and 0xFF).toByte()
            buf[off + 4] = (flags and 0xFF).toByte()
            buf[off + 5] = ((streamId ushr 24) and 0x7F).toByte()
            buf[off + 6] = ((streamId ushr 16) and 0xFF).toByte()
            buf[off + 7] = ((streamId ushr 8) and 0xFF).toByte()
            buf[off + 8] = (streamId and 0xFF).toByte()
        }

        private fun writeSetting(buf: ByteArray, off: Int, id: Int, value: Int) {
            buf[off] = ((id ushr 8) and 0xFF).toByte()
            buf[off + 1] = (id and 0xFF).toByte()
            buf[off + 2] = ((value ushr 24) and 0xFF).toByte()
            buf[off + 3] = ((value ushr 16) and 0xFF).toByte()
            buf[off + 4] = ((value ushr 8) and 0xFF).toByte()
            buf[off + 5] = (value and 0xFF).toByte()
        }

        private fun writeInt31(buf: ByteArray, off: Int, value: Int) {
            buf[off] = ((value ushr 24) and 0x7F).toByte()
            buf[off + 1] = ((value ushr 16) and 0xFF).toByte()
            buf[off + 2] = ((value ushr 8) and 0xFF).toByte()
            buf[off + 3] = (value and 0xFF).toByte()
        }
    }
}

/**
 * Compact RFC 7541 Appendix B HPACK Huffman decoder (for lowercase ASCII header names/values
 * returned by Cloudflare's HTTP/2 edge, e.g. `x-palang-stream`, `1`, `200`, `404`).
 */
internal object HpackHuffman {
    private class Node(
        var left: Node? = null,
        var right: Node? = null,
        var sym: Int = -1
    )

    // Exact RFC 7541 Appendix B codes for printable ASCII (32..126)
    private val CODES = intArrayOf(
        0x14, 0x3f8, 0x3f9, 0xffa, 0x1ff9, 0x15, 0xf8, 0x7fa, 0x3fa, 0x3fb, 0xf9, 0x7fb,
        0xfa, 0x16, 0x17, 0x18, 0x0, 0x1, 0x2, 0x19, 0x1a, 0x1b, 0x1c, 0x1d, 0x1e, 0x1f,
        0x5c, 0xfb, 0x7ffc, 0x20, 0xffb, 0x3fc, 0x1ffa, 0x21, 0x5d, 0x5e, 0x5f, 0x60, 0x61,
        0x62, 0x63, 0x64, 0x65, 0x66, 0x67, 0x68, 0x69, 0x6a, 0x6b, 0x6c, 0x6d, 0x6e, 0x6f,
        0x70, 0x71, 0x72, 0xfc, 0x73, 0xfd, 0x1ffb, 0x7fff0, 0x1ffc, 0x3ffc, 0x22, 0x7ffd,
        0x3, 0x23, 0x4, 0x24, 0x5, 0x25, 0x26, 0x27, 0x6, 0x74, 0x75, 0x28, 0x29, 0x2a,
        0x7, 0x2b, 0x76, 0x2c, 0x8, 0x9, 0x2d, 0x77, 0x78, 0x79, 0x7a, 0x7b, 0x7ffe, 0x7fc,
        0x3ffd, 0x1ffd
    )
    private val LENGTHS = intArrayOf(
        6, 10, 10, 12, 13, 6, 8, 11, 10, 10, 8, 11,
        8, 6, 6, 6, 5, 5, 5, 6, 6, 6, 6, 6, 6, 6,
        7, 8, 15, 6, 12, 10, 13, 6, 7, 7, 7, 7, 7,
        7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7, 7,
        7, 7, 7, 8, 7, 8, 13, 19, 13, 14, 6, 15,
        5, 6, 5, 6, 5, 6, 6, 6, 5, 7, 7, 6, 6, 6,
        5, 6, 7, 6, 5, 5, 6, 7, 7, 7, 7, 7, 15, 11,
        14, 13
    )

    private val root: Node = Node().apply {
        for (idx in CODES.indices) {
            val ch = 32 + idx
            val code = CODES[idx]
            val bits = LENGTHS[idx]
            var cur = this
            for (b in (bits - 1) downTo 0) {
                val bit = (code ushr b) and 1
                cur = if (bit == 0) {
                    cur.left ?: Node().also { cur.left = it }
                } else {
                    cur.right ?: Node().also { cur.right = it }
                }
            }
            cur.sym = ch
        }
    }

    fun decode(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size)
        var cur = root
        for (byte in bytes) {
            val v = byte.toInt() and 0xFF
            for (bitIdx in 7 downTo 0) {
                val bit = (v ushr bitIdx) and 1
                cur = (if (bit == 0) cur.left else cur.right) ?: return sb.toString()
                if (cur.sym >= 0) {
                    sb.append(cur.sym.toChar())
                    cur = root
                }
            }
        }
        return sb.toString()
    }
}
