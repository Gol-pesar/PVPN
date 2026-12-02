package com.example.vpn

import com.example.model.CleanIpProbe
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Built-in Cloudflare Clean IP scanner.
 * Benchmarks real TCP:443 + TLS SNI handshake latency across Cloudflare IPv4 Anycast ranges
 * using protected sockets so scanning works accurately even while the VPN is connected.
 */
object CleanIpScanner {

    private data class CidrRange(val baseIp: Long, val hostMask: Long)

    private val CLOUDFLARE_CIDRS = listOf(
        cidr("104.16.0.0", 13),
        cidr("104.24.0.0", 14),
        cidr("172.64.0.0", 13),
        cidr("162.159.0.0", 16),
        cidr("188.114.96.0", 20),
        cidr("141.101.64.0", 18),
        cidr("198.41.128.0", 17)
    )

    private val SEED_IPS = listOf(
        "172.67.70.244",
        "104.16.132.229",
        "104.17.70.14",
        "188.114.96.1",
        "162.159.135.42",
        "162.159.136.42",
        "104.18.32.7",
        "104.18.33.7",
        "104.21.48.10",
        "172.67.180.12"
    )

    private fun cidr(ip: String, prefixLen: Int): CidrRange {
        val parts = ip.split('.').map { it.toLong() }
        val base = (parts[0] shl 24) or (parts[1] shl 16) or (parts[2] shl 8) or parts[3]
        val hostMask = if (prefixLen >= 32) 0L else (1L shl (32 - prefixLen)) - 1L
        return CidrRange(base and hostMask.inv(), hostMask)
    }

    private fun ipLongToString(ip: Long): String =
        "${(ip ushr 24) and 0xFF}.${(ip ushr 16) and 0xFF}.${(ip ushr 8) and 0xFF}.${ip and 0xFF}"

    fun generateCandidates(totalCount: Int = 36): List<String> {
        val result = LinkedHashSet<String>(totalCount)
        for (seed in SEED_IPS) {
            if (result.size >= totalCount) break
            result.add(seed)
        }
        val rng = Random(System.nanoTime())
        var attempts = 0
        while (result.size < totalCount && attempts < totalCount * 8) {
            attempts++
            val range = CLOUDFLARE_CIDRS[rng.nextInt(CLOUDFLARE_CIDRS.size)]
            val offset = if (range.hostMask > 2L) {
                1L + rng.nextLong(range.hostMask - 1L)
            } else {
                1L
            }
            val candidate = range.baseIp or offset
            val lastOctet = (candidate and 0xFFL).toInt()
            if (lastOctet == 0 || lastOctet == 255) continue
            result.add(ipLongToString(candidate))
        }
        return result.toList()
    }

    suspend fun scanCleanIps(
        sniHost: String = "speed.cloudflare.com",
        totalCandidates: Int = 36,
        concurrency: Int = 8,
        timeoutMs: Int = 2_000,
        onProgress: (tested: Int, total: Int, sortedFound: List<CleanIpProbe>) -> Unit
    ): List<CleanIpProbe> = withContext(Dispatchers.IO) {
        val candidates = generateCandidates(totalCandidates)
        val total = candidates.size
        val tested = AtomicInteger(0)
        val resultsLock = Mutex()
        val found = ArrayList<CleanIpProbe>(total)
        val semaphore = Semaphore(concurrency)
        val cleanSni = sniHost.trim().ifBlank { "speed.cloudflare.com" }

        onProgress(0, total, emptyList())

        coroutineScope {
            candidates.map { ip ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        ensureActive()
                        val rtt = probeTlsHandshakeMs(ip, cleanSni, timeoutMs)
                        val done = tested.incrementAndGet()
                        val snapshot = resultsLock.withLock {
                            if (rtt != null) {
                                found.add(CleanIpProbe(ip = ip, latencyMs = rtt))
                                found.sortBy { it.latencyMs }
                            }
                            found.toList()
                        }
                        onProgress(done, total, snapshot)
                    }
                }
            }.awaitAll()
        }
        found.sortedBy { it.latencyMs }
    }

    private fun probeTlsHandshakeMs(ip: String, sniHost: String, timeoutMs: Int): Long? {
        var raw: Socket? = null
        var tls: SSLSocket? = null
        return try {
            val startNs = System.nanoTime()
            raw = Socket()
            raw.tcpNoDelay = true
            WorkerVpnService.protectSocket(raw)
            raw.connect(InetSocketAddress(ip, 443), timeoutMs)
            raw.soTimeout = timeoutMs

            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            tls = factory.createSocket(raw, sniHost, 443, true) as SSLSocket
            tls.soTimeout = timeoutMs
            runCatching {
                val params = tls.sslParameters
                params.serverNames = listOf(SNIHostName(sniHost))
                tls.sslParameters = params
            }
            tls.startHandshake()
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            elapsedMs
        } catch (_: Exception) {
            null
        } finally {
            runCatching { tls?.close() }
            runCatching { raw?.close() }
        }
    }
}
