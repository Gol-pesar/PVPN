package com.example.vpn

import android.os.Build
import com.example.model.TlsFragmentConfig
import com.example.model.TlsFragmentMode
import com.example.model.TlsFragmentProbe
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Benchmarks curated TLS Fragment combinations (mode, chunk length range, inter-chunk interval)
 * against the active worker endpoint (or Cloudflare fallback) using real fragmented TLS handshakes
 * + an HTTP HEAD response verification so DPI drops/resets are rejected and the fastest working
 * fragment config rises to the top.
 */
object TlsFragmentScanner {

    const val FALLBACK_DIAL_HOST = "104.16.132.229"
    const val FALLBACK_SNI_HOST = "speed.cloudflare.com"

    data class CandidateSpec(
        val label: String,
        val config: TlsFragmentConfig
    )

    val DEFAULT_CANDIDATES: List<CandidateSpec> = listOf(
        // TLS Hello record fragmentation (standard Xray-style tlshello)
        CandidateSpec(
            label = "tlshello • 5-10B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TLS_HELLO, lengthMin = 5, lengthMax = 10, intervalMinMs = 1, intervalMaxMs = 5)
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
            label = "1-3 • 5-10B • 1-5ms",
            config = TlsFragmentConfig(enabled = true, mode = TlsFragmentMode.TCP_SEGMENT, lengthMin = 5, lengthMax = 10, intervalMinMs = 1, intervalMaxMs = 5)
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

    private val sslFactory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply { init(null, null, null) }.socketFactory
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

    suspend fun scanFragments(
        activeProfile: VpnProfile?,
        upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
        candidates: List<CandidateSpec> = DEFAULT_CANDIDATES,
        concurrency: Int = 4,
        timeoutMs: Int = 3_500,
        onProgress: (tested: Int, total: Int, foundSoFar: List<TlsFragmentProbe>) -> Unit
    ): List<TlsFragmentProbe> = withContext(Dispatchers.IO) {
        val (dialHost, sniHost) = resolveTarget(activeProfile)
        val total = candidates.size
        val tested = AtomicInteger(0)
        val lock = Any()
        val results = mutableListOf<TlsFragmentProbe>()
        val sem = Semaphore(concurrency.coerceIn(1, 6))

        // Pre-resolve dial address once so DNS lookup time doesn't skew individual candidates
        val resolvedAddr: InetAddress? = if (upstreamProxy.isUsable) {
            null
        } else {
            runCatching { InetAddress.getByName(dialHost) }.getOrNull()
        }

        coroutineScope {
            candidates.map { candidate ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val ms = probeFragmentCandidate(
                            dialHost = dialHost,
                            resolvedAddr = resolvedAddr,
                            sniHost = sniHost,
                            config = candidate.config,
                            upstreamProxy = upstreamProxy,
                            timeoutMs = timeoutMs
                        )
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

        synchronized(lock) { results.sortedBy { it.latencyMs } }
    }

    private fun probeFragmentCandidate(
        dialHost: String,
        resolvedAddr: InetAddress?,
        sniHost: String,
        config: TlsFragmentConfig,
        upstreamProxy: UpstreamProxyConfig,
        timeoutMs: Int
    ): Long? {
        val raw = Socket()
        var ssl: SSLSocket? = null
        return try {
            WorkerVpnService.protectSocket(raw)
            raw.tcpNoDelay = true
            raw.soTimeout = timeoutMs

            val startNs = System.nanoTime()

            if (upstreamProxy.isUsable) {
                val proxyAddr = InetAddress.getByName(upstreamProxy.host.trim())
                raw.connect(InetSocketAddress(proxyAddr, upstreamProxy.port), timeoutMs)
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
                raw.connect(endpoint, timeoutMs)
                raw.soTimeout = timeoutMs
            }

            val fragSocket = TlsFragmentSocket(raw, config)
            val cleanSni = sniHost.trim().trimEnd('.')
            val sslSock = sslFactory.createSocket(fragSocket, cleanSni, 443, true) as SSLSocket
            ssl = sslSock
            sslSock.tcpNoDelay = true
            sslSock.soTimeout = timeoutMs
            val params = sslSock.sslParameters
            if (cleanSni.isNotEmpty() &&
                AmirProtocol.parseIpv4Literal(cleanSni) == null &&
                AmirProtocol.parseIpv6Literal(cleanSni) == null
            ) {
                runCatching { params.serverNames = listOf(SNIHostName(cleanSni)) }
            }
            params.endpointIdentificationAlgorithm = "HTTPS"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                params.applicationProtocols = arrayOf("http/1.1")
            }
            sslSock.sslParameters = params
            sslSock.startHandshake()

            // Send lightweight HTTP HEAD probe over the fragmented TLS channel to confirm
            // DPI did not drop/reset the connection right after the TLS ClientHello.
            val headReq = "HEAD / HTTP/1.1\r\nHost: $cleanSni\r\nConnection: close\r\n\r\n"
            val out = sslSock.getOutputStream()
            out.write(headReq.toByteArray(Charsets.US_ASCII))
            out.flush()

            val input = BufferedInputStream(sslSock.getInputStream(), 1024)
            val statusBuf = ByteArray(12)
            var read = 0
            while (read < 5) {
                val n = input.read(statusBuf, read, statusBuf.size - read)
                if (n <= 0) break
                read += n
            }
            val headerPrefix = String(statusBuf, 0, read, Charsets.US_ASCII)
            if (!headerPrefix.startsWith("HTTP/")) {
                return null
            }

            ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { ssl?.close() }
            runCatching { raw.close() }
        }
    }
}
