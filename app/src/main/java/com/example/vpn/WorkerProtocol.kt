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
            for (i in 0 until length) {
                out[i] = (input[i].toInt() xor key[i and 15].toInt()).toByte()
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
            for (i in 0 until length) {
                buffer[i] = (buffer[i].toInt() xor key[i and 15].toInt()).toByte()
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
