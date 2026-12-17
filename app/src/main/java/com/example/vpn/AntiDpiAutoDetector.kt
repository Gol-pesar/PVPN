package com.example.vpn

import com.example.data.VpnStateStore
import com.example.model.AutoDetectProbeResult
import com.example.model.AutoDetectScanState
import com.example.model.LogLevel
import com.example.model.TlsFragmentConfig
import com.example.model.TlsFragmentMode
import com.example.model.TunnelSpeedTestResult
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
 * Speed-Verified Automatic Anti-DPI Strategy Detector:
 *
 * Unlike ping-only scanners (which get fooled by ISPs that allow low-latency handshakes while
 * throttling bulk download/upload streams to near-zero), this detector benchmarks **6 genuinely
 * distinct wire-level strategies** end-to-end with **real Ping + real Download + real Upload**:
 *   1. Trojan-Web Prelude + Ghost-Framing + Hydra (Native BoringSSL fast-path)
 *   2. Ghost-Framing + Hydra Native (zero prelude RTT, max raw throughput)
 *   3. Zapret 1+SNI Desync + Ghost-Framing + Hydra (byte-1 + intra-SNI atomic split)
 *   4. Trojan-Web + Chameleon SNI + MSS Upload Shield (anti upload tail-drop)
 *   5. TCP Segment Frag (16-48B) + Ghost + Hydra
 *   6. Direct Baseline Native (clean zero-overhead comparison)
 *
 * Ranks winners by **real composite Download + Upload throughput score** (with balanced upload
 * weight so asymmetric upload-throttled modes lose to truly fast bidirectional modes!).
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
            id = "nova_port_hop_ghost",
            labelEn = "NOVA TLS 1.3 Speedtest-Mimic + Port-Hop + Ghost",
            labelFa = "نووا شبیه‌ساز TLS 1.3 اسپیدتست + پرش‌پورت + شبح",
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
                hydraEdgeStriping = true,
                mssUploadShield = false,
                sameSocketWebPrelude = true,
                ghostTlsMorphing = true,
                zapretByte1Split = false,
                cfMultiPortHop = true,
                novaHttp2Stream = false,
                hybridTcpDesync = false,
                speedtestTlsMimic = true,
                caseMutatedSni = true,
                enableDirectFronting = false,
                shapePackets = true,
                recycleIdlePool = true,
                sendCoverTraffic = false
            ),
            tlsFragment = TlsFragmentConfig(enabled = false)
        ),
        StrategySpec(
            id = "nova_fronting_sni",
            labelEn = "Speedtest TLS 1.3 Direct Fronting (www.speedtest.net)",
            labelFa = "فریب مستقیم Speedtest (TLS 1.3 + SNI جعلی)",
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
                hydraEdgeStriping = true,
                mssUploadShield = false,
                sameSocketWebPrelude = true,
                ghostTlsMorphing = true,
                zapretByte1Split = false,
                cfMultiPortHop = false,
                novaHttp2Stream = false,
                hybridTcpDesync = false,
                speedtestTlsMimic = true,
                caseMutatedSni = true,
                enableDirectFronting = true,
                frontingSni = WebCamouflageConfig.DEFAULT_DECOY_SNI,
                shapePackets = true,
                recycleIdlePool = true,
                sendCoverTraffic = false
            ),
            tlsFragment = TlsFragmentConfig(enabled = false)
        ),
        StrategySpec(
            id = "nova_h2_xstream",
            labelEn = "NOVA HTTP/2 X-STREAM (Zero-WS h2 + TLS 1.3)",
            labelFa = "نووا X-STREAM (HTTP/2 بدون WebSocket + TLS 1.3)",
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
                hydraEdgeStriping = true,
                mssUploadShield = false,
                sameSocketWebPrelude = false,
                ghostTlsMorphing = true,
                zapretByte1Split = false,
                cfMultiPortHop = true,
                novaHttp2Stream = true,
                hybridTcpDesync = false,
                speedtestTlsMimic = true,
                caseMutatedSni = true,
                enableDirectFronting = false,
                shapePackets = true,
                recycleIdlePool = true,
                sendCoverTraffic = false
            ),
            tlsFragment = TlsFragmentConfig(enabled = false)
        ),
        StrategySpec(
            id = "nova_hybrid_desync",
            labelEn = "NOVA Hybrid Record+TCP Desync + Case-SNI",
            labelFa = "نووا دابل-دیسینک TLS+TCP + SNI ترکیبی",
            isNativeFastPath = false,
            webCamouflage = WebCamouflageConfig(
                enabled = true,
                level = WebCamouflageLevel.WARFARE,
                hedgedRace = true,
                subnetDiversity = true,
                ipv6Escape = true,
                sniSurgicalSplit = true,
                forceSniSplit = true,
                adaptiveIpQuarantine = true,
                hydraEdgeStriping = true,
                mssUploadShield = false,
                sameSocketWebPrelude = true,
                ghostTlsMorphing = true,
                zapretByte1Split = true,
                cfMultiPortHop = true,
                novaHttp2Stream = false,
                hybridTcpDesync = true,
                speedtestTlsMimic = true,
                caseMutatedSni = true,
                enableDirectFronting = false,
                shapePackets = true,
                recycleIdlePool = true,
                sendCoverTraffic = false
            ),
            tlsFragment = TlsFragmentConfig(enabled = false)
        ),
        StrategySpec(
            id = "trojan_sni_mss",
            labelEn = "NOVA Speedtest-TLS + Hybrid SNI + UL-Shield",
            labelFa = "نووا اسپیدتست TLS + برش SNI + سپر آپلود MSS",
            isNativeFastPath = false,
            webCamouflage = WebCamouflageConfig(
                enabled = true,
                level = WebCamouflageLevel.WARFARE,
                hedgedRace = true,
                subnetDiversity = true,
                ipv6Escape = true,
                sniSurgicalSplit = true,
                forceSniSplit = true,
                adaptiveIpQuarantine = true,
                hydraEdgeStriping = true,
                mssUploadShield = true,
                sameSocketWebPrelude = true,
                ghostTlsMorphing = true,
                zapretByte1Split = false,
                cfMultiPortHop = true,
                novaHttp2Stream = false,
                hybridTcpDesync = true,
                speedtestTlsMimic = true,
                caseMutatedSni = true,
                enableDirectFronting = false,
                shapePackets = true,
                recycleIdlePool = true,
                sendCoverTraffic = false
            ),
            tlsFragment = TlsFragmentConfig(enabled = false)
        ),
        StrategySpec(
            id = "tcp_desync_frag",
            labelEn = "TCP Frag (16-48B) + Port-Hop + Ghost",
            labelFa = "فرگمنت TCP (۱۶ تا ۴۸) + پرش‌پورت + شبح",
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
                hydraEdgeStriping = true,
                mssUploadShield = false,
                sameSocketWebPrelude = false,
                ghostTlsMorphing = true,
                zapretByte1Split = false,
                cfMultiPortHop = true,
                novaHttp2Stream = false,
                hybridTcpDesync = false,
                speedtestTlsMimic = true,
                caseMutatedSni = true,
                enableDirectFronting = false,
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
        ),
        StrategySpec(
            id = "direct_native",
            labelEn = "Direct Baseline Native",
            labelFa = "مستقیم پایه بومی (حداقل سربار)",
            isNativeFastPath = true,
            webCamouflage = WebCamouflageConfig(enabled = false),
            tlsFragment = TlsFragmentConfig(enabled = false)
        )
    )

    /**
     * Composite Speed Score prioritizing real Download + Upload throughput over raw ping:
     * - Upload is weighted 1.4x because ISP asymmetric upload policing is the #1 killer of VPN usability.
     * - Modes with dead/throttled bulk data (<20 KB/s DL AND <20 KB/s UL) are heavily penalized so
     *   a low-ping/zero-data trap NEVER beats a higher-ping strategy with real fast throughput.
     * - One-way throttled modes (e.g., fast download but 0 upload) receive a 45% balance penalty.
     */
    fun computeSpeedScore(
        latencyMs: Long,
        downloadKbps: Long,
        uploadKbps: Long,
        isNativeFastPath: Boolean
    ): Long {
        val dl = downloadKbps.coerceAtLeast(0L)
        val ul = uploadKbps.coerceAtLeast(0L)
        if (dl < 20L && ul < 20L) {
            return (dl + ul).coerceAtLeast(1L)
        }
        var score = dl + (ul * 14L) / 10L
        val pingBonus = ((500L - latencyMs.coerceIn(1L, 500L)) / 5L)
        score += pingBonus
        if (isNativeFastPath) {
            score += 30L
        }
        // Penalize severely one-way throttled strategies (e.g. DL works but UL blackholed)
        if (dl < 20L || ul < 15L) {
            score = (score * 55L) / 100L
        }
        return score.coerceAtLeast(1L)
    }

    /**
     * Picks the best reachable strategy from [results]:
     * - When real throughput measurements exist (`downloadKbps > 0 || uploadKbps > 0`), ranks by
     *   [AutoDetectProbeResult.speedScore] descending (real Download + Upload wins over raw ping!).
     * - Falls back cleanly to ping-based selection only when using legacy ping-only probes.
     */
    fun selectBestWinner(results: List<AutoDetectProbeResult>): AutoDetectProbeResult? {
        val reachable = results.filter { it.isReachable }
        if (reachable.isEmpty()) return null
        val specsById = buildStrategySpecs().associateBy { it.id }

        val anyThroughputMeasured = reachable.any {
            it.speedScore > 0L || (it.downloadKbps ?: 0L) > 0L || (it.uploadKbps ?: 0L) > 0L
        }
        if (anyThroughputMeasured) {
            return reachable.maxWithOrNull(
                compareBy<AutoDetectProbeResult> {
                    if (it.speedScore > 0L) {
                        it.speedScore
                    } else {
                        computeSpeedScore(
                            latencyMs = it.latencyMs ?: 9_999L,
                            downloadKbps = it.downloadKbps ?: 0L,
                            uploadKbps = it.uploadKbps ?: 0L,
                            isNativeFastPath = specsById[it.id]?.isNativeFastPath == true
                        )
                    }
                }.thenByDescending { -(it.latencyMs ?: Long.MAX_VALUE) }
            )
        }

        val absoluteMin = reachable.minOf { it.latencyMs!! }
        val fastNative = reachable
            .filter { specsById[it.id]?.isNativeFastPath == true && (it.latencyMs!! - absoluteMin) <= 45L }
            .minByOrNull { it.latencyMs!! }
        return fastNative ?: reachable.minByOrNull { it.latencyMs!! }
    }

    private fun sortResults(list: List<AutoDetectProbeResult>): List<AutoDetectProbeResult> {
        return list.sortedWith(
            compareBy<AutoDetectProbeResult> { !it.isReachable }
                .thenByDescending { it.speedScore }
                .thenBy { it.latencyMs ?: Long.MAX_VALUE }
        )
    }

    /**
     * Benchmarks all 6 strategies for real Ping + Download + Upload (2 concurrent workers so
     * parallel transfers don't contend for mobile bandwidth and skew each other's Mbps readings).
     */
    fun detectBestStrategy(
        profile: VpnProfile,
        upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
        socketProtector: ((Socket) -> Boolean)? = { WorkerVpnService.protectSocket(it) },
        isCancelled: () -> Boolean = { false },
        onProgress: (AutoDetectScanState) -> Unit = {},
        customProbeFn: ((StrategySpec) -> Result<com.example.model.PingResult>)? = null,
        customSpeedProbeFn: ((StrategySpec) -> Result<TunnelSpeedTestResult>)? = null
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

        // Concurrency = 2 prevents bandwidth contention so Download & Upload Mbps readings are accurate
        val pool = Executors.newFixedThreadPool(minOf(2, specs.size))
        val futures = mutableListOf<Future<*>>()
        try {
            for ((index, spec) in specs.withIndex()) {
                futures.add(
                    pool.submit {
                        if (isCancelled()) return@submit
                        val probe = try {
                            when {
                                customSpeedProbeFn != null -> {
                                    customSpeedProbeFn(spec).fold(
                                        onSuccess = { speed ->
                                            val pingVal = speed.pingMs ?: 9_999L
                                            val dlVal = speed.downloadKbps ?: 0L
                                            val ulVal = speed.uploadKbps ?: 0L
                                            val score = computeSpeedScore(
                                                latencyMs = pingVal,
                                                downloadKbps = dlVal,
                                                uploadKbps = ulVal,
                                                isNativeFastPath = spec.isNativeFastPath
                                            )
                                            AutoDetectProbeResult(
                                                id = spec.id,
                                                labelEn = spec.labelEn,
                                                labelFa = spec.labelFa,
                                                webCamouflage = spec.webCamouflage,
                                                tlsFragment = spec.tlsFragment,
                                                latencyMs = speed.pingMs,
                                                downloadKbps = dlVal,
                                                uploadKbps = ulVal,
                                                speedScore = score,
                                                routeLabel = speed.routeLabel
                                            )
                                        },
                                        onFailure = { err ->
                                            failedProbe(spec, err.message)
                                        }
                                    )
                                }
                                customProbeFn != null -> {
                                    customProbeFn(spec).fold(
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
                                            failedProbe(spec, err.message)
                                        }
                                    )
                                }
                                else -> {
                                    val dialer = DirectAmirDialer(
                                        socketProtector = socketProtector,
                                        upstreamProxy = upstreamProxy,
                                        tlsFragment = spec.tlsFragment,
                                        webCamouflage = spec.webCamouflage
                                    )
                                    TunnelSpeedTester.runQuickStrategyBenchmark(
                                        profile = profile,
                                        dialer = dialer,
                                        isCancelled = isCancelled
                                    ).fold(
                                        onSuccess = { speed ->
                                            val pingVal = speed.pingMs ?: 9_999L
                                            val dlVal = speed.downloadKbps ?: 0L
                                            val ulVal = speed.uploadKbps ?: 0L
                                            val score = computeSpeedScore(
                                                latencyMs = pingVal,
                                                downloadKbps = dlVal,
                                                uploadKbps = ulVal,
                                                isNativeFastPath = spec.isNativeFastPath
                                            )
                                            AutoDetectProbeResult(
                                                id = spec.id,
                                                labelEn = spec.labelEn,
                                                labelFa = spec.labelFa,
                                                webCamouflage = spec.webCamouflage,
                                                tlsFragment = spec.tlsFragment,
                                                latencyMs = speed.pingMs,
                                                downloadKbps = dlVal,
                                                uploadKbps = ulVal,
                                                speedScore = score,
                                                routeLabel = speed.routeLabel
                                            )
                                        },
                                        onFailure = { err ->
                                            failedProbe(spec, err.message)
                                        }
                                    )
                                }
                            }
                        } catch (t: Throwable) {
                            failedProbe(spec, t.message)
                        }

                        synchronized(resultsByIdx) {
                            resultsByIdx[index] = probe
                            val done = completedCount.incrementAndGet()
                            val snapshot = sortResults(resultsByIdx.filterNotNull())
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

        val finalList = sortResults(resultsByIdx.filterNotNull())
        val winner = selectBestWinner(finalList)

        if (winner != null) {
            cacheWinner(profile.id, winner)
            VpnStateStore.setDetectedModeLabel("${winner.labelEn} (${winner.compactSummary()})")
            VpnStateStore.log(
                LogLevel.SUCCESS,
                "AUTO",
                "Speed Auto-Detect selected '${winner.labelEn}' (${winner.compactSummary()} via ${winner.routeLabel})"
            )
        } else {
            VpnStateStore.log(
                LogLevel.WARN,
                "AUTO",
                "Speed Auto-Detect found no reachable transport mode for ${profile.name}"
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

    private fun failedProbe(spec: StrategySpec, error: String?): AutoDetectProbeResult {
        return AutoDetectProbeResult(
            id = spec.id,
            labelEn = spec.labelEn,
            labelFa = spec.labelFa,
            webCamouflage = spec.webCamouflage,
            tlsFragment = spec.tlsFragment,
            latencyMs = null,
            error = error ?: "Timeout"
        )
    }
}
