package com.example.vpn

import com.example.data.VpnStateStore
import com.example.model.LogLevel
import java.net.Inet6Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom

/**
 * Phantom Anti-DPI /24 Subnet Guard, Real-Throughput Scorer, IPv6 Escape Cache & Auto-SNI Sensor:
 *
 * 1. Tracks health at the /24 IPv4 (or /48 IPv6) SUBNET level — when an ISP throttles or blackholes
 *    a Cloudflare IPv4 prefix, the entire degraded /24 block is quarantined with exponential backoff
 *    (30s -> 60s -> 120s -> 240s) so flows jump immediately to clean prefixes.
 * 2. Scores subnets by REAL sustained throughput (EWMA KB/s) + dial RTT + drop rate, NOT just ping.
 * 3. Builds subnet-diverse racing lists (guaranteeing parallel racers hit DIFFERENT /24 blocks
 *    plus an optional IPv6 Escape Hatch racer when carrier IPv6 is reachable).
 * 4. Caches Auto-Sensing SNI-Split requirements per host (15-min TTL) so native BoringSSL runs at
 *    full zero-copy speed when plain SNI works, and flips instantly to Surgical SNI-Split on RST.
 */
object AntiDpiFlowGuard {

    internal data class SubnetHealth(
        @Volatile var ewmaRttMs: Long = 180L,
        @Volatile var ewmaThroughputKbps: Long = 800L,
        @Volatile var consecutiveFailures: Int = 0,
        @Volatile var prematureDrops: Int = 0,
        @Volatile var quarantineUntilMs: Long = 0L,
        @Volatile var quarantineLevel: Int = 0
    )

    private data class BoolCacheEntry(
        val value: Boolean,
        val expiresAtMs: Long
    )

    /**
     * Curated Cloudflare Anycast IPv4 endpoints spanning 10 distinct AS13335 /16 and /24 blocks.
     * Used only as diversity/failover racers when Clean IP + Subnet Diversity are enabled.
     */
    val DIVERSE_CF_IPV4_EDGES: List<String> = listOf(
        "172.67.70.244",
        "104.16.132.229",
        "104.17.70.14",
        "162.159.135.42",
        "188.114.96.3",
        "104.18.26.201",
        "172.64.147.200",
        "104.21.48.100",
        "104.26.10.228",
        "141.101.120.15"
    )

    /**
     * Curated Cloudflare Anycast IPv6 endpoints for the IPv6 Escape Hatch (bypasses IPv4 CGNAT/DPI).
     */
    val DIVERSE_CF_IPV6_EDGES: List<String> = listOf(
        "2606:4700:4700::1111",
        "2606:4700::6810:84e5",
        "2606:4700::6811:460e"
    )

    /**
     * Official Cloudflare Anycast HTTPS ports (all 6 accept full TLS + HTTP/2 + WebSocket on
     * every Cloudflare Clean IP). Non-443 ports frequently bypass port-443 ISP DPI throttlers!
     */
    val CF_HTTPS_HOP_PORTS: List<Int> = listOf(8443, 2053, 2083, 2087, 2096, 443)

    private const val BASE_QUARANTINE_MS = 30_000L
    private const val MAX_QUARANTINE_MS = 240_000L
    private const val PORT_QUARANTINE_MS = 180_000L
    private const val SNI_SENSE_TTL_MS = 15 * 60_000L
    private const val IPV6_CHECK_TTL_MS = 90_000L
    private const val MIRROR_DECOY_INTERVAL_MS = 90_000L

    private val healthBySubnet = ConcurrentHashMap<String, SubnetHealth>()
    private val sniSplitByHost = ConcurrentHashMap<String, BoolCacheEntry>()
    private val webPreludeUnsupportedByHost = ConcurrentHashMap<String, BoolCacheEntry>()
    private val h2StreamUnsupportedByHost = ConcurrentHashMap<String, BoolCacheEntry>()
    private val frontingUnsupportedByHost = ConcurrentHashMap<String, BoolCacheEntry>()
    private val mirrorDecoyLastAtBySubnet = ConcurrentHashMap<String, Long>()
    private val portQuarantineUntil = ConcurrentHashMap<Int, Long>()
    private val portFailCount = ConcurrentHashMap<Int, Int>()
    @Volatile
    private var ipv6StatusCache: BoolCacheEntry? = null

    fun resetForTest() {
        healthBySubnet.clear()
        sniSplitByHost.clear()
        webPreludeUnsupportedByHost.clear()
        h2StreamUnsupportedByHost.clear()
        frontingUnsupportedByHost.clear()
        mirrorDecoyLastAtBySubnet.clear()
        portQuarantineUntil.clear()
        portFailCount.clear()
        ipv6StatusCache = null
    }

    /**
     * Clears transient /24 subnet & port quarantines on fresh user connect or network switch,
     * while preserving learned fast RTT baselines and per-host capability caches.
     */
    fun clearTransientQuarantines() {
        for (h in healthBySubnet.values) {
            h.quarantineUntilMs = 0L
            h.quarantineLevel = 0
            h.consecutiveFailures = 0
            h.prematureDrops = 0
        }
        portQuarantineUntil.clear()
        portFailCount.clear()
        ipv6StatusCache = null
    }

    /**
     * Normalizes an IPv4 address to its /24 prefix (`a.b.c`) or IPv6 to its first 3 hextets (`/48`).
     */
    fun subnetKey(ip: String): String {
        val clean = ip.trim().removePrefix("[").removeSuffix("]")
        val v4 = AmirProtocol.parseIpv4Literal(clean)
        if (v4 != null) {
            return "${v4[0].toInt() and 0xFF}.${v4[1].toInt() and 0xFF}.${v4[2].toInt() and 0xFF}"
        }
        val v6 = AmirProtocol.parseIpv6Literal(clean)
        if (v6 != null) {
            val h0 = ((v6[0].toInt() and 0xFF) shl 8) or (v6[1].toInt() and 0xFF)
            val h1 = ((v6[2].toInt() and 0xFF) shl 8) or (v6[3].toInt() and 0xFF)
            val h2 = ((v6[4].toInt() and 0xFF) shl 8) or (v6[5].toInt() and 0xFF)
            return "%x:%x:%x".format(h0, h1, h2)
        }
        return clean.lowercase()
    }

    fun isIpv6Literal(ip: String): Boolean {
        val clean = ip.trim().removePrefix("[").removeSuffix("]")
        return clean.contains(':') && AmirProtocol.parseIpv6Literal(clean) != null
    }

    fun isQuarantined(ip: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val h = healthBySubnet[subnetKey(ip)] ?: return false
        return nowMs < h.quarantineUntilMs
    }

    /**
     * Checks whether the device currently has a global non-loopback IPv6 interface AND hasn't
     * failed IPv6 reachability recently. Zero permissions required.
     */
    fun isIpv6EscapeCandidate(nowMs: Long = System.currentTimeMillis()): Boolean {
        val cached = ipv6StatusCache
        if (cached != null && nowMs < cached.expiresAtMs) {
            return cached.value
        }
        val hasGlobalV6 = runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching false
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet6Address &&
                        !addr.isLoopbackAddress &&
                        !addr.isLinkLocalAddress &&
                        !addr.isSiteLocalAddress &&
                        !addr.isMulticastAddress
                    ) {
                        val b0 = addr.address[0].toInt() and 0xFF
                        // Global unicast 2000::/3
                        if ((b0 and 0xE0) == 0x20) return@runCatching true
                    }
                }
            }
            false
        }.getOrDefault(false)
        ipv6StatusCache = BoolCacheEntry(hasGlobalV6, nowMs + IPV6_CHECK_TTL_MS)
        return hasGlobalV6
    }

    fun markIpv6Reachable(reachable: Boolean, nowMs: Long = System.currentTimeMillis()) {
        ipv6StatusCache = BoolCacheEntry(reachable, nowMs + IPV6_CHECK_TTL_MS)
    }

    private fun subnetScore(ip: String): Long {
        val h = healthBySubnet[subnetKey(ip)] ?: return 220L
        // Lower score is better: combine RTT + drop penalty - throughput bonus
        val throughputBonus = (h.ewmaThroughputKbps / 16L).coerceIn(0L, 120L)
        return (h.ewmaRttMs + h.prematureDrops * 300L - throughputBonus).coerceAtLeast(10L)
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
            val h = healthBySubnet[subnetKey(ip)]
            if (adaptiveGuard && h != null && nowMs < h.quarantineUntilMs) {
                quarantined.add(ip)
            } else {
                healthy.add(ip)
            }
        }

        healthy.sortBy { subnetScore(it) }
        quarantined.sortBy { ip -> healthBySubnet[subnetKey(ip)]?.quarantineUntilMs ?: 0L }

        if (healthy.size > 1 && spreadLoad) {
            // Stripe flows across top healthy distinct-subnet candidates to avoid per-IPv4 ISP policers
            val rotateHit = ThreadLocalRandom.current().nextInt(10) < 5
            if (rotateHit) {
                val topBound = minOf(healthy.size, 4)
                val pick = ThreadLocalRandom.current().nextInt(1, topBound)
                val tmp = healthy[0]
                healthy[0] = healthy[pick]
                healthy[pick] = tmp
            }
        }

        return healthy + quarantined
    }

    /**
     * Builds an ordered list of racing endpoints guaranteed to span DISTINCT /24 IPv4 subnets
     * (plus an optional IPv6 Escape Hatch edge when carrier IPv6 is reachable).
     * User-configured Clean IPs always come first unless their /24 subnet is quarantined.
     */
    fun buildDiverseRaceCandidates(
        userCleanIps: List<String>,
        includeDiverseCfPool: Boolean,
        includeIpv6: Boolean,
        adaptiveGuard: Boolean,
        maxCount: Int = 3,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val limit = maxCount.coerceIn(1, 5)
        val combined = LinkedHashSet<String>()
        userCleanIps.forEach { ip ->
            val t = ip.trim()
            if (t.isNotEmpty()) combined.add(t)
        }
        if (includeDiverseCfPool) {
            val offset = ThreadLocalRandom.current().nextInt(DIVERSE_CF_IPV4_EDGES.size)
            for (i in DIVERSE_CF_IPV4_EDGES.indices) {
                combined.add(DIVERSE_CF_IPV4_EDGES[(offset + i) % DIVERSE_CF_IPV4_EDGES.size])
            }
        }

        val orderedV4 = orderEndpoints(
            cleanIps = combined.toList(),
            adaptiveGuard = adaptiveGuard,
            spreadLoad = true,
            nowMs = nowMs
        )

        val picked = mutableListOf<String>()
        val seenSubnets = HashSet<String>()

        // Optional IPv6 Escape Hatch as a parallel racer (only when device has global IPv6)
        val v6Candidate = if (includeIpv6 && isIpv6EscapeCandidate(nowMs)) {
            DIVERSE_CF_IPV6_EDGES.firstOrNull { !adaptiveGuard || !isQuarantined(it, nowMs) }
        } else {
            null
        }

        // First pass: pick healthy IPs from strictly DISTINCT /24 subnets
        for (ip in orderedV4) {
            if (picked.size >= limit) break
            val sk = subnetKey(ip)
            if (seenSubnets.add(sk)) {
                picked.add(ip)
            }
        }
        // Fallback fill if all candidates shared a subnet
        for (ip in orderedV4) {
            if (picked.size >= limit) break
            if (ip !in picked) picked.add(ip)
        }

        if (v6Candidate != null && v6Candidate !in picked) {
            if (picked.size >= limit && picked.size >= 2) {
                // Place IPv6 in racer slot #2 (Happy Eyeballs alongside best IPv4!)
                picked[1] = v6Candidate
            } else {
                picked.add(minOf(1, picked.size), v6Candidate)
            }
        }

        return picked.take(limit)
    }

    /**
     * Hydra Multi-/24 Edge Striping:
     * Assigns each pre-warmed pool slot [slotIndex] a DIFFERENT healthy Cloudflare /24 subnet
     * (and IPv6 on slot #1 when reachable) so parallel app flows never pile onto a single
     * throttled IPv4 edge.
     */
    fun pickHydraSlotCandidates(
        slotIndex: Int,
        userCleanIps: List<String>,
        includeDiverseCfPool: Boolean,
        includeIpv6: Boolean,
        adaptiveGuard: Boolean,
        maxCount: Int = 2,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val combined = LinkedHashSet<String>()
        userCleanIps.forEach { ip ->
            val t = ip.trim()
            if (t.isNotEmpty()) combined.add(t)
        }
        if (includeDiverseCfPool) {
            DIVERSE_CF_IPV4_EDGES.forEach { combined.add(it) }
        }

        // Deterministic ordering (spreadLoad = false) so pool slots 0, 1, 2, ...
        // strictly rotate across DISTINCT healthy /24 subnets without random collisions.
        val orderedV4 = orderEndpoints(
            cleanIps = combined.toList(),
            adaptiveGuard = adaptiveGuard,
            spreadLoad = false,
            nowMs = nowMs
        )

        val distinctRing = mutableListOf<String>()
        val seenSubnets = HashSet<String>()
        for (ip in orderedV4) {
            if (distinctRing.size >= 6) break
            if (seenSubnets.add(subnetKey(ip))) {
                distinctRing.add(ip)
            }
        }
        if (includeIpv6 && isIpv6EscapeCandidate(nowMs)) {
            val v6 = DIVERSE_CF_IPV6_EDGES.firstOrNull { !adaptiveGuard || !isQuarantined(it, nowMs) }
            if (v6 != null && seenSubnets.add(subnetKey(v6))) {
                distinctRing.add(minOf(1, distinctRing.size), v6)
            }
        }
        if (distinctRing.isEmpty()) {
            distinctRing.addAll(orderedV4.take(5))
        }
        if (distinctRing.size <= 1) return distinctRing

        val start = ((slotIndex % distinctRing.size) + distinctRing.size) % distinctRing.size
        val rotated = ArrayList<String>(distinctRing.size)
        for (i in distinctRing.indices) {
            rotated.add(distinctRing[(start + i) % distinctRing.size])
        }
        return rotated.take(maxCount.coerceIn(1, distinctRing.size))
    }

    fun recordSuccess(ip: String, rttMs: Long) {
        val safeRtt = rttMs.coerceAtLeast(1L)
        val h = healthBySubnet.computeIfAbsent(subnetKey(ip)) { SubnetHealth(ewmaRttMs = safeRtt) }
        h.ewmaRttMs = ((h.ewmaRttMs * 3L + safeRtt) / 4L).coerceAtLeast(1L)
        h.consecutiveFailures = 0
        if (h.prematureDrops > 0) {
            h.prematureDrops = (h.prematureDrops - 1).coerceAtLeast(0)
        }
        if (h.quarantineLevel > 0) {
            h.quarantineLevel = (h.quarantineLevel - 1).coerceAtLeast(0)
        }
        if (isIpv6Literal(ip)) {
            markIpv6Reachable(true)
        }
    }

    /**
     * Feeds real observed stream throughput back into the /24 subnet scorer.
     * Detects "low-ping, heavily-throttled" Iranian ISP IPv4 policers that ping tests miss!
     */
    fun recordThroughputSample(
        ip: String?,
        bytesTransferred: Long,
        durationMs: Long,
        adaptiveGuard: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (!adaptiveGuard || ip.isNullOrBlank() || durationMs < 1_200L || bytesTransferred < 16_384L) return
        val kbps = ((bytesTransferred * 1_000L) / durationMs) / 1_024L
        val h = healthBySubnet.computeIfAbsent(subnetKey(ip)) { SubnetHealth() }
        h.ewmaThroughputKbps = ((h.ewmaThroughputKbps * 3L + kbps) / 4L).coerceAtLeast(1L)
        // If a subnet consistently throttles active transfers below 35 KB/s, penalize and quarantine
        if (durationMs >= 3_500L && kbps < 35L) {
            h.ewmaRttMs = (h.ewmaRttMs + 280L).coerceAtMost(8_000L)
            h.prematureDrops++
            if (h.prematureDrops >= 2) {
                quarantineSubnet(ip, h, "throttled /24 (${kbps} KB/s)", nowMs)
            }
        }
    }

    /**
     * Active Stall-Breaker signal: invoked when a live session transmits >=32 KB with zero RX
     * for >6s (classic ISP silent drop / token-bucket blackhole). Quarantines the /24 subnet
     * immediately so pooled sockets on that edge are evicted.
     */
    fun recordStallEvent(
        ip: String?,
        reason: String,
        adaptiveGuard: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!adaptiveGuard || ip.isNullOrBlank()) return false
        val h = healthBySubnet.computeIfAbsent(subnetKey(ip)) { SubnetHealth() }
        h.ewmaRttMs = (h.ewmaRttMs + 700L).coerceAtMost(10_000L)
        h.ewmaThroughputKbps = (h.ewmaThroughputKbps / 2L).coerceAtLeast(1L)
        quarantineSubnet(ip, h, reason, nowMs)
        return true
    }

    fun recordDialFailure(
        ip: String,
        adaptiveGuard: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (isIpv6Literal(ip)) {
            // Do not waste subsequent dials if carrier dropped IPv6
            markIpv6Reachable(false, nowMs)
        }
        val h = healthBySubnet.computeIfAbsent(subnetKey(ip)) { SubnetHealth() }
        h.ewmaRttMs = (h.ewmaRttMs + 1_200L).coerceAtMost(10_000L)
        h.consecutiveFailures++
        if (adaptiveGuard && h.consecutiveFailures >= 2) {
            quarantineSubnet(ip, h, "dial failures (${h.consecutiveFailures})", nowMs)
            return true
        }
        return false
    }

    /**
     * Reports an unexpected mid-stream socket drop/stall.
     * Quarantines the ENTIRE /24 subnet when young/low-volume flows repeatedly stall or RST.
     */
    fun recordMidStreamDrop(
        ip: String?,
        sessionAgeMs: Long,
        bytesTransferred: Long,
        adaptiveGuard: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!adaptiveGuard || ip.isNullOrBlank()) return false
        val looksLikeBlackhole = (sessionAgeMs in 600L..32_000L && bytesTransferred < 512L * 1024L) ||
            (sessionAgeMs > 7_000L && bytesTransferred == 0L)
        if (!looksLikeBlackhole) return false

        val h = healthBySubnet.computeIfAbsent(subnetKey(ip)) { SubnetHealth() }
        h.prematureDrops++
        h.ewmaRttMs = (h.ewmaRttMs + 450L).coerceAtMost(10_000L)
        if (h.prematureDrops >= 2) {
            quarantineSubnet(ip, h, "mid-stream /24 blackhole (${h.prematureDrops})", nowMs)
            return true
        }
        return false
    }

    private fun quarantineSubnet(ip: String, h: SubnetHealth, reason: String, nowMs: Long) {
        val shift = h.quarantineLevel.coerceIn(0, 3)
        val durationMs = (BASE_QUARANTINE_MS shl shift).coerceAtMost(MAX_QUARANTINE_MS)
        h.quarantineUntilMs = nowMs + durationMs
        h.quarantineLevel = (h.quarantineLevel + 1).coerceAtMost(4)
        h.consecutiveFailures = 0
        h.prematureDrops = 0
        val sk = subnetKey(ip)
        VpnStateStore.recordIpQuarantine()
        VpnStateStore.log(
            LogLevel.WARN,
            "PHANTOM",
            "Quarantined /24 subnet $sk.x for ${durationMs / 1000}s ($reason)"
        )
    }

    fun isSniSplitRequired(hostKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = sniSplitByHost[hostKey] ?: return false
        if (nowMs >= entry.expiresAtMs) {
            sniSplitByHost.remove(hostKey)
            return false
        }
        return entry.value
    }

    fun markSniSplitRequired(
        hostKey: String,
        required: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (sniSplitByHost.size > 64) sniSplitByHost.clear()
        sniSplitByHost[hostKey] = BoolCacheEntry(
            value = required,
            expiresAtMs = nowMs + SNI_SENSE_TTL_MS
        )
    }

    fun isWebPreludeUnsupported(hostKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = webPreludeUnsupportedByHost[hostKey] ?: return false
        if (nowMs >= entry.expiresAtMs) {
            webPreludeUnsupportedByHost.remove(hostKey)
            return false
        }
        return entry.value
    }

    fun markWebPreludeUnsupported(
        hostKey: String,
        unsupported: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (webPreludeUnsupportedByHost.size > 64) webPreludeUnsupportedByHost.clear()
        webPreludeUnsupportedByHost[hostKey] = BoolCacheEntry(
            value = unsupported,
            expiresAtMs = nowMs + SNI_SENSE_TTL_MS
        )
    }

    fun isH2StreamUnsupported(hostKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = h2StreamUnsupportedByHost[hostKey] ?: return false
        if (nowMs >= entry.expiresAtMs) {
            h2StreamUnsupportedByHost.remove(hostKey)
            return false
        }
        return entry.value
    }

    fun markH2StreamUnsupported(
        hostKey: String,
        unsupported: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (h2StreamUnsupportedByHost.size > 64) h2StreamUnsupportedByHost.clear()
        h2StreamUnsupportedByHost[hostKey] = BoolCacheEntry(
            value = unsupported,
            expiresAtMs = nowMs + SNI_SENSE_TTL_MS
        )
    }

    fun isFrontingUnsupported(hostKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = frontingUnsupportedByHost[hostKey] ?: return false
        if (nowMs >= entry.expiresAtMs) {
            frontingUnsupportedByHost.remove(hostKey)
            return false
        }
        return entry.value
    }

    fun markFrontingUnsupported(
        hostKey: String,
        unsupported: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (frontingUnsupportedByHost.size > 64) frontingUnsupportedByHost.clear()
        frontingUnsupportedByHost[hostKey] = BoolCacheEntry(
            value = unsupported,
            expiresAtMs = nowMs + SNI_SENSE_TTL_MS
        )
    }

    /**
     * Atomically claims a Mirror-Decoy warmup slot for the /24 subnet of [ip] (at most once
     * every 90 seconds per Cloudflare /24 prefix) so background Speedtest TLSv1.3 decoy
     * handshakes blend the flow without ever flooding carrier NAT tables.
     */
    fun tryClaimMirrorDecoySlot(ip: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val key = subnetKey(ip)
        if (key.isEmpty()) return false
        if (mirrorDecoyLastAtBySubnet.size > 64) mirrorDecoyLastAtBySubnet.clear()
        var claimed = false
        mirrorDecoyLastAtBySubnet.compute(key) { _, prev ->
            if (prev == null || (nowMs - prev) >= MIRROR_DECOY_INTERVAL_MS) {
                claimed = true
                nowMs
            } else {
                prev
            }
        }
        return claimed
    }

    fun isPortQuarantined(port: Int, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (port == 443) return false // Never quarantine fallback port 443
        val until = portQuarantineUntil[port] ?: return false
        if (nowMs >= until) {
            portQuarantineUntil.remove(port)
            return false
        }
        return true
    }

    fun recordPortSuccess(port: Int) {
        portFailCount[port] = 0
        portQuarantineUntil.remove(port)
    }

    fun recordPortFailure(port: Int, nowMs: Long = System.currentTimeMillis()) {
        if (port == 443) return
        val fails = (portFailCount[port] ?: 0) + 1
        portFailCount[port] = fails
        if (fails >= 2) {
            portQuarantineUntil[port] = nowMs + PORT_QUARANTINE_MS
            portFailCount[port] = 0
        }
    }

    /**
     * Picks a non-quarantined Cloudflare HTTPS port for Hydra pool slot [slotIndex].
     * Spreads pool slots across `8443, 2053, 2083, 2087, 2096, 443` so parallel flows escape
     * port-443 ISP stateful DPI tables! Automatically falls back to [defaultPort] if non-443
     * ports are blocked on the current carrier or if [defaultPort] is already non-443.
     */
    fun pickHopPortForSlot(
        slotIndex: Int,
        defaultPort: Int,
        multiPortEnabled: Boolean,
        isTls: Boolean,
        viaCleanIp: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (!multiPortEnabled || !isTls || !viaCleanIp || defaultPort != 443) {
            return defaultPort
        }
        val healthy = CF_HTTPS_HOP_PORTS.filter { !isPortQuarantined(it, nowMs) }
        if (healthy.isEmpty()) return defaultPort
        return healthy[slotIndex.coerceAtLeast(0) % healthy.size]
    }

    /**
     * Picks up to [count] distinct Cloudflare HTTPS ports for parallel racing — ALWAYS ensuring
     * [defaultPort] (`443`) is present as a safety net while racing non-443 ports (`8443`, `2053`, etc.)!
     */
    fun pickHopPortsForRace(
        defaultPort: Int,
        count: Int,
        multiPortEnabled: Boolean,
        isTls: Boolean,
        viaCleanIp: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): List<Int> {
        val safeCount = count.coerceAtLeast(1)
        if (!multiPortEnabled || !isTls || !viaCleanIp || defaultPort != 443) {
            return List(safeCount) { defaultPort }
        }
        val healthyAlt = CF_HTTPS_HOP_PORTS.filter { it != defaultPort && !isPortQuarantined(it, nowMs) }
        if (healthyAlt.isEmpty()) {
            return List(safeCount) { defaultPort }
        }
        val startOffset = ThreadLocalRandom.current().nextInt(healthyAlt.size)
        val out = ArrayList<Int>(safeCount)
        // Racer 0 gets a rotated non-443 CF HTTPS port; Racer 1 always keeps 443 safety net; Racer 2 gets another non-443 port!
        out.add(healthyAlt[startOffset % healthyAlt.size])
        if (safeCount >= 2) out.add(defaultPort)
        for (i in 2 until safeCount) {
            out.add(healthyAlt[(startOffset + i - 1) % healthyAlt.size])
        }
        return out
    }
}
