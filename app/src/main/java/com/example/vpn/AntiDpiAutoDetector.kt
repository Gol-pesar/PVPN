package com.example.vpn

import com.example.data.VpnStateStore
import com.example.model.AutoDetectProbeResult
import com.example.model.AutoDetectScanState
import com.example.model.LogLevel
import com.example.model.TlsFragmentConfig
import com.example.model.TlsFragmentMode
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import com.example.model.WebCamouflageConfig
import com.example.model.WebCamouflageLevel
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicInteger

/**
 * Automatic Anti-DPI Strategy Detector:
 *
 * Probes 5 distinct real-world transport strategies in parallel for actual end-to-end tunnel
 * ping (real AMIR/AMIR2 handshake + HMAC ACK, optionally verified with live HTTPS 204):
 *   1. Direct Native BoringSSL (Fastest baseline — zero fragmentation)
 *   2. Phantom Race (/24 Subnet Diversity + IPv6 Escape, Native BoringSSL)
 *   3. Surgical SNI-Split (2-Record SNI Split + Phantom Race)
 *   4. TLS Hello Fragment (12-36B, 2-6ms) + Phantom Race
 *   5. TCP Segment Fragment (16-48B, 2-6ms) + Phantom Race
 *
 * Picks the fastest reachable mode (preferring native BoringSSL when latencies are within 45ms
 * for maximum throughput) and caches the winner for instant subsequent connects.
 */
object AntiDpiAutoDetector {

    data class StrategySpec(
        val id: String,
        val labelEn: String,
        val labelFa: String,
        val isNativeFastPath: Boolean,
        val webCamouflage: WebCamouflageConfig,
        val tlsFragment: TlsFragmentConfig
    )

    private data class CachedWinner(
        val winner: AutoDetectProbeResult,
        val expiresAtMs: Long
    )

    private const val CACHE_TTL_MS = 10 * 60_000L
    private val winnerCache = ConcurrentHashMap<String, CachedWinner>()

    fun clearCache() {
        winnerCache.clear()
    }

    fun getCachedWinner(profileId: String, nowMs: Long = System.currentTimeMillis()): AutoDetectProbeResult? {
        val entry = winnerCache[profileId] ?: return null
        if (nowMs >= entry.expiresAtMs) {
            winnerCache.remove(profileId)
            return null
        }
        return entry.winner
    }

    fun cacheWinner(profileId: String, winner: AutoDetectProbeResult, nowMs: Long = System.currentTimeMillis()) {
        winnerCache[profileId] = CachedWinner(winner, nowMs + CACHE_TTL_MS)
    }

    fun invalidateWinner(profileId: String) {
        winnerCache.remove(profileId)
    }

    fun buildStrategySpecs(): List<StrategySpec> = listOf(
        StrategySpec(
            id = "phantom_race",
            labelEn = "Phantom Race (/24 + IPv6)",
            labelFa = "مسابقه فانتوم (/24 + IPv6)",
            isNativeFastPath = true,
            webCamouflage = WebCamouflageConfig(
                enabled = true,
                level = WebCamouflageLevel.BALANCED,
                hedgedRace = true,
                subnetDiversity = true,
                ipv6Escape = true,
                sniSurgicalSplit = true,
                forceSniSplit = false,
                adaptiveIpQuarantine = true,
                shapePackets = true,
                recycleIdlePool = true,
                sendCoverTraffic = false
            ),
            tlsFragment = TlsFragmentConfig(enabled = false)
        ),
        StrategySpec(
            id = "direct_native",
            labelEn = "Direct Native (Fastest)",
            labelFa = "مستقیم بومی (سریع‌ترین)",
            isNativeFastPath = true,
            webCamouflage = WebCamouflageConfig(enabled = false),
            tlsFragment = TlsFragmentConfig(enabled = false)
        ),
        StrategySpec(
            id = "sni_split",
            labelEn = "Surgical SNI Split + Race",
            labelFa = "برش جراحی SNI + مسابقه",
            isNativeFastPath = false,
            webCamouflage = WebCamouflageConfig(
                enabled = true,
                level = WebCamouflageLevel.STRICT,
                hedgedRace = true,
                subnetDiversity = true,
                ipv6Escape = true,
                sniSurgicalSplit = true,
                forceSniSplit = true,
                adaptiveIpQuarantine = true,
                shapePackets = true,
                recycleIdlePool = true,
                sendCoverTraffic = false
            ),
            tlsFragment = TlsFragmentConfig(enabled = false)
        ),
        StrategySpec(
            id = "tls_hello_frag",
            labelEn = "TLS Hello Frag (12-36B) + Race",
            labelFa = "فرگمنت TLS Hello + مسابقه",
            isNativeFastPath = false,
            webCamouflage = WebCamouflageConfig(
                enabled = true,
                level = WebCamouflageLevel.BALANCED,
                hedgedRace = true,
                subnetDiversity = true,
                ipv6Escape = true,
                sniSurgicalSplit = false,
                forceSniSplit = false,
                adaptiveIpQuarantine = true,
                shapePackets = true,
                recycleIdlePool = true,
                sendCoverTraffic = false
            ),
            tlsFragment = TlsFragmentConfig(
                enabled = true,
                mode = TlsFragmentMode.TLS_HELLO,
                lengthMin = 12,
                lengthMax = 36,
                intervalMinMs = 2,
                intervalMaxMs = 6
            )
        ),
        StrategySpec(
            id = "tcp_seg_frag",
            labelEn = "TCP Segment Frag (16-48B) + Race",
            labelFa = "فرگمنت TCP Segment + مسابقه",
            isNativeFastPath = false,
            webCamouflage = WebCamouflageConfig(
                enabled = true,
                level = WebCamouflageLevel.BALANCED,
                hedgedRace = true,
                subnetDiversity = true,
                ipv6Escape = true,
                sniSurgicalSplit = false,
                forceSniSplit = false,
                adaptiveIpQuarantine = true,
                shapePackets = true,
                recycleIdlePool = true,
                sendCoverTraffic = false
            ),
            tlsFragment = TlsFragmentConfig(
                enabled = true,
                mode = TlsFragmentMode.TCP_SEGMENT,
                lengthMin = 16,
                lengthMax = 48,
                intervalMinMs = 2,
                intervalMaxMs = 6
            )
        )
    )

    /**
     * Picks the best reachable strategy from [results].
     * Prefers native BoringSSL fast paths (`phantom_race`, `direct_native`) when within 45ms
     * of a heavier fragmented strategy so real download speed is maximized.
     */
    fun selectBestWinner(results: List<AutoDetectProbeResult>): AutoDetectProbeResult? {
        val reachable = results.filter { it.isReachable }
        if (reachable.isEmpty()) return null
        val specsById = buildStrategySpecs().associateBy { it.id }
        val absoluteMin = reachable.minOf { it.latencyMs!! }
        val fastNative = reachable
            .filter { specsById[it.id]?.isNativeFastPath == true && (it.latencyMs!! - absoluteMin) <= 45L }
            .minByOrNull { it.latencyMs!! }
        return fastNative ?: reachable.minByOrNull { it.latencyMs!! }
    }

    /**
     * Runs real end-to-end ping probes across all 5 transport strategies in parallel (3 workers)
     * and returns the winning [AutoDetectProbeResult] (or null if none succeeded).
     */
    fun detectBestStrategy(
        profile: VpnProfile,
        upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
        socketProtector: ((Socket) -> Boolean)? = { WorkerVpnService.protectSocket(it) },
        isCancelled: () -> Boolean = { false },
        onProgress: (AutoDetectScanState) -> Unit = {},
        customProbeFn: ((StrategySpec) -> Result<com.example.model.PingResult>)? = null
    ): AutoDetectProbeResult? {
        val specs = buildStrategySpecs()
        val resultsByIdx = arrayOfNulls<AutoDetectProbeResult>(specs.size)
        val completedCount = AtomicInteger(0)

        onProgress(
            AutoDetectScanState(
                isScanning = true,
                completed = 0,
                total = specs.size,
                results = emptyList(),
                winner = null
            )
        )

        val pool = Executors.newFixedThreadPool(minOf(3, specs.size))
        val futures = mutableListOf<Future<*>>()
        try {
            for ((index, spec) in specs.withIndex()) {
                futures.add(
                    pool.submit {
                        if (isCancelled()) return@submit
                        val res = try {
                            if (customProbeFn != null) {
                                customProbeFn(spec)
                            } else {
                                val dialer = DirectAmirDialer(
                                    socketProtector = socketProtector,
                                    upstreamProxy = upstreamProxy,
                                    tlsFragment = spec.tlsFragment,
                                    webCamouflage = spec.webCamouflage
                                )
                                dialer.measureLatency(profile)
                            }
                        } catch (t: Throwable) {
                            Result.failure(t)
                        }

                        val probe = res.fold(
                            onSuccess = { ping ->
                                AutoDetectProbeResult(
                                    id = spec.id,
                                    labelEn = spec.labelEn,
                                    labelFa = spec.labelFa,
                                    webCamouflage = spec.webCamouflage,
                                    tlsFragment = spec.tlsFragment,
                                    latencyMs = ping.latencyMs,
                                    routeLabel = ping.endpoint
                                )
                            },
                            onFailure = { err ->
                                AutoDetectProbeResult(
                                    id = spec.id,
                                    labelEn = spec.labelEn,
                                    labelFa = spec.labelFa,
                                    webCamouflage = spec.webCamouflage,
                                    tlsFragment = spec.tlsFragment,
                                    latencyMs = null,
                                    error = err.message ?: "Timeout"
                                )
                            }
                        )

                        synchronized(resultsByIdx) {
                            resultsByIdx[index] = probe
                            val done = completedCount.incrementAndGet()
                            val snapshot = resultsByIdx.filterNotNull()
                                .sortedWith(compareBy<AutoDetectProbeResult> { !it.isReachable }.thenBy { it.latencyMs ?: Long.MAX_VALUE })
                            val bestSoFar = selectBestWinner(snapshot)
                            onProgress(
                                AutoDetectScanState(
                                    isScanning = done < specs.size && !isCancelled(),
                                    completed = done,
                                    total = specs.size,
                                    results = snapshot,
                                    winner = bestSoFar
                                )
                            )
                        }
                    }
                )
            }

            for (f in futures) {
                runCatching { f.get() }
            }
        } finally {
            pool.shutdownNow()
        }

        val finalList = resultsByIdx.filterNotNull()
            .sortedWith(compareBy<AutoDetectProbeResult> { !it.isReachable }.thenBy { it.latencyMs ?: Long.MAX_VALUE })
        val winner = selectBestWinner(finalList)

        if (winner != null) {
            cacheWinner(profile.id, winner)
            VpnStateStore.setDetectedModeLabel("${winner.labelEn} (${winner.latencyMs}ms)")
            VpnStateStore.log(
                LogLevel.SUCCESS,
                "AUTO",
                "Auto-Detect selected '${winner.labelEn}' (${winner.latencyMs}ms via ${winner.routeLabel})"
            )
        } else {
            VpnStateStore.log(
                LogLevel.WARN,
                "AUTO",
                "Auto-Detect found no reachable transport mode for ${profile.name}"
            )
        }

        onProgress(
            AutoDetectScanState(
                isScanning = false,
                completed = finalList.size,
                total = specs.size,
                results = finalList,
                winner = winner
            )
        )
        return winner
    }
}
