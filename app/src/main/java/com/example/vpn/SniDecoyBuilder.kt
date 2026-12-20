package com.example.vpn

import com.example.model.SniSpoofConfig
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory

/**
 * Exact Kotlin mirror of the Rust `sni_spoof::build_fake_client_hello` (517-byte TLS 1.3 ClientHello
 * template from ClientHelloMaker) for rootless decoy ClientHello pre-warming on protected sockets.
 */
object SniDecoyBuilder {
    private const val TOTAL_PACKET_LEN = 517
    private const val MAX_SNI_LEN = 219
    private const val DECOY_COOLDOWN_MS = 15_000L

    private val STATIC1 = hexToBytes("1603010200010001fc0303")
    private const val STATIC2: Byte = 0x20
    private val STATIC3 = hexToBytes(
        "0024130213031301c02cc030c02bc02fcca9cca8c024c028c023c027009f009e006b006700ff0100018f0000"
    )
    private val STATIC4 = hexToBytes(
        "000b000403000102000a00160014001d0017001e0019001801000101010201030104002300000010000e000c02683208687474702f312e310016000000170000000d002a0028040305030603080708080809080a080b080408050806040105010601030303010302040205020602002b00050403040303002d00020101003300260024001d0020"
    )
    private val STATIC5 = byteArrayOf(0x00, 0x15)

    private val rng = SecureRandom()
    private val lastSentByKey = ConcurrentHashMap<String, Long>()
    private val decoyExecutor = Executors.newFixedThreadPool(
        2,
        ThreadFactory { r ->
            Thread(r, "palang-sni-decoy").apply { isDaemon = true }
        }
    )

    fun clearCooldownCache() {
        lastSentByKey.clear()
    }

    /**
     * Builds a 517-byte TLS 1.3 ClientHello carrying [targetSni], matching ClientHelloMaker byte-for-byte.
     */
    fun buildClientHello(
        targetSni: String,
        rnd: ByteArray = ByteArray(32).also { rng.nextBytes(it) },
        sessId: ByteArray = ByteArray(32).also { rng.nextBytes(it) },
        keyShare: ByteArray = ByteArray(32).also { rng.nextBytes(it) }
    ): ByteArray? {
        if (rnd.size != 32 || sessId.size != 32 || keyShare.size != 32) return null
        val sni = SniSpoofConfig.normalizeHost(targetSni)
        val sniBytes = sni.toByteArray(Charsets.US_ASCII)
        if (sniBytes.isEmpty() || sniBytes.size > MAX_SNI_LEN) return null

        val sniLen = sniBytes.size
        val padLen = MAX_SNI_LEN - sniLen
        val out = ByteArray(TOTAL_PACKET_LEN)
        var p = 0

        System.arraycopy(STATIC1, 0, out, p, STATIC1.size); p += STATIC1.size
        System.arraycopy(rnd, 0, out, p, 32); p += 32
        out[p++] = STATIC2
        System.arraycopy(sessId, 0, out, p, 32); p += 32
        System.arraycopy(STATIC3, 0, out, p, STATIC3.size); p += STATIC3.size

        val extLen = sniLen + 5
        val listLen = sniLen + 3
        out[p++] = ((extLen ushr 8) and 0xFF).toByte()
        out[p++] = (extLen and 0xFF).toByte()
        out[p++] = ((listLen ushr 8) and 0xFF).toByte()
        out[p++] = (listLen and 0xFF).toByte()
        out[p++] = 0x00
        out[p++] = ((sniLen ushr 8) and 0xFF).toByte()
        out[p++] = (sniLen and 0xFF).toByte()
        System.arraycopy(sniBytes, 0, out, p, sniLen); p += sniLen

        System.arraycopy(STATIC4, 0, out, p, STATIC4.size); p += STATIC4.size
        System.arraycopy(keyShare, 0, out, p, 32); p += 32
        System.arraycopy(STATIC5, 0, out, p, STATIC5.size); p += STATIC5.size

        out[p++] = ((padLen ushr 8) and 0xFF).toByte()
        out[p++] = (padLen and 0xFF).toByte()
        // Remaining padLen bytes are already 0x00 in freshly allocated ByteArray
        return out
    }

    /**
     * Fires a rate-limited, non-blocking decoy ClientHello over a separate protected TCP socket
     * without adding any latency to the real tunnel handshake.
     */
    fun maybeFireAsync(
        address: InetAddress,
        port: Int,
        fakeSni: String,
        socketProtector: ((Socket) -> Boolean)?
    ) {
        val cleanSni = SniSpoofConfig.normalizeHost(fakeSni)
        if (cleanSni.isEmpty()) return
        val key = "${address.hostAddress}|$cleanSni"
        val now = System.currentTimeMillis()
        val prev = lastSentByKey[key]
        if (prev != null && now - prev < DECOY_COOLDOWN_MS) return
        if (lastSentByKey.size > 64) lastSentByKey.clear()
        lastSentByKey[key] = now

        val packet = buildClientHello(cleanSni) ?: return
        runCatching {
            decoyExecutor.execute {
                val sock = Socket()
                try {
                    socketProtector?.invoke(sock)
                    sock.tcpNoDelay = true
                    sock.connect(InetSocketAddress(address, port), 1_500)
                    sock.soTimeout = 500
                    val os = sock.getOutputStream()
                    os.write(packet)
                    os.flush()
                    Thread.sleep(35L)
                } catch (_: Throwable) {
                    // Best-effort decoy; never interfere with the primary tunnel
                } finally {
                    runCatching { sock.close() }
                }
            }
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val n = hex.length / 2
        val out = ByteArray(n)
        for (i in 0 until n) {
            out[i] = ((Character.digit(hex[i * 2], 16) shl 4) or Character.digit(hex[i * 2 + 1], 16)).toByte()
        }
        return out
    }
}
