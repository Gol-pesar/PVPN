package com.example.vpn

import java.net.Inet6Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Exact Kotlin implementation of the worker_client wire protocol from main.rs:
 * - Key derivation: 16-byte nonce XOR repeating UUID UTF-8 bytes
 * - Init frame: nonce(16) || XOR(body, key) || HMAC-SHA256(key, enc)[0..8]
 * - ACK verification: XOR(ack, key) == HMAC-SHA256(key, "OK")[0..16]
 * - Data frames: per-frame XOR with repeating 16-byte key starting at offset 0
 */
object WorkerProtocol {
    const val MAX_CHUNK_SIZE = 131_072 // 128 KB (matches MAX_CHUNK in main.rs)
    const val NONCE_SIZE = 16
    const val KEY_SIZE = 16
    const val INIT_TAG_SIZE = 8
    const val ACK_TAG_SIZE = 16

    private val secureRandom = SecureRandom()

    data class InitFrame(
        val payload: ByteArray,
        val key: ByteArray
    )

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

        val enc = xorBytes(body, body.size, key)
        val macFull = hmacSha256(key, enc)
        val out = ByteArray(NONCE_SIZE + enc.size + INIT_TAG_SIZE)
        System.arraycopy(nonce, 0, out, 0, NONCE_SIZE)
        System.arraycopy(enc, 0, out, NONCE_SIZE, enc.size)
        System.arraycopy(macFull, 0, out, NONCE_SIZE + enc.size, INIT_TAG_SIZE)
        return InitFrame(payload = out, key = key)
    }

    fun verifyAck(ack: ByteArray, key: ByteArray): Boolean {
        if (ack.size != ACK_TAG_SIZE) return false
        val expected = hmacSha256(key, "OK".toByteArray(Charsets.UTF_8)).copyOfRange(0, ACK_TAG_SIZE)
        val decrypted = xorBytes(ack, ack.size, key)
        return MessageDigest.isEqual(decrypted, expected)
    }

    fun xorBytes(input: ByteArray, length: Int = input.size, key: ByteArray): ByteArray {
        val out = ByteArray(length)
        if (key.size == 16) {
            val k0 = key[0].toInt(); val k1 = key[1].toInt(); val k2 = key[2].toInt(); val k3 = key[3].toInt()
            val k4 = key[4].toInt(); val k5 = key[5].toInt(); val k6 = key[6].toInt(); val k7 = key[7].toInt()
            val k8 = key[8].toInt(); val k9 = key[9].toInt(); val k10 = key[10].toInt(); val k11 = key[11].toInt()
            val k12 = key[12].toInt(); val k13 = key[13].toInt(); val k14 = key[14].toInt(); val k15 = key[15].toInt()
            var i = 0
            val limit = length and 15.inv()
            while (i < limit) {
                out[i] = (input[i].toInt() xor k0).toByte()
                out[i + 1] = (input[i + 1].toInt() xor k1).toByte()
                out[i + 2] = (input[i + 2].toInt() xor k2).toByte()
                out[i + 3] = (input[i + 3].toInt() xor k3).toByte()
                out[i + 4] = (input[i + 4].toInt() xor k4).toByte()
                out[i + 5] = (input[i + 5].toInt() xor k5).toByte()
                out[i + 6] = (input[i + 6].toInt() xor k6).toByte()
                out[i + 7] = (input[i + 7].toInt() xor k7).toByte()
                out[i + 8] = (input[i + 8].toInt() xor k8).toByte()
                out[i + 9] = (input[i + 9].toInt() xor k9).toByte()
                out[i + 10] = (input[i + 10].toInt() xor k10).toByte()
                out[i + 11] = (input[i + 11].toInt() xor k11).toByte()
                out[i + 12] = (input[i + 12].toInt() xor k12).toByte()
                out[i + 13] = (input[i + 13].toInt() xor k13).toByte()
                out[i + 14] = (input[i + 14].toInt() xor k14).toByte()
                out[i + 15] = (input[i + 15].toInt() xor k15).toByte()
                i += 16
            }
            while (i < length) {
                out[i] = (input[i].toInt() xor key[i and 15].toInt()).toByte()
                i++
            }
        } else {
            val keyLen = key.size
            for (i in 0 until length) {
                out[i] = (input[i].toInt() xor key[i % keyLen].toInt()).toByte()
            }
        }
        return out
    }

    fun xorBytesInPlace(buffer: ByteArray, length: Int = buffer.size, key: ByteArray) {
        if (key.size == 16) {
            val k0 = key[0].toInt(); val k1 = key[1].toInt(); val k2 = key[2].toInt(); val k3 = key[3].toInt()
            val k4 = key[4].toInt(); val k5 = key[5].toInt(); val k6 = key[6].toInt(); val k7 = key[7].toInt()
            val k8 = key[8].toInt(); val k9 = key[9].toInt(); val k10 = key[10].toInt(); val k11 = key[11].toInt()
            val k12 = key[12].toInt(); val k13 = key[13].toInt(); val k14 = key[14].toInt(); val k15 = key[15].toInt()
            var i = 0
            val limit = length and 15.inv()
            while (i < limit) {
                buffer[i] = (buffer[i].toInt() xor k0).toByte()
                buffer[i + 1] = (buffer[i + 1].toInt() xor k1).toByte()
                buffer[i + 2] = (buffer[i + 2].toInt() xor k2).toByte()
                buffer[i + 3] = (buffer[i + 3].toInt() xor k3).toByte()
                buffer[i + 4] = (buffer[i + 4].toInt() xor k4).toByte()
                buffer[i + 5] = (buffer[i + 5].toInt() xor k5).toByte()
                buffer[i + 6] = (buffer[i + 6].toInt() xor k6).toByte()
                buffer[i + 7] = (buffer[i + 7].toInt() xor k7).toByte()
                buffer[i + 8] = (buffer[i + 8].toInt() xor k8).toByte()
                buffer[i + 9] = (buffer[i + 9].toInt() xor k9).toByte()
                buffer[i + 10] = (buffer[i + 10].toInt() xor k10).toByte()
                buffer[i + 11] = (buffer[i + 11].toInt() xor k11).toByte()
                buffer[i + 12] = (buffer[i + 12].toInt() xor k12).toByte()
                buffer[i + 13] = (buffer[i + 13].toInt() xor k13).toByte()
                buffer[i + 14] = (buffer[i + 14].toInt() xor k14).toByte()
                buffer[i + 15] = (buffer[i + 15].toInt() xor k15).toByte()
                i += 16
            }
            while (i < length) {
                buffer[i] = (buffer[i].toInt() xor key[i and 15].toInt()).toByte()
                i++
            }
        } else {
            val keyLen = key.size
            for (i in 0 until length) {
                buffer[i] = (buffer[i].toInt() xor key[i % keyLen].toInt()).toByte()
            }
        }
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
