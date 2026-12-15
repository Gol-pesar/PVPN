package com.example.vpn

import com.example.data.VpnStateStore
import com.example.model.LogLevel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom

/**
 * Adaptive Cloudflare IPv4 Anti-DPI Flow Guard:
 *
 * 1. Tracks per-Clean-IP EWMA dial latency, consecutive failures, and mid-stream silent drops
 *    (classic ISP Cloudflare IPv4 flow throttling / blackholing where handshakes pass but
 *    streams freeze or drop after a few kilobytes).
 * 2. Automatically quarantines degraded/blackholed IPv4 Clean IPs with exponential backoff
 *    (25s -> 50s -> 100s -> 180s) and rotates new flows onto healthy Clean IPs.
 * 3. Stripes concurrent flows across the top healthy Clean IPs so no single IPv4 destination
 *    triggers per-IP ISP rate limiters.
 * 4. Caches per-host same-socket HTTP/1.1 Keep-Alive warmup capability so unsupported origins
 *    fail over cleanly with zero wasted RTTs.
 */
object AntiDpiFlowGuard {

    internal data class EndpointHealth(
        @Volatile var ewmaRttMs: Long = 200L,
        @Volatile var consecutiveFailures: Int = 0,
        @Volatile var prematureDrops: Int = 0,
        @Volatile var quarantineUntilMs: Long = 0L,
        @Volatile var quarantineLevel: Int = 0
    )

    private data class WarmupCapEntry(
        val supported: Boolean,
        val expiresAtMs: Long
    )

    private const val BASE_QUARANTINE_MS = 25_000L
    private const val MAX_QUARANTINE_MS = 180_000L
    private const val WARMUP_CAP_TTL_MS = 5 * 60_000L

    private val healthByIp = ConcurrentHashMap<String, EndpointHealth>()
    private val warmupCapByHost = ConcurrentHashMap<String, WarmupCapEntry>()

    fun resetForTest() {
        healthByIp.clear()
        warmupCapByHost.clear()
    }

    fun isQuarantined(ip: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val h = healthByIp[ip] ?: return false
        return nowMs < h.quarantineUntilMs
    }

    fun orderEndpoints(
        cleanIps: List<String>,
        adaptiveGuard: Boolean,
        spreadLoad: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        if (cleanIps.size <= 1) return cleanIps

        val healthy = mutableListOf<String>()
        val quarantined = mutableListOf<String>()
        for (ip in cleanIps) {
            val h = healthByIp[ip]
            if (adaptiveGuard && h != null && nowMs < h.quarantineUntilMs) {
                quarantined.add(ip)
            } else {
                healthy.add(ip)
            }
        }

        healthy.sortBy { ip ->
            val h = healthByIp[ip]
            if (h == null) 200L else h.ewmaRttMs + h.prematureDrops * 250L
        }
        quarantined.sortBy { ip -> healthByIp[ip]?.quarantineUntilMs ?: 0L }

        // Multi-IPv4 flow striping: spread connections across top healthy Clean IPs
        // to avoid tripping per-IPv4 ISP stateful byte-quota shapers.
        if (healthy.size > 1) {
            val rotateHit = when {
                spreadLoad && adaptiveGuard -> ThreadLocalRandom.current().nextInt(10) < 6 // 60% stripe across top 4
                spreadLoad -> ThreadLocalRandom.current().nextInt(5) < 2 // 40% stripe
                else -> ThreadLocalRandom.current().nextInt(5) == 0 // 20% probe
            }
            if (rotateHit) {
                val topBound = minOf(healthy.size, if (spreadLoad) 4 else healthy.size)
                val pick = ThreadLocalRandom.current().nextInt(1, topBound)
                val tmp = healthy[0]
                healthy[0] = healthy[pick]
                healthy[pick] = tmp
            }
        }

        return healthy + quarantined
    }

    fun recordSuccess(ip: String, rttMs: Long) {
        val safeRtt = rttMs.coerceAtLeast(1L)
        val h = healthByIp.computeIfAbsent(ip) { EndpointHealth(ewmaRttMs = safeRtt) }
        h.ewmaRttMs = ((h.ewmaRttMs * 3L + safeRtt) / 4L).coerceAtLeast(1L)
        h.consecutiveFailures = 0
        if (h.prematureDrops > 0) {
            h.prematureDrops = (h.prematureDrops - 1).coerceAtLeast(0)
        }
        if (h.quarantineLevel > 0) {
            h.quarantineLevel = (h.quarantineLevel - 1).coerceAtLeast(0)
        }
    }

    fun recordDialFailure(
        ip: String,
        adaptiveGuard: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val h = healthByIp.computeIfAbsent(ip) { EndpointHealth() }
        h.ewmaRttMs = (h.ewmaRttMs + 1_500L).coerceAtMost(10_000L)
        h.consecutiveFailures++
        if (adaptiveGuard && h.consecutiveFailures >= 2) {
            quarantineEndpoint(ip, h, "dial failures (${h.consecutiveFailures})", nowMs)
            return true
        }
        return false
    }

    /**
     * Reports an unexpected mid-stream socket drop/stall.
     * If a Clean IP repeatedly drops young/low-volume flows (classic ISP IPv4 blackhole/RST),
     * quarantines that IP immediately so subsequent flows migrate to clean edges.
     */
    fun recordMidStreamDrop(
        ip: String?,
        sessionAgeMs: Long,
        bytesTransferred: Long,
        adaptiveGuard: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!adaptiveGuard || ip.isNullOrBlank()) return false
        val looksLikeBlackhole = (sessionAgeMs in 800L..28_000L && bytesTransferred < 384L * 1024L) ||
            (sessionAgeMs > 8_000L && bytesTransferred == 0L)
        if (!looksLikeBlackhole) return false

        val h = healthByIp.computeIfAbsent(ip) { EndpointHealth() }
        h.prematureDrops++
        h.ewmaRttMs = (h.ewmaRttMs + 450L).coerceAtMost(10_000L)
        if (h.prematureDrops >= 2) {
            quarantineEndpoint(ip, h, "mid-stream IPv4 drops (${h.prematureDrops})", nowMs)
            return true
        }
        return false
    }

    private fun quarantineEndpoint(ip: String, h: EndpointHealth, reason: String, nowMs: Long) {
        val shift = h.quarantineLevel.coerceIn(0, 3)
        val durationMs = (BASE_QUARANTINE_MS shl shift).coerceAtMost(MAX_QUARANTINE_MS)
        h.quarantineUntilMs = nowMs + durationMs
        h.quarantineLevel = (h.quarantineLevel + 1).coerceAtMost(4)
        h.consecutiveFailures = 0
        h.prematureDrops = 0
        VpnStateStore.recordIpQuarantine()
        VpnStateStore.log(
            LogLevel.WARN,
            "ANTIDPI",
            "Quarantined throttled IP $ip for ${durationMs / 1000}s ($reason)"
        )
    }

    fun isSameSocketWarmupAllowed(hostKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = warmupCapByHost[hostKey] ?: return true
        if (nowMs >= entry.expiresAtMs) {
            warmupCapByHost.remove(hostKey)
            return true
        }
        return entry.supported
    }

    fun markSameSocketWarmupResult(
        hostKey: String,
        supported: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (warmupCapByHost.size > 64) warmupCapByHost.clear()
        warmupCapByHost[hostKey] = WarmupCapEntry(
            supported = supported,
            expiresAtMs = nowMs + WARMUP_CAP_TTL_MS
        )
    }
}
