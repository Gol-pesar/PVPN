package com.example.vpn

import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ThreadLocalRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Exact 1:1 Kotlin port of the AMIR / worker_client wire protocol from main.rs:
 * - Key: UUID[i % len] ^ nonce[i] (16 bytes)
 * - Init frame: nonce(16) || XOR(body, key) || HMAC-SHA256(key, enc)[0..8]
 * - ACK: XOR(ack[0..16], key) == HMAC-SHA256(key, "OK")[0..16]
 * - Data frames: randomized 32-64 KB chunks with per-frame XOR
 */
object AmirProtocol {
    const val CHUNK_SIZE = 65_536 // 64 KB
    const val WS_POOL_SIZE = 16
    const val AMIR2_WS_POOL_SIZE = 20
    const val AMIR2_CONNECT_TIMEOUT_MS = 5_000
    const val AMIR2_ACK_TIMEOUT_MS = 5_000
    const val AMIR2_POOL_WAIT_MS = 60L
    const val AMIR2_POOL_RETRY_MS = 40L
    const val AMIR2_TCP_PROBE_TIMEOUT_MS = 1_200
    const val AMIR2_SUBPROTOCOL = "chat.v2"
    const val MIN_CHUNK = 32_768 // 32 KB min WS frame
    const val MAX_CHUNK = CHUNK_SIZE // 64 KB max WS frame
    const val UPLOAD_CHUNK = CHUNK_SIZE
    const val STREAM_BUFFER = CHUNK_SIZE * 2 // 128 KB stream buffer
    const val SUBPROTOCOL = "chat.v2"
    val SUBPROTOCOLS = listOf("chat.v2", "chat", "superchat", "echo")
    const val NONCE_SIZE = 16
    const val KEY_SIZE = 16
    const val INIT_TAG_SIZE = 8
    const val ACK_TAG_SIZE = 16

    private val secureRandom = SecureRandom()

    fun randomChunkSize(): Int =
        ThreadLocalRandom.current().nextInt(MIN_CHUNK, MAX_CHUNK + 1)

    data class InitFrame(
        val payload: ByteArray,
        val key: ByteArray
    )

    fun generateNonce(): ByteArray = ByteArray(NONCE_SIZE).also { secureRandom.nextBytes(it) }

    fun deriveKey(uuid: String, nonce: ByteArray): ByteArray {
        require(nonce.size == NONCE_SIZE) { "Nonce must be $NONCE_SIZE bytes" }
        val tb = uuid.toByteArray(Charsets.UTF_8)
        require(tb.isNotEmpty()) { "UUID cannot be empty" }
        val key = ByteArray(KEY_SIZE)
        for (i in 0 until KEY_SIZE) {
            key[i] = (tb[i % tb.size].toInt() xor nonce[i].toInt()).toByte()
        }
        return key
    }

    fun buildInitFrame(
        uuid: String,
        host: String,
        port: Int,
        nonce: ByteArray = generateNonce()
    ): InitFrame {
        require(port in 1..65535) { "Invalid port: $port" }
        val key = deriveKey(uuid, nonce)

        val v4 = parseIpv4Literal(host)
        val v6 = if (v4 == null) parseIpv6Literal(host) else null

        val body: ByteArray = when {
            v4 != null -> ByteArray(1 + 2 + 1 + 4).also { b ->
                b[0] = 1
                b[1] = ((port ushr 8) and 0xFF).toByte()
                b[2] = (port and 0xFF).toByte()
                b[3] = 1
                System.arraycopy(v4, 0, b, 4, 4)
            }
            v6 != null -> ByteArray(1 + 2 + 1 + 16).also { b ->
                b[0] = 1
                b[1] = ((port ushr 8) and 0xFF).toByte()
                b[2] = (port and 0xFF).toByte()
                b[3] = 3
                System.arraycopy(v6, 0, b, 4, 16)
            }
            else -> {
                val hb = host.toByteArray(Charsets.UTF_8)
                require(hb.size <= 255) { "Host name too long: ${hb.size}" }
                ByteArray(1 + 2 + 1 + 1 + hb.size).also { b ->
                    b[0] = 1
                    b[1] = ((port ushr 8) and 0xFF).toByte()
                    b[2] = (port and 0xFF).toByte()
                    b[3] = 2
                    b[4] = hb.size.toByte()
                    System.arraycopy(hb, 0, b, 5, hb.size)
                }
            }
        }

        val enc = xorCopy(body, 0, body.size, key)
        val tag = hmacSha256(key, enc)
        val out = ByteArray(NONCE_SIZE + enc.size + INIT_TAG_SIZE)
        System.arraycopy(nonce, 0, out, 0, NONCE_SIZE)
        System.arraycopy(enc, 0, out, NONCE_SIZE, enc.size)
        System.arraycopy(tag, 0, out, NONCE_SIZE + enc.size, INIT_TAG_SIZE)
        return InitFrame(payload = out, key = key)
    }

    /**
     * Exact 1:1 Kotlin port of AMIR2 / AMIR2.1 build_init from main.rs:
     * body = [1u8 (TCP)] [port: u16 BE] [atyp + addr] [proxy_len: u16 BE] [proxy_ip_bytes] [initialPayload]
     * out  = [nonce: 16B] [XOR(body, key)] (no trailing 8-byte HMAC tag)
     * When [nat64V6] is non-null (AMIR2.1 NAT64 mode), atyp=3 + 16-byte synthesized IPv6 address is written.
     */
    fun buildInitV2Frame(
        secret: String,
        host: String,
        port: Int,
        proxyIp: String = "",
        initialPayload: ByteArray = ByteArray(0),
        nonce: ByteArray = generateNonce(),
        nat64V6: ByteArray? = null
    ): InitFrame {
        require(port in 1..65535) { "Invalid port: $port" }
        if (nat64V6 != null) {
            require(nat64V6.size == 16) { "NAT64 IPv6 address must be 16 bytes" }
        }
        val key = deriveKey(secret, nonce)

        val proxyBytes = proxyIp.trim().toByteArray(Charsets.UTF_8)
        val proxyLen = proxyBytes.size.coerceAtMost(65_535)

        val v4 = if (nat64V6 == null) parseIpv4Literal(host) else null
        val v6 = if (nat64V6 == null && v4 == null) parseIpv6Literal(host) else null

        val addrHeaderLen = when {
            nat64V6 != null -> 1 + 16
            v4 != null -> 1 + 4
            v6 != null -> 1 + 16
            else -> {
                val hb = host.toByteArray(Charsets.UTF_8)
                1 + 1 + hb.size.coerceAtMost(255)
            }
        }

        val bodyLen = 1 + 2 + addrHeaderLen + 2 + proxyLen + initialPayload.size
        val body = ByteArray(bodyLen)
        var p = 0
        body[p++] = 1
        body[p++] = ((port ushr 8) and 0xFF).toByte()
        body[p++] = (port and 0xFF).toByte()

        when {
            nat64V6 != null -> {
                body[p++] = 3
                System.arraycopy(nat64V6, 0, body, p, 16)
                p += 16
            }
            v4 != null -> {
                body[p++] = 1
                System.arraycopy(v4, 0, body, p, 4)
                p += 4
            }
            v6 != null -> {
                body[p++] = 3
                System.arraycopy(v6, 0, body, p, 16)
                p += 16
            }
            else -> {
                val hb = host.toByteArray(Charsets.UTF_8)
                val hLen = hb.size.coerceAtMost(255)
                body[p++] = 2
                body[p++] = hLen.toByte()
                System.arraycopy(hb, 0, body, p, hLen)
                p += hLen
            }
        }

        body[p++] = ((proxyLen ushr 8) and 0xFF).toByte()
        body[p++] = (proxyLen and 0xFF).toByte()
        if (proxyLen > 0) {
            System.arraycopy(proxyBytes, 0, body, p, proxyLen)
            p += proxyLen
        }
        if (initialPayload.isNotEmpty()) {
            System.arraycopy(initialPayload, 0, body, p, initialPayload.size)
        }

        xorInPlace(body, 0, body.size, key)

        val out = ByteArray(NONCE_SIZE + body.size)
        System.arraycopy(nonce, 0, out, 0, NONCE_SIZE)
        System.arraycopy(body, 0, out, NONCE_SIZE, body.size)
        return InitFrame(payload = out, key = key)
    }

    fun verifyAck(ack: ByteArray, key: ByteArray): Boolean {
        if (ack.size < ACK_TAG_SIZE) return false
        val expected = hmacSha256(key, "OK".toByteArray(Charsets.UTF_8)).copyOfRange(0, ACK_TAG_SIZE)
        val decrypted = xorCopy(ack, 0, ACK_TAG_SIZE, key)
        return MessageDigest.isEqual(decrypted, expected)
    }

    fun xorCopy(src: ByteArray, srcOff: Int, length: Int, key: ByteArray): ByteArray {
        val out = ByteArray(length)
        if (key.size == 16) {
            for (i in 0 until length) {
                out[i] = (src[srcOff + i].toInt() xor key[i and 15].toInt()).toByte()
            }
        } else {
            val kLen = key.size
            for (i in 0 until length) {
                out[i] = (src[srcOff + i].toInt() xor key[i % kLen].toInt()).toByte()
            }
        }
        return out
    }

    fun xorInPlace(buf: ByteArray, offset: Int, length: Int, key: ByteArray) {
        if (key.size == 16) {
            val k0 = key[0].toInt(); val k1 = key[1].toInt(); val k2 = key[2].toInt(); val k3 = key[3].toInt()
            val k4 = key[4].toInt(); val k5 = key[5].toInt(); val k6 = key[6].toInt(); val k7 = key[7].toInt()
            val k8 = key[8].toInt(); val k9 = key[9].toInt(); val k10 = key[10].toInt(); val k11 = key[11].toInt()
            val k12 = key[12].toInt(); val k13 = key[13].toInt(); val k14 = key[14].toInt(); val k15 = key[15].toInt()
            var i = 0
            val fastEnd = length and 15.inv()
            while (i < fastEnd) {
                val p = offset + i
                buf[p] = (buf[p].toInt() xor k0).toByte()
                buf[p + 1] = (buf[p + 1].toInt() xor k1).toByte()
                buf[p + 2] = (buf[p + 2].toInt() xor k2).toByte()
                buf[p + 3] = (buf[p + 3].toInt() xor k3).toByte()
                buf[p + 4] = (buf[p + 4].toInt() xor k4).toByte()
                buf[p + 5] = (buf[p + 5].toInt() xor k5).toByte()
                buf[p + 6] = (buf[p + 6].toInt() xor k6).toByte()
                buf[p + 7] = (buf[p + 7].toInt() xor k7).toByte()
                buf[p + 8] = (buf[p + 8].toInt() xor k8).toByte()
                buf[p + 9] = (buf[p + 9].toInt() xor k9).toByte()
                buf[p + 10] = (buf[p + 10].toInt() xor k10).toByte()
                buf[p + 11] = (buf[p + 11].toInt() xor k11).toByte()
                buf[p + 12] = (buf[p + 12].toInt() xor k12).toByte()
                buf[p + 13] = (buf[p + 13].toInt() xor k13).toByte()
                buf[p + 14] = (buf[p + 14].toInt() xor k14).toByte()
                buf[p + 15] = (buf[p + 15].toInt() xor k15).toByte()
                i += 16
            }
            while (i < length) {
                buf[offset + i] = (buf[offset + i].toInt() xor key[i and 15].toInt()).toByte()
                i++
            }
        } else {
            val kLen = key.size
            for (i in 0 until length) {
                buf[offset + i] = (buf[offset + i].toInt() xor key[i % kLen].toInt()).toByte()
            }
        }
    }

    /**
     * Fused single-pass AMIR XOR + RFC 6455 4-byte WebSocket mask copy:
     * dst[dstOff + i] = src[srcOff + i] ^ amirKey[i & 15] ^ mask[i & 3]
     * Eliminates extra buffer pass and allocation on every outgoing WebSocket frame.
     */
    fun fusedXorAndMaskCopy(
        src: ByteArray,
        srcOff: Int,
        dst: ByteArray,
        dstOff: Int,
        length: Int,
        amirKey: ByteArray?,
        m0: Int,
        m1: Int,
        m2: Int,
        m3: Int
    ) {
        if (amirKey == null) {
            var i = 0
            val fastEnd = length and 3.inv()
            while (i < fastEnd) {
                val s = srcOff + i
                val d = dstOff + i
                dst[d] = (src[s].toInt() xor m0).toByte()
                dst[d + 1] = (src[s + 1].toInt() xor m1).toByte()
                dst[d + 2] = (src[s + 2].toInt() xor m2).toByte()
                dst[d + 3] = (src[s + 3].toInt() xor m3).toByte()
                i += 4
            }
            while (i < length) {
                val m = when (i and 3) {
                    0 -> m0; 1 -> m1; 2 -> m2; else -> m3
                }
                dst[dstOff + i] = (src[srcOff + i].toInt() xor m).toByte()
                i++
            }
            return
        }

        if (amirKey.size == 16) {
            val c0 = amirKey[0].toInt() xor m0; val c1 = amirKey[1].toInt() xor m1
            val c2 = amirKey[2].toInt() xor m2; val c3 = amirKey[3].toInt() xor m3
            val c4 = amirKey[4].toInt() xor m0; val c5 = amirKey[5].toInt() xor m1
            val c6 = amirKey[6].toInt() xor m2; val c7 = amirKey[7].toInt() xor m3
            val c8 = amirKey[8].toInt() xor m0; val c9 = amirKey[9].toInt() xor m1
            val c10 = amirKey[10].toInt() xor m2; val c11 = amirKey[11].toInt() xor m3
            val c12 = amirKey[12].toInt() xor m0; val c13 = amirKey[13].toInt() xor m1
            val c14 = amirKey[14].toInt() xor m2; val c15 = amirKey[15].toInt() xor m3
            var i = 0
            val fastEnd = length and 15.inv()
            while (i < fastEnd) {
                val s = srcOff + i
                val d = dstOff + i
                dst[d] = (src[s].toInt() xor c0).toByte()
                dst[d + 1] = (src[s + 1].toInt() xor c1).toByte()
                dst[d + 2] = (src[s + 2].toInt() xor c2).toByte()
                dst[d + 3] = (src[s + 3].toInt() xor c3).toByte()
                dst[d + 4] = (src[s + 4].toInt() xor c4).toByte()
                dst[d + 5] = (src[s + 5].toInt() xor c5).toByte()
                dst[d + 6] = (src[s + 6].toInt() xor c6).toByte()
                dst[d + 7] = (src[s + 7].toInt() xor c7).toByte()
                dst[d + 8] = (src[s + 8].toInt() xor c8).toByte()
                dst[d + 9] = (src[s + 9].toInt() xor c9).toByte()
                dst[d + 10] = (src[s + 10].toInt() xor c10).toByte()
                dst[d + 11] = (src[s + 11].toInt() xor c11).toByte()
                dst[d + 12] = (src[s + 12].toInt() xor c12).toByte()
                dst[d + 13] = (src[s + 13].toInt() xor c13).toByte()
                dst[d + 14] = (src[s + 14].toInt() xor c14).toByte()
                dst[d + 15] = (src[s + 15].toInt() xor c15).toByte()
                i += 16
            }
            while (i < length) {
                val m = when (i and 3) {
                    0 -> m0; 1 -> m1; 2 -> m2; else -> m3
                }
                dst[dstOff + i] = (src[srcOff + i].toInt() xor amirKey[i and 15].toInt() xor m).toByte()
                i++
            }
        } else {
            val kLen = amirKey.size
            for (i in 0 until length) {
                val m = when (i and 3) {
                    0 -> m0; 1 -> m1; 2 -> m2; else -> m3
                }
                dst[dstOff + i] = (src[srcOff + i].toInt() xor amirKey[i % kLen].toInt() xor m).toByte()
            }
        }
    }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun parseIpv4Literal(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
            val n = part.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            bytes[i] = n.toByte()
        }
        return bytes
    }

    fun parseIpv6Literal(host: String): ByteArray? {
        if (!host.contains(':')) return null
        val cleaned = host.trim().removePrefix("[").removeSuffix("]")
        if (cleaned.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' && it != ':' && it != '.' }) {
            return null
        }
        return runCatching {
            val addr = InetAddress.getByName(cleaned)
            if (addr is Inet6Address && addr.address.size == 16) addr.address else null
        }.getOrNull()
    }

    /**
     * Parses a NAT64 /96 IPv6 prefix string (e.g. "2a02:898:146:64::" or "2a02:898:146:64::/96")
     * into its 16-byte IPv6 representation.
     */
    fun parseNat64Prefix96(prefix: String): ByteArray? {
        val raw = prefix.trim()
        if (raw.isEmpty()) return null
        val withoutCidr = if (raw.endsWith("/96", ignoreCase = true)) {
            raw.dropLast(3).trim()
        } else {
            raw
        }
        return parseIpv6Literal(withoutCidr)
    }

    /**
     * Synthesizes an RFC 6052 /96 NAT64 IPv6 address by placing the 4 IPv4 octets
     * into bytes 12..15 of the 16-byte IPv6 prefix (1:1 with ipv4_to_nat64 in AMIR2.1 main.rs).
     */
    fun ipv4ToNat64(prefix96: ByteArray, ipv4: ByteArray): ByteArray {
        require(prefix96.size == 16) { "NAT64 prefix must be 16 bytes" }
        require(ipv4.size == 4) { "IPv4 address must be 4 bytes" }
        val out = prefix96.copyOf()
        System.arraycopy(ipv4, 0, out, 12, 4)
        return out
    }
}
