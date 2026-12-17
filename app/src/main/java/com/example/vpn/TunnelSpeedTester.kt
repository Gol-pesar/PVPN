package com.example.vpn

import android.os.Build
import com.example.model.SpeedTestStage
import com.example.model.TlsFragmentConfig
import com.example.model.TunnelSpeedTestResult
import com.example.model.UpstreamProxyConfig
import com.example.model.VpnProfile
import com.example.model.WebCamouflageConfig
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ThreadLocalRandom
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Real End-to-End Tunnel Speed Tester (Ping + Download + Upload):
 *
 * Unlike ping-only checks (which frequently report low 80-150ms latency even when an ISP is
 * silently blackholing or throttling bulk download/upload streams), this tester measures:
 *   1. Real Delay (HTTPS 204 RTT to www.gstatic.com/generate_204)
 *   2. Real Download Throughput (streaming HTTPS GET body through the tunnel)
 *   3. Real Upload Throughput (streaming non-compressible random POST payload and verifying
 *      the remote HTTP 2xx ACK so bytes are proven to have crossed the upload link, not merely
 *      buffered in the local kernel TCP window)
 *
 * Supports both live connected SOCKS5 mode and isolated DirectAmirDialer mode (for Auto-Detect).
 */
object TunnelSpeedTester {

    private data class SpeedTarget(val host: String, val port: Int, val path: String)

    private val sslSocketFactory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, null, null)
        }.socketFactory
    }

    // Pre-generated non-compressible random 16 KB block for upload tests so TLS/ISP compression
    // cannot inflate measured upload throughput.
    private val uploadChunkTemplate: ByteArray by lazy {
        ByteArray(16_384).also { ThreadLocalRandom.current().nextBytes(it) }
    }

    internal data class TransferMeasurement(
        val bytesTransferred: Long,
        val elapsedMs: Long,
        val kbps: Long
    )

    private fun downloadTargets(targetBytes: Int): List<SpeedTarget> = listOf(
        SpeedTarget("speed.cloudflare.com", 443, "/__down?bytes=$targetBytes"),
        SpeedTarget("ash-speed.hetzner.com", 443, "/100MB.bin"),
        SpeedTarget("proof.ovh.net", 443, "/files/10Mb.dat")
    )

    private fun uploadTargets(): List<SpeedTarget> = listOf(
        SpeedTarget("speed.cloudflare.com", 443, "/__up"),
        SpeedTarget("httpbin.org", 443, "/post")
    )

    /**
     * Full standalone speed test for the Home screen (default: 1.5 MB download + 512 KB upload).
     */
    fun runSpeedTest(
        profile: VpnProfile,
        connectedSocksPort: Int? = null,
        upstreamProxy: UpstreamProxyConfig = UpstreamProxyConfig(),
        tlsFragment: TlsFragmentConfig = TlsFragmentConfig(),
        webCamouflage: WebCamouflageConfig = WebCamouflageConfig(),
        downloadBytes: Int = 1_572_864,
        uploadBytes: Int = 524_288,
        timeoutMs: Int = 8_500,
        isCancelled: () -> Boolean = { false },
        onStage: (SpeedTestStage, TunnelSpeedTestResult?) -> Unit = { _, _ -> }
    ): Result<TunnelSpeedTestResult> {
        return runCatching {
            val dialer = if (connectedSocksPort == null) {
                DirectAmirDialer(
                    upstreamProxy = upstreamProxy,
                    tlsFragment = tlsFragment,
                    webCamouflage = webCamouflage
                )
            } else {
                null
            }
            executeBenchmark(
                profile = profile,
                connectedSocksPort = connectedSocksPort,
                dialer = dialer,
                downloadBytes = downloadBytes,
                uploadBytes = uploadBytes,
                timeoutMs = timeoutMs,
                isCancelled = isCancelled,
                onStage = onStage
            )
        }
    }

    /**
     * Compact strategy benchmark used by [AntiDpiAutoDetector] to measure real Ping + Download + Upload
     * on each candidate Anti-DPI transport mode without wasting mobile data (384 KB DL + 192 KB UL).
     */
    fun runQuickStrategyBenchmark(
        profile: VpnProfile,
        dialer: DirectAmirDialer,
        downloadBytes: Int = 393_216,
        uploadBytes: Int = 196_608,
        timeoutMs: Int = 5_500,
        isCancelled: () -> Boolean = { false }
    ): Result<TunnelSpeedTestResult> {
        return runCatching {
            executeBenchmark(
                profile = profile,
                connectedSocksPort = null,
                dialer = dialer,
                downloadBytes = downloadBytes,
                uploadBytes = uploadBytes,
                timeoutMs = timeoutMs,
                isCancelled = isCancelled,
                onStage = { _, _ -> }
            )
        }
    }

    private fun executeBenchmark(
        profile: VpnProfile,
        connectedSocksPort: Int?,
        dialer: DirectAmirDialer?,
        downloadBytes: Int,
        uploadBytes: Int,
        timeoutMs: Int,
        isCancelled: () -> Boolean,
        onStage: (SpeedTestStage, TunnelSpeedTestResult?) -> Unit
    ): TunnelSpeedTestResult {
        if (isCancelled()) throw IOException("Speed test cancelled")

        // Stage 1: Real Ping (HTTPS 204 RTT)
        onStage(SpeedTestStage.PING, null)
        var routeLabel = ""
        val pingMs = if (connectedSocksPort != null && connectedSocksPort in 1024..65535) {
            routeLabel = if (profile.useCleanIp && profile.cleanIpList.isNotEmpty()) {
                "Clean IP (${profile.cleanIpList.first()})"
            } else {
                "Direct (${profile.workerHost.trim()})"
            }
            val socks = TunnelDiagnostics.openSocks5TunnelSocket(
                socksPort = connectedSocksPort,
                targetHost = TunnelDiagnostics.REAL_DELAY_HOST,
                targetPort = TunnelDiagnostics.REAL_DELAY_PORT,
                timeoutMs = timeoutMs
            )
            TunnelDiagnostics.performHttps204Probe(
                tunnelSocket = socks,
                targetHost = TunnelDiagnostics.REAL_DELAY_HOST,
                targetPort = TunnelDiagnostics.REAL_DELAY_PORT,
                path = TunnelDiagnostics.REAL_DELAY_PATH,
                timeoutMs = timeoutMs
            )
        } else {
            val activeDialer = dialer ?: DirectAmirDialer()
            val session = activeDialer.openTunnel(
                profile = profile,
                targetHost = TunnelDiagnostics.REAL_DELAY_HOST,
                targetPort = TunnelDiagnostics.REAL_DELAY_PORT,
                countAsActiveTunnel = false,
                usePool = false
            )
            routeLabel = session.routeLabel
            runOverSessionLoopback(session, timeoutMs) { clientSocket ->
                TunnelDiagnostics.performHttps204Probe(
                    tunnelSocket = clientSocket,
                    targetHost = TunnelDiagnostics.REAL_DELAY_HOST,
                    targetPort = TunnelDiagnostics.REAL_DELAY_PORT,
                    path = TunnelDiagnostics.REAL_DELAY_PATH,
                    timeoutMs = timeoutMs
                )
            }
        }

        if (isCancelled()) throw IOException("Speed test cancelled")

        var partial = TunnelSpeedTestResult(
            pingMs = pingMs,
            downloadKbps = 0L,
            uploadKbps = 0L,
            routeLabel = routeLabel
        )
        onStage(SpeedTestStage.DOWNLOAD, partial)

        // Stage 2: Real Download Speed
        val dlMeasurement = runCatching {
            var best: TransferMeasurement? = null
            var lastErr: Exception? = null
            for (target in downloadTargets(downloadBytes)) {
                if (isCancelled()) throw IOException("Speed test cancelled")
                try {
                    val m = executeOverTunnel(
                        profile = profile,
                        connectedSocksPort = connectedSocksPort,
                        dialer = dialer,
                        targetHost = target.host,
                        targetPort = target.port,
                        timeoutMs = timeoutMs
                    ) { sock ->
                        measureHttpDownload(
                            tunnelSocket = sock,
                            targetHost = target.host,
                            targetPort = target.port,
                            path = target.path,
                            targetBytes = downloadBytes,
                            timeoutMs = timeoutMs,
                            useTls = true,
                            isCancelled = isCancelled
                        )
                    }
                    if (m.bytesTransferred >= 4_096L) {
                        best = m
                        break
                    }
                } catch (e: Exception) {
                    lastErr = e
                }
            }
            best ?: throw (lastErr ?: IOException("Download transfer stalled (0 B)"))
        }.getOrNull()

        if (isCancelled()) throw IOException("Speed test cancelled")

        partial = partial.copy(
            downloadKbps = dlMeasurement?.kbps ?: 0L,
            downloadBytes = dlMeasurement?.bytesTransferred ?: 0L
        )
        onStage(SpeedTestStage.UPLOAD, partial)

        // Stage 3: Real Upload Speed (verified with remote HTTP 2xx ACK)
        val ulMeasurement = runCatching {
            var best: TransferMeasurement? = null
            var lastErr: Exception? = null
            for (target in uploadTargets()) {
                if (isCancelled()) throw IOException("Speed test cancelled")
                try {
                    val m = executeOverTunnel(
                        profile = profile,
                        connectedSocksPort = connectedSocksPort,
                        dialer = dialer,
                        targetHost = target.host,
                        targetPort = target.port,
                        timeoutMs = timeoutMs
                    ) { sock ->
                        measureHttpUpload(
                            tunnelSocket = sock,
                            targetHost = target.host,
                            targetPort = target.port,
                            path = target.path,
                            uploadBytes = uploadBytes,
                            timeoutMs = timeoutMs,
                            useTls = true,
                            isCancelled = isCancelled
                        )
                    }
                    if (m.bytesTransferred >= 4_096L) {
                        best = m
                        break
                    }
                } catch (e: Exception) {
                    lastErr = e
                }
            }
            best ?: throw (lastErr ?: IOException("Upload transfer stalled (0 B)"))
        }.getOrNull()

        val finalResult = TunnelSpeedTestResult(
            pingMs = pingMs,
            downloadKbps = dlMeasurement?.kbps ?: 0L,
            uploadKbps = ulMeasurement?.kbps ?: 0L,
            downloadBytes = dlMeasurement?.bytesTransferred ?: 0L,
            uploadBytes = ulMeasurement?.bytesTransferred ?: 0L,
            routeLabel = routeLabel
        )
        onStage(SpeedTestStage.DONE, finalResult)
        return finalResult
    }

    private fun <T> executeOverTunnel(
        profile: VpnProfile,
        connectedSocksPort: Int?,
        dialer: DirectAmirDialer?,
        targetHost: String,
        targetPort: Int,
        timeoutMs: Int,
        block: (Socket) -> T
    ): T {
        return if (connectedSocksPort != null && connectedSocksPort in 1024..65535) {
            val socks = TunnelDiagnostics.openSocks5TunnelSocket(
                socksPort = connectedSocksPort,
                targetHost = targetHost,
                targetPort = targetPort,
                timeoutMs = timeoutMs
            )
            block(socks)
        } else {
            val activeDialer = dialer ?: DirectAmirDialer()
            val session = activeDialer.openTunnel(
                profile = profile,
                targetHost = targetHost,
                targetPort = targetPort,
                countAsActiveTunnel = false,
                usePool = false
            )
            runOverSessionLoopback(session, timeoutMs, block)
        }
    }

    private fun <T> runOverSessionLoopback(
        session: DirectAmirSession,
        timeoutMs: Int,
        block: (Socket) -> T
    ): T {
        val loopbackServer = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val localPort = loopbackServer.localPort
        loopbackServer.soTimeout = timeoutMs

        var acceptedSocket: Socket? = null
        val relayThread = Thread({
            var downThread: Thread? = null
            try {
                val peer = loopbackServer.accept()
                acceptedSocket = peer
                peer.tcpNoDelay = true
                peer.soTimeout = timeoutMs
                session.setReadTimeout(timeoutMs)

                downThread = Thread({
                    try {
                        val peerOut = peer.getOutputStream()
                        while (session.isOpen && !peer.isClosed) {
                            val chunk = session.readPlaintext() ?: break
                            if (chunk.isEmpty()) continue
                            peerOut.write(chunk)
                            peerOut.flush()
                        }
                    } catch (_: Exception) {
                    } finally {
                        runCatching { peer.shutdownOutput() }
                    }
                }, "palang-speed-relay-down").apply {
                    isDaemon = true
                    start()
                }

                val peerIn = peer.getInputStream()
                val buf = ByteArray(16_384)
                while (session.isOpen && !peer.isClosed) {
                    val n = try {
                        peerIn.read(buf)
                    } catch (_: IOException) {
                        break
                    }
                    if (n <= 0) break
                    if (!session.sendPlaintext(buf, 0, n)) break
                }
            } catch (_: Exception) {
            } finally {
                runCatching { acceptedSocket?.close() }
                session.close()
                runCatching { loopbackServer.close() }
                runCatching { downThread?.interrupt() }
            }
        }, "palang-speed-relay-up").apply {
            isDaemon = true
            start()
        }

        return try {
            val clientSocket = Socket()
            clientSocket.tcpNoDelay = true
            clientSocket.connect(InetSocketAddress("127.0.0.1", localPort), timeoutMs)
            clientSocket.soTimeout = timeoutMs
            block(clientSocket)
        } finally {
            runCatching { acceptedSocket?.close() }
            session.close()
            runCatching { loopbackServer.close() }
            relayThread.interrupt()
        }
    }

    private fun wrapTlsIfNeeded(
        tunnelSocket: Socket,
        targetHost: String,
        targetPort: Int,
        timeoutMs: Int,
        useTls: Boolean
    ): Socket {
        if (!useTls) {
            tunnelSocket.tcpNoDelay = true
            tunnelSocket.soTimeout = timeoutMs
            return tunnelSocket
        }
        val cleanHost = targetHost.trim().trimEnd('.')
        val sslSocket = try {
            sslSocketFactory.createSocket(tunnelSocket, cleanHost, targetPort, true) as SSLSocket
        } catch (e: Exception) {
            runCatching { tunnelSocket.close() }
            throw e
        }
        sslSocket.tcpNoDelay = true
        sslSocket.soTimeout = timeoutMs
        val params = sslSocket.sslParameters
        if (cleanHost.isNotEmpty() &&
            AmirProtocol.parseIpv4Literal(cleanHost) == null &&
            AmirProtocol.parseIpv6Literal(cleanHost) == null
        ) {
            runCatching { params.serverNames = listOf(SNIHostName(cleanHost)) }
            params.endpointIdentificationAlgorithm = "HTTPS"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            params.applicationProtocols = arrayOf("http/1.1")
        }
        sslSocket.sslParameters = params
        sslSocket.startHandshake()
        return sslSocket
    }

    /**
     * Streams up to [targetBytes] of HTTP response body within [timeoutMs] and computes real KB/s.
     * Even if the link is slow and hits the deadline partway through, partial bytes (>=4 KB) still
     * produce an accurate speed reading instead of timing out with 0!
     */
    internal fun measureHttpDownload(
        tunnelSocket: Socket,
        targetHost: String,
        targetPort: Int,
        path: String,
        targetBytes: Int,
        timeoutMs: Int,
        useTls: Boolean = true,
        isCancelled: () -> Boolean = { false }
    ): TransferMeasurement {
        val active = wrapTlsIfNeeded(tunnelSocket, targetHost, targetPort, timeoutMs, useTls)
        return active.use { sock ->
            val out = sock.getOutputStream()
            val input = sock.getInputStream()
            val cleanHost = targetHost.trim().trimEnd('.')
            val req = (
                "GET $path HTTP/1.1\r\n" +
                    "Host: $cleanHost\r\n" +
                    "User-Agent: Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36\r\n" +
                    "Accept: */*\r\n" +
                    "Accept-Encoding: identity\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(Charsets.US_ASCII)

            val startNs = System.nanoTime()
            val deadlineNs = startNs + timeoutMs.toLong() * 1_000_000L
            out.write(req)
            out.flush()

            val headerResult = readHttpStatusAndSkipHeaders(input)
            if (headerResult.statusCode !in 200..299) {
                throw IOException("Download endpoint returned HTTP ${headerResult.statusCode}")
            }

            var received = headerResult.initialBodyBytes.toLong()
            val buf = ByteArray(16_384)
            while (received < targetBytes && !isCancelled()) {
                val remainingMs = ((deadlineNs - System.nanoTime()) / 1_000_000L).toInt()
                if (remainingMs <= 0) break
                runCatching { sock.soTimeout = remainingMs.coerceIn(250, timeoutMs) }
                val toRead = minOf(buf.size.toLong(), targetBytes.toLong() - received).toInt()
                val n = try {
                    input.read(buf, 0, toRead)
                } catch (_: IOException) {
                    break
                }
                if (n <= 0) break
                received += n
            }

            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val kbps = if (received > 0L) (received * 1_000L / elapsedMs) / 1_024L else 0L
            TransferMeasurement(
                bytesTransferred = received,
                elapsedMs = elapsedMs,
                kbps = kbps
            )
        }
    }

    /**
     * Uploads [uploadBytes] of random non-compressible payload via HTTP POST and waits for the
     * remote server's HTTP 2xx status line to prove the payload truly crossed the upload path.
     */
    internal fun measureHttpUpload(
        tunnelSocket: Socket,
        targetHost: String,
        targetPort: Int,
        path: String,
        uploadBytes: Int,
        timeoutMs: Int,
        useTls: Boolean = true,
        isCancelled: () -> Boolean = { false }
    ): TransferMeasurement {
        val active = wrapTlsIfNeeded(tunnelSocket, targetHost, targetPort, timeoutMs, useTls)
        return active.use { sock ->
            val out = sock.getOutputStream()
            val input = sock.getInputStream()
            val cleanHost = targetHost.trim().trimEnd('.')
            val headers = (
                "POST $path HTTP/1.1\r\n" +
                    "Host: $cleanHost\r\n" +
                    "User-Agent: Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36\r\n" +
                    "Content-Type: application/octet-stream\r\n" +
                    "Content-Length: $uploadBytes\r\n" +
                    "Accept: */*\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(Charsets.US_ASCII)

            val startNs = System.nanoTime()
            val deadlineNs = startNs + timeoutMs.toLong() * 1_000_000L
            out.write(headers)

            var sent = 0
            val block = uploadChunkTemplate
            while (sent < uploadBytes) {
                if (isCancelled()) throw IOException("Upload cancelled")
                if (System.nanoTime() >= deadlineNs) {
                    throw IOException("Upload deadline exceeded at ${sent / 1024} KB")
                }
                val toWrite = minOf(block.size, uploadBytes - sent)
                out.write(block, 0, toWrite)
                sent += toWrite
            }
            out.flush()

            val remainingMs = ((deadlineNs - System.nanoTime()) / 1_000_000L).toInt().coerceAtLeast(1_500)
            runCatching { sock.soTimeout = remainingMs }
            val headerResult = readHttpStatusAndSkipHeaders(input)
            if (headerResult.statusCode !in 200..299) {
                throw IOException("Upload endpoint returned HTTP ${headerResult.statusCode}")
            }

            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val kbps = (sent.toLong() * 1_000L / elapsedMs) / 1_024L
            TransferMeasurement(
                bytesTransferred = sent.toLong(),
                elapsedMs = elapsedMs,
                kbps = kbps
            )
        }
    }

    private data class HttpHeaderRead(
        val statusCode: Int,
        val initialBodyBytes: Int
    )

    private fun readHttpStatusAndSkipHeaders(input: InputStream): HttpHeaderRead {
        val headerBuf = ByteArray(8_192)
        var filled = 0
        var headerEnd = -1
        while (filled < headerBuf.size) {
            val n = input.read(headerBuf, filled, headerBuf.size - filled)
            if (n <= 0) break
            filled += n
            headerEnd = findCrLfCrLf(headerBuf, filled)
            if (headerEnd >= 0) break
        }
        if (filled == 0) throw IOException("Empty HTTP response")
        val endIdx = if (headerEnd >= 0) headerEnd else filled
        val headerStr = String(headerBuf, 0, endIdx, Charsets.ISO_8859_1)
        val firstLine = headerStr.lineSequence().firstOrNull().orEmpty()
        val code = TunnelDiagnostics.parseHttpStatusCode(firstLine)
            ?: throw IOException("Invalid HTTP status line: ${firstLine.take(40)}")
        val extraBody = if (headerEnd >= 0) (filled - (headerEnd + 4)).coerceAtLeast(0) else 0
        return HttpHeaderRead(statusCode = code, initialBodyBytes = extraBody)
    }

    private fun findCrLfCrLf(buf: ByteArray, len: Int): Int {
        if (len < 4) return -1
        for (i in 0..(len - 4)) {
            if (buf[i] == 13.toByte() &&
                buf[i + 1] == 10.toByte() &&
                buf[i + 2] == 13.toByte() &&
                buf[i + 3] == 10.toByte()
            ) {
                return i
            }
        }
        return -1
    }
}
