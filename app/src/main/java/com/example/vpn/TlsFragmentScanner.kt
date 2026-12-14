package com.example.vpn

import com.example.model.TlsFragmentConfig
import com.example.model.TlsFragmentMode
import com.example.model.TlsFragmentProbe
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import java.io.BufferedInputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Benchmarks curated TLS Fragment combinations (mode, chunk length range, inter-chunk interval)
 * against the active worker endpoint (or Cloudflare fallback) using real [TlsFragmentEngineSocket]
 * handshakes + an HTTP GET response verification so DPI drops/resets are rejected and the fastest
 * working fragment config rises to the top.
 */
object TlsFragmentScanner {

    const val FALLBACK_DIAL_HOST = "104.16.132.229"
    const val FALLBACK_SNI_HOST = "speed.cloudflare.com"

    data class CandidateSpec(
        val label: String,
        val config: TlsFragmentConfig
    )

    data class ScanOutcome(
        val probes: List<TlsFragmentProbe>,
        val lastError: String? = null
    )

    val DEFAULT_CANDIDATES: List<CandidateSpec> = listOf(
        // TLS Hello record fragmentation (standard Xray-style tlshello)
        CandidateSpec(
            label = "tlshello • 5-10B • 1-3ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 5, lengthMax = 10, intervalMinMs = 1, intervalMaxMs = 3)
        ),
        CandidateSpec(
            label = "tlshello • 10-20B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 10, lengthMax = 20, intervalMinMs = 1, intervalMaxMs = 5)
        ),
        CandidateSpec(
            label = "tlshello • 10-20B • 5-10ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 10, lengthMax = 20, intervalMinMs = 5, intervalMaxMs = 10)
        ),
        CandidateSpec(
            label = "tlshello • 10-20B • 10-20ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 10, lengthMax = 20, intervalMinMs = 10, intervalMaxMs = 20)
        ),
        CandidateSpec(
            label = "tlshello • 20-40B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 20, lengthMax = 40, intervalMinMs = 1, intervalMaxMs = 5)
        ),
        CandidateSpec(
            label = "tlshello • 20-40B • 5-10ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 20, lengthMax = 40, intervalMinMs = 5, intervalMaxMs = 10)
        ),
        CandidateSpec(
            label = "tlshello • 40-60B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 40, lengthMax = 60, intervalMinMs = 1, intervalMaxMs = 5)
        ),
        CandidateSpec(
            label = "tlshello • 50-100B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 50, lengthMax = 100, intervalMinMs = 1, intervalMaxMs = 5)
        ),
        CandidateSpec(
            label = "tlshello • 50-100B • 5-10ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 50, lengthMax = 100, intervalMinMs = 5, intervalMaxMs = 10)
        ),
        CandidateSpec(
            label = "tlshello • 100-200B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 100, lengthMax = 200, intervalMinMs = 1, intervalMaxMs = 5)
        ),
        // Raw TCP 1-3 segmentation
        CandidateSpec(
            label = "1-3 • 5-10B • 1-3ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TCP_SEGMENT, lengthMin = 5, lengthMax = 10, intervalMinMs = 1, intervalMaxMs = 3)
        ),
        CandidateSpec(
            label = "1-3 • 10-20B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TCP_SEGMENT, lengthMin = 10, lengthMax = 20, intervalMinMs = 1, intervalMaxMs = 5)
        ),
        CandidateSpec(
            label = "1-3 • 10-20B • 5-10ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TCP_SEGMENT, lengthMin = 10, lengthMax = 20, intervalMinMs = 5, intervalMaxMs = 10)
        ),
        CandidateSpec(
            label = "1-3 • 20-40B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TCP_SEGMENT, lengthMin = 20, lengthMax = 40, intervalMinMs = 1, intervalMaxMs = 5)
        ),
        CandidateSpec(
            label = "1-3 • 40-60B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TCP_SEGMENT, lengthMin = 40, lengthMax = 60, intervalMinMs = 1, intervalMaxMs = 5)
        ),
        CandidateSpec(
            label = "1-3 • 50-100B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TCP_SEGMENT, lengthMin = 50, lengthMax = 100, intervalMinMs = 1, intervalMaxMs = 5)
        )
    )

    private val sslContext: SSLContext by lazy {
        SSLContext.getInstance("TLS").apply { init(null, null, null) }
    }

    /**
     * Resolves `(dialHost, sniHost)` for scanning.
     * Uses the active profile's first Clean IP (when Clean IP is enabled) or Worker host,
     * with SNI set to the Worker host. Falls back to Cloudflare edge if no profile exists.
     */
    fun resolveTarget(activeProfile: VpnProfile?): Pair<String, String> {
        val workerHost = activeProfile?.workerHost?.trim().orEmpty()
        if (workerHost.isEmpty()) {
            return FALLBACK_DIAL_HOST to FALLBACK_SNI_HOST
        }
        val cleanIp = if (activeProfile?.useCleanIp == true) {
            activeProfile.cleanIpList.firstOrNull()?.trim().orEmpty()
        } else {
            ""
        }
        val dialHost = cleanIp.ifEmpty { workerHost }
        return dialHost to workerHost
    }

    suspend fun scanFragmentsWithDiagnostics(
        activeProfile: VpnProfile?,
        upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
        candidates: List<CandidateSpec> = DEFAULT_CANDIDATES,
        concurrency: Int = 4,
        timeoutMs: Int = 5_500,
        onProgress: (tested: Int, total: Int, foundSoFar: List<TlsFragmentProbe>) -> Unit
    ): ScanOutcome = withContext(Dispatchers.IO) {
        val (initialDialHost, sniHost) = resolveTarget(activeProfile)
        var effectiveDialHost = initialDialHost
        val total = candidates.size
        val tested = AtomicInteger(0)
        val lock = Any()
        val results = mutableListOf<TlsFragmentProbe>()
        val lastErrorRef = AtomicReference<String?>(null)
        val sem = Semaphore(concurrency.coerceIn(1, 6))

        // Pre-resolve dial address once; if local DNS returns a poisoned RFC1918 IP (e.g. 10.10.34.x),
        // fall back to a Clean IP so the scanner still works cleanly on DNS-poisoned networks.
        val resolvedAddr: InetAddress? = if (upstreamProxy.isUsable) {
            null
        } else {
            val direct = runCatching { InetAddress.getByName(effectiveDialHost) }.getOrNull()
            val isPoisoned = direct is Inet4Address && !DirectAmirDialer.isPublicIpv4(direct.address)
            if (direct != null && !isPoisoned) {
                direct
            } else {
                val fallbackIp = activeProfile?.cleanIpList?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: FALLBACK_DIAL_HOST
                effectiveDialHost = fallbackIp
                runCatching { InetAddress.getByName(fallbackIp) }.getOrNull()
            }
        }

        coroutineScope {
            candidates.map { candidate ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val probeRes = probeFragmentCandidate(
                            dialHost = effectiveDialHost,
                            resolvedAddr = resolvedAddr,
                            sniHost = sniHost,
                            config = candidate.config,
                            upstreamProxy = upstreamProxy,
                            timeoutMs = timeoutMs
                        )
                        val ms = probeRes.getOrNull()
                        if (ms == null) {
                            probeRes.exceptionOrNull()?.let { err ->
                                lastErrorRef.compareAndSet(null, err.message ?: err.javaClass.simpleName)
                            }
                        }
                        val done = tested.incrementAndGet()
                        val snapshot = synchronized(lock) {
                            if (ms != null) {
                                results.add(
                                    TlsFragmentProbe(
                                        config = candidate.config.normalized(),
                                        label = candidate.label,
                                        latencyMs = ms
                                    )
                                )
                                results.sortBy { it.latencyMs }
                            }
                            results.toList()
                        }
                        onProgress(done, total, snapshot)
                    }
                }
            }.awaitAll()
        }

        val sorted = synchronized(lock) { results.sortedBy { it.latencyMs } }
        ScanOutcome(
            probes = sorted,
            lastError = if (sorted.isEmpty()) lastErrorRef.get() else null
        )
    }

    suspend fun scanFragments(
        activeProfile: VpnProfile?,
        upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
        candidates: List<CandidateSpec> = DEFAULT_CANDIDATES,
        concurrency: Int = 4,
        timeoutMs: Int = 5_500,
        onProgress: (tested: Int, total: Int, foundSoFar: List<TlsFragmentProbe>) -> Unit
    ): List<TlsFragmentProbe> = scanFragmentsWithDiagnostics(
        activeProfile = activeProfile,
        upstreamProxy = upstreamProxy,
        candidates = candidates,
        concurrency = concurrency,
        timeoutMs = timeoutMs,
        onProgress = onProgress
    ).probes

    private fun probeFragmentCandidate(
        dialHost: String,
        resolvedAddr: InetAddress?,
        sniHost: String,
        config: TlsFragmentConfig,
        upstreamProxy: UpstreamProxyConfig,
        timeoutMs: Int
    ): Result<Long> {
        val raw = Socket()
        var tlsSocket: TlsFragmentEngineSocket? = null
        return try {
            WorkerVpnService.protectSocket(raw)
            raw.tcpNoDelay = true
            val connectTimeout = timeoutMs.coerceAtMost(3_500)
            raw.soTimeout = timeoutMs

            val startNs = System.nanoTime()

            if (upstreamProxy.isUsable) {
                val proxyAddr = InetAddress.getByName(upstreamProxy.host.trim())
                raw.connect(InetSocketAddress(proxyAddr, upstreamProxy.port), connectTimeout)
                raw.soTimeout = timeoutMs
                UpstreamProxyConnector.establishTunnel(
                    socket = raw,
                    upstream = upstreamProxy,
                    targetHost = dialHost,
                    targetPort = 443
                )
            } else {
                val endpoint = if (resolvedAddr != null) {
                    InetSocketAddress(resolvedAddr, 443)
                } else {
                    InetSocketAddress(dialHost, 443)
                }
                raw.connect(endpoint, connectTimeout)
                raw.soTimeout = timeoutMs
            }

            val cleanSni = sniHost.trim().trimEnd('.')
            val fragTls = TlsFragmentEngineSocket(
                rawSocket = raw,
                sslContext = sslContext,
                sniHost = cleanSni,
                port = 443,
                fragmentConfig = config
            )
            tlsSocket = fragTls
            fragTls.tcpNoDelay = true
            fragTls.soTimeout = timeoutMs
            fragTls.startHandshake()

            // Send lightweight HTTP GET probe over the fragmented TLS channel to confirm
            // DPI did not drop/reset the connection right after the TLS ClientHello.
            val req = "GET / HTTP/1.1\r\nHost: $cleanSni\r\nConnection: close\r\n\r\n"
            val out = fragTls.getOutputStream()
            out.write(req.toByteArray(Charsets.US_ASCII))
            out.flush()

            val input = BufferedInputStream(fragTls.getInputStream(), 1024)
            val statusBuf = ByteArray(12)
            var read = 0
            while (read < 5) {
                val n = input.read(statusBuf, read, statusBuf.size - read)
                if (n <= 0) break
                read += n
            }
            val headerPrefix = String(statusBuf, 0, read, Charsets.US_ASCII)
            if (!headerPrefix.startsWith("HTTP/")) {
                return Result.failure(IllegalStateException("Non-HTTP response"))
            }

            Result.success(((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L))
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { tlsSocket?.close() }
            runCatching { raw.close() }
        }
    }
}
