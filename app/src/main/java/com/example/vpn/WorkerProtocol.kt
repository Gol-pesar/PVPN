package com.example.vpn

import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ThreadLocalRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Exact Kotlin implementation of the worker_client wire protocol from the latest main.rs:
 * - Key derivation: 16-byte nonce XOR repeating UUID UTF-8 bytes
 * - Init frame: nonce(16) || XOR_in_place(body, key) || HMAC-SHA256(key, enc)[0..8]
 * - ACK verification: ack.size >= 16 && XOR_in_place(ack, key)[0..16] == HMAC-SHA256(key, "OK")[0..16]
 * - Data frames: randomized 32KB..64KB chunk sizes, fast in-place 16-byte XOR with repeating key
 */
object WorkerProtocol {
    const val MIN_CHUNK_SIZE = 32_768 // 32 KB (matches MIN_CHUNK in main.rs)
    const val MAX_CHUNK_SIZE = 65_536 // 64 KB (matches MAX_CHUNK in main.rs)
    const val STREAM_BUFFER_SIZE = MAX_CHUNK_SIZE * 2 // 128 KB (matches BufReader/BufWriter capacity)
    const val NONCE_SIZE = 16
    const val KEY_SIZE = 16
    const val INIT_TAG_SIZE = 8
    const val ACK_TAG_SIZE = 16

    private val secureRandom = SecureRandom()

    data class InitFrame(
        val payload: ByteArray,
        val key: ByteArray
    )

    fun randomChunkSize(): Int =
        ThreadLocalRandom.current().nextInt(MIN_CHUNK_SIZE, MAX_CHUNK_SIZE + 1)

    fun generateNonce(): ByteArray {
        val nonce = ByteArray(NONCE_SIZE)
        secureRandom.nextBytes(nonce)
        return nonce
    }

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

    fun buildInitPacket(
        uuid: String,
        host: String,
        port: Int,
        nonce: ByteArray = generateNonce()
    ): InitFrame {
        require(port in 1..65535) { "Invalid port: $port" }
        val key = deriveKey(uuid, nonce)

        val ipv4Bytes = parseIpv4Literal(host)
        val ipv6Bytes = if (ipv4Bytes == null) parseIpv6Literal(host) else null

        val body: ByteArray = when {
            ipv4Bytes != null -> {
                ByteArray(1 + 2 + 1 + 4).also { b ->
                    b[0] = 1
                    b[1] = ((port ushr 8) and 0xFF).toByte()
                    b[2] = (port and 0xFF).toByte()
                    b[3] = 1
                    System.arraycopy(ipv4Bytes, 0, b, 4, 4)
                }
            }
            ipv6Bytes != null -> {
                ByteArray(1 + 2 + 1 + 16).also { b ->
                    b[0] = 1
                    b[1] = ((port ushr 8) and 0xFF).toByte()
                    b[2] = (port and 0xFF).toByte()
                    b[3] = 3
                    System.arraycopy(ipv6Bytes, 0, b, 4, 16)
                }
            }
            else -> {
                val hostBytes = host.toByteArray(Charsets.UTF_8)
                require(hostBytes.size <= 255) { "Host name too long: ${hostBytes.size}" }
                ByteArray(1 + 2 + 1 + 1 + hostBytes.size).also { b ->
                    b[0] = 1
                    b[1] = ((port ushr 8) and 0xFF).toByte()
                    b[2] = (port and 0xFF).toByte()
                    b[3] = 2
                    b[4] = hostBytes.size.toByte()
                    System.arraycopy(hostBytes, 0, b, 5, hostBytes.size)
                }
            }
        }

        xorInPlace(body, 0, body.size, key)
        val macFull = hmacSha256(key, body)
        val out = ByteArray(NONCE_SIZE + body.size + INIT_TAG_SIZE)
        System.arraycopy(nonce, 0, out, 0, NONCE_SIZE)
        System.arraycopy(body, 0, out, NONCE_SIZE, body.size)
        System.arraycopy(macFull, 0, out, NONCE_SIZE + body.size, INIT_TAG_SIZE)
        return InitFrame(payload = out, key = key)
    }

    fun verifyAck(ack: ByteArray, key: ByteArray): Boolean {
        if (ack.size < ACK_TAG_SIZE) return false
        val expected = hmacSha256(key, "OK".toByteArray(Charsets.UTF_8)).copyOfRange(0, ACK_TAG_SIZE)
        val decryptedHead = ack.copyOfRange(0, ACK_TAG_SIZE)
        xorInPlace(decryptedHead, 0, ACK_TAG_SIZE, key)
        return MessageDigest.isEqual(decryptedHead, expected)
    }

    /**
     * Fast in-place 16-byte unrolled XOR mirroring xor_in_place() in main.rs.
     */
    fun xorInPlace(data: ByteArray, offset: Int = 0, length: Int = data.size - offset, key: ByteArray) {
        if (length <= 0) return
        val end = offset + length
        if (key.size == KEY_SIZE) {
            val k0 = key[0].toInt()
            val k1 = key[1].toInt()
            val k2 = key[2].toInt()
            val k3 = key[3].toInt()
            val k4 = key[4].toInt()
            val k5 = key[5].toInt()
            val k6 = key[6].toInt()
            val k7 = key[7].toInt()
            val k8 = key[8].toInt()
            val k9 = key[9].toInt()
            val k10 = key[10].toInt()
            val k11 = key[11].toInt()
            val k12 = key[12].toInt()
            val k13 = key[13].toInt()
            val k14 = key[14].toInt()
            val k15 = key[15].toInt()

            var i = offset
            val limit = end - 16
            while (i <= limit) {
                data[i] = (data[i].toInt() xor k0).toByte()
                data[i + 1] = (data[i + 1].toInt() xor k1).toByte()
                data[i + 2] = (data[i + 2].toInt() xor k2).toByte()
                data[i + 3] = (data[i + 3].toInt() xor k3).toByte()
                data[i + 4] = (data[i + 4].toInt() xor k4).toByte()
                data[i + 5] = (data[i + 5].toInt() xor k5).toByte()
                data[i + 6] = (data[i + 6].toInt() xor k6).toByte()
                data[i + 7] = (data[i + 7].toInt() xor k7).toByte()
                data[i + 8] = (data[i + 8].toInt() xor k8).toByte()
                data[i + 9] = (data[i + 9].toInt() xor k9).toByte()
                data[i + 10] = (data[i + 10].toInt() xor k10).toByte()
                data[i + 11] = (data[i + 11].toInt() xor k11).toByte()
                data[i + 12] = (data[i + 12].toInt() xor k12).toByte()
                data[i + 13] = (data[i + 13].toInt() xor k13).toByte()
                data[i + 14] = (data[i + 14].toInt() xor k14).toByte()
                data[i + 15] = (data[i + 15].toInt() xor k15).toByte()
                i += 16
            }

            var rem = 0
            while (i < end) {
                data[i] = (data[i].toInt() xor key[rem].toInt()).toByte()
                i++
                rem++
            }
        } else {
            val keyLen = key.size
            var idx = 0
            for (i in offset until end) {
                data[i] = (data[i].toInt() xor key[idx % keyLen].toInt()).toByte()
                idx++
            }
        }
    }

    fun xorBytes(input: ByteArray, length: Int = input.size, key: ByteArray): ByteArray {
        val out = input.copyOf(length)
        xorInPlace(out, 0, length, key)
        return out
    }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    /**
     * Parses a dotted IPv4 literal without triggering any DNS lookup.
     */
    fun parseIpv4Literal(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
            val num = part.toIntOrNull() ?: return null
            if (num !in 0..255) return null
            bytes[i] = num.toByte()
        }
        return bytes
    }

    /**
     * Parses a numeric IPv6 literal without triggering DNS lookup.
     */
    fun parseIpv6Literal(host: String): ByteArray? {
        if (!host.contains(':')) return null
        val cleaned = host.trim().removePrefix("[").removeSuffix("]")
        if (cleaned.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' && it != ':' && it != '.' }) {
            return null
        }
        return try {
            val addr = InetAddress.getByName(cleaned)
            if (addr is Inet6Address && addr.address.size == 16) addr.address else null
        } catch (_: Exception) {
            null
        }
    }
}
