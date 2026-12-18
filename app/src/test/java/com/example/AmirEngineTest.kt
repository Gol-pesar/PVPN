package com.example

import com.example.model.AmirConfigCodec
import com.example.model.VpnProfile
import com.example.util.UpdateChecker
import com.example.vpn.AmirProtocol
import com.example.vpn.PacketCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmirEngineTest {

    @Test
    fun `amir deriveKey and initFrame match main_rs wire specification`() {
        val uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd"
        val nonce = ByteArray(16) { (it * 13 + 7).toByte() }

        val frame = AmirProtocol.buildInitFrame(
            uuid = uuid,
            host = "1.1.1.1",
            port = 443,
            nonce = nonce
        )

        val expectedKey = ByteArray(16) { i ->
            (uuid.toByteArray(Charsets.UTF_8)[i % uuid.length].toInt() xor nonce[i].toInt()).toByte()
        }
        assertArrayEquals(expectedKey, frame.key)

        // Expected plaintext body for IPv4 1.1.1.1:443 -> [1, 0x01, 0xBB, 1, 1, 1, 1, 1]
        val expectedBody = byteArrayOf(1, 0x01, 0xBB.toByte(), 1, 1, 1, 1, 1)
        val expectedEnc = AmirProtocol.xorCopy(expectedBody, 0, expectedBody.size, expectedKey)
        val expectedTag = AmirProtocol.hmacSha256(expectedKey, expectedEnc).copyOfRange(0, 8)

        assertEquals(16 + expectedBody.size + 8, frame.payload.size)
        assertArrayEquals(nonce, frame.payload.copyOfRange(0, 16))
        assertArrayEquals(expectedEnc, frame.payload.copyOfRange(16, 16 + expectedEnc.size))
        assertArrayEquals(expectedTag, frame.payload.copyOfRange(16 + expectedEnc.size, frame.payload.size))

        // Valid ACK verification
        val okMac = AmirProtocol.hmacSha256(expectedKey, "OK".toByteArray(Charsets.UTF_8)).copyOfRange(0, 16)
        val wireAck = AmirProtocol.xorCopy(okMac, 0, 16, expectedKey)
        assertTrue(AmirProtocol.verifyAck(wireAck, expectedKey))

        // Corrupted ACK fails
        val badAck = wireAck.copyOf().also { it[5] = (it[5].toInt() xor 0xFF).toByte() }
        assertFalse(AmirProtocol.verifyAck(badAck, expectedKey))
    }

    @Test
    fun `amir buildInitFrame encodes domain and ipv6 targets correctly`() {
        val uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd"
        val nonce = ByteArray(16) { it.toByte() }

        val domainFrame = AmirProtocol.buildInitFrame(uuid, "example.com", 80, nonce)
        val domainEnc = domainFrame.payload.copyOfRange(16, domainFrame.payload.size - 8)
        val domainDec = AmirProtocol.xorCopy(domainEnc, 0, domainEnc.size, domainFrame.key)
        assertEquals(1, domainDec[0].toInt()) // cmd TCP
        assertEquals(80, ((domainDec[1].toInt() and 0xFF) shl 8) or (domainDec[2].toInt() and 0xFF))
        assertEquals(2, domainDec[3].toInt()) // atyp domain
        assertEquals("example.com".length, domainDec[4].toInt() and 0xFF)
        assertEquals("example.com", String(domainDec, 5, domainDec[4].toInt() and 0xFF, Charsets.UTF_8))

        val v6Frame = AmirProtocol.buildInitFrame(uuid, "2606:4700:4700::1111", 443, nonce)
        val v6Enc = v6Frame.payload.copyOfRange(16, v6Frame.payload.size - 8)
        val v6Dec = AmirProtocol.xorCopy(v6Enc, 0, v6Enc.size, v6Frame.key)
        assertEquals(3, v6Dec[3].toInt()) // atyp IPv6
        assertEquals(1 + 2 + 1 + 16, v6Dec.size)
    }

    @Test
    fun `xorInPlace and fusedXorAndMaskCopy match scalar reference across sizes`() {
        val key = ByteArray(16) { (it * 31 + 5).toByte() }
        val m0 = 0x1A; val m1 = 0x2B; val m2 = 0x3C; val m3 = 0x4D
        val masks = intArrayOf(m0, m1, m2, m3)

        for (len in listOf(0, 1, 3, 4, 15, 16, 17, 63, 64, 1029)) {
            val src = ByteArray(len + 8) { (it * 17 + 3).toByte() }
            val inPlace = src.copyOf()
            AmirProtocol.xorInPlace(inPlace, 4, len, key)
            val refXor = AmirProtocol.xorCopy(src, 4, len, key)
            assertArrayEquals("xorInPlace mismatch for len=$len", refXor, inPlace.copyOfRange(4, 4 + len))

            // Fused AMIR + WS mask
            val fused = ByteArray(len + 10)
            AmirProtocol.fusedXorAndMaskCopy(src, 4, fused, 6, len, key, m0, m1, m2, m3)
            val expectedFused = ByteArray(len) { i ->
                (src[4 + i].toInt() xor key[i and 15].toInt() xor masks[i and 3]).toByte()
            }
            assertArrayEquals("fusedXorAndMaskCopy(withKey) mismatch for len=$len", expectedFused, fused.copyOfRange(6, 6 + len))

            // Mask-only (init frame)
            val maskOnly = ByteArray(len + 10)
            AmirProtocol.fusedXorAndMaskCopy(src, 4, maskOnly, 6, len, null, m0, m1, m2, m3)
            val expectedMaskOnly = ByteArray(len) { i ->
                (src[4 + i].toInt() xor masks[i and 3]).toByte()
            }
            assertArrayEquals("fusedXorAndMaskCopy(maskOnly) mismatch for len=$len", expectedMaskOnly, maskOnly.copyOfRange(6, 6 + len))
        }
    }

    @Test
    fun `packetCodec roundtrips TCP with options and UDP packets`() {
        val srcIp = (10 shl 24) or (0 shl 16) or (0 shl 8) or 2
        val dstIp = (1 shl 24) or (1 shl 16) or (1 shl 8) or 1
        val payload = "hello-palang".toByteArray()

        val tcpBytes = PacketCodec.buildTcpPacket(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = 54321,
            dstPort = 443,
            seqNum = 1000L,
            ackNum = 2000L,
            flags = PacketCodec.TCP_SYN or PacketCodec.TCP_ACK,
            window = 65535,
            payload = payload,
            mssOption = 1460,
            windowScaleOption = 7
        )
        val ip = PacketCodec.parseIpv4Header(tcpBytes, tcpBytes.size)
        assertNotNull(ip)
        val tcp = PacketCodec.parseTcp(tcpBytes, ip!!)
        assertNotNull(tcp)
        assertEquals(54321, tcp!!.srcPort)
        assertEquals(443, tcp.dstPort)
        assertEquals(1000L, tcp.seqNum)
        assertEquals(2000L, tcp.ackNum)
        assertEquals(7, tcp.windowScaleOption)
        assertEquals(payload.size, tcp.payloadLength)
        assertArrayEquals(payload, tcpBytes.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength))

        val udpBytes = PacketCodec.buildUdpPacket(srcIp, dstIp, 53000, 53, payload)
        val udpIp = PacketCodec.parseIpv4Header(udpBytes, udpBytes.size)!!
        val udp = PacketCodec.parseUdp(udpBytes, udpIp)!!
        assertEquals(53000, udp.srcPort)
        assertEquals(53, udp.dstPort)
        assertArrayEquals(payload, udpBytes.copyOfRange(udp.payloadOffset, udp.payloadOffset + udp.payloadLength))

        // Sequence diff wrap-around
        assertEquals(10L, PacketCodec.seqDiff(5L, 0xFFFFFFFBL))
        assertEquals(-10L, PacketCodec.seqDiff(0xFFFFFFFBL, 5L))
    }

    @Test
    fun `amirConfigCodec encodes and decodes amir uri format accurately`() {
        val original = VpnProfile(
            name = "پلنگ اصلی",
            uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd",
            workerHost = "twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev",
            workerUrl = "wss://twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev/",
            cleanIp = "172.67.70.244",
            useCleanIp = true
        )

        val uri = AmirConfigCodec.encode(original)
        assertTrue(uri.startsWith("amir://63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd?"))
        assertTrue(uri.contains("&172.67.70.244#"))

        val decoded = AmirConfigCodec.decode(uri).getOrThrow()
        assertEquals(original.name, decoded.name)
        assertEquals(original.uuid, decoded.uuid)
        assertEquals(original.workerHost, decoded.workerHost)
        assertEquals(original.workerUrl, decoded.workerUrl)
        assertEquals(original.cleanIp, decoded.cleanIp)
        assertTrue(decoded.useCleanIp)

        val noCleanIp = AmirConfigCodec.decode(
            "amir://11111111-2222-3333-4444-555555555555?wss://example.workers.dev/&#Direct"
        ).getOrThrow()
        assertEquals("", noCleanIp.cleanIp)
        assertFalse(noCleanIp.useCleanIp)
        assertEquals("Direct", noCleanIp.name)
    }

    @Test
    fun `updateChecker compares semantic and ci build tags accurately`() {
        assertTrue(UpdateChecker.isRemoteNewer("v1.2.0", "1.1.0", 2))
        assertFalse(UpdateChecker.isRemoteNewer("v1.1.0", "1.1.0", 2))
        assertFalse(UpdateChecker.isRemoteNewer("v1.0.9", "1.1.0", 2))
        assertTrue(UpdateChecker.isRemoteNewer("debug-apk-build-15", "1.1.0", 110))
        assertFalse(UpdateChecker.isRemoteNewer("debug-apk-build-10", "1.1.0", 110))
    }

    @Test
    fun `tunnel engine defaults match MTU 1500, 64KB chunk size, WS pool size 4, 128KB stream buffer, and multi-IP and subproto pools`() {
        assertEquals("1.1.1.1", VpnProfile.DEFAULT_DNS)
        assertEquals(1500, com.example.vpn.TunBridge.TUN_MTU)
        assertEquals(65_536, AmirProtocol.CHUNK_SIZE)
        assertEquals(6, AmirProtocol.WS_POOL_SIZE)
        assertEquals(32_768, AmirProtocol.MIN_CHUNK)
        assertEquals(65_536, AmirProtocol.MAX_CHUNK)
        assertEquals(65_536, AmirProtocol.UPLOAD_CHUNK)
        assertEquals(131_072, AmirProtocol.STREAM_BUFFER)

        val sampleProfile = VpnProfile(
            name = "Test Profile",
            uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd",
            workerHost = "example.workers.dev",
            workerUrl = "wss://example.workers.dev/",
            cleanIp = VpnProfile.DEFAULT_CLEAN_IP,
            useCleanIp = true,
            subprotocol = VpnProfile.DEFAULT_SUBPROTO
        )
        assertEquals(
            listOf("172.67.70.244", "104.16.132.229", "104.17.70.14", "188.114.96.1"),
            sampleProfile.cleanIpList
        )
        assertEquals(
            listOf("chat.v2", "chat", "superchat", "echo"),
            sampleProfile.subprotocolList
        )

        repeat(100) {
            val chunk = AmirProtocol.randomChunkSize()
            assertTrue("chunk $chunk out of [32768, 65536]", chunk in 32_768..65_536)
        }

        // ACK with extra trailing bytes (>= 16 bytes) must still validate first 16 bytes
        val key = AmirProtocol.deriveKey(sampleProfile.uuid, ByteArray(16) { it.toByte() })
        val okMac = AmirProtocol.hmacSha256(key, "OK".toByteArray(Charsets.UTF_8)).copyOfRange(0, 16)
        val wireAckExtended = AmirProtocol.xorCopy(okMac, 0, 16, key) + byteArrayOf(0x11, 0x22, 0x33)
        assertTrue(AmirProtocol.verifyAck(wireAckExtended, key))
    }

    @Test
    fun `defaults use system theme and empty profile list`() {
        assertEquals(com.example.model.ThemePref.SYSTEM, com.example.model.ThemePref.fromId(null))
        assertEquals(com.example.model.ThemePref.SYSTEM, com.example.model.ThemePref.fromId("unknown"))

        val defaults = com.example.data.StoredSettings()
        assertTrue(defaults.profiles.isEmpty())
        assertEquals(null, defaults.activeProfile)
        assertEquals(com.example.model.ThemePref.SYSTEM, defaults.themePref)
    }

    @Test
    fun `tunnelDiagnostics converts country codes to flags and parses geo json responses`() {
        assertEquals("🇩🇪", com.example.vpn.TunnelDiagnostics.countryCodeToFlagEmoji("DE"))
        assertEquals("🇺🇸", com.example.vpn.TunnelDiagnostics.countryCodeToFlagEmoji("us"))
        assertEquals("🇳🇱", com.example.vpn.TunnelDiagnostics.countryCodeToFlagEmoji("NL"))
        assertEquals("🇮🇷", com.example.vpn.TunnelDiagnostics.countryCodeToFlagEmoji("IR"))
        assertEquals("🌐", com.example.vpn.TunnelDiagnostics.countryCodeToFlagEmoji("invalid"))

        val ipApiJson = """{"status":"success","country":"Germany","countryCode":"DE","city":"Frankfurt","query":"104.28.10.1"}"""
        val de = com.example.vpn.TunnelDiagnostics.parseGeoJson(ipApiJson)
        assertNotNull(de)
        assertEquals("DE", de!!.countryCode)
        assertEquals("🇩🇪", de.flagEmoji)
        assertEquals("آلمان", de.displayCountry(com.example.model.AppLang.FA))
        assertEquals("Germany", de.displayCountry(com.example.model.AppLang.EN))
        assertEquals("Frankfurt", de.city)
        assertEquals("104.28.10.1", de.ip)

        val ipWhoJson = """{"success":true,"ip":"185.10.20.30","country":"Netherlands","country_code":"NL","city":"Amsterdam"}"""
        val nl = com.example.vpn.TunnelDiagnostics.parseGeoJson(ipWhoJson)
        assertNotNull(nl)
        assertEquals("NL", nl!!.countryCode)
        assertEquals("🇳🇱", nl.flagEmoji)
        assertEquals("هلند", nl.displayCountry(com.example.model.AppLang.FA))
        assertEquals("Amsterdam", nl.city)
        assertEquals("185.10.20.30", nl.ip)
    }

    @Test
    fun `tunnelDiagnostics caches geo result and skips re-query when exit IP is unchanged`() {
        var cache = com.example.model.GeoCacheState()
        var fullGeoCalls = 0
        val deInfo = com.example.model.GeoLocationInfo(
            countryCode = "DE",
            countryNameEn = "Germany",
            countryNameFa = "آلمان",
            flagEmoji = "🇩🇪",
            city = "Frankfurt",
            ip = "104.28.10.1"
        )
        val nlInfo = com.example.model.GeoLocationInfo(
            countryCode = "NL",
            countryNameEn = "Netherlands",
            countryNameFa = "هلند",
            flagEmoji = "🇳🇱",
            city = "Amsterdam",
            ip = "185.10.20.30"
        )

        // 1st lookup: IP not in cache -> queries GeoIP once and stores in cache
        val first = com.example.vpn.TunnelDiagnostics.resolveWithProviders(
            routeKey = "p1|w|true|172.67.70.244",
            cache = cache,
            fetchExitIp = { Result.success("104.28.10.1") },
            fetchFullGeo = { fullGeoCalls++; Result.success(deInfo) },
            onCacheUpdated = { cache = it }
        ).getOrThrow()
        assertFalse(first.fromCache)
        assertEquals("DE", first.info.countryCode)
        assertEquals(1, fullGeoCalls)

        // 2nd lookup: same IP -> serves from cache and does NOT call GeoIP again
        val second = com.example.vpn.TunnelDiagnostics.resolveWithProviders(
            routeKey = "p1|w|true|172.67.70.244",
            cache = cache,
            fetchExitIp = { Result.success("104.28.10.1") },
            fetchFullGeo = { fullGeoCalls++; Result.success(nlInfo) },
            onCacheUpdated = { cache = it }
        ).getOrThrow()
        assertTrue(second.fromCache)
        assertEquals("DE", second.info.countryCode)
        assertEquals(1, fullGeoCalls)

        // 3rd lookup: IP changed -> queries GeoIP once and caches new IP
        val third = com.example.vpn.TunnelDiagnostics.resolveWithProviders(
            routeKey = "p1|w|true|172.67.70.244",
            cache = cache,
            fetchExitIp = { Result.success("185.10.20.30") },
            fetchFullGeo = { fullGeoCalls++; Result.success(nlInfo) },
            onCacheUpdated = { cache = it }
        ).getOrThrow()
        assertFalse(third.fromCache)
        assertEquals("NL", third.info.countryCode)
        assertEquals(2, fullGeoCalls)
    }

    @Test
    fun `packetCodec builds valid 0ms Fake-IP DNS A response`() {
        // Minimal DNS query for "example.com" (Type A=1, Class IN=1)
        val query = byteArrayOf(
            0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            7, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0,
            0x00, 0x01, 0x00, 0x01
        )
        val q = PacketCodec.parseDnsQuestion(query)
        assertNotNull(q)
        assertEquals("example.com", q!!.qName)
        assertEquals(1, q.qType)

        val fakeIp = (198 shl 24) or (18 shl 16) or (0 shl 8) or 42
        val resp = PacketCodec.buildDnsFakeIpResponse(query, q.questionEndOffset, fakeIp, ttlSeconds = 1)
        val records = PacketCodec.extractDnsARecords(resp)
        assertEquals(1, records.size)
        assertEquals("198.18.0.42" to "example.com", records[0])
    }

    @Test
    fun `rustCoreBridge initializes safely without native binary and native stats sync computes speed`() {
        // On host JVM unit tests libpalang_rust.so is absent; isAvailable must cleanly be false without throwing
        assertFalse(com.example.vpn.RustCoreBridge.isAvailable)

        com.example.data.VpnStateStore.resetSessionCounters()
        com.example.data.VpnStateStore.syncNativeStats(
            rxBytes = 1_048_576L,
            txBytes = 262_144L,
            activeTunnelsCount = 4,
            totalTunnelsCount = 12L
        )
        val first = com.example.data.VpnStateStore.stats.value
        assertEquals(1_048_576L, first.rxBytes)
        assertEquals(262_144L, first.txBytes)
        assertEquals(1_048_576L, first.rxBps)
        assertEquals(262_144L, first.txBps)
        assertEquals(4, first.activeTunnels)
        assertEquals(12L, first.totalTunnels)

        com.example.data.VpnStateStore.syncNativeStats(
            rxBytes = 2_097_152L,
            txBytes = 393_216L,
            activeTunnelsCount = 3,
            totalTunnelsCount = 15L
        )
        val second = com.example.data.VpnStateStore.stats.value
        assertEquals(1_048_576L, second.rxBps)
        assertEquals(131_072L, second.txBps)
        assertEquals(3, second.activeTunnels)
        assertEquals(15L, second.totalTunnels)
    }

    @Test
    fun `packetCodec sniffs TLS SNI, HTTP Host, and detects poisoned IPs for Zero-DNS SOCKS5 tunneling`() {
        // Poisoned Iranian ISP IP (10.10.34.35) vs real Telegram DC IP (149.154.167.50)
        val poisonedIp = (10 shl 24) or (10 shl 16) or (34 shl 8) or 35
        val telegramIp = (149 shl 24) or (154 shl 16) or (167 shl 8) or 50
        assertTrue(PacketCodec.isPrivateOrPoisonedIp(poisonedIp))
        assertFalse(PacketCodec.isPrivateOrPoisonedIp(telegramIp))

        // Build minimal valid TLS 1.2 ClientHello with SNI = "youtube.com"
        val sniHost = "youtube.com".toByteArray(Charsets.US_ASCII)
        val sniEntryLen = 3 + sniHost.size
        val sniExtLen = 2 + sniEntryLen
        val extsLen = 4 + sniExtLen
        val bodyLen = 2 + 32 + 1 + 2 + 2 + 1 + 1 + 2 + extsLen
        val hello = java.io.ByteArrayOutputStream()
        // Record header: handshake (0x16), TLS 1.0 (0x03 0x01), length = 4 + bodyLen
        hello.write(byteArrayOf(0x16, 0x03, 0x01, (((4 + bodyLen) ushr 8) and 0xFF).toByte(), ((4 + bodyLen) and 0xFF).toByte()))
        // Handshake header: ClientHello (0x01), 3-byte length
        hello.write(byteArrayOf(0x01, 0x00, ((bodyLen ushr 8) and 0xFF).toByte(), (bodyLen and 0xFF).toByte()))
        // Client version (TLS 1.2) + 32 zero random bytes
        hello.write(byteArrayOf(0x03, 0x03))
        hello.write(ByteArray(32))
        // Session ID len = 0
        hello.write(0)
        // Cipher suites: len=2, 1 suite (0x1301)
        hello.write(byteArrayOf(0x00, 0x02, 0x13, 0x01))
        // Compression methods: len=1, null
        hello.write(byteArrayOf(0x01, 0x00))
        // Extensions total length
        hello.write(byteArrayOf(((extsLen ushr 8) and 0xFF).toByte(), (extsLen and 0xFF).toByte()))
        // SNI extension (type 0x0000)
        hello.write(byteArrayOf(0x00, 0x00, ((sniExtLen ushr 8) and 0xFF).toByte(), (sniExtLen and 0xFF).toByte()))
        hello.write(byteArrayOf(((sniEntryLen ushr 8) and 0xFF).toByte(), (sniEntryLen and 0xFF).toByte()))
        hello.write(byteArrayOf(0x00, ((sniHost.size ushr 8) and 0xFF).toByte(), (sniHost.size and 0xFF).toByte()))
        hello.write(sniHost)

        assertEquals("youtube.com", PacketCodec.extractTlsSni(hello.toByteArray()))

        // HTTP Host header sniffing
        val httpReq = "GET / HTTP/1.1\r\nHost: Example.ORG:8080\r\nUser-Agent: test\r\n\r\n".toByteArray(Charsets.US_ASCII)
        assertEquals("example.org", PacketCodec.extractHttpHost(httpReq))

        // Non-TLS binary payload (e.g., Telegram MTProto) returns null -> connects straight by IP
        val mtproto = ByteArray(64) { (it * 7 + 11).toByte() }
        assertEquals(null, PacketCodec.extractTlsSni(mtproto))
        assertEquals(null, PacketCodec.extractHttpHost(mtproto))
    }

    @Test
    fun `amir2 buildInitV2Frame matches rust wire format with proxy IP and without trailing HMAC tag`() {
        val secret = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd"
        val nonce = ByteArray(16) { (it * 19 + 3).toByte() }
        val proxyIp = "104.16.1.1"
        val initialPayload = "GET / HTTP/1.1".toByteArray(Charsets.US_ASCII)

        val frame = AmirProtocol.buildInitV2Frame(
            secret = secret,
            host = "1.1.1.1",
            port = 443,
            proxyIp = proxyIp,
            initialPayload = initialPayload,
            nonce = nonce
        )

        val expectedKey = AmirProtocol.deriveKey(secret, nonce)
        assertArrayEquals(expectedKey, frame.key)

        val proxyBytes = proxyIp.toByteArray(Charsets.UTF_8)
        val expectedBody = byteArrayOf(
            1, 0x01, 0xBB.toByte(), // cmd TCP + port 443
            1, 1, 1, 1, 1,          // atyp IPv4 + 1.1.1.1
            ((proxyBytes.size ushr 8) and 0xFF).toByte(),
            (proxyBytes.size and 0xFF).toByte()
        ) + proxyBytes + initialPayload
        val expectedEnc = AmirProtocol.xorCopy(expectedBody, 0, expectedBody.size, expectedKey)

        // AMIR2 has NO trailing 8-byte HMAC tag: total length == 16 + body.size
        assertEquals(16 + expectedBody.size, frame.payload.size)
        assertArrayEquals(nonce, frame.payload.copyOfRange(0, 16))
        assertArrayEquals(expectedEnc, frame.payload.copyOfRange(16, frame.payload.size))

        // Empty proxy IP (Direct Worker mode) encodes proxy_len = 0
        val directFrame = AmirProtocol.buildInitV2Frame(
            secret = secret,
            host = "example.com",
            port = 80,
            proxyIp = "",
            initialPayload = ByteArray(0),
            nonce = nonce
        )
        val directDec = AmirProtocol.xorCopy(directFrame.payload, 16, directFrame.payload.size - 16, directFrame.key)
        assertEquals(1, directDec[0].toInt()) // TCP
        assertEquals(80, ((directDec[1].toInt() and 0xFF) shl 8) or (directDec[2].toInt() and 0xFF))
        assertEquals(2, directDec[3].toInt()) // Domain
        val hostLen = directDec[4].toInt() and 0xFF
        assertEquals("example.com", String(directDec, 5, hostLen, Charsets.UTF_8))
        val proxyLenOffset = 5 + hostLen
        assertEquals(0, ((directDec[proxyLenOffset].toInt() and 0xFF) shl 8) or (directDec[proxyLenOffset + 1].toInt() and 0xFF))
        assertEquals(proxyLenOffset + 2, directDec.size)
    }

    @Test
    fun `amirConfigCodec encodes and decodes amir2 uri preserving protocol proxyIp and proxyDomain`() {
        val original = VpnProfile(
            name = "پروفایل AMIR2",
            uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd",
            workerHost = "worker.example.workers.dev",
            workerUrl = "wss://worker.example.workers.dev/",
            cleanIp = "172.67.70.244",
            useCleanIp = true,
            protocol = com.example.model.AmirProtocolType.AMIR2,
            proxyIp = "104.21.55.12",
            proxyDomain = "custom.proxy.example"
        )

        val uri = AmirConfigCodec.encode(original)
        assertTrue(uri.startsWith("amir2://63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd?"))
        assertTrue(uri.contains("proxy=104.21.55.12"))
        assertTrue(uri.contains("domain=custom.proxy.example"))

        val decoded = AmirConfigCodec.decode(uri).getOrThrow()
        assertEquals(com.example.model.AmirProtocolType.AMIR2, decoded.protocol)
        assertEquals(original.name, decoded.name)
        assertEquals(original.uuid, decoded.uuid)
        assertEquals(original.workerHost, decoded.workerHost)
        assertEquals(original.cleanIp, decoded.cleanIp)
        assertEquals("104.21.55.12", decoded.proxyIp)
        assertEquals("custom.proxy.example", decoded.proxyDomain)
        assertTrue(decoded.useCleanIp)

        // Default proxyDomain is omitted from URI for compactness and restored on decode
        val withDefaultDomain = original.copy(proxyDomain = VpnProfile.DEFAULT_PROXY_DOMAIN)
        val defaultUri = AmirConfigCodec.encode(withDefaultDomain)
        assertFalse(defaultUri.contains("domain="))
        val decodedDefault = AmirConfigCodec.decode(defaultUri).getOrThrow()
        assertEquals(VpnProfile.DEFAULT_PROXY_DOMAIN, decodedDefault.proxyDomain)
    }

    @Test
    fun `amir2ProxyScanner parses DoH IPv4 and IPv6 answers and matches updated AMIR2 tuning`() {
        assertEquals(8, AmirProtocol.AMIR2_WS_POOL_SIZE)
        assertEquals(5_000, AmirProtocol.AMIR2_CONNECT_TIMEOUT_MS)
        assertEquals(5_000, AmirProtocol.AMIR2_ACK_TIMEOUT_MS)
        assertEquals(100L, AmirProtocol.AMIR2_POOL_WAIT_MS)
        assertEquals(60L, AmirProtocol.AMIR2_POOL_RETRY_MS)
        assertEquals(1_200, AmirProtocol.AMIR2_TCP_PROBE_TIMEOUT_MS)
        assertEquals(1_200, com.example.vpn.Amir2ProxyScanner.TCP_PROBE_TIMEOUT_MS)
        assertEquals("chat.v2", AmirProtocol.AMIR2_SUBPROTOCOL)

        val dohJson = """
            {
              "Status": 0,
              "Answer": [
                {"name": "Bpb.yousef.isegaro.com", "type": 5, "data": "alias.example.net."},
                {"name": "Bpb.yousef.isegaro.com", "type": 1, "data": "104.16.132.229"},
                {"name": "Bpb.yousef.isegaro.com", "type": 1, "data": "172.67.70.244"},
                {"name": "Bpb.yousef.isegaro.com", "type": 1, "data": "104.16.132.229"},
                {"name": "Bpb.yousef.isegaro.com", "type": 28, "data": "2606:4700::1111"}
              ]
            }
        """.trimIndent()

        val ips = com.example.vpn.Amir2ProxyScanner.parseDohIpAnswers(dohJson)
        assertEquals(listOf("104.16.132.229", "172.67.70.244", "2606:4700::1111"), ips)
    }

    @Test
    fun `appColorTheme resolves all 5 palettes and defaults to pumpkin`() {
        assertEquals(com.example.model.AppColorTheme.PUMPKIN, com.example.model.AppColorTheme.fromId(null))
        assertEquals(com.example.model.AppColorTheme.PUMPKIN, com.example.model.AppColorTheme.fromId("unknown"))
        assertEquals(5, com.example.model.AppColorTheme.entries.size)
        for (theme in com.example.model.AppColorTheme.entries) {
            assertEquals(theme, com.example.model.AppColorTheme.fromId(theme.id))
        }
        assertEquals(com.example.model.AppColorTheme.PUMPKIN, com.example.data.StoredSettings().colorTheme)
    }

    @Test
    fun `tunnelDiagnostics parses cloudflare trace and merges dual IP locations with cache`() {
        val traceRaw = """
            fl=21f45
            h=cloudflare.com
            ip=2a09:bac5:1234::1
            ts=1732940000.123
            visit_scheme=https
            uag=PalaNG/2.0
            colo=FRA
            sliver=none
            http=http/1.1
            loc=DE
            tls=TLSv1.3
            sni=plaintext
            warp=off
        """.trimIndent()

        val cf = com.example.vpn.TunnelDiagnostics.parseCloudflareTrace(traceRaw)
        assertNotNull(cf)
        assertEquals("DE", cf!!.countryCode)
        assertEquals("🇩🇪", cf.flagEmoji)
        assertEquals("آلمان", cf.displayCountry(com.example.model.AppLang.FA))
        assertEquals("FRA", cf.colo)
        assertEquals("2a09:bac5:1234::1", cf.ip)

        // Chunked HTTP body decoding
        val chunkedHttp = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n" +
            "11\r\nip=1.2.3.4\nloc=NL\r\n0\r\n\r\n"
        val decodedBody = com.example.vpn.TunnelDiagnostics.extractDecodedHttpBody(chunkedHttp)
        val cfChunked = com.example.vpn.TunnelDiagnostics.parseCloudflareTrace(decodedBody)
        assertNotNull(cfChunked)
        assertEquals("1.2.3.4", cfChunked!!.ip)
        assertEquals("NL", cfChunked.countryCode)

        // Dual cache flow: both Primary + Cloudflare Trace cached together and served from cache on repeat
        var cache = com.example.model.GeoCacheState()
        var primaryCalls = 0
        var traceCalls = 0
        val primary = com.example.model.GeoLocationInfo(
            countryCode = "US",
            countryNameEn = "United States",
            countryNameFa = "آمریکا",
            flagEmoji = "🇺🇸",
            city = "Ashburn",
            ip = "198.51.100.10"
        )

        val first = com.example.vpn.TunnelDiagnostics.resolveWithProviders(
            routeKey = "dual-route",
            cache = cache,
            fetchExitIp = { Result.success("198.51.100.10") },
            fetchFullGeo = { primaryCalls++; Result.success(primary) },
            fetchSecondaryTrace = { traceCalls++; Result.success(cf) },
            onCacheUpdated = { cache = it }
        ).getOrThrow()
        assertFalse(first.fromCache)
        assertEquals("US", first.info.countryCode)
        val firstSecondary = first.info.secondary
        assertNotNull(firstSecondary)
        assertEquals("DE", firstSecondary!!.countryCode)
        assertEquals("FRA", firstSecondary.colo)
        assertEquals(1, primaryCalls)
        assertEquals(1, traceCalls)

        val second = com.example.vpn.TunnelDiagnostics.resolveWithProviders(
            routeKey = "dual-route",
            cache = cache,
            fetchExitIp = { Result.success("198.51.100.10") },
            fetchFullGeo = { primaryCalls++; Result.success(primary) },
            fetchSecondaryTrace = { traceCalls++; Result.success(cf) },
            onCacheUpdated = { cache = it }
        ).getOrThrow()
        assertTrue(second.fromCache)
        assertEquals("DE", second.info.secondary!!.countryCode)
        assertEquals(1, primaryCalls)
        assertEquals(1, traceCalls)
    }

    @Test
    fun `packetCodec builds empty NOERROR for AAAA queries and patches DNS transaction IDs`() {
        // Minimal DNS AAAA query (qtype = 28 = 0x001C) for "google.com"
        val aaaaQuery = byteArrayOf(
            0xAB.toByte(), 0xCD.toByte(), 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            6, 'g'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte(), 'g'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(),
            3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0,
            0x00, 0x1C, 0x00, 0x01
        )
        val q = PacketCodec.parseDnsQuestion(aaaaQuery)
        assertNotNull(q)
        assertEquals(0xABCD, q!!.transactionId)
        assertEquals("google.com", q.qName)
        assertEquals(28, q.qType)

        val empty = PacketCodec.buildEmptyDnsNoErrorResponse(aaaaQuery, q.questionEndOffset)
        assertEquals(0x81, empty[2].toInt() and 0xFF) // QR=1, RD=1
        assertEquals(0x80, empty[3].toInt() and 0xFF) // RA=1, RCODE=NOERROR(0)
        assertEquals(0, ((empty[6].toInt() and 0xFF) shl 8) or (empty[7].toInt() and 0xFF)) // ANCOUNT=0

        val patched = PacketCodec.patchDnsTransactionId(empty, 0x1234)
        assertEquals(0x12, patched[0].toInt() and 0xFF)
        assertEquals(0x34, patched[1].toInt() and 0xFF)
    }

    @Test
    fun `amir2ProxyScanner sanitizes domains, filters poisoned and NAT64 IPs, and builds valid DNS A queries`() {
        assertEquals(
            "bpb.yousef.isegaro.com",
            com.example.vpn.Amir2ProxyScanner.sanitizeDomainInput("  HTTPS://Bpb.yousef.isegaro.com:443/path?x=1  ")
        )
        assertTrue(com.example.vpn.Amir2ProxyScanner.isUsablePublicIp("104.16.132.229"))
        assertTrue(com.example.vpn.Amir2ProxyScanner.isUsablePublicIp("2606:4700::1111"))
        assertFalse(com.example.vpn.Amir2ProxyScanner.isUsablePublicIp("10.10.34.35"))
        assertFalse(com.example.vpn.Amir2ProxyScanner.isUsablePublicIp("192.168.1.1"))
        assertFalse(com.example.vpn.Amir2ProxyScanner.isUsablePublicIp("64:ff9b::104.16.132.229"))
        assertFalse(com.example.vpn.Amir2ProxyScanner.isUsablePublicIp("fe80::1"))

        val dnsQuery = com.example.vpn.Amir2ProxyScanner.buildDnsAQuery("bpb.yousef.isegaro.com")
        val parsed = PacketCodec.parseDnsQuestion(dnsQuery)
        assertNotNull(parsed)
        assertEquals("bpb.yousef.isegaro.com", parsed!!.qName)
        assertEquals(1, parsed.qType)
    }

    @Test
    fun `realDelay uses gstatic generate_204 and parses HTTP status lines strictly`() {
        assertEquals("https://www.gstatic.com/generate_204", com.example.vpn.TunnelDiagnostics.REAL_DELAY_URL)
        assertEquals("www.gstatic.com", com.example.vpn.TunnelDiagnostics.REAL_DELAY_HOST)
        assertEquals(443, com.example.vpn.TunnelDiagnostics.REAL_DELAY_PORT)
        assertEquals("/generate_204", com.example.vpn.TunnelDiagnostics.REAL_DELAY_PATH)

        assertEquals(204, com.example.vpn.TunnelDiagnostics.parseHttpStatusCode("HTTP/1.1 204 No Content"))
        assertEquals(200, com.example.vpn.TunnelDiagnostics.parseHttpStatusCode("HTTP/1.0 200 OK"))
        assertEquals(502, com.example.vpn.TunnelDiagnostics.parseHttpStatusCode("HTTP/1.1 502 Bad Gateway"))
        assertEquals(null, com.example.vpn.TunnelDiagnostics.parseHttpStatusCode("GARBAGE"))
        assertEquals(null, com.example.vpn.TunnelDiagnostics.parseHttpStatusCode(""))
    }

    @Test
    fun `cloudflareDeployer converts GitHub URLs and enforces safe HTTPS script URLs`() {
        val raw = com.example.vpn.CloudflareDeployer.toRawGitHubUrl(
            "https://github.com/Gol-pesar/AMIR2/blob/main/worker.js"
        )
        assertEquals("https://raw.githubusercontent.com/Gol-pesar/AMIR2/main/worker.js", raw)

        val validated = com.example.vpn.CloudflareDeployer.validateRemoteScriptUrl(
            "https://github.com/Gol-pesar/AmirProtocol/blob/main/worker.js"
        )
        assertEquals("https://raw.githubusercontent.com/Gol-pesar/AmirProtocol/main/worker.js", validated)

        val blockedUrls = listOf(
            "http://raw.githubusercontent.com/Gol-pesar/AMIR2/main/worker.js",
            "https://127.0.0.1/worker.js",
            "https://localhost/worker.js",
            "https://169.254.169.254/latest/meta-data",
            "https://192.168.1.10/worker.js",
            "https://10.0.0.5/worker.js",
            "https://user:pass@github.com/a/b/blob/main/worker.js"
        )
        for (bad in blockedUrls) {
            val threw = runCatching {
                com.example.vpn.CloudflareDeployer.validateRemoteScriptUrl(bad)
            }.isFailure
            assertTrue("Expected URL to be rejected: $bad", threw)
        }
    }

    @Test
    fun `cloudflareDeployer injects AMIR1 UUID and AMIR2 SECRET_DEFAULT accurately`() {
        val amir2Src = """
            // header comment
            const SECRET_DEFAULT = 'old-secret';
            const OTHER = 'keep-me';
            export default { fetch() { return new Response('ok'); } };
        """.trimIndent()
        val amir2Patched = com.example.vpn.CloudflareDeployer.injectAuth(
            amir2Src,
            com.example.vpn.DeployPreset.AMIR2,
            "98765"
        )
        assertTrue(amir2Patched.contains("const SECRET_DEFAULT = '98765';"))
        assertTrue(amir2Patched.contains("const OTHER = 'keep-me';"))
        assertEquals(amir2Src.lines().size, amir2Patched.lines().size)

        val missingSecretThrew = runCatching {
            com.example.vpn.CloudflareDeployer.injectAuth(
                "export default {};",
                com.example.vpn.DeployPreset.AMIR2,
                "1234"
            )
        }.isFailure
        assertTrue("Expected missing SECRET_DEFAULT to throw", missingSecretThrew)

        val uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd"
        val amir1Src = "const UUID = \"00000000-0000-0000-0000-000000000000\";\nconsole.log(UUID);"
        val amir1Patched = com.example.vpn.CloudflareDeployer.injectAuth(
            amir1Src,
            com.example.vpn.DeployPreset.AMIR1,
            uuid
        )
        assertTrue(amir1Patched.startsWith("const UUID = \"$uuid\";"))

        val fallbackPatched = com.example.vpn.CloudflareDeployer.injectAuth(
            "export default {};",
            com.example.vpn.DeployPreset.CUSTOM,
            uuid
        )
        assertTrue(fallbackPatched.startsWith("const UUID = \"$uuid\";\n"))
    }

    @Test
    fun `cloudflareDeployer config keys decode cleanly into VpnProfile and include all 55 Azure regions`() {
        assertEquals(55, com.example.vpn.CloudflareDeployer.AZURE_REGIONS.size)
        assertTrue(com.example.vpn.CloudflareDeployer.AZURE_REGIONS.any { it.code == "germanywestcentral" })

        val uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd"
        val amir1Key = com.example.vpn.CloudflareDeployer.makeConfigKey(
            preset = com.example.vpn.DeployPreset.AMIR1,
            authValue = uuid,
            host = "my-worker.sub.workers.dev",
            workerName = "my-worker",
            proxyIp = ""
        )
        assertEquals("amir://$uuid?wss://my-worker.sub.workers.dev/&#my-worker", amir1Key)
        val decoded1 = AmirConfigCodec.decode(amir1Key).getOrThrow()
        assertEquals(com.example.model.AmirProtocolType.AMIR, decoded1.protocol)
        assertEquals(uuid, decoded1.uuid)
        assertEquals("my-worker.sub.workers.dev", decoded1.workerHost)

        val amir2Key = com.example.vpn.CloudflareDeployer.makeConfigKey(
            preset = com.example.vpn.DeployPreset.AMIR2,
            authValue = "1234",
            host = "my-worker.sub.workers.dev",
            workerName = "my-worker",
            proxyIp = "140.82.34.205"
        )
        assertEquals("amir2://1234?wss://my-worker.sub.workers.dev/&&proxy=140.82.34.205#my-worker%20Config", amir2Key)
        val decoded2 = AmirConfigCodec.decode(amir2Key).getOrThrow()
        assertEquals(com.example.model.AmirProtocolType.AMIR2, decoded2.protocol)
        assertEquals("1234", decoded2.uuid)
        assertEquals("140.82.34.205", decoded2.proxyIp)
        assertEquals("my-worker.sub.workers.dev", decoded2.workerHost)

        assertTrue(com.example.vpn.CloudflareDeployer.looksLikeCloudflareToken("aB3dE5fG7hI9jK1lM3nO5pQ7rS9tU1vW3xY5zA7_"))
        assertFalse(com.example.vpn.CloudflareDeployer.looksLikeCloudflareToken("https://example.com"))
        assertFalse(com.example.vpn.CloudflareDeployer.looksLikeCloudflareToken("short"))
    }

    @Test
    fun `stored settings include allowLan default false and subscription grouping fields`() {
        val defaults = com.example.data.StoredSettings()
        assertFalse(defaults.allowLan)
        assertTrue(defaults.subscriptions.isEmpty())

        val sub = com.example.model.SubscriptionGroup(
            id = "sub-1",
            name = "Cloudflare • my-worker",
            url = ""
        )
        val profile = VpnProfile(
            name = "Worker 1",
            uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd",
            workerHost = "my-worker.sub.workers.dev",
            workerUrl = "wss://my-worker.sub.workers.dev/",
            cleanIp = "",
            subscriptionId = sub.id
        )
        assertEquals("sub-1", profile.subscriptionId)
        assertEquals("Cloudflare • my-worker", sub.name)
    }

    @Test
    fun `httpProxyServer defaults to port 40445 and parses CONNECT and plain HTTP proxy requests`() {
        assertEquals(40445, VpnProfile.DEFAULT_HTTP_PORT)
        assertEquals(40446, VpnProfile.DEFAULT_SOCKS_PORT)

        val connectReq = com.example.vpn.HttpProxyServer.parseRequest(
            requestLine = "CONNECT www.gstatic.com:443 HTTP/1.1",
            headerLines = listOf("Host: www.gstatic.com:443", "Proxy-Connection: Keep-Alive")
        )
        assertNotNull(connectReq)
        assertTrue(connectReq!!.isConnect)
        assertEquals("www.gstatic.com", connectReq.targetHost)
        assertEquals(443, connectReq.targetPort)
        assertEquals(null, connectReq.rewrittenHead)

        val ipv6Connect = com.example.vpn.HttpProxyServer.parseRequest(
            requestLine = "CONNECT [2606:4700::1111]:443 HTTP/1.1",
            headerLines = emptyList()
        )
        assertNotNull(ipv6Connect)
        assertTrue(ipv6Connect!!.isConnect)
        assertEquals("2606:4700::1111", ipv6Connect.targetHost)
        assertEquals(443, ipv6Connect.targetPort)

        val plainReq = com.example.vpn.HttpProxyServer.parseRequest(
            requestLine = "GET http://example.com:8080/test/path?a=1 HTTP/1.1",
            headerLines = listOf(
                "Host: example.com:8080",
                "Proxy-Connection: keep-alive",
                "Proxy-Authorization: Basic dGVzdDp0ZXN0",
                "User-Agent: PalaNG-Test"
            )
        )
        assertNotNull(plainReq)
        assertFalse(plainReq!!.isConnect)
        assertEquals("example.com", plainReq.targetHost)
        assertEquals(8080, plainReq.targetPort)
        val rewritten = String(plainReq.rewrittenHead!!, Charsets.US_ASCII)
        assertTrue(rewritten.startsWith("GET /test/path?a=1 HTTP/1.1\r\n"))
        assertTrue(rewritten.contains("User-Agent: PalaNG-Test\r\n"))
        assertTrue(rewritten.contains("Connection: close\r\n"))
        assertFalse(rewritten.contains("Proxy-Connection"))
        assertFalse(rewritten.contains("Proxy-Authorization"))
    }

    @Test
    fun `upstreamProxyConnector completes HTTP CONNECT and SOCKS5 handshakes with auth over loopback`() {
        val defaults = com.example.data.StoredSettings()
        assertFalse(defaults.upstreamProxy.enabled)
        assertFalse(defaults.upstreamProxy.isUsable)
        assertEquals(com.example.model.UpstreamProxyType.HTTP, defaults.upstreamProxy.type)

        assertEquals("dXNlcjpwYXNz", com.example.vpn.UpstreamProxyConnector.encodeBase64("user:pass".toByteArray()))
        val httpReqStr = com.example.vpn.UpstreamProxyConnector.buildHttpConnectRequest(
            targetHost = "worker.example.dev",
            targetPort = 443,
            username = "alice",
            password = "secret"
        )
        assertTrue(httpReqStr.startsWith("CONNECT worker.example.dev:443 HTTP/1.1\r\n"))
        assertTrue(httpReqStr.contains("Proxy-Authorization: Basic YWxpY2U6c2VjcmV0\r\n"))

        // 1. Live loopback HTTP CONNECT handshake (verifies zero byte over-read into TLS stream)
        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val captured = java.util.concurrent.atomic.AtomicReference<String>("")
            val t = Thread {
                server.accept().use { conn ->
                    val input = conn.getInputStream()
                    val buf = java.io.ByteArrayOutputStream()
                    var state = 0
                    while (true) {
                        val b = input.read()
                        if (b == -1) break
                        buf.write(b)
                        state = when {
                            state == 0 && b == '\r'.code -> 1
                            state == 1 && b == '\n'.code -> 2
                            state == 2 && b == '\r'.code -> 3
                            state == 3 && b == '\n'.code -> break
                            b == '\r'.code -> 1
                            else -> 0
                        }
                    }
                    captured.set(buf.toString("US-ASCII"))
                    conn.getOutputStream().write(
                        "HTTP/1.1 200 Connection Established\r\nX-Proxy: Test\r\n\r\nPING".toByteArray(Charsets.US_ASCII)
                    )
                    conn.getOutputStream().flush()
                }
            }.apply { start() }

            java.net.Socket("127.0.0.1", server.localPort).use { client ->
                client.soTimeout = 3_000
                com.example.vpn.UpstreamProxyConnector.establishTunnel(
                    socket = client,
                    upstream = com.example.model.UpstreamProxyConfig(
                        enabled = true,
                        type = com.example.model.UpstreamProxyType.HTTP,
                        host = "127.0.0.1",
                        port = server.localPort,
                        username = "alice",
                        password = "secret"
                    ),
                    targetHost = "172.67.70.244",
                    targetPort = 443
                )
                val trailing = ByteArray(4)
                java.io.DataInputStream(client.getInputStream()).readFully(trailing)
                assertEquals("PING", String(trailing, Charsets.US_ASCII))
            }
            t.join(3_000)
            assertTrue(captured.get().contains("CONNECT 172.67.70.244:443 HTTP/1.1"))
            assertTrue(captured.get().contains("Proxy-Authorization: Basic YWxpY2U6c2VjcmV0"))
        }

        // 2. Live loopback SOCKS5 + RFC 1929 Username/Password handshake
        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val authOk = java.util.concurrent.atomic.AtomicBoolean(false)
            val targetOk = java.util.concurrent.atomic.AtomicBoolean(false)
            val t = Thread {
                server.accept().use { conn ->
                    val din = java.io.DataInputStream(conn.getInputStream())
                    val out = conn.getOutputStream()
                    // Greeting: VER=5, NMETHODS=2, [0x00, 0x02]
                    val ver = din.readUnsignedByte()
                    val nMethods = din.readUnsignedByte()
                    val methods = ByteArray(nMethods)
                    din.readFully(methods)
                    if (ver == 5 && methods.contains(0x02.toByte())) {
                        out.write(byteArrayOf(0x05, 0x02))
                        out.flush()
                    }
                    // RFC 1929 auth
                    val authVer = din.readUnsignedByte()
                    val uLen = din.readUnsignedByte()
                    val uBytes = ByteArray(uLen).also { din.readFully(it) }
                    val pLen = din.readUnsignedByte()
                    val pBytes = ByteArray(pLen).also { din.readFully(it) }
                    authOk.set(
                        authVer == 1 &&
                            String(uBytes) == "bob" &&
                            String(pBytes) == "pw123"
                    )
                    out.write(byteArrayOf(0x01, 0x00))
                    out.flush()
                    // CONNECT request for domain example.workers.dev:443
                    val reqVer = din.readUnsignedByte()
                    val cmd = din.readUnsignedByte()
                    din.readUnsignedByte() // RSV
                    val atyp = din.readUnsignedByte()
                    val hostLen = din.readUnsignedByte()
                    val hostBytes = ByteArray(hostLen).also { din.readFully(it) }
                    val port = din.readUnsignedShort()
                    targetOk.set(
                        reqVer == 5 && cmd == 1 && atyp == 3 &&
                            String(hostBytes) == "example.workers.dev" && port == 443
                    )
                    // Reply success + immediately send tunnel payload "PONG"
                    out.write(byteArrayOf(0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0))
                    out.write("PONG".toByteArray(Charsets.US_ASCII))
                    out.flush()
                }
            }.apply { start() }

            java.net.Socket("127.0.0.1", server.localPort).use { client ->
                client.soTimeout = 3_000
                com.example.vpn.UpstreamProxyConnector.establishTunnel(
                    socket = client,
                    upstream = com.example.model.UpstreamProxyConfig(
                        enabled = true,
                        type = com.example.model.UpstreamProxyType.SOCKS5,
                        host = "127.0.0.1",
                        port = server.localPort,
                        username = "bob",
                        password = "pw123"
                    ),
                    targetHost = "example.workers.dev",
                    targetPort = 443
                )
                val trailing = ByteArray(4)
                java.io.DataInputStream(client.getInputStream()).readFully(trailing)
                assertEquals("PONG", String(trailing, Charsets.US_ASCII))
            }
            t.join(3_000)
            assertTrue("Expected SOCKS5 RFC 1929 auth to match", authOk.get())
            assertTrue("Expected SOCKS5 CONNECT target to match", targetOk.get())
        }
    }

    @Test
    fun `iranBypassRules matches ir domains domestic sites private ips and banking apps`() {
        assertTrue(com.example.vpn.IranBypassRules.shouldBypassHost("shaparak.ir"))
        assertTrue(com.example.vpn.IranBypassRules.shouldBypassHost("sub.bankmellat.ir."))
        assertTrue(com.example.vpn.IranBypassRules.shouldBypassHost("digikala.com"))
        assertTrue(com.example.vpn.IranBypassRules.shouldBypassHost("api.snapp.cab"))
        assertTrue(com.example.vpn.IranBypassRules.shouldBypassHost("192.168.1.10"))
        assertTrue(com.example.vpn.IranBypassRules.shouldBypassHost("10.0.0.1"))
        assertTrue(com.example.vpn.IranBypassRules.shouldBypassHost("127.0.0.1"))
        assertTrue(com.example.vpn.IranBypassRules.shouldBypassHost("localhost"))

        assertFalse(com.example.vpn.IranBypassRules.shouldBypassHost("google.com"))
        assertFalse(com.example.vpn.IranBypassRules.shouldBypassHost("cloudflare.com"))
        assertFalse(com.example.vpn.IranBypassRules.shouldBypassHost("1.1.1.1"))
        assertFalse(com.example.vpn.IranBypassRules.shouldBypassHost("myworker.workers.dev"))

        assertTrue(com.example.vpn.IranBypassRules.isIranianApp("ir.mci.ecareapp", "My Irancell"))
        assertTrue(com.example.vpn.IranBypassRules.isIranianApp("com.digikala", "Digikala"))
        assertTrue(com.example.vpn.IranBypassRules.isIranianApp("com.example.unknown", "همراه بانک ملی"))
        assertFalse(com.example.vpn.IranBypassRules.isIranianApp("com.whatsapp", "WhatsApp"))
        assertFalse(com.example.vpn.IranBypassRules.isIranianApp("org.telegram.messenger", "Telegram"))
    }

    @Test
    fun `cleanIpScanner generates requested unique valid ipv4 candidates`() {
        val candidates = com.example.vpn.CleanIpScanner.generateCandidates(totalCount = 30)
        assertEquals(30, candidates.size)
        assertEquals(30, candidates.toSet().size)
        val ipv4Regex = Regex("""^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$""")
        for (ip in candidates) {
            assertTrue("Invalid IP format: $ip", ipv4Regex.matches(ip))
            val octets = ip.split('.').map { it.toInt() }
            assertTrue("Octets out of range: $ip", octets.all { it in 0..255 })
            assertTrue("Should not emit network/broadcast last octet: $ip", octets[3] in 1..254)
        }
    }

    @Test
    fun `sortProfilesByLatency orders lowest success first then idle then failed`() {
        val pSlow = VpnProfile(id = "slow", name = "Slow", uuid = "u1", workerHost = "a.workers.dev", workerUrl = "wss://a.workers.dev/", cleanIp = "")
        val pFail = VpnProfile(id = "fail", name = "Fail", uuid = "u2", workerHost = "b.workers.dev", workerUrl = "wss://b.workers.dev/", cleanIp = "")
        val pFast = VpnProfile(id = "fast", name = "Fast", uuid = "u3", workerHost = "c.workers.dev", workerUrl = "wss://c.workers.dev/", cleanIp = "")
        val pIdle = VpnProfile(id = "idle", name = "Idle", uuid = "u4", workerHost = "d.workers.dev", workerUrl = "wss://d.workers.dev/", cleanIp = "")

        val sorted = com.example.ui.VpnViewModel.sortProfilesByLatency(
            profiles = listOf(pSlow, pFail, pFast, pIdle),
            latencies = mapOf(
                "slow" to com.example.model.ConfigLatencyState.Success(420),
                "fail" to com.example.model.ConfigLatencyState.Failed("timeout"),
                "fast" to com.example.model.ConfigLatencyState.Success(95),
                "idle" to com.example.model.ConfigLatencyState.Idle
            )
        )
        assertEquals(listOf("fast", "slow", "idle", "fail"), sorted.map { it.id })
    }

    @Test
    fun `amir21 nat64 prefix parsing and rfc6052 synthesis match all presets`() {
        assertEquals(3, VpnProfile.NAT64_PRESETS.size)
        assertEquals("2a02:898:146:64::", VpnProfile.DEFAULT_NAT64_PREFIX)

        val ipv4 = byteArrayOf(1, 2, 3, 4)

        // Preset 1: Netherlands 2a02:898:146:64::/96 (both with and without /96)
        val nlPrefix = AmirProtocol.parseNat64Prefix96("2a02:898:146:64::")
        val nlPrefixCidr = AmirProtocol.parseNat64Prefix96("2a02:898:146:64::/96")
        assertNotNull(nlPrefix)
        assertArrayEquals(nlPrefix, nlPrefixCidr)
        val nlSynth = AmirProtocol.ipv4ToNat64(nlPrefix!!, ipv4)
        assertEquals(
            java.net.InetAddress.getByName("2a02:898:146:64::102:304").address.toList(),
            nlSynth.toList()
        )

        // Preset 2: USA #1 2602:fc59:b0:64::
        val us1Prefix = AmirProtocol.parseNat64Prefix96("2602:fc59:b0:64::")!!
        val us1Synth = AmirProtocol.ipv4ToNat64(us1Prefix, byteArrayOf(8, 8, 8, 8))
        assertEquals(
            java.net.InetAddress.getByName("2602:fc59:b0:64::808:808").address.toList(),
            us1Synth.toList()
        )

        // Preset 3: USA #2 2602:fc59:11:64::
        val us2Prefix = AmirProtocol.parseNat64Prefix96("2602:fc59:11:64::")!!
        val us2Synth = AmirProtocol.ipv4ToNat64(us2Prefix, byteArrayOf(149.toByte(), 154.toByte(), 167.toByte(), 50))
        assertEquals(
            java.net.InetAddress.getByName("2602:fc59:11:64::959a:a732").address.toList(),
            us2Synth.toList()
        )

        // Invalid prefixes return null
        assertEquals(null, AmirProtocol.parseNat64Prefix96(""))
        assertEquals(null, AmirProtocol.parseNat64Prefix96("1.2.3.4"))
        assertEquals(null, AmirProtocol.parseNat64Prefix96("not-an-ipv6"))
    }

    @Test
    fun `amir21 buildInitV2Frame writes atyp 3 with synthesized nat64 ipv6 address`() {
        val secret = "4321"
        val nonce = ByteArray(16) { (it * 7 + 5).toByte() }
        val proxyIp = "140.82.34.205"
        val initialPayload = "HELLO-AMIR21".toByteArray(Charsets.US_ASCII)
        val prefix96 = AmirProtocol.parseNat64Prefix96("2a02:898:146:64::")!!
        val nat64V6 = AmirProtocol.ipv4ToNat64(prefix96, byteArrayOf(1, 1, 1, 1))

        val frame = AmirProtocol.buildInitV2Frame(
            secret = secret,
            host = "1.1.1.1",
            port = 443,
            proxyIp = proxyIp,
            initialPayload = initialPayload,
            nonce = nonce,
            nat64V6 = nat64V6
        )

        val dec = AmirProtocol.xorCopy(frame.payload, 16, frame.payload.size - 16, frame.key)
        assertEquals(1, dec[0].toInt()) // cmd TCP
        assertEquals(443, ((dec[1].toInt() and 0xFF) shl 8) or (dec[2].toInt() and 0xFF))
        assertEquals(3, dec[3].toInt()) // atyp IPv6 (NAT64 synthesized)
        assertArrayEquals(nat64V6, dec.copyOfRange(4, 20))

        val proxyBytes = proxyIp.toByteArray(Charsets.UTF_8)
        val proxyLen = ((dec[20].toInt() and 0xFF) shl 8) or (dec[21].toInt() and 0xFF)
        assertEquals(proxyBytes.size, proxyLen)
        assertEquals(proxyIp, String(dec, 22, proxyLen, Charsets.UTF_8))
        val tailOffset = 22 + proxyLen
        assertArrayEquals(initialPayload, dec.copyOfRange(tailOffset, dec.size))
        assertEquals(16 + tailOffset + initialPayload.size, frame.payload.size)
    }

    @Test
    fun `amir21 dialer filters private or poisoned ipv4 and resolves literal targets for nat64`() {
        assertFalse(com.example.vpn.DirectAmirDialer.isPublicIpv4(byteArrayOf(10, 10, 34, 35)))
        assertFalse(com.example.vpn.DirectAmirDialer.isPublicIpv4(byteArrayOf(198.toByte(), 18, 0, 1)))
        assertFalse(com.example.vpn.DirectAmirDialer.isPublicIpv4(byteArrayOf(127, 0, 0, 1)))
        assertFalse(com.example.vpn.DirectAmirDialer.isPublicIpv4(byteArrayOf(192.toByte(), 168.toByte(), 1, 1)))
        assertFalse(com.example.vpn.DirectAmirDialer.isPublicIpv4(byteArrayOf(100, 64, 0, 1)))
        assertFalse(com.example.vpn.DirectAmirDialer.isPublicIpv4(byteArrayOf(169.toByte(), 254.toByte(), 1, 1)))
        assertFalse(com.example.vpn.DirectAmirDialer.isPublicIpv4(byteArrayOf(172.toByte(), 16, 0, 1)))

        assertTrue(com.example.vpn.DirectAmirDialer.isPublicIpv4(byteArrayOf(8, 8, 8, 8)))
        assertTrue(com.example.vpn.DirectAmirDialer.isPublicIpv4(byteArrayOf(1, 1, 1, 1)))
        assertTrue(com.example.vpn.DirectAmirDialer.isPublicIpv4(byteArrayOf(149.toByte(), 154.toByte(), 167.toByte(), 50)))

        // IPv4 literal synthesizes immediately without DNS
        val synthesized = com.example.vpn.DirectAmirDialer.resolveTargetForNat64("1.1.1.1", "2a02:898:146:64::")
        assertNotNull(synthesized)
        assertEquals(
            java.net.InetAddress.getByName("2a02:898:146:64::101:101").address.toList(),
            synthesized!!.toList()
        )

        // IPv6 literal and blank prefix return null so target passes through unchanged
        assertEquals(null, com.example.vpn.DirectAmirDialer.resolveTargetForNat64("2606:4700::1111", "2a02:898:146:64::"))
        assertEquals(null, com.example.vpn.DirectAmirDialer.resolveTargetForNat64("1.1.1.1", ""))
        assertEquals(null, com.example.vpn.DirectAmirDialer.resolveTargetForNat64("1.1.1.1", "invalid"))
    }

    @Test
    fun `amirConfigCodec encodes and decodes amir21 uri with nat64 prefix and aliases`() {
        val original = VpnProfile(
            name = "پروفایل AMIR2.1",
            uuid = "5678",
            workerHost = "worker21.example.workers.dev",
            workerUrl = "wss://worker21.example.workers.dev/",
            cleanIp = "172.67.70.244",
            useCleanIp = true,
            protocol = com.example.model.AmirProtocolType.AMIR2_1,
            proxyIp = "140.82.34.205",
            nat64Prefix = "2602:fc59:b0:64::"
        )

        val uri = AmirConfigCodec.encode(original)
        assertTrue("Expected amir2.1:// prefix: $uri", uri.startsWith("amir2.1://5678?"))
        assertTrue("Expected proxy param: $uri", uri.contains("proxy=140.82.34.205"))
        assertFalse("NAT64 is worker-only and should not be emitted in client URI: $uri", uri.contains("nat64="))

        val decoded = AmirConfigCodec.decode(uri).getOrThrow()
        assertEquals(com.example.model.AmirProtocolType.AMIR2_1, decoded.protocol)
        assertTrue(decoded.protocol.isV2Family)
        assertEquals(original.name, decoded.name)
        assertEquals("5678", decoded.uuid)
        assertEquals("140.82.34.205", decoded.proxyIp)
        assertEquals("", decoded.nat64Prefix)
        assertTrue(decoded.useCleanIp)

        // amir21:// alias with legacy nat64 param still decodes cleanly via decodeMany
        val aliasUri = "amir21://9999?wss://alias.workers.dev/&&proxy=104.16.1.1&nat64=2a02:898:146:64::#Alias21"
        val batch = AmirConfigCodec.decodeMany("$uri\n$aliasUri")
        assertEquals(2, batch.size)
        assertEquals(com.example.model.AmirProtocolType.AMIR2_1, batch[1].protocol)
        assertEquals("9999", batch[1].uuid)
        assertEquals("2a02:898:146:64::", batch[1].nat64Prefix)
        assertEquals("Alias21", batch[1].name)
    }

    @Test
    fun `cloudflareDeployer amir21 uses dedicated amir21 worker patches secret and nat64 in worker only`() {
        val amir2Url = com.example.vpn.CloudflareDeployer.PRESET_URLS[com.example.vpn.DeployPreset.AMIR2]
        val amir21Url = com.example.vpn.CloudflareDeployer.PRESET_URLS[com.example.vpn.DeployPreset.AMIR2_1]
        assertEquals("https://github.com/Gol-pesar/AMIR2/blob/main/worker.js", amir2Url)
        assertEquals("https://github.com/Gol-pesar/AMIR2.1/blob/main/worker.js", amir21Url)
        assertEquals(
            "https://raw.githubusercontent.com/Gol-pesar/AMIR2.1/main/worker.js",
            com.example.vpn.CloudflareDeployer.validateRemoteScriptUrl(amir21Url!!)
        )
        assertTrue(com.example.vpn.DeployPreset.AMIR2_1.usesAmir2Worker)

        val src = "const SECRET_DEFAULT = 'old';\nconst NAT64_PREFIX = '2a02:898:146:64::';\nexport default {};"
        val authPatched = com.example.vpn.CloudflareDeployer.injectAuthWithBindings(
            src,
            com.example.vpn.DeployPreset.AMIR2_1,
            "7777"
        )
        val natPatched = com.example.vpn.CloudflareDeployer.injectNat64Prefix(authPatched, "2602:fc59:b0:64::")
        assertTrue(natPatched.code.contains("const SECRET_DEFAULT = '7777';"))
        assertTrue(natPatched.code.contains("const NAT64_PREFIX = '2602:fc59:b0:64::';"))

        // Preserves /96 CIDR suffix when original worker literal has /96
        val cidrSrc = com.example.vpn.PatchedWorkerScript("const NAT64_DEFAULT = '2a02:898:146:64::/96';")
        val cidrPatched = com.example.vpn.CloudflareDeployer.injectNat64Prefix(cidrSrc, "2602:fc59:11:64::")
        assertEquals("const NAT64_DEFAULT = '2602:fc59:11:64::/96';", cidrPatched.code)

        // Handles env fallback, known literal fallback, and pure env binding
        val envNatFallback = com.example.vpn.PatchedWorkerScript("const p = env.NAT64_PREFIX || '2a02:898:146:64::';")
        assertTrue(
            com.example.vpn.CloudflareDeployer.injectNat64Prefix(envNatFallback, "2602:fc59:b0:64::")
                .code.contains("'2602:fc59:b0:64::'")
        )
        val literalOnly = com.example.vpn.PatchedWorkerScript("const POOL = ['2a02:898:146:64::'];")
        assertEquals(
            "const POOL = ['2602:fc59:11:64::'];",
            com.example.vpn.CloudflareDeployer.injectNat64Prefix(literalOnly, "2602:fc59:11:64::").code
        )
        val envNatOnly = com.example.vpn.PatchedWorkerScript("const p = env.NAT64_PREFIX;")
        val boundNat = com.example.vpn.CloudflareDeployer.injectNat64Prefix(envNatOnly, "2602:fc59:b0:64::")
        assertEquals(mapOf("NAT64_PREFIX" to "2602:fc59:b0:64::"), boundNat.envBindings)

        // Blank NAT64 leaves worker default untouched
        assertEquals(cidrSrc, com.example.vpn.CloudflareDeployer.injectNat64Prefix(cidrSrc, ""))

        // Config key never carries client-side &nat64= parameter
        val key = com.example.vpn.CloudflareDeployer.makeConfigKey(
            preset = com.example.vpn.DeployPreset.AMIR2_1,
            authValue = "7777",
            host = "my-worker.sub.workers.dev",
            workerName = "my-worker",
            proxyIp = "140.82.34.205",
            nat64Prefix = "2a02:898:146:64::"
        )
        assertEquals(
            "amir2.1://7777?wss://my-worker.sub.workers.dev/&&proxy=140.82.34.205#my-worker%20Config",
            key
        )
        val decoded = AmirConfigCodec.decode(key).getOrThrow()
        assertEquals(com.example.model.AmirProtocolType.AMIR2_1, decoded.protocol)
        assertEquals("7777", decoded.uuid)
        assertEquals("140.82.34.205", decoded.proxyIp)
        assertEquals("", decoded.nat64Prefix)
    }

    @Test
    fun `cloudflareDeployer injectAuthWithBindings handles minified env fallbacks object config numeric and env bindings`() {
        val preset = com.example.vpn.DeployPreset.AMIR2_1

        // 1. Minified single-line script + BOM
        val minified = "\uFEFFimport{connect}from\"cloudflare:sockets\";const SECRET_DEFAULT=\"1234\",NAT64=\"2a02::\";export default{};"
        val patchedMin = com.example.vpn.CloudflareDeployer.injectAuth(minified, preset, "9988")
        assertTrue(patchedMin.contains("const SECRET_DEFAULT=\"9988\",NAT64=\"2a02::\""))

        // 2. env.SECRET || '1234' inside fetch (lowercase secret + expression)
        val envFallback = "export default { async fetch(req, env) { const secret = env.SECRET || '1234'; return new Response(secret); } };"
        val patchedEnvFallback = com.example.vpn.CloudflareDeployer.injectAuth(envFallback, preset, "5566")
        assertTrue(patchedEnvFallback.contains("env.SECRET || '5566'"))

        // 3. Object literal config (CONFIG.SECRET_DEFAULT)
        val objCfg = "const CONFIG = { SECRET_DEFAULT: 'old', NAT64_PREFIX: '2a02:898:146:64::' };"
        val patchedObj = com.example.vpn.CloudflareDeployer.injectAuth(objCfg, preset, "4433")
        assertTrue(patchedObj.contains("SECRET_DEFAULT: '4433'"))
        assertTrue(patchedObj.contains("NAT64_PREFIX: '2a02:898:146:64::'"))

        // 4. Destructured default from env
        val destructured = "const { SECRET = '1234' } = env;"
        val patchedDestr = com.example.vpn.CloudflareDeployer.injectAuth(destructured, preset, "2211")
        assertTrue(patchedDestr.contains("SECRET = '2211'"))

        // 5. Skips commented-out example and comparison operators (===)
        val withComments = """
            // const SECRET_DEFAULT = 'commented';
            if (secret === 'check') {}
            const DEFAULT_SECRET = "1234";
        """.trimIndent()
        val patchedComments = com.example.vpn.CloudflareDeployer.injectAuth(withComments, preset, "7788")
        assertTrue(patchedComments.contains("// const SECRET_DEFAULT = 'commented';"))
        assertTrue(patchedComments.contains("if (secret === 'check')"))
        assertTrue(patchedComments.contains("const DEFAULT_SECRET = \"7788\";"))

        // 6. Unquoted numeric literal
        val numeric = "const SECRET_DEFAULT = 1234;"
        assertEquals("const SECRET_DEFAULT = 9090;", com.example.vpn.CloudflareDeployer.injectAuth(numeric, preset, "9090"))

        // 7. Pure env.SECRET with no hardcoded literal -> populates Cloudflare plain_text bindings
        val envOnly = "export default { async fetch(req, env) { const s = env.SECRET; return new Response(s); } };"
        val patchedEnvOnly = com.example.vpn.CloudflareDeployer.injectAuthWithBindings(envOnly, preset, "8899")
        assertEquals(envOnly, patchedEnvOnly.code)
        assertEquals(mapOf("SECRET" to "8899"), patchedEnvOnly.envBindings)
    }

    @Test
    fun `amir4 protocol codec and cloudflareDeployer use dedicated worker and worker-only nat64`() {
        assertEquals(com.example.model.AmirProtocolType.AMIR4, com.example.model.AmirProtocolType.fromId("amir4"))
        assertEquals(com.example.model.AmirProtocolType.AMIR4, com.example.model.AmirProtocolType.fromId("amir-4"))
        assertEquals(com.example.model.AmirProtocolType.AMIR4, com.example.model.AmirProtocolType.fromId("amir_4"))
        assertTrue(com.example.model.AmirProtocolType.AMIR4.isV2Family)

        val amir4Url = com.example.vpn.CloudflareDeployer.PRESET_URLS[com.example.vpn.DeployPreset.AMIR4]
        assertEquals("https://github.com/Gol-pesar/AMIR4/blob/main/worker.js", amir4Url)
        assertEquals(
            "https://raw.githubusercontent.com/Gol-pesar/AMIR4/main/worker.js",
            com.example.vpn.CloudflareDeployer.validateRemoteScriptUrl(amir4Url!!)
        )
        assertTrue(com.example.vpn.DeployPreset.AMIR4.usesAmir2Worker)
        assertTrue(com.example.vpn.DeployPreset.AMIR4.supportsWorkerNat64)

        val workerSrc = "const SECRET_DEFAULT = 'old';\nconst NAT64_PREFIX = '2a02:898:146:64::';\nexport default {};"
        val authPatched = com.example.vpn.CloudflareDeployer.injectAuthWithBindings(
            workerSrc,
            com.example.vpn.DeployPreset.AMIR4,
            "4444"
        )
        val natPatched = com.example.vpn.CloudflareDeployer.injectNat64Prefix(authPatched, "2602:fc59:b0:64::")
        assertTrue(natPatched.code.contains("const SECRET_DEFAULT = '4444';"))
        assertTrue(natPatched.code.contains("const NAT64_PREFIX = '2602:fc59:b0:64::';"))

        val key = com.example.vpn.CloudflareDeployer.makeConfigKey(
            preset = com.example.vpn.DeployPreset.AMIR4,
            authValue = "4444",
            host = "amir4-node.sub.workers.dev",
            workerName = "amir4-node",
            proxyIp = "140.82.34.205",
            nat64Prefix = "2602:fc59:b0:64::"
        )
        assertEquals(
            "amir4://4444?wss://amir4-node.sub.workers.dev/&&proxy=140.82.34.205#amir4-node%20Config",
            key
        )
        assertFalse("NAT64 must remain worker-only in AMIR4 keys", key.contains("nat64="))

        val decoded = AmirConfigCodec.decode(key).getOrThrow()
        assertEquals(com.example.model.AmirProtocolType.AMIR4, decoded.protocol)
        assertEquals("4444", decoded.uuid)
        assertEquals("amir4-node.sub.workers.dev", decoded.workerHost)
        assertEquals("140.82.34.205", decoded.proxyIp)
        assertEquals("", decoded.nat64Prefix)

        val encoded = AmirConfigCodec.encode(decoded.copy(cleanIp = "172.67.70.244", useCleanIp = true))
        assertTrue(encoded.startsWith("amir4://4444?"))
        assertTrue(encoded.contains("172.67.70.244"))
        assertTrue(encoded.contains("proxy=140.82.34.205"))

        val batch = AmirConfigCodec.decodeMany("$key\n$encoded")
        assertEquals(2, batch.size)
        assertTrue(batch.all { it.protocol == com.example.model.AmirProtocolType.AMIR4 })
    }

    @Test
    fun `localPortChecker detects occupied loopback ports suggests free replacements and skips ownBoundPorts`() {
        assertFalse(com.example.vpn.LocalPortChecker.isValidPort(1023))
        assertTrue(com.example.vpn.LocalPortChecker.isValidPort(1024))
        assertTrue(com.example.vpn.LocalPortChecker.isValidPort(65535))
        assertFalse(com.example.vpn.LocalPortChecker.isValidPort(65536))

        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { occupied ->
            val busyPort = occupied.localPort
            assertFalse(com.example.vpn.LocalPortChecker.isPortAvailable(busyPort, allowLan = false))

            val freeHttp = com.example.vpn.LocalPortChecker.findAvailablePort(
                preferredStart = if (busyPort + 10 <= 65500) busyPort + 10 else 41000,
                allowLan = false,
                exclude = setOf(busyPort)
            )
            assertTrue(com.example.vpn.LocalPortChecker.isPortAvailable(freeHttp, allowLan = false))

            val conflict = com.example.vpn.LocalPortChecker.checkPorts(
                socksPort = busyPort,
                httpPort = freeHttp,
                allowLan = false,
                ownBoundPorts = emptySet()
            )
            assertTrue("Expected PortCheckResult.Conflict", conflict is com.example.vpn.PortCheckResult.Conflict)
            val c = conflict as com.example.vpn.PortCheckResult.Conflict
            assertEquals(busyPort, c.busySocksPort)
            assertEquals(null, c.busyHttpPort)
            assertTrue(c.suggestedSocksPort != busyPort)
            assertTrue(c.suggestedSocksPort != freeHttp)
            assertTrue(com.example.vpn.LocalPortChecker.isPortAvailable(c.suggestedSocksPort, allowLan = false))
            assertEquals(freeHttp, c.suggestedHttpPort)

            // When busyPort belongs to our own active VPN service, checkPorts treats it as available.
            val ownCheck = com.example.vpn.LocalPortChecker.checkPorts(
                socksPort = busyPort,
                httpPort = freeHttp,
                allowLan = false,
                ownBoundPorts = setOf(busyPort)
            )
            assertEquals(com.example.vpn.PortCheckResult.Available, ownCheck)
        }
    }

    @Test
    fun `httpProxyServer stop force closes active clients and releases local port immediately without false port conflict`() {
        val port = com.example.vpn.LocalPortChecker.findAvailablePort(
            preferredStart = 43100,
            allowLan = false
        )
        assertTrue(com.example.vpn.LocalPortChecker.isPortAvailable(port, allowLan = false))

        val channelClosed = java.util.concurrent.atomic.AtomicBoolean(false)
        val channelLatch = java.util.concurrent.CountDownLatch(1)
        val dummyChannel = object : com.example.vpn.ProxyTunnelChannel {
            override val isOpen: Boolean get() = !channelClosed.get()
            override fun write(data: ByteArray, offset: Int, length: Int): Boolean = !channelClosed.get()
            override fun read(): ByteArray? {
                channelLatch.await(5, java.util.concurrent.TimeUnit.SECONDS)
                return null
            }
            override fun close() {
                channelClosed.set(true)
                channelLatch.countDown()
            }
        }

        val server = com.example.vpn.HttpProxyServer(
            listenPort = port,
            allowLan = false,
            openChannel = { _, _ -> dummyChannel }
        )
        server.start()
        try {
            assertFalse(
                "Port should be occupied while HttpProxyServer is running",
                com.example.vpn.LocalPortChecker.isPortAvailable(port, allowLan = false)
            )

            java.net.Socket("127.0.0.1", port).use { client ->
                client.soTimeout = 2_000
                val out = client.getOutputStream()
                out.write("CONNECT example.com:443 HTTP/1.1\r\nHost: example.com:443\r\n\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()

                val respBuf = ByteArray(128)
                val n = client.getInputStream().read(respBuf)
                assertTrue(n > 0)
                assertTrue(String(respBuf, 0, n, Charsets.US_ASCII).startsWith("HTTP/1.1 200"))

                server.stop()

                assertTrue("Active tunnel channel must be closed on stop()", channelClosed.get())

                val afterStopResult = runCatching { client.getInputStream().read() }
                val terminated = afterStopResult.isFailure || afterStopResult.getOrNull() == -1
                assertTrue("Client socket should be terminated immediately on stop()", terminated)
            }
        } finally {
            server.stop()
        }

        assertTrue(
            "Local port must be immediately available after HttpProxyServer.stop()",
            com.example.vpn.LocalPortChecker.isPortAvailable(port, allowLan = false)
        )
    }

    @Test
    fun `tlsFragmentConfig parses ranges normalizes bounds and formats summaries`() {
        assertEquals(10 to 20, com.example.model.TlsFragmentConfig.parseRange("10-20", 1, 1024))
        assertEquals(15 to 15, com.example.model.TlsFragmentConfig.parseRange("15", 1, 1024))
        assertEquals(0 to 5, com.example.model.TlsFragmentConfig.parseRange("0-5", 0, 500))
        assertEquals(null, com.example.model.TlsFragmentConfig.parseRange("50-10", 1, 1024))
        assertEquals(null, com.example.model.TlsFragmentConfig.parseRange("0-10", 1, 1024))
        assertEquals(null, com.example.model.TlsFragmentConfig.parseRange("abc", 1, 1024))

        assertEquals(com.example.model.TlsFragmentMode.TLS_HELLO, com.example.model.TlsFragmentMode.fromId("tlshello"))
        assertEquals(com.example.model.TlsFragmentMode.TCP_SEGMENT, com.example.model.TlsFragmentMode.fromId("1-3"))
        assertEquals(com.example.model.TlsFragmentMode.TLS_HELLO, com.example.model.TlsFragmentMode.fromId("unknown"))

        val disabled = com.example.model.TlsFragmentConfig(enabled = false)
        assertFalse(disabled.isUsable)

        val clamped = com.example.model.TlsFragmentConfig(
            enabled = true,
            mode = com.example.model.TlsFragmentMode.TCP_SEGMENT,
            lengthMin = 50,
            lengthMax = 20,
            intervalMinMs = 30,
            intervalMaxMs = 10
        ).normalized()
        assertTrue(clamped.isUsable)
        assertEquals(50, clamped.lengthMin)
        assertEquals(50, clamped.lengthMax)
        assertEquals(30, clamped.intervalMinMs)
        assertEquals(30, clamped.intervalMaxMs)
        assertEquals("1-3", clamped.mode.id)
        assertEquals("50-50", clamped.lengthRangeText)
        assertEquals("30-30", clamped.intervalRangeText)
        assertEquals("1-3 • 50-50B • 30-30ms", clamped.summaryText)
    }

    @Test
    fun `tlsFragmentOutputStream TLS_HELLO splits ClientHello into valid TLS Handshake records and passes app data through`() {
        val rawOut = java.io.ByteArrayOutputStream()
        val writeSizes = mutableListOf<Int>()
        val flushCount = java.util.concurrent.atomic.AtomicInteger(0)
        val delays = mutableListOf<Long>()

        val recordingOut = object : java.io.OutputStream() {
            override fun write(b: Int) {
                rawOut.write(b)
                writeSizes.add(1)
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                rawOut.write(b, off, len)
                writeSizes.add(len)
            }
            override fun flush() {
                flushCount.incrementAndGet()
            }
        }

        val cfg = com.example.model.TlsFragmentConfig(
            enabled = true,
            mode = com.example.model.TlsFragmentMode.TLS_HELLO,
            lengthMin = 10,
            lengthMax = 20,
            intervalMinMs = 2,
            intervalMaxMs = 5
        )
        val fragStream = com.example.vpn.TlsFragmentOutputStream(
            delegate = recordingOut,
            config = cfg,
            random = kotlin.random.Random(42),
            sleepFn = { ms -> delays.add(ms) }
        )

        // Build synthetic TLS 1.0/1.2 ClientHello record (contentType=0x16, version=0x03 0x01, payload=120 bytes)
        val helloPayload = ByteArray(120) { (it * 7 + 3).toByte() }
        val clientHelloRecord = ByteArray(5 + helloPayload.size)
        clientHelloRecord[0] = 0x16
        clientHelloRecord[1] = 0x03
        clientHelloRecord[2] = 0x01
        clientHelloRecord[3] = ((helloPayload.size ushr 8) and 0xFF).toByte()
        clientHelloRecord[4] = (helloPayload.size and 0xFF).toByte()
        System.arraycopy(helloPayload, 0, clientHelloRecord, 5, helloPayload.size)

        fragStream.write(clientHelloRecord)

        // Parse emitted TLS records and verify framing + exact payload reconstruction
        val wire = rawOut.toByteArray()
        var pos = 0
        var recordCount = 0
        val reconstructed = java.io.ByteArrayOutputStream()
        while (pos < wire.size) {
            assertEquals("ContentType must stay 0x16", 0x16, wire[pos].toInt() and 0xFF)
            assertEquals("Version major must stay 0x03", 0x03, wire[pos + 1].toInt() and 0xFF)
            assertEquals("Version minor must stay 0x01", 0x01, wire[pos + 2].toInt() and 0xFF)
            val recLen = ((wire[pos + 3].toInt() and 0xFF) shl 8) or (wire[pos + 4].toInt() and 0xFF)
            assertTrue("Chunk length $recLen must be <= lengthMax (20)", recLen in 1..20)
            reconstructed.write(wire, pos + 5, recLen)
            pos += 5 + recLen
            recordCount++
        }
        assertTrue("ClientHello should be split into multiple TLS records", recordCount >= 6)
        assertArrayEquals(helloPayload, reconstructed.toByteArray())
        assertEquals(recordCount - 1, delays.size)
        assertTrue(delays.all { it in 2L..5L })
        assertEquals(recordCount, flushCount.get())

        // Subsequent Application Data (0x17) must pass through in a single unfragmented write with no extra sleep
        val writesBeforeApp = writeSizes.size
        val delaysBeforeApp = delays.size
        val appData = ByteArray(64) { 0x5A.toByte() }
        appData[0] = 0x17
        appData[1] = 0x03
        appData[2] = 0x03
        fragStream.write(appData)
        assertEquals(writesBeforeApp + 1, writeSizes.size)
        assertEquals(64, writeSizes.last())
        assertEquals(delaysBeforeApp, delays.size)
    }

    @Test
    fun `tlsFragmentOutputStream TCP_SEGMENT splits initial writes preserving exact bytes then switches to passthrough`() {
        val rawOut = java.io.ByteArrayOutputStream()
        val chunkLens = mutableListOf<Int>()
        val recordingOut = object : java.io.OutputStream() {
            override fun write(b: Int) {
                rawOut.write(b)
                chunkLens.add(1)
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                rawOut.write(b, off, len)
                chunkLens.add(len)
            }
        }

        val cfg = com.example.model.TlsFragmentConfig(
            enabled = true,
            mode = com.example.model.TlsFragmentMode.TCP_SEGMENT,
            lengthMin = 5,
            lengthMax = 10,
            intervalMinMs = 1,
            intervalMaxMs = 2
        )
        val fragStream = com.example.vpn.TlsFragmentOutputStream(
            delegate = recordingOut,
            config = cfg,
            random = kotlin.random.Random(99),
            sleepFn = {}
        )

        val msg1 = ByteArray(35) { it.toByte() }
        val msg2 = ByteArray(25) { (it + 40).toByte() }
        val msg3 = ByteArray(20) { (it + 80).toByte() }
        val msg4 = ByteArray(50) { (it + 110).toByte() }

        fragStream.write(msg1)
        fragStream.write(msg2)
        fragStream.write(msg3)
        val chunksAfterThreeWrites = chunkLens.size
        assertTrue("First 3 writes should be fragmented into chunks <= 10B", chunkLens.all { it in 1..10 })
        assertTrue(chunksAfterThreeWrites >= 8)

        // 4th write must go straight through unfragmented
        fragStream.write(msg4)
        assertEquals(chunksAfterThreeWrites + 1, chunkLens.size)
        assertEquals(50, chunkLens.last())

        val expectedAll = msg1 + msg2 + msg3 + msg4
        assertArrayEquals(expectedAll, rawOut.toByteArray())
    }

    @Test
    fun `tlsFragmentScanner candidates are valid unique presets and resolveTarget honors cleanIp and fallback`() {
        val candidates = com.example.vpn.TlsFragmentScanner.DEFAULT_CANDIDATES
        assertTrue("Expected at least 12 fragment candidates", candidates.size >= 12)
        assertEquals("All candidate labels must be unique", candidates.size, candidates.map { it.label }.toSet().size)
        assertTrue(candidates.all { it.config.isUsable })
        assertTrue(candidates.any { it.config.mode == com.example.model.TlsFragmentMode.TLS_HELLO })
        assertTrue(candidates.any { it.config.mode == com.example.model.TlsFragmentMode.TCP_SEGMENT })

        // Fallback when no active profile
        assertEquals(
            com.example.vpn.TlsFragmentScanner.FALLBACK_DIAL_HOST to com.example.vpn.TlsFragmentScanner.FALLBACK_SNI_HOST,
            com.example.vpn.TlsFragmentScanner.resolveTarget(null)
        )

        // Active profile with Clean IP enabled uses Clean IP as dialHost and workerHost as SNI
        val withCleanIp = VpnProfile(
            id = "p1",
            name = "Test",
            uuid = "1234",
            workerHost = "my-worker.demo.workers.dev",
            workerUrl = "wss://my-worker.demo.workers.dev/",
            cleanIp = "104.16.132.229, 172.67.70.244",
            useCleanIp = true
        )
        assertEquals(
            "104.16.132.229" to "my-worker.demo.workers.dev",
            com.example.vpn.TlsFragmentScanner.resolveTarget(withCleanIp)
        )

        // Active profile with Clean IP disabled dials workerHost directly
        val directProfile = withCleanIp.copy(useCleanIp = false)
        assertEquals(
            "my-worker.demo.workers.dev" to "my-worker.demo.workers.dev",
            com.example.vpn.TlsFragmentScanner.resolveTarget(directProfile)
        )
    }

    @Test
    fun `tlsFragmentEngineSocket completes full TLS handshake and encrypted HTTP exchange in TLS_HELLO and TCP_SEGMENT modes`() {
        // Generate an ephemeral self-signed PKCS12 keystore using the JDK's keytool
        val ksFile = java.io.File.createTempFile("palang-tls-test", ".p12")
        ksFile.delete()
        val password = "changeit".toCharArray()
        try {
            val keytoolBin = java.io.File(System.getProperty("java.home"), "bin/keytool").absolutePath
            val proc = ProcessBuilder(
                keytoolBin,
                "-genkeypair",
                "-alias", "localhost",
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-validity", "1",
                "-dname", "CN=localhost",
                "-ext", "SAN=DNS:localhost,IP:127.0.0.1",
                "-storetype", "PKCS12",
                "-keystore", ksFile.absolutePath,
                "-storepass", String(password),
                "-keypass", String(password)
            ).redirectErrorStream(true).start()
            val keytoolOut = proc.inputStream.bufferedReader().readText()
            assertEquals("keytool failed: $keytoolOut", 0, proc.waitFor())

            val keyStore = java.security.KeyStore.getInstance("PKCS12").apply {
                ksFile.inputStream().use { load(it, password) }
            }
            val kmf = javax.net.ssl.KeyManagerFactory.getInstance(
                javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm()
            ).apply { init(keyStore, password) }
            val tmf = javax.net.ssl.TrustManagerFactory.getInstance(
                javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm()
            ).apply { init(keyStore) }

            val serverCtx = javax.net.ssl.SSLContext.getInstance("TLS").apply {
                init(kmf.keyManagers, null, null)
            }
            val clientCtx = javax.net.ssl.SSLContext.getInstance("TLS").apply {
                init(null, tmf.trustManagers, null)
            }

            val modesToTest = listOf(
                com.example.model.TlsFragmentConfig(
                    enabled = true,
                    mode = com.example.model.TlsFragmentMode.TLS_HELLO,
                    lengthMin = 15,
                    lengthMax = 35,
                    intervalMinMs = 0,
                    intervalMaxMs = 0
                ),
                com.example.model.TlsFragmentConfig(
                    enabled = true,
                    mode = com.example.model.TlsFragmentMode.TCP_SEGMENT,
                    lengthMin = 10,
                    lengthMax = 25,
                    intervalMinMs = 0,
                    intervalMaxMs = 0
                )
            )

            for (fragCfg in modesToTest) {
                val serverSocket = serverCtx.serverSocketFactory.createServerSocket(
                    0,
                    1,
                    java.net.InetAddress.getByName("127.0.0.1")
                ) as javax.net.ssl.SSLServerSocket

                serverSocket.use { srv ->
                    val serverErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
                    val serverThread = Thread {
                        try {
                            val accepted = srv.accept() as javax.net.ssl.SSLSocket
                            accepted.use { conn ->
                                conn.soTimeout = 5_000
                                conn.startHandshake()
                                val reader = conn.inputStream.bufferedReader(Charsets.US_ASCII)
                                val reqLine = reader.readLine()
                                while (true) {
                                    val line = reader.readLine() ?: break
                                    if (line.isEmpty()) break
                                }
                                val body = "ok-${fragCfg.mode.id}-${reqLine ?: ""}"
                                val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                                conn.outputStream.write(resp.toByteArray(Charsets.US_ASCII))
                                conn.outputStream.flush()
                            }
                        } catch (t: Throwable) {
                            serverErr.set(t)
                        }
                    }.apply { start() }

                    val raw = java.net.Socket()
                    raw.connect(java.net.InetSocketAddress("127.0.0.1", srv.localPort), 3_000)
                    raw.soTimeout = 5_000
                    val sleepCalls = java.util.concurrent.atomic.AtomicInteger(0)

                    val tls = com.example.vpn.TlsFragmentEngineSocket(
                        rawSocket = raw,
                        sslContext = clientCtx,
                        sniHost = "localhost",
                        port = srv.localPort,
                        fragmentConfig = fragCfg,
                        verifyHostname = true,
                        random = kotlin.random.Random(123),
                        sleepFn = { sleepCalls.incrementAndGet() }
                    )

                    tls.use { sock ->
                        sock.tcpNoDelay = true
                        sock.soTimeout = 5_000
                        sock.startHandshake()

                        val out = sock.getOutputStream()
                        out.write("GET /ping HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                        out.flush()

                        val respText = sock.getInputStream().bufferedReader(Charsets.US_ASCII).readText()
                        assertTrue("Expected HTTP/1.1 200 OK for ${fragCfg.mode}, got: $respText", respText.startsWith("HTTP/1.1 200 OK"))
                        assertTrue("Expected response body for ${fragCfg.mode}, got: $respText", respText.contains("ok-${fragCfg.mode.id}-GET /ping HTTP/1.1"))
                    }

                    assertTrue("Socket must report closed after use()", tls.isClosed)
                    serverThread.join(5_000)
                    assertEquals("Server encountered unexpected error in ${fragCfg.mode}", null, serverErr.get())
                }
            }
        } finally {
            ksFile.delete()
        }
    }

    @Test
    fun `webCamouflageConfig levels normalization and summary badges work correctly`() {
        assertEquals(com.example.model.WebCamouflageLevel.AUTO, com.example.model.WebCamouflageLevel.fromId(null))
        assertEquals(com.example.model.WebCamouflageLevel.AUTO, com.example.model.WebCamouflageLevel.fromId("unknown"))
        assertEquals(com.example.model.WebCamouflageLevel.AUTO, com.example.model.WebCamouflageLevel.fromId("auto"))
        assertEquals(com.example.model.WebCamouflageLevel.LIGHT, com.example.model.WebCamouflageLevel.fromId("light"))
        assertEquals(com.example.model.WebCamouflageLevel.BALANCED, com.example.model.WebCamouflageLevel.fromId("balanced"))
        assertEquals(com.example.model.WebCamouflageLevel.STRICT, com.example.model.WebCamouflageLevel.fromId("STRICT"))
        assertEquals(com.example.model.WebCamouflageLevel.WARFARE, com.example.model.WebCamouflageLevel.fromId("warfare"))

        val defaultCfg = com.example.model.WebCamouflageConfig()
        assertFalse(defaultCfg.isActive)
        assertEquals(com.example.model.WebCamouflageLevel.AUTO, defaultCfg.level)
        assertFalse(defaultCfg.sendCoverTraffic)
        assertFalse(defaultCfg.forceSniSplit)
        assertEquals("", defaultCfg.normalizedCoverPath())
        assertTrue(defaultCfg.summaryBadgeText().contains("AUTO"))
        assertFalse(defaultCfg.sameSocketWebPrelude)
        assertTrue(defaultCfg.copy(sameSocketWebPrelude = true).summaryBadgeText().contains("Trojan-Web"))
        assertTrue(defaultCfg.summaryBadgeText().contains("Ghost"))
        assertTrue(defaultCfg.summaryBadgeText().contains("IPv6"))
        assertTrue(defaultCfg.summaryBadgeText().contains("SNI-Auto"))
        assertTrue(defaultCfg.summaryBadgeText().contains("Guard"))

        val autoOn = defaultCfg.copy(enabled = true)
        assertTrue(autoOn.isActive)
        assertTrue(autoOn.effectiveAutoDetect)
        assertTrue(autoOn.effectiveHedgedRace)
        assertTrue(autoOn.effectiveSubnetDiversity)
        assertTrue(autoOn.effectiveIpv6Escape)
        assertTrue(autoOn.effectiveAutoSniSplit)
        assertFalse(autoOn.effectiveForceSniSplit)
        assertEquals(2, autoOn.raceConcurrency)

        val strictCfg = com.example.model.WebCamouflageConfig(
            enabled = true,
            level = com.example.model.WebCamouflageLevel.STRICT,
            customCoverPath = "index.html"
        )
        assertFalse(strictCfg.effectiveAutoDetect)
        assertTrue(strictCfg.effectiveForceSniSplit)
        assertTrue(strictCfg.effectiveAdaptiveQuarantine)
        assertEquals("/index.html", strictCfg.normalizedCoverPath())
        assertEquals(3, strictCfg.raceConcurrency)
        assertEquals(35_000L, strictCfg.maxPoolAgeMs)
        assertTrue(strictCfg.summaryBadgeText().contains("Strict"))
        assertTrue(strictCfg.summaryBadgeText().contains("Chameleon-SNI"))
        assertTrue(strictCfg.summaryBadgeText().contains("Hydra"))

        val lightCfg = strictCfg.copy(level = com.example.model.WebCamouflageLevel.LIGHT)
        assertFalse(lightCfg.effectiveSubnetDiversity)
        assertFalse(lightCfg.effectiveForceSniSplit)
        assertEquals(50_000L, lightCfg.maxPoolAgeMs)
    }

    @Test
    fun `webCamouflageEngine formats Chrome WS upgrade headers zero-sleep framing and cover HTTP requests`() {
        val offCfg = com.example.model.WebCamouflageConfig(enabled = false)
        val plainReq = com.example.vpn.WebCamouflageEngine.buildWsUpgradeRequest(
            pathAndQuery = "/ws",
            hostHeader = "worker.example.workers.dev",
            isTls = true,
            wsKey = "dGhlIHNhbXBsZSBub25jZQ==",
            subprotocol = "chat.v2",
            camouflage = offCfg
        )
        assertTrue(plainReq.startsWith("GET /ws HTTP/1.1\r\n"))
        assertTrue(plainReq.contains("User-Agent: Mozilla/5.0"))
        assertFalse(plainReq.contains("Origin:"))
        assertFalse(plainReq.contains("Sec-Fetch-"))

        val onCfg = com.example.model.WebCamouflageConfig(
            enabled = true,
            level = com.example.model.WebCamouflageLevel.BALANCED
        )
        val persona = com.example.vpn.WebCamouflageEngine.pickPersona(0)
        val chromeReq = com.example.vpn.WebCamouflageEngine.buildWsUpgradeRequest(
            pathAndQuery = "/stream?mode=1",
            hostHeader = "site.example.com",
            isTls = true,
            wsKey = "dGhlIHNhbXBsZSBub25jZQ==",
            subprotocol = "chat.v2",
            camouflage = onCfg,
            persona = persona
        )
        assertTrue(chromeReq.startsWith("GET /stream?mode=1&v="))
        assertTrue(chromeReq.contains("User-Agent: ${persona.userAgent}\r\n"))
        assertTrue(chromeReq.contains("Origin: https://site.example.com\r\n"))
        assertTrue(chromeReq.contains("Pragma: no-cache\r\n"))
        assertTrue(chromeReq.contains("Cache-Control: no-cache\r\n"))
        assertTrue(chromeReq.contains("Sec-WebSocket-Protocol: chat.v2\r\n"))
        // Must NOT request permessage-deflate since DirectAmirSession parses raw RFC 6455 frames
        assertFalse(chromeReq.contains("permessage-deflate"))

        // Zero-sleep randomized large burst framing stays in high-throughput 12-56 KB range
        val rng = kotlin.random.Random(42)
        repeat(30) {
            val sz = com.example.vpn.WebCamouflageEngine.pickFrameChunkSize(65_536, onCfg, rng)
            assertTrue("Chunk $sz out of balanced range", sz in onCfg.minFrameBytes..onCfg.maxFrameBytes)
        }
        assertEquals(777, com.example.vpn.WebCamouflageEngine.pickFrameChunkSize(777, onCfg, rng))
        assertEquals(AmirProtocol.CHUNK_SIZE, com.example.vpn.WebCamouflageEngine.pickFrameChunkSize(200_000, offCfg, rng))

        // RFC 6455 masked control frame helper produces valid FIN + MASKED frame
        val pingFrame = com.example.vpn.WebCamouflageEngine.buildMaskedControlFrame(0x9, 4, rng)
        assertEquals(0x89, pingFrame[0].toInt() and 0xFF)
        assertEquals(0x84, pingFrame[1].toInt() and 0xFF)
        assertEquals(2 + 4 + 4, pingFrame.size)

        // Cover HTTP request headers for document vs. subresource
        val docHttp = com.example.vpn.WebCamouflageEngine.buildBrowserCoverHttpRequest(
            hostHeader = "site.example.com",
            path = "/index.html",
            isDocumentNavigation = true,
            persona = persona,
            keepAlive = true
        )
        assertTrue(docHttp.contains("Sec-Fetch-Dest: document\r\n"))
        assertTrue(docHttp.contains("Sec-Fetch-Mode: navigate\r\n"))
        assertTrue(docHttp.contains("Upgrade-Insecure-Requests: 1\r\n"))
        assertTrue(docHttp.contains("Connection: keep-alive\r\n"))

        val assetHttp = com.example.vpn.WebCamouflageEngine.buildBrowserCoverHttpRequest(
            hostHeader = "site.example.com",
            path = "/favicon.ico",
            isDocumentNavigation = false,
            persona = persona,
            keepAlive = false
        )
        assertTrue(assetHttp.contains("Sec-Fetch-Site: same-origin\r\n"))
        assertTrue(assetHttp.contains("Sec-Fetch-Dest: image\r\n"))
        assertTrue(assetHttp.contains("Referer: https://site.example.com/\r\n"))
        assertTrue(assetHttp.contains("Connection: close\r\n"))
    }

    @Test
    fun `webCamouflageEngine performBrowserCoverSession executes document and keep-alive asset GETs`() {
        val receivedRequests = java.util.Collections.synchronizedList(mutableListOf<String>())
        val serverErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { srv ->
            val serverThread = Thread {
                try {
                    srv.accept().use { sock ->
                        sock.soTimeout = 5_000
                        val reader = sock.getInputStream().bufferedReader(Charsets.US_ASCII)
                        val out = sock.getOutputStream()
                        for (reqIdx in 0 until 2) {
                            val reqLine = reader.readLine() ?: break
                            val headers = StringBuilder(reqLine).append('\n')
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                                headers.append(line).append('\n')
                            }
                            receivedRequests.add(headers.toString())
                            val body = if (reqIdx == 0) "<html><body>ok</body></html>" else "icon"
                            val connHeader = if (reqIdx == 0) "keep-alive" else "close"
                            val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: $connHeader\r\n\r\n$body"
                            out.write(resp.toByteArray(Charsets.US_ASCII))
                            out.flush()
                        }
                    }
                } catch (t: Throwable) {
                    serverErr.set(t)
                }
            }.apply { start() }

            val profile = VpnProfile(
                name = "Loopback Cover Test",
                uuid = "test-uuid",
                workerHost = "127.0.0.1",
                workerUrl = "ws://127.0.0.1:${srv.localPort}/",
                cleanIp = "",
                useCleanIp = false
            )
            val camo = com.example.model.WebCamouflageConfig(
                enabled = true,
                level = com.example.model.WebCamouflageLevel.BALANCED,
                sendCoverTraffic = true,
                customCoverPath = "/home"
            )
            val sslCtx = javax.net.ssl.SSLContext.getDefault()
            val status = com.example.vpn.WebCamouflageEngine.performBrowserCoverSession(
                profile = profile,
                camouflage = camo,
                sslContext = sslCtx,
                socketProtector = null
            ).getOrThrow()

            serverThread.join(5_000)
            assertEquals(null, serverErr.get())
            assertEquals(200, status)
            assertEquals("Expected document GET + keep-alive asset GET", 2, receivedRequests.size)
            assertTrue(receivedRequests[0].startsWith("GET /home HTTP/1.1"))
            assertTrue(receivedRequests[0].contains("Sec-Fetch-Dest: document"))
            assertTrue(receivedRequests[0].contains("Chrome/"))
            assertTrue(receivedRequests[1].contains("Sec-Fetch-Site: same-origin"))
            assertTrue(receivedRequests[1].contains("Referer: https://127.0.0.1:${srv.localPort}/"))
        }
    }

    @Test
    fun `surgical sni split slices clientHello hostname cleanly and chrome tls profile removes legacy suites`() {
        val hostname = "my-worker.example.workers.dev"
        val hostBytes = hostname.toByteArray(Charsets.US_ASCII)

        val sniExtBody = java.io.ByteArrayOutputStream().apply {
            val listLen = 3 + hostBytes.size
            write((listLen ushr 8) and 0xFF); write(listLen and 0xFF)
            write(0x00)
            write((hostBytes.size ushr 8) and 0xFF); write(hostBytes.size and 0xFF)
            write(hostBytes)
        }.toByteArray()

        val extensions = java.io.ByteArrayOutputStream().apply {
            write(0x00); write(0x17); write(0x00); write(0x00)
            write(0x00); write(0x00)
            write((sniExtBody.size ushr 8) and 0xFF); write(sniExtBody.size and 0xFF)
            write(sniExtBody)
        }.toByteArray()

        val clientHelloBody = java.io.ByteArrayOutputStream().apply {
            write(0x03); write(0x03)
            write(ByteArray(32) { it.toByte() })
            write(0x00)
            write(0x00); write(0x04); write(0x13); write(0x01); write(0x13); write(0x02)
            write(0x01); write(0x00)
            write((extensions.size ushr 8) and 0xFF); write(extensions.size and 0xFF)
            write(extensions)
        }.toByteArray()

        val handshakePayload = java.io.ByteArrayOutputStream().apply {
            write(0x01)
            write((clientHelloBody.size ushr 16) and 0xFF)
            write((clientHelloBody.size ushr 8) and 0xFF)
            write(clientHelloBody.size and 0xFF)
            write(clientHelloBody)
        }.toByteArray()

        val tlsRecord = java.io.ByteArrayOutputStream().apply {
            write(0x16); write(0x03); write(0x01)
            write((handshakePayload.size ushr 8) and 0xFF); write(handshakePayload.size and 0xFF)
            write(handshakePayload)
        }.toByteArray()

        val sniRange = com.example.vpn.TlsFragmentOutputStream.findSniHostnameRange(
            buf = tlsRecord,
            payloadStart = 5,
            recordLen = handshakePayload.size
        )
        assertTrue("SNI range must be found", sniRange != null)
        val extracted = String(handshakePayload, sniRange!!.first, sniRange.last - sniRange.first + 1, Charsets.US_ASCII)
        assertEquals(hostname, extracted)

        val wireOut = java.io.ByteArrayOutputStream()
        val sleeps = mutableListOf<Long>()
        val fragOut = com.example.vpn.TlsFragmentOutputStream(
            delegate = wireOut,
            config = com.example.model.TlsFragmentConfig(enabled = false),
            surgicalSniSplit = true,
            surgicalRecordCount = 3,
            random = kotlin.random.Random(7),
            sleepFn = { sleeps.add(it) }
        )
        fragOut.write(tlsRecord)
        fragOut.flush()

        val wire = wireOut.toByteArray()
        val records = mutableListOf<ByteArray>()
        var pos = 0
        while (pos < wire.size) {
            assertEquals("Expected TLS Handshake content type 0x16", 0x16, wire[pos].toInt() and 0xFF)
            assertEquals("Expected TLS major version 0x03", 0x03, wire[pos + 1].toInt() and 0xFF)
            val recLen = ((wire[pos + 3].toInt() and 0xFF) shl 8) or (wire[pos + 4].toInt() and 0xFF)
            val payload = wire.copyOfRange(pos + 5, pos + 5 + recLen)
            records.add(payload)
            pos += 5 + recLen
        }
        assertEquals("Expected exactly 3 surgical TLS Handshake records", 3, records.size)
        assertEquals("Expected 2 jitter pauses between 3 records", 2, sleeps.size)
        for (rec in records) {
            assertFalse(
                "No single surgical record should contain the unbroken SNI hostname",
                String(rec, Charsets.ISO_8859_1).contains(hostname)
            )
        }
        val reassembled = java.io.ByteArrayOutputStream().apply {
            records.forEach { write(it) }
        }.toByteArray()
        assertArrayEquals("Reassembled handshake payload must match original byte-for-byte", handshakePayload, reassembled)

        val supported = arrayOf(
            "TLS_RSA_WITH_AES_128_CBC_SHA",
            "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
            "TLS_AES_256_GCM_SHA384",
            "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
            "TLS_AES_128_GCM_SHA256",
            "TLS_RSA_WITH_3DES_EDE_CBC_SHA"
        )
        val picked = com.example.vpn.ChromeTlsProfile.selectCipherSuites(supported)
        assertArrayEquals(
            arrayOf(
                "TLS_AES_128_GCM_SHA256",
                "TLS_AES_256_GCM_SHA384",
                "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
                "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384"
            ),
            picked
        )
        assertArrayEquals(
            arrayOf("TLSv1.3", "TLSv1.2"),
            com.example.vpn.ChromeTlsProfile.selectProtocols(arrayOf("TLSv1", "TLSv1.1", "TLSv1.2", "TLSv1.3"))
        )
    }

    @Test
    fun `antiDpiFlowGuard tracks slash24 subnets throttled throughput diverse race prefixes and SNI split cache`() {
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
        assertEquals("104.16.132", com.example.vpn.AntiDpiFlowGuard.subnetKey("104.16.132.229"))
        assertEquals("2606:4700:3030", com.example.vpn.AntiDpiFlowGuard.subnetKey("2606:4700:3030::6815:1001"))
        assertTrue(com.example.vpn.AntiDpiFlowGuard.isIpv6Literal("2606:4700:3030::6815:1001"))
        assertFalse(com.example.vpn.AntiDpiFlowGuard.isIpv6Literal("104.16.132.229"))

        val ipBad1 = "104.16.132.229"
        val ipBadSibling = "104.16.132.55" // same /24 subnet!
        val ipGood = "172.67.70.244"
        val now = 1_000_000L

        assertFalse(com.example.vpn.AntiDpiFlowGuard.isQuarantined(ipBad1, now))
        com.example.vpn.AntiDpiFlowGuard.recordSuccess(ipGood, 45L)
        com.example.vpn.AntiDpiFlowGuard.recordSuccess(ipBad1, 40L)

        // First premature drop warns; second drop quarantines the ENTIRE /24 subnet for 30s
        assertFalse(
            com.example.vpn.AntiDpiFlowGuard.recordMidStreamDrop(
                ip = ipBad1,
                sessionAgeMs = 4_500L,
                bytesTransferred = 18_000L,
                adaptiveGuard = true,
                nowMs = now
            )
        )
        assertTrue(
            com.example.vpn.AntiDpiFlowGuard.recordMidStreamDrop(
                ip = ipBad1,
                sessionAgeMs = 5_200L,
                bytesTransferred = 24_000L,
                adaptiveGuard = true,
                nowMs = now
            )
        )
        assertTrue(com.example.vpn.AntiDpiFlowGuard.isQuarantined(ipBad1, now + 10_000L))
        assertTrue(
            "Sibling IP in the same /24 must also be quarantined",
            com.example.vpn.AntiDpiFlowGuard.isQuarantined(ipBadSibling, now + 10_000L)
        )
        assertFalse(com.example.vpn.AntiDpiFlowGuard.isQuarantined(ipBad1, now + 31_000L))

        // Real-throughput throttling detector: 2 slow samples (<35 KB/s over >=3.5s) quarantine the /24 subnet
        val ipSlow = "162.159.135.42"
        com.example.vpn.AntiDpiFlowGuard.recordThroughputSample(ipSlow, bytesTransferred = 25_000L, durationMs = 4_500L, adaptiveGuard = true, nowMs = now)
        assertFalse(com.example.vpn.AntiDpiFlowGuard.isQuarantined(ipSlow, now + 1_000L))
        com.example.vpn.AntiDpiFlowGuard.recordThroughputSample(ipSlow, bytesTransferred = 20_000L, durationMs = 4_500L, adaptiveGuard = true, nowMs = now)
        assertTrue(com.example.vpn.AntiDpiFlowGuard.isQuarantined(ipSlow, now + 5_000L))

        // Healthy /24 ranks ahead of quarantined /24
        val ordered = com.example.vpn.AntiDpiFlowGuard.orderEndpoints(
            cleanIps = listOf(ipBad1, ipGood),
            adaptiveGuard = true,
            spreadLoad = false,
            nowMs = now + 1_000L
        )
        assertEquals(listOf(ipGood, ipBad1), ordered)

        // Diverse race builder picks distinct /24 prefixes (never two IPs from the same /24)
        val raceList = com.example.vpn.AntiDpiFlowGuard.buildDiverseRaceCandidates(
            userCleanIps = listOf("104.16.132.10", "104.16.132.20", "104.16.132.30"),
            includeDiverseCfPool = true,
            includeIpv6 = false,
            adaptiveGuard = true,
            maxCount = 3,
            nowMs = now + 40_000L
        )
        assertEquals(3, raceList.size)
        val distinctSubnets = raceList.map { com.example.vpn.AntiDpiFlowGuard.subnetKey(it) }.toSet()
        assertEquals("Every racer must come from a distinct /24 subnet", 3, distinctSubnets.size)

        // Auto-sensing SNI split cache respects 15-minute TTL
        val sniHost = "my.worker.dev"
        assertFalse(com.example.vpn.AntiDpiFlowGuard.isSniSplitRequired(sniHost, now))
        com.example.vpn.AntiDpiFlowGuard.markSniSplitRequired(sniHost, required = true, nowMs = now)
        assertTrue(com.example.vpn.AntiDpiFlowGuard.isSniSplitRequired(sniHost, now + 60_000L))
        assertFalse(com.example.vpn.AntiDpiFlowGuard.isSniSplitRequired(sniHost, now + 16 * 60_000L))

        com.example.vpn.AntiDpiFlowGuard.resetForTest()
    }

    @Test
    fun `baseline OFF mode and Phantom Race loopback complete clean AMIR handshake and data echo`() {
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
        val secret = "phantom-e2e-uuid-987654"
        val receivedClientOpcodes = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val serverErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)

        fun b64NoWrap(data: ByteArray): String {
            val alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            val sb = StringBuilder()
            var i = 0
            while (i < data.size) {
                val b0 = data[i++].toInt() and 0xFF
                val has1 = i < data.size
                val b1 = if (has1) data[i++].toInt() and 0xFF else 0
                val has2 = i < data.size
                val b2 = if (has2) data[i++].toInt() and 0xFF else 0
                sb.append(alpha[b0 ushr 2])
                sb.append(alpha[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                sb.append(if (has1) alpha[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
                sb.append(if (has2) alpha[b2 and 0x3F] else '=')
            }
            return sb.toString()
        }

        fun readHttpHeaders(inp: java.io.BufferedInputStream): Pair<String, Map<String, String>> {
            fun readLine(): String {
                val sb = StringBuilder()
                while (true) {
                    val c = inp.read()
                    if (c == -1) break
                    if (c == '\n'.code) {
                        if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                        break
                    }
                    sb.append(c.toChar())
                }
                return sb.toString()
            }
            val reqLine = readLine()
            val hdrs = mutableMapOf<String, String>()
            while (true) {
                val line = readLine()
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) hdrs[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            return reqLine to hdrs
        }

        fun readWsFrame(inp: java.io.BufferedInputStream): Pair<Int, ByteArray> {
            fun readByte(): Int {
                val v = inp.read()
                if (v == -1) throw java.io.EOFException()
                return v
            }
            val b0 = readByte()
            val b1 = readByte()
            val opcode = b0 and 0x0F
            var len = b1 and 0x7F
            if (len == 126) len = (readByte() shl 8) or readByte()
            val masked = (b1 and 0x80) != 0
            val mask = if (masked) ByteArray(4) { readByte().toByte() } else null
            val payload = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = inp.read(payload, off, len - off)
                if (n <= 0) throw java.io.EOFException()
                off += n
            }
            if (mask != null) {
                for (i in 0 until len) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            }
            return opcode to payload
        }

        fun writeServerWsFrame(out: java.io.OutputStream, opcode: Int, payload: ByteArray) {
            out.write(0x80 or (opcode and 0x0F))
            if (payload.size < 126) {
                out.write(payload.size)
            } else {
                out.write(126)
                out.write((payload.size ushr 8) and 0xFF)
                out.write(payload.size and 0xFF)
            }
            out.write(payload)
            out.flush()
        }

        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { srv ->
            val serverThread = Thread {
                try {
                    // Handle 2 consecutive client connections: (1) Baseline OFF, (2) Phantom ON
                    repeat(2) {
                        srv.accept().use { sock ->
                            sock.soTimeout = 5_000
                            val inp = java.io.BufferedInputStream(sock.getInputStream())
                            val out = sock.getOutputStream()

                            val (wsLine, wsHdrs) = readHttpHeaders(inp)
                            assertTrue("Expected direct WS upgrade GET /ws, got $wsLine", wsLine.startsWith("GET /ws"))
                            val wsKey = wsHdrs["sec-websocket-key"] ?: error("Missing Sec-WebSocket-Key")
                            val accept = b64NoWrap(
                                java.security.MessageDigest.getInstance("SHA-1")
                                    .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
                            )
                            val subproto = wsHdrs["sec-websocket-protocol"] ?: "chat.v2"
                            val upgradeResp = "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\nSec-WebSocket-Protocol: $subproto\r\n\r\n"
                            out.write(upgradeResp.toByteArray(Charsets.US_ASCII))
                            out.flush()

                            // First frame MUST be clean Binary AMIR Init (0x2) with zero pre-Init decoy noise
                            val (initOp, initPayload) = readWsFrame(inp)
                            receivedClientOpcodes.add(initOp)
                            assertEquals("First WS frame must be clean Binary AMIR Init", 0x2, initOp)
                            val nonce = initPayload.copyOfRange(0, AmirProtocol.NONCE_SIZE)
                            val key = AmirProtocol.deriveKey(secret, nonce)
                            val ackPlain = AmirProtocol.hmacSha256(key, "OK".toByteArray(Charsets.UTF_8))
                                .copyOfRange(0, AmirProtocol.ACK_TAG_SIZE)
                            writeServerWsFrame(out, 0x2, AmirProtocol.xorCopy(ackPlain, 0, ackPlain.size, key))

                            // Read client encrypted payload (proving flush works when OFF & ON!) and echo back
                            val (dataOp, dataEnc) = readWsFrame(inp)
                            assertEquals(0x2, dataOp)
                            val dataPlain = AmirProtocol.xorCopy(dataEnc, 0, dataEnc.size, key)
                            val replyPlain = ("ECHO:" + dataPlain.toString(Charsets.US_ASCII)).toByteArray(Charsets.US_ASCII)
                            writeServerWsFrame(out, 0x2, AmirProtocol.xorCopy(replyPlain, 0, replyPlain.size, key))
                        }
                    }
                } catch (t: Throwable) {
                    serverErr.set(t)
                }
            }.apply { start() }

            val profile = VpnProfile(
                name = "Loopback E2E",
                uuid = secret,
                workerHost = "127.0.0.1",
                workerUrl = "ws://127.0.0.1:${srv.localPort}/ws",
                cleanIp = "",
                useCleanIp = false,
                protocol = com.example.model.AmirProtocolType.AMIR
            )

            // 1. Baseline OFF mode: pure direct connection with guaranteed flush
            val offDialer = com.example.vpn.DirectAmirDialer(
                socketProtector = null,
                webCamouflage = com.example.model.WebCamouflageConfig(enabled = false)
            )
            val offSession = offDialer.openTunnel(profile, "example.com", 443, countAsActiveTunnel = false, usePool = false)
            try {
                val msg = "BASELINE-OFF".toByteArray(Charsets.US_ASCII)
                offSession.sendPlaintext(msg, 0, msg.size)
                assertEquals("ECHO:BASELINE-OFF", offSession.readPlaintext()?.toString(Charsets.US_ASCII))
            } finally {
                offSession.close()
            }

            // 2. Phantom ON mode (direct WS without prelude/ghost): Chrome WS headers + zero-sleep framing + clean AMIR handshake
            val phantomDialer = com.example.vpn.DirectAmirDialer(
                socketProtector = null,
                webCamouflage = com.example.model.WebCamouflageConfig(
                    enabled = true,
                    level = com.example.model.WebCamouflageLevel.BALANCED,
                    hedgedRace = true,
                    subnetDiversity = false,
                    ipv6Escape = false,
                    sameSocketWebPrelude = false,
                    ghostTlsMorphing = false,
                    sendCoverTraffic = false
                )
            )
            val phantomSession = phantomDialer.openTunnel(profile, "example.com", 443, countAsActiveTunnel = false, usePool = false)
            try {
                val msg = "PHANTOM-ON".toByteArray(Charsets.US_ASCII)
                phantomSession.sendPlaintext(msg, 0, msg.size)
                assertEquals("ECHO:PHANTOM-ON", phantomSession.readPlaintext()?.toString(Charsets.US_ASCII))
            } finally {
                phantomSession.close()
            }

            serverThread.join(5_000)
            assertEquals("Loopback server error", null, serverErr.get())
            assertEquals(listOf(0x2, 0x2), receivedClientOpcodes)
        }
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
    }

    @Test
    fun `antiDpiAutoDetector benchmarks all 6 modes ranks real Download and Upload over raw ping and caches winner`() {
        com.example.vpn.AntiDpiAutoDetector.clearCache()
        val profile = VpnProfile(
            id = "auto-test-profile",
            name = "Auto Test",
            uuid = "test-uuid",
            workerHost = "worker.example.workers.dev",
            workerUrl = "wss://worker.example.workers.dev/",
            cleanIp = "104.16.132.229",
            useCleanIp = true
        )

        // Scenario A (CRITICAL): direct_native has SUPER LOW 65ms ping but is throttled (12 KB/s DL, 4 KB/s UL)!
        // trojan_sni_mss has higher 185ms ping but REAL fast 2600 KB/s DL + 1400 KB/s UL -> trojan_sni_mss MUST win!
        val progressStates = mutableListOf<com.example.model.AutoDetectScanState>()
        val winnerA = com.example.vpn.AntiDpiAutoDetector.detectBestStrategy(
            profile = profile,
            onProgress = { progressStates.add(it) },
            customSpeedProbeFn = { spec ->
                when (spec.id) {
                    "direct_native" -> Result.success(
                        com.example.model.TunnelSpeedTestResult(
                            pingMs = 65L,
                            downloadKbps = 12L,
                            uploadKbps = 4L,
                            routeLabel = "104.16.132.229"
                        )
                    )
                    "nova_port_hop_ghost" -> Result.success(
                        com.example.model.TunnelSpeedTestResult(
                            pingMs = 110L,
                            downloadKbps = 1800L,
                            uploadKbps = 10L, // upload blackholed!
                            routeLabel = "172.67.70.244"
                        )
                    )
                    "nova_hybrid_desync" -> Result.success(
                        com.example.model.TunnelSpeedTestResult(
                            pingMs = 150L,
                            downloadKbps = 1900L,
                            uploadKbps = 800L,
                            routeLabel = "104.18.12.5"
                        )
                    )
                    "trojan_sni_mss" -> Result.success(
                        com.example.model.TunnelSpeedTestResult(
                            pingMs = 185L,
                            downloadKbps = 2600L,
                            uploadKbps = 1400L,
                            routeLabel = "104.21.44.9"
                        )
                    )
                    "tcp_desync_frag" -> Result.success(
                        com.example.model.TunnelSpeedTestResult(
                            pingMs = 210L,
                            downloadKbps = 900L,
                            uploadKbps = 400L,
                            routeLabel = "104.16.132.229"
                        )
                    )
                    else -> Result.failure(java.io.IOException("Timeout"))
                }
            }
        )
        assertTrue("Winner must be found", winnerA != null)
        assertEquals(
            "Fast Download+Upload mode must beat low-ping throttled mode and one-way upload-blackholed mode",
            "trojan_sni_mss",
            winnerA!!.id
        )
        assertEquals(2600L, winnerA.downloadKbps)
        assertEquals(1400L, winnerA.uploadKbps)
        assertTrue(winnerA.webCamouflage.effectiveMssUploadShield)
        assertTrue(winnerA.webCamouflage.effectiveSameSocketWebPrelude)
        assertTrue(winnerA.webCamouflage.effectiveGhostTlsMorphing)
        assertEquals(7, progressStates.last().results.size)
        assertFalse(progressStates.last().isScanning)

        // Cached winner must be retrievable for instant reconnect
        val cached = com.example.vpn.AntiDpiAutoDetector.getCachedWinner(profile.id)
        assertEquals("trojan_sni_mss", cached?.id)

        // Scenario B: Legacy ping-only probe fallback picks nova_hybrid_desync when higher-priority modes fail
        com.example.vpn.AntiDpiAutoDetector.invalidateWinner(profile.id)
        assertEquals(null, com.example.vpn.AntiDpiAutoDetector.getCachedWinner(profile.id))

        val winnerB = com.example.vpn.AntiDpiAutoDetector.detectBestStrategy(
            profile = profile,
            customProbeFn = { spec ->
                when (spec.id) {
                    "direct_native", "nova_port_hop_ghost", "nova_h2_xstream" ->
                        Result.failure(java.io.IOException("Connection reset by peer"))
                    "nova_hybrid_desync" -> Result.success(com.example.model.PingResult(142L, true, "104.16.132.229"))
                    "tcp_desync_frag" -> Result.success(com.example.model.PingResult(215L, true, "104.16.132.229"))
                    else -> Result.failure(java.io.IOException("Timeout"))
                }
            }
        )
        assertTrue("Fallback winner must be found when native modes fail", winnerB != null)
        assertEquals("nova_hybrid_desync", winnerB!!.id)
        assertTrue(winnerB.webCamouflage.effectiveZapretByte1Split)
        assertTrue(winnerB.webCamouflage.effectiveHybridTcpDesync)
        assertTrue(winnerB.webCamouflage.effectiveForceSniSplit)
        assertFalse(winnerB.tlsFragment.enabled)

        com.example.vpn.AntiDpiAutoDetector.clearCache()
    }

    @Test
    fun `tunnelSpeedTester measures real loopback HTTP download and verified HTTP 200 upload`() {
        val dlPayloadSize = 262_144 // 256 KB
        val ulPayloadSize = 131_072 // 128 KB
        val serverErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val serverReceivedUploadBytes = java.util.concurrent.atomic.AtomicInteger(0)

        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { srv ->
            val srvThread = Thread {
                try {
                    // Connection 1: Download server sends 256 KB body
                    srv.accept().use { sock ->
                        sock.soTimeout = 5_000
                        val inp = java.io.BufferedInputStream(sock.getInputStream())
                        val out = sock.getOutputStream()
                        val reqBuf = ByteArray(1024)
                        val n = inp.read(reqBuf)
                        assertTrue("Expected GET request", n > 0 && String(reqBuf, 0, n).startsWith("GET /__down"))
                        val hdr = "HTTP/1.1 200 OK\r\nContent-Length: $dlPayloadSize\r\nConnection: close\r\n\r\n"
                        out.write(hdr.toByteArray(Charsets.US_ASCII))
                        val chunk = ByteArray(16_384) { 0x5A }
                        var left = dlPayloadSize
                        while (left > 0) {
                            val w = minOf(chunk.size, left)
                            out.write(chunk, 0, w)
                            left -= w
                        }
                        out.flush()
                    }

                    // Connection 2: Upload server reads all 128 KB POST body then replies HTTP 200 OK
                    srv.accept().use { sock ->
                        sock.soTimeout = 5_000
                        val inp = java.io.BufferedInputStream(sock.getInputStream())
                        val out = sock.getOutputStream()
                        val hdrBuf = ByteArray(4096)
                        var filled = 0
                        var hdrEnd = -1
                        while (filled < hdrBuf.size) {
                            val r = inp.read(hdrBuf, filled, hdrBuf.size - filled)
                            if (r <= 0) break
                            filled += r
                            for (i in 0..(filled - 4)) {
                                if (hdrBuf[i] == 13.toByte() && hdrBuf[i + 1] == 10.toByte() &&
                                    hdrBuf[i + 2] == 13.toByte() && hdrBuf[i + 3] == 10.toByte()
                                ) {
                                    hdrEnd = i + 4
                                    break
                                }
                            }
                            if (hdrEnd >= 0) break
                        }
                        assertTrue("Expected POST header boundary", hdrEnd > 0)
                        var bodyRead = filled - hdrEnd
                        val sink = ByteArray(16_384)
                        while (bodyRead < ulPayloadSize) {
                            val r = inp.read(sink, 0, minOf(sink.size, ulPayloadSize - bodyRead))
                            if (r <= 0) break
                            bodyRead += r
                        }
                        serverReceivedUploadBytes.set(bodyRead)
                        val resp = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK"
                        out.write(resp.toByteArray(Charsets.US_ASCII))
                        out.flush()
                    }
                } catch (t: Throwable) {
                    serverErr.set(t)
                }
            }.apply { start() }

            val dlSock = java.net.Socket("127.0.0.1", srv.localPort)
            val dl = com.example.vpn.TunnelSpeedTester.measureHttpDownload(
                tunnelSocket = dlSock,
                targetHost = "127.0.0.1",
                targetPort = srv.localPort,
                path = "/__down?bytes=$dlPayloadSize",
                targetBytes = dlPayloadSize,
                timeoutMs = 5_000,
                useTls = false
            )
            assertEquals(dlPayloadSize.toLong(), dl.bytesTransferred)
            assertTrue("Expected positive download KB/s, got ${dl.kbps}", dl.kbps > 0L)

            val ulSock = java.net.Socket("127.0.0.1", srv.localPort)
            val ul = com.example.vpn.TunnelSpeedTester.measureHttpUpload(
                tunnelSocket = ulSock,
                targetHost = "127.0.0.1",
                targetPort = srv.localPort,
                path = "/__up",
                uploadBytes = ulPayloadSize,
                timeoutMs = 5_000,
                useTls = false
            )
            srvThread.join(5_000)
            assertEquals("Loopback speed server error", null, serverErr.get())
            assertEquals(ulPayloadSize.toLong(), ul.bytesTransferred)
            assertEquals(ulPayloadSize, serverReceivedUploadBytes.get())
            assertTrue("Expected positive upload KB/s, got ${ul.kbps}", ul.kbps > 0L)
        }
    }

    @Test
    fun `hydraStriping assigns distinct slash24 subnets chameleon splits 4 records mssUploadShield frames cleanly and offMode sends UserAgent`() {
        com.example.vpn.AntiDpiFlowGuard.resetForTest()

        // 1. Hydra Multi-/24 Striping: pool slots 0, 1, 2 must lead with strictly distinct /24 subnets
        val userIps = listOf("104.16.132.229", "172.67.70.244", "104.21.48.10")
        val s0 = com.example.vpn.AntiDpiFlowGuard.pickHydraSlotCandidates(0, userIps, includeDiverseCfPool = true, includeIpv6 = false, adaptiveGuard = true, maxCount = 3)
        val s1 = com.example.vpn.AntiDpiFlowGuard.pickHydraSlotCandidates(1, userIps, includeDiverseCfPool = true, includeIpv6 = false, adaptiveGuard = true, maxCount = 3)
        val s2 = com.example.vpn.AntiDpiFlowGuard.pickHydraSlotCandidates(2, userIps, includeDiverseCfPool = true, includeIpv6 = false, adaptiveGuard = true, maxCount = 3)
        val firstSubnets = setOf(
            com.example.vpn.AntiDpiFlowGuard.subnetKey(s0.first()),
            com.example.vpn.AntiDpiFlowGuard.subnetKey(s1.first()),
            com.example.vpn.AntiDpiFlowGuard.subnetKey(s2.first())
        )
        assertEquals("Hydra pool slots 0/1/2 must lead with 3 strictly distinct /24 subnets", 3, firstSubnets.size)

        // 2. Active Stall-Breaker quarantines stalled /24 subnet on sustained stall
        val stalledIp = "104.16.132.229"
        val quarantined = com.example.vpn.AntiDpiFlowGuard.recordStallEvent(stalledIp, "test upload stall", adaptiveGuard = true)
        assertTrue("Stall-Breaker must immediately quarantine stalled /24 subnet", quarantined)
        assertTrue(com.example.vpn.AntiDpiFlowGuard.isQuarantined(stalledIp))

        // 3. Chameleon 4-Record Multi-Cut SNI Split produces 3 sorted cut points (pre-SNI + 2 intra-SNI)
        val host = "my-fast-worker.cloudflare.workers.dev"
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val sniEntryLen = 1 + 2 + hostBytes.size
        val sniExtDataLen = 2 + sniEntryLen
        val extsTotalLen = 4 + sniExtDataLen
        val chOut = java.io.ByteArrayOutputStream()
        chOut.write(0x01) // ClientHello
        chOut.write(byteArrayOf(0x00, 0x00, 0x00)) // handshake len placeholder
        chOut.write(byteArrayOf(0x03, 0x03)) // TLS 1.2
        chOut.write(ByteArray(32) { it.toByte() }) // random
        chOut.write(0x00) // session_id len = 0
        chOut.write(byteArrayOf(0x00, 0x04, 0x13, 0x01, 0x13, 0x02)) // cipher suites
        chOut.write(byteArrayOf(0x01, 0x00)) // compression methods
        chOut.write((extsTotalLen ushr 8) and 0xFF)
        chOut.write(extsTotalLen and 0xFF)
        chOut.write(byteArrayOf(0x00, 0x00)) // ext type: server_name
        chOut.write((sniExtDataLen ushr 8) and 0xFF)
        chOut.write(sniExtDataLen and 0xFF)
        chOut.write((sniEntryLen ushr 8) and 0xFF)
        chOut.write(sniEntryLen and 0xFF)
        chOut.write(0x00) // host_name type
        chOut.write((hostBytes.size ushr 8) and 0xFF)
        chOut.write(hostBytes.size and 0xFF)
        val sniStartOffset = chOut.size()
        chOut.write(hostBytes)
        val clientHelloPayload = chOut.toByteArray()

        val sniRange = com.example.vpn.TlsFragmentOutputStream.findSniHostnameRange(
            buf = clientHelloPayload,
            payloadStart = 0,
            recordLen = clientHelloPayload.size
        )
        assertEquals(sniStartOffset until (sniStartOffset + hostBytes.size), sniRange)

        val cuts = com.example.vpn.TlsFragmentOutputStream.computeSurgicalSplitPoints(
            buf = clientHelloPayload,
            payloadStart = 0,
            recordLen = clientHelloPayload.size,
            targetRecords = 4,
            random = kotlin.random.Random(42)
        )
        assertEquals("Chameleon 4-record mode must emit 3 cut points", 3, cuts.size)
        assertTrue("Cut points must be strictly ascending: $cuts", cuts[0] < cuts[1] && cuts[1] < cuts[2])
        assertTrue("First cut should precede SNI hostname: $cuts", cuts[0] < sniStartOffset)
        assertTrue(
            "Later cuts must split inside SNI hostname: $cuts vs $sniRange",
            cuts[1] > sniStartOffset && cuts[2] < sniStartOffset + hostBytes.size
        )

        // 4. MSS Upload Shield uses 1.3-3.8 KB frames when enabled
        val mssCfg = com.example.model.WebCamouflageConfig(enabled = true, mssUploadShield = true)
        assertTrue(mssCfg.effectiveMssUploadShield)
        repeat(20) {
            val chunk = com.example.vpn.WebCamouflageEngine.pickFrameChunkSize(65_536, mssCfg)
            assertTrue("MSS Upload Shield chunk must be within 1320..3840 bytes, got $chunk", chunk in 1_320..3_840)
        }

        // 5. OFF-mode WS Upgrade must include standard Chrome User-Agent to prevent Cloudflare WAF 403
        val offUpgrade = com.example.vpn.WebCamouflageEngine.buildWsUpgradeRequest(
            pathAndQuery = "/",
            hostHeader = "worker.example.workers.dev",
            isTls = true,
            wsKey = "dGhlIHNhbXBsZSBub25jZQ==",
            subprotocol = "chat.v2",
            camouflage = com.example.model.WebCamouflageConfig(enabled = false)
        )
        assertTrue("OFF-mode upgrade must include User-Agent header", offUpgrade.contains("User-Agent: Mozilla/5.0"))
        assertTrue("OFF-mode upgrade must include RFC6455 Upgrade header", offUpgrade.contains("Upgrade: websocket"))

        com.example.vpn.AntiDpiFlowGuard.resetForTest()
    }

    @Test
    fun `trojanWeb sameSocketPrelude upgrades on same socket with GhostFraming PONG morphing and selfHeals on Connection close`() {
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
        val secret = "trojan-ghost-e2e-uuid-555"
        val serverErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val preludeHeadersSeen = java.util.Collections.synchronizedList(mutableListOf<String>())
        val wsUpgradeHeadersSeen = java.util.Collections.synchronizedList(mutableListOf<Map<String, String>>())
        val pongFramesSeen = java.util.concurrent.atomic.AtomicInteger(0)
        val binaryFramesForDataMsg = java.util.concurrent.atomic.AtomicInteger(0)
        val socketsAccepted = java.util.concurrent.atomic.AtomicInteger(0)

        fun b64NoWrap(data: ByteArray): String {
            val alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            val sb = StringBuilder()
            var i = 0
            while (i < data.size) {
                val b0 = data[i++].toInt() and 0xFF
                val has1 = i < data.size
                val b1 = if (has1) data[i++].toInt() and 0xFF else 0
                val has2 = i < data.size
                val b2 = if (has2) data[i++].toInt() and 0xFF else 0
                sb.append(alpha[b0 ushr 2])
                sb.append(alpha[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                sb.append(if (has1) alpha[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
                sb.append(if (has2) alpha[b2 and 0x3F] else '=')
            }
            return sb.toString()
        }

        fun readHttp(inp: java.io.BufferedInputStream): Pair<String, Map<String, String>> {
            fun readLine(): String {
                val sb = StringBuilder()
                while (true) {
                    val c = inp.read()
                    if (c == -1) break
                    if (c == '\n'.code) {
                        if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                        break
                    }
                    sb.append(c.toChar())
                }
                return sb.toString()
            }
            val line = readLine()
            val hdrs = mutableMapOf<String, String>()
            while (true) {
                val h = readLine()
                if (h.isEmpty()) break
                val idx = h.indexOf(':')
                if (idx > 0) hdrs[h.substring(0, idx).trim().lowercase()] = h.substring(idx + 1).trim()
            }
            return line to hdrs
        }

        fun readWsFrame(inp: java.io.BufferedInputStream): Pair<Int, ByteArray> {
            fun rb(): Int {
                val v = inp.read()
                if (v == -1) throw java.io.EOFException()
                return v
            }
            val b0 = rb()
            val b1 = rb()
            val op = b0 and 0x0F
            var len = b1 and 0x7F
            if (len == 126) len = (rb() shl 8) or rb()
            val mask = if ((b1 and 0x80) != 0) ByteArray(4) { rb().toByte() } else null
            val payload = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = inp.read(payload, off, len - off)
                if (n <= 0) throw java.io.EOFException()
                off += n
            }
            if (mask != null) {
                for (i in 0 until len) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            }
            return op to payload
        }

        fun writeServerWs(out: java.io.OutputStream, payload: ByteArray) {
            out.write(0x82)
            if (payload.size < 126) {
                out.write(payload.size)
            } else {
                out.write(126)
                out.write((payload.size ushr 8) and 0xFF)
                out.write(payload.size and 0xFF)
            }
            out.write(payload)
            out.flush()
        }

        fun handleWsUpgradeAndEcho(
            inp: java.io.BufferedInputStream,
            out: java.io.OutputStream,
            wsHdrs: Map<String, String>,
            expectedPlainLen: Int,
            trackDataSplits: Boolean
        ) {
            wsUpgradeHeadersSeen.add(wsHdrs)
            val wsKey = wsHdrs["sec-websocket-key"] ?: error("Missing Sec-WebSocket-Key")
            val accept = b64NoWrap(
                java.security.MessageDigest.getInstance("SHA-1")
                    .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
            )
            val subproto = wsHdrs["sec-websocket-protocol"] ?: "chat.v2"
            out.write(
                ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\nSec-WebSocket-Protocol: $subproto\r\n\r\n").toByteArray(Charsets.US_ASCII)
            )
            out.flush()

            // Skip RFC 6455 unsolicited PONG (0xA) Ghost-Framing chaff before Init (just like Cloudflare Edge!)
            var initPayload: ByteArray
            while (true) {
                val (op, payload) = readWsFrame(inp)
                if (op == 0xA) {
                    pongFramesSeen.incrementAndGet()
                    continue
                }
                assertEquals("Expected Binary AMIR Init frame", 0x2, op)
                initPayload = payload
                break
            }
            val nonce = initPayload.copyOfRange(0, AmirProtocol.NONCE_SIZE)
            val key = AmirProtocol.deriveKey(secret, nonce)
            val ackPlain = AmirProtocol.hmacSha256(key, "OK".toByteArray(Charsets.UTF_8))
                .copyOfRange(0, AmirProtocol.ACK_TAG_SIZE)
            writeServerWs(out, AmirProtocol.xorCopy(ackPlain, 0, ackPlain.size, key))

            // Collect encrypted plaintext across split binary frames + ignore PONG chaff
            val collected = java.io.ByteArrayOutputStream()
            while (collected.size() < expectedPlainLen) {
                val (op, payload) = readWsFrame(inp)
                if (op == 0xA) {
                    pongFramesSeen.incrementAndGet()
                    continue
                }
                assertEquals(0x2, op)
                if (trackDataSplits) binaryFramesForDataMsg.incrementAndGet()
                collected.write(AmirProtocol.xorCopy(payload, 0, payload.size, key))
            }
            val reply = ("OK:" + collected.toByteArray().toString(Charsets.US_ASCII)).toByteArray(Charsets.US_ASCII)
            writeServerWs(out, AmirProtocol.xorCopy(reply, 0, reply.size, key))
        }

        // Part A: Keep-Alive Origin supports Trojan-Web Prelude + Ghost-Framing on ONE TCP socket
        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { srv ->
            val msgText = "HELLO-TROJAN-WEB-AND-GHOST-FRAMING-PAYLOAD-1234567890-ABCDEF"
            val srvThread = Thread {
                try {
                    srv.accept().use { sock ->
                        socketsAccepted.incrementAndGet()
                        sock.soTimeout = 5_000
                        val inp = java.io.BufferedInputStream(sock.getInputStream())
                        val out = sock.getOutputStream()

                        // Request 1 on socket: Real Chrome GET /<doc> HTTP/1.1 prelude
                        val (req1Line, req1Hdrs) = readHttp(inp)
                        preludeHeadersSeen.add("$req1Line|${req1Hdrs["sec-fetch-mode"]}|${req1Hdrs["connection"]}")
                        assertTrue("First request must be HTTP GET prelude, got $req1Line", req1Line.startsWith("GET /") && req1Line.endsWith(" HTTP/1.1"))
                        val html = "<html><body>Welcome to Normal Site</body></html>"
                        out.write(
                            ("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${html.length}\r\n" +
                                "Connection: keep-alive\r\n\r\n$html").toByteArray(Charsets.US_ASCII)
                        )
                        out.flush()

                        // Request 2 on EXACT SAME SOCKET: Upgrade: websocket with Referer!
                        val (req2Line, req2Hdrs) = readHttp(inp)
                        assertTrue("Second request on same socket must be WS upgrade", req2Line.startsWith("GET /ws"))
                        handleWsUpgradeAndEcho(inp, out, req2Hdrs, msgText.length, trackDataSplits = true)
                    }
                } catch (t: Throwable) {
                    serverErr.set(t)
                }
            }.apply { start() }

            val profile = VpnProfile(
                name = "Trojan Ghost E2E",
                uuid = secret,
                workerHost = "127.0.0.1",
                workerUrl = "ws://127.0.0.1:${srv.localPort}/ws",
                cleanIp = "",
                useCleanIp = false
            )
            val dialer = com.example.vpn.DirectAmirDialer(
                socketProtector = null,
                webCamouflage = com.example.model.WebCamouflageConfig(
                    enabled = true,
                    level = com.example.model.WebCamouflageLevel.BALANCED,
                    sameSocketWebPrelude = true,
                    ghostTlsMorphing = true,
                    hedgedRace = false,
                    subnetDiversity = false,
                    ipv6Escape = false
                )
            )
            val session = dialer.openTunnel(profile, "example.com", 443, countAsActiveTunnel = false, usePool = false)
            try {
                val payload = msgText.toByteArray(Charsets.US_ASCII)
                session.sendPlaintext(payload, 0, payload.size)
                assertEquals("OK:$msgText", session.readPlaintext()?.toString(Charsets.US_ASCII))
            } finally {
                session.close()
            }

            srvThread.join(5_000)
            assertEquals("Trojan-Web server error", null, serverErr.get())
            assertEquals("Prelude + WS Upgrade must reuse EXACTLY 1 TCP socket", 1, socketsAccepted.get())
            assertEquals(1, preludeHeadersSeen.size)
            assertTrue(preludeHeadersSeen[0].contains("navigate|keep-alive"))
            assertTrue(
                "Post-prelude WS upgrade must include Referer header, got ${wsUpgradeHeadersSeen[0]["referer"]}",
                wsUpgradeHeadersSeen[0]["referer"]?.startsWith("http://") == true
            )
            assertTrue("Ghost-Framing must emit RFC 6455 unsolicited PONG chaff frames", pongFramesSeen.get() >= 2)
            assertEquals("First outgoing burst >= 32B must split asymmetrically into 2 binary frames", 2, binaryFramesForDataMsg.get())
        }

        // Part B: Self-Healing Fallback when origin replies Connection: close to GET / prelude
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
        val fallbackErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val fallbackSockets = java.util.concurrent.atomic.AtomicInteger(0)
        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { srv ->
            val msgText = "SELF-HEAL-FALLBACK"
            val srvThread = Thread {
                try {
                    // Socket 1: receives GET /, replies Connection: close (host doesn't support keep-alive upgrade)
                    srv.accept().use { sock ->
                        fallbackSockets.incrementAndGet()
                        sock.soTimeout = 5_000
                        val inp = java.io.BufferedInputStream(sock.getInputStream())
                        val out = sock.getOutputStream()
                        val (line, _) = readHttp(inp)
                        assertTrue("Socket 1 should receive HTTP GET prelude, got $line", line.startsWith("GET /") && line.endsWith(" HTTP/1.1"))
                        out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK".toByteArray(Charsets.US_ASCII))
                        out.flush()
                    }
                    // Socket 2: client auto-retries WITHOUT prelude and completes WS handshake directly
                    srv.accept().use { sock ->
                        fallbackSockets.incrementAndGet()
                        sock.soTimeout = 5_000
                        val inp = java.io.BufferedInputStream(sock.getInputStream())
                        val out = sock.getOutputStream()
                        val (line, hdrs) = readHttp(inp)
                        assertTrue("Socket 2 retry must go straight to GET /ws, got $line", line.startsWith("GET /ws"))
                        handleWsUpgradeAndEcho(inp, out, hdrs, msgText.length, trackDataSplits = false)
                    }
                } catch (t: Throwable) {
                    fallbackErr.set(t)
                }
            }.apply { start() }

            val profile = VpnProfile(
                name = "Self Heal E2E",
                uuid = secret,
                workerHost = "127.0.0.1",
                workerUrl = "ws://127.0.0.1:${srv.localPort}/ws",
                cleanIp = "",
                useCleanIp = false
            )
            val dialer = com.example.vpn.DirectAmirDialer(
                socketProtector = null,
                webCamouflage = com.example.model.WebCamouflageConfig(
                    enabled = true,
                    level = com.example.model.WebCamouflageLevel.BALANCED,
                    sameSocketWebPrelude = true,
                    ghostTlsMorphing = true,
                    hedgedRace = false,
                    subnetDiversity = false,
                    ipv6Escape = false
                )
            )
            val session = dialer.openTunnel(profile, "example.com", 443, countAsActiveTunnel = false, usePool = false)
            try {
                val payload = msgText.toByteArray(Charsets.US_ASCII)
                session.sendPlaintext(payload, 0, payload.size)
                assertEquals("OK:$msgText", session.readPlaintext()?.toString(Charsets.US_ASCII))
            } finally {
                session.close()
            }

            srvThread.join(5_000)
            assertEquals("Self-heal server error", null, fallbackErr.get())
            assertEquals("Expected prelude probe + transparent direct retry (2 sockets)", 2, fallbackSockets.get())
            assertTrue(
                "Host must be cached as prelude-unsupported so subsequent dials skip GET /",
                com.example.vpn.AntiDpiFlowGuard.isWebPreludeUnsupported("127.0.0.1:${srv.localPort}")
            )
        }
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
    }

    @Test
    fun `zapret byte1 plus SNI desync emits singleWrite atomic TLS records and OFF mode baseline RTT orders fastest IP first`() {
        // 1. Zapret 1+SNI Desync (targetRecords = 5) puts cut 0 at byte 1..2 AND splits inside SNI,
        //    and TlsFragmentOutputStream writes each TLS record in a SINGLE atomic write() call!
        val host = "fast-worker.example.workers.dev"
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val sniEntryLen = 1 + 2 + hostBytes.size
        val sniExtDataLen = 2 + sniEntryLen
        val extsTotalLen = 4 + sniExtDataLen
        val chOut = java.io.ByteArrayOutputStream()
        chOut.write(0x01)
        chOut.write(byteArrayOf(0x00, 0x00, 0x00))
        chOut.write(byteArrayOf(0x03, 0x03))
        chOut.write(ByteArray(32) { it.toByte() })
        chOut.write(0x00)
        chOut.write(byteArrayOf(0x00, 0x04, 0x13, 0x01, 0x13, 0x02))
        chOut.write(byteArrayOf(0x01, 0x00))
        chOut.write((extsTotalLen ushr 8) and 0xFF)
        chOut.write(extsTotalLen and 0xFF)
        chOut.write(byteArrayOf(0x00, 0x00))
        chOut.write((sniExtDataLen ushr 8) and 0xFF)
        chOut.write(sniExtDataLen and 0xFF)
        chOut.write((sniEntryLen ushr 8) and 0xFF)
        chOut.write(sniEntryLen and 0xFF)
        chOut.write(0x00)
        chOut.write((hostBytes.size ushr 8) and 0xFF)
        chOut.write(hostBytes.size and 0xFF)
        val sniStart = chOut.size()
        chOut.write(hostBytes)
        val body = chOut.toByteArray()

        val cuts = com.example.vpn.TlsFragmentOutputStream.computeSurgicalSplitPoints(
            buf = body,
            payloadStart = 0,
            recordLen = body.size,
            targetRecords = 5,
            random = kotlin.random.Random(7)
        )
        assertTrue("Zapret 1+SNI must emit >= 3 cuts, got $cuts", cuts.size >= 3)
        assertTrue("Zapret cut[0] must be byte 1 or 2, got ${cuts[0]}", cuts[0] in 1..2)
        assertTrue("Zapret must also cut inside SNI hostname ($sniStart..${sniStart + hostBytes.size}): $cuts",
            cuts.any { it > sniStart && it < sniStart + hostBytes.size })

        // Verify atomic single-write TLS records (1 write() per TLS record, never a 5-byte header write)
        val writeSizes = mutableListOf<Int>()
        val recorder = object : java.io.OutputStream() {
            override fun write(b: Int) { writeSizes.add(1) }
            override fun write(b: ByteArray, off: Int, len: Int) { writeSizes.add(len) }
        }
        val tlsRecord = ByteArray(5 + body.size)
        tlsRecord[0] = 0x16
        tlsRecord[1] = 0x03
        tlsRecord[2] = 0x01
        tlsRecord[3] = ((body.size ushr 8) and 0xFF).toByte()
        tlsRecord[4] = (body.size and 0xFF).toByte()
        System.arraycopy(body, 0, tlsRecord, 5, body.size)

        val fragOut = com.example.vpn.TlsFragmentOutputStream(
            delegate = recorder,
            config = com.example.model.TlsFragmentConfig(enabled = false),
            surgicalSniSplit = true,
            surgicalRecordCount = 5
        )
        fragOut.write(tlsRecord)
        assertEquals("Expected exactly cuts.size + 1 atomic TLS record writes", cuts.size + 1, writeSizes.size)
        assertTrue("No write should be an anomalous 5-byte TLS header-only write: $writeSizes", writeSizes.all { it > 5 })

        // 2. OFF-mode baseline RTT EWMA cache remembers fast IPs and deprioritizes failed IPs
        com.example.vpn.DirectAmirDialer.resetBaselineRttForTest()
        val ips = listOf("104.16.1.1", "104.17.2.2", "172.67.3.3")
        com.example.vpn.DirectAmirDialer.penalizeBaselineIp("104.16.1.1")
        com.example.vpn.DirectAmirDialer.recordBaselineIpRtt("172.67.3.3", 48L)
        com.example.vpn.DirectAmirDialer.recordBaselineIpRtt("104.17.2.2", 180L)
        val ordered = com.example.vpn.DirectAmirDialer.orderBaselineIps(ips)
        assertEquals("Fastest IP (48ms) must be tried first in OFF mode", "172.67.3.3", ordered[0])
        assertEquals("Slow IP (180ms) must be second", "104.17.2.2", ordered[1])
        assertEquals("Penalized failed IP must move to the back", "104.16.1.1", ordered[2])
        com.example.vpn.DirectAmirDialer.resetBaselineRttForTest()
    }

    @Test
    fun `novaHttp2Stream completes full-duplex HTTP2 X-STREAM handshake padded DATA echo and detects 404 fallback`() {
        val serverErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val sawPaddedClientData = java.util.concurrent.atomic.AtomicBoolean(false)
        val sawClientPreface = java.util.concurrent.atomic.AtomicBoolean(false)

        fun buildH2ResponseHeaders(statusByte: Int, includeXStream: Boolean): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            out.write(statusByte) // 0x88 = :status 200, 0x8D = :status 404
            if (includeXStream) {
                val name = "x-palang-stream".toByteArray(Charsets.US_ASCII)
                val value = "1".toByteArray(Charsets.US_ASCII)
                out.write(0x00)
                out.write(name.size)
                out.write(name)
                out.write(value.size)
                out.write(value)
            }
            return out.toByteArray()
        }

        fun sendH2Frame(out: java.io.OutputStream, type: Int, flags: Int, streamId: Int, payload: ByteArray) {
            val hdr = ByteArray(9)
            com.example.vpn.NovaHttp2Stream.writeFrameHeader(hdr, 0, payload.size, type, flags, streamId)
            out.write(hdr)
            if (payload.isNotEmpty()) out.write(payload)
            out.flush()
        }

        // Part A: Full-duplex HTTP/2 X-STREAM echo with RFC 7540 PADDED DATA frames
        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { srv ->
            val srvThread = Thread {
                try {
                    srv.accept().use { sock ->
                        sock.soTimeout = 5_000
                        val inp = java.io.BufferedInputStream(sock.getInputStream())
                        val out = sock.getOutputStream()

                        val preface = ByteArray(24)
                        java.io.DataInputStream(inp).readFully(preface)
                        sawClientPreface.set(String(preface, Charsets.US_ASCII) == "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n")

                        // Read client SETTINGS, WINDOW_UPDATE, and Stream-1 POST HEADERS
                        var gotHeaders = false
                        while (!gotHeaders) {
                            val f = com.example.vpn.NovaHttp2Stream.readRawFrame(inp) ?: error("EOF before HEADERS")
                            if (f.type == com.example.vpn.NovaHttp2Stream.TYPE_HEADERS && f.streamId == 1) {
                                gotHeaders = true
                            }
                        }

                        // Reply server SETTINGS + Stream-1 200 OK + x-palang-stream: 1 (no END_STREAM)
                        sendH2Frame(out, com.example.vpn.NovaHttp2Stream.TYPE_SETTINGS, 0, 0, ByteArray(0))
                        val respHdrs = buildH2ResponseHeaders(0x88, includeXStream = true)
                        sendH2Frame(
                            out,
                            com.example.vpn.NovaHttp2Stream.TYPE_HEADERS,
                            com.example.vpn.NovaHttp2Stream.FLAG_END_HEADERS,
                            1,
                            respHdrs
                        )

                        // Read client's padded DATA frame carrying 4-byte length + payload
                        var clientPayload: ByteArray? = null
                        while (clientPayload == null) {
                            val f = com.example.vpn.NovaHttp2Stream.readRawFrame(inp) ?: error("EOF before DATA")
                            if (f.type == com.example.vpn.NovaHttp2Stream.TYPE_DATA && f.streamId == 1) {
                                if ((f.flags and com.example.vpn.NovaHttp2Stream.FLAG_PADDED) != 0) {
                                    sawPaddedClientData.set(true)
                                    val padLen = f.payload[0].toInt() and 0xFF
                                    clientPayload = f.payload.copyOfRange(1, f.payload.size - padLen)
                                } else {
                                    clientPayload = f.payload
                                }
                            }
                        }
                        val len = ((clientPayload[0].toInt() and 0xFF) shl 24) or
                            ((clientPayload[1].toInt() and 0xFF) shl 16) or
                            ((clientPayload[2].toInt() and 0xFF) shl 8) or
                            (clientPayload[3].toInt() and 0xFF)
                        val body = clientPayload.copyOfRange(4, 4 + len)

                        // Echo back "H2:" + body inside a length-prefixed HTTP/2 DATA frame
                        val reply = ("H2:" + String(body, Charsets.US_ASCII)).toByteArray(Charsets.US_ASCII)
                        val framed = ByteArray(4 + reply.size)
                        framed[0] = ((reply.size ushr 24) and 0xFF).toByte()
                        framed[1] = ((reply.size ushr 16) and 0xFF).toByte()
                        framed[2] = ((reply.size ushr 8) and 0xFF).toByte()
                        framed[3] = (reply.size and 0xFF).toByte()
                        System.arraycopy(reply, 0, framed, 4, reply.size)
                        sendH2Frame(out, com.example.vpn.NovaHttp2Stream.TYPE_DATA, 0, 1, framed)
                    }
                } catch (t: Throwable) {
                    serverErr.set(t)
                }
            }.apply { start() }

            java.net.Socket("127.0.0.1", srv.localPort).use { client ->
                client.soTimeout = 5_000
                val h2 = com.example.vpn.NovaHttp2Stream.openStream(
                    socket = client,
                    input = java.io.BufferedInputStream(client.getInputStream()),
                    rawOutput = client.getOutputStream(),
                    hostHeader = "worker.example.workers.dev",
                    isTls = false,
                    persona = com.example.vpn.WebCamouflageEngine.pickPersona(),
                    ghostPadding = true
                )
                val msg = "NOVA-XSTREAM-TEST".toByteArray(Charsets.US_ASCII)
                h2.writeFramedMessage(msg)
                val echoed = h2.readFramedMessage()
                assertNotNull(echoed)
                assertEquals("H2:NOVA-XSTREAM-TEST", String(echoed!!, Charsets.US_ASCII))
            }
            srvThread.join(5_000)
            assertEquals("NOVA HTTP/2 server error", null, serverErr.get())
            assertTrue("Client must send RFC 7540 HTTP/2 Preface", sawClientPreface.get())
            assertTrue("Client must pad initial DATA frames with FLAG_PADDED", sawPaddedClientData.get())
        }

        // Part B: Legacy Worker replying HTTP/2 404 triggers NovaHttp2UnsupportedException for instant fallback
        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { srv ->
            val srvThread = Thread {
                runCatching {
                    srv.accept().use { sock ->
                        sock.soTimeout = 3_000
                        val inp = java.io.BufferedInputStream(sock.getInputStream())
                        val out = sock.getOutputStream()
                        val preface = ByteArray(24)
                        java.io.DataInputStream(inp).readFully(preface)
                        while (true) {
                            val f = com.example.vpn.NovaHttp2Stream.readRawFrame(inp) ?: break
                            if (f.type == com.example.vpn.NovaHttp2Stream.TYPE_HEADERS && f.streamId == 1) {
                                val resp404 = buildH2ResponseHeaders(0x8D, includeXStream = false)
                                sendH2Frame(
                                    out,
                                    com.example.vpn.NovaHttp2Stream.TYPE_HEADERS,
                                    com.example.vpn.NovaHttp2Stream.FLAG_END_HEADERS or com.example.vpn.NovaHttp2Stream.FLAG_END_STREAM,
                                    1,
                                    resp404
                                )
                                break
                            }
                        }
                    }
                }
            }.apply { start() }

            var unsupportedCaught = false
            java.net.Socket("127.0.0.1", srv.localPort).use { client ->
                client.soTimeout = 3_000
                try {
                    com.example.vpn.NovaHttp2Stream.openStream(
                        socket = client,
                        input = java.io.BufferedInputStream(client.getInputStream()),
                        rawOutput = client.getOutputStream(),
                        hostHeader = "legacy.example.workers.dev",
                        isTls = false,
                        persona = com.example.vpn.WebCamouflageEngine.pickPersona(),
                        ghostPadding = true
                    )
                } catch (_: com.example.vpn.NovaHttp2UnsupportedException) {
                    unsupportedCaught = true
                }
            }
            srvThread.join(3_000)
            assertTrue("404 response must raise NovaHttp2UnsupportedException", unsupportedCaught)
        }
    }

    @Test
    fun `cfMultiPortHopping rotates non-443 ports preserves 443 safety net and quarantines blocked ports`() {
        com.example.vpn.AntiDpiFlowGuard.resetForTest()

        // 1. Hydra slots spread across distinct Cloudflare HTTPS ports
        val slotPorts = (0 until 6).map { slot ->
            com.example.vpn.AntiDpiFlowGuard.pickHopPortForSlot(
                slotIndex = slot,
                defaultPort = 443,
                multiPortEnabled = true,
                isTls = true,
                viaCleanIp = true
            )
        }
        assertEquals(6, slotPorts.toSet().size)
        assertTrue(slotPorts.contains(443))
        assertTrue(slotPorts.contains(8443))
        assertTrue(slotPorts.contains(2053))

        // 2. Race port selection ALWAYS includes 443 safety net + non-443 stealth ports
        val racePorts = com.example.vpn.AntiDpiFlowGuard.pickHopPortsForRace(
            defaultPort = 443,
            count = 3,
            multiPortEnabled = true,
            isTls = true,
            viaCleanIp = true
        )
        assertTrue("Race ports must always contain 443 safety net: $racePorts", racePorts.contains(443))
        assertTrue("Race ports must include at least one non-443 stealth port: $racePorts", racePorts.any { it != 443 })

        // 3. Repeated failures on a non-443 port quarantine it, while port 443 is NEVER quarantined
        com.example.vpn.AntiDpiFlowGuard.recordPortFailure(8443)
        com.example.vpn.AntiDpiFlowGuard.recordPortFailure(8443)
        assertTrue("Non-443 port 8443 should be quarantined after 2 failures", com.example.vpn.AntiDpiFlowGuard.isPortQuarantined(8443))

        com.example.vpn.AntiDpiFlowGuard.recordPortFailure(443)
        com.example.vpn.AntiDpiFlowGuard.recordPortFailure(443)
        com.example.vpn.AntiDpiFlowGuard.recordPortFailure(443)
        assertFalse("Port 443 safety net must never be quarantined", com.example.vpn.AntiDpiFlowGuard.isPortQuarantined(443))

        // 4. Disabled Multi-Port Hop always returns defaultPort unchanged
        assertEquals(
            443,
            com.example.vpn.AntiDpiFlowGuard.pickHopPortForSlot(
                slotIndex = 1,
                defaultPort = 443,
                multiPortEnabled = false,
                isTls = true,
                viaCleanIp = true
            )
        )
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
    }

    @Test
    fun `hybridRecordPlusTcpDesync splits SNI TLS record across multiple TCP writes while preserving exact handshake bytes`() {
        val host = "nova-worker.example.workers.dev"
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val sniEntryLen = 1 + 2 + hostBytes.size
        val sniExtDataLen = 2 + sniEntryLen
        val extsTotalLen = 4 + sniExtDataLen
        val chOut = java.io.ByteArrayOutputStream()
        chOut.write(0x01)
        chOut.write(byteArrayOf(0x00, 0x00, 0x00))
        chOut.write(byteArrayOf(0x03, 0x03))
        chOut.write(ByteArray(32) { (it * 3).toByte() })
        chOut.write(0x00)
        chOut.write(byteArrayOf(0x00, 0x04, 0x13, 0x01, 0x13, 0x02))
        chOut.write(byteArrayOf(0x01, 0x00))
        chOut.write((extsTotalLen ushr 8) and 0xFF)
        chOut.write(extsTotalLen and 0xFF)
        chOut.write(byteArrayOf(0x00, 0x00))
        chOut.write((sniExtDataLen ushr 8) and 0xFF)
        chOut.write(sniExtDataLen and 0xFF)
        chOut.write((sniEntryLen ushr 8) and 0xFF)
        chOut.write(sniEntryLen and 0xFF)
        chOut.write(0x00)
        chOut.write((hostBytes.size ushr 8) and 0xFF)
        chOut.write(hostBytes.size and 0xFF)
        chOut.write(hostBytes)
        val body = chOut.toByteArray()

        val tlsRecord = ByteArray(5 + body.size)
        tlsRecord[0] = 0x16
        tlsRecord[1] = 0x03
        tlsRecord[2] = 0x01
        tlsRecord[3] = ((body.size ushr 8) and 0xFF).toByte()
        tlsRecord[4] = (body.size and 0xFF).toByte()
        System.arraycopy(body, 0, tlsRecord, 5, body.size)

        val wireBytes = java.io.ByteArrayOutputStream()
        val writeSizes = mutableListOf<Int>()
        val recorder = object : java.io.OutputStream() {
            override fun write(b: Int) {
                writeSizes.add(1)
                wireBytes.write(b)
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                writeSizes.add(len)
                wireBytes.write(b, off, len)
            }
        }

        val hybridOut = com.example.vpn.TlsFragmentOutputStream(
            delegate = recorder,
            config = com.example.model.TlsFragmentConfig(enabled = false),
            surgicalSniSplit = true,
            surgicalRecordCount = 5,
            hybridTcpDesync = true
        )
        hybridOut.write(tlsRecord)

        // Parse reassembled wire stream back into TLS records and reconstruct handshake payload
        val raw = wireBytes.toByteArray()
        val reassembledBody = java.io.ByteArrayOutputStream()
        var pos = 0
        var recordCount = 0
        while (pos < raw.size) {
            assertEquals("TLS content type must be Handshake (0x16)", 0x16, raw[pos].toInt() and 0xFF)
            val recLen = ((raw[pos + 3].toInt() and 0xFF) shl 8) or (raw[pos + 4].toInt() and 0xFF)
            reassembledBody.write(raw, pos + 5, recLen)
            pos += 5 + recLen
            recordCount++
        }
        assertEquals("Reassembled TLS handshake payload must match original byte-for-byte", body.size, reassembledBody.size())
        assertArrayEquals(body, reassembledBody.toByteArray())
        assertTrue("Hybrid Double-Desync must emit more TCP writes (${writeSizes.size}) than TLS records ($recordCount)", writeSizes.size > recordCount)
        assertTrue("Every TCP write must be > 5 bytes (no 5-byte header-only anomaly): $writeSizes", writeSizes.all { it > 5 })
    }

    @Test
    fun `cloudflareDeployer injects NOVA X-STREAM HTTP2 bridge cleanly and idempotently`() {
        val sampleWorker = """
            const UUID = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd";
            export default {
                async fetch(request, env, ctx) {
                    return new Response("hello");
                }
            };
        """.trimIndent()

        val patchedInput = com.example.vpn.PatchedWorkerScript(code = sampleWorker, envBindings = emptyMap())
        val bridged = com.example.vpn.CloudflareDeployer.injectNovaXStreamBridge(patchedInput)
        assertTrue("Bridge must rename original export default", bridged.code.contains("const __palangOrigWorker = {"))
        assertTrue("Bridge must intercept x-palang-stream POST stream", bridged.code.contains("x-palang-stream") && bridged.code.contains("__palangNovaBridge"))
        assertTrue("Bridge must expose new export default wrapper", bridged.code.contains("export default {\n  fetch(request, env, ctx)"))

        // Idempotent when called twice
        val bridgedTwice = com.example.vpn.CloudflareDeployer.injectNovaXStreamBridge(bridged)
        assertEquals("injectNovaXStreamBridge must be idempotent", bridged.code, bridgedTwice.code)

        // WebCamouflageConfig summary badge reflects NOVA & Port-Hop features
        val warfare = com.example.model.WebCamouflageConfig(
            enabled = true,
            level = com.example.model.WebCamouflageLevel.WARFARE,
            novaHttp2Stream = true
        )
        assertTrue(warfare.effectiveCfMultiPortHop)
        assertTrue(warfare.effectiveNovaHttp2Stream)
        assertTrue(warfare.effectiveHybridTcpDesync)
        assertTrue(warfare.summaryBadgeText().contains("NOVA"))
        assertTrue(warfare.summaryBadgeText().contains("H2-XStream"))
        assertTrue(warfare.summaryBadgeText().contains("Port-Hop"))
        assertTrue(warfare.summaryBadgeText().contains("Hybrid-Desync"))
    }

    @Test
    fun `speedtestTlsProfile pins TLSv1_3 and TLS_AES_128_GCM_SHA256 and mutates SNI case safely`() {
        val supportedProtocols = arrayOf("TLSv1.1", "TLSv1.2", "TLSv1.3")
        val strictProtos = com.example.vpn.ChromeTlsProfile.selectProtocols(
            supported = supportedProtocols,
            strictTls13Speedtest = true
        )
        assertArrayEquals(arrayOf("TLSv1.3"), strictProtos)

        // Fallback cleanly to TLSv1.2 on older Android devices without TLSv1.3
        val legacyProtos = com.example.vpn.ChromeTlsProfile.selectProtocols(
            supported = arrayOf("TLSv1.1", "TLSv1.2"),
            strictTls13Speedtest = true
        )
        assertArrayEquals(arrayOf("TLSv1.2"), legacyProtos)

        val supportedCiphers = arrayOf(
            "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
            "TLS_CHACHA20_POLY1305_SHA256",
            "TLS_AES_256_GCM_SHA384",
            "TLS_AES_128_GCM_SHA256"
        )
        val strictCiphers = com.example.vpn.ChromeTlsProfile.selectCipherSuites(
            supported = supportedCiphers,
            strictTls13Speedtest = true
        )
        assertEquals(
            "TLS_AES_128_GCM_SHA256 must be pinned as #1 cipher matching Speedtest capture",
            "TLS_AES_128_GCM_SHA256",
            strictCiphers.first()
        )

        // Case-Mutated SNI preserves exact DNS hostname case-insensitively while defeating exact-case matchers
        val workerHost = "palang-edge.myuser.workers.dev"
        val mutated = com.example.vpn.ChromeTlsProfile.mutateSniCase(workerHost, kotlin.random.Random(42))
        assertTrue("Mutated SNI must equal original ignoring case", mutated.equals(workerHost, ignoreCase = true))
        assertFalse("Mutated SNI must differ in letter case from all-lowercase original", workerHost == mutated)
        assertTrue("Mutated SNI must contain uppercase characters", mutated.any { it in 'A'..'Z' })
        assertTrue("Mutated SNI must contain lowercase characters", mutated.any { it in 'a'..'z' })

        // IPv4 / IPv6 literals must remain untouched
        assertEquals("104.16.132.229", com.example.vpn.ChromeTlsProfile.mutateSniCase("104.16.132.229"))
        assertEquals("2606:4700:4700::1111", com.example.vpn.ChromeTlsProfile.mutateSniCase("2606:4700:4700::1111"))

        // resolvedFrontingSni sanitizes URLs and falls back to www.speedtest.net
        assertEquals("www.speedtest.net", com.example.model.WebCamouflageConfig(frontingSni = "").resolvedFrontingSni())
        assertEquals("speed.cloudflare.com", com.example.model.WebCamouflageConfig(frontingSni = "https://speed.cloudflare.com/test").resolvedFrontingSni())
    }

    @Test
    fun `directFronting self-heals on HTTP 403 and caches frontingUnsupported for zero-error reconnect`() {
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
        val secret = "frontingheal2026"
        val acceptedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val serverErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)

        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { srv ->
            val srvThread = Thread {
                try {
                    // Socket #1: Simulate Cloudflare rejecting cross-account fronting with HTTP 403 Forbidden
                    srv.accept().use { s1 ->
                        acceptedCount.incrementAndGet()
                        val inp = java.io.BufferedReader(java.io.InputStreamReader(s1.getInputStream(), Charsets.US_ASCII))
                        while (true) {
                            val line = inp.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        s1.getOutputStream().write(
                            ("HTTP/1.1 403 Forbidden\r\nServer: cloudflare\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                .toByteArray(Charsets.US_ASCII)
                        )
                        s1.getOutputStream().flush()
                    }

                    // Socket #2: Dialer auto-retries cleanly without fronting -> accept WebSocket 101 + AMIR2 ACK!
                    srv.accept().use { s2 ->
                        acceptedCount.incrementAndGet()
                        val rawIn = s2.getInputStream()
                        val rawOut = s2.getOutputStream()
                        var wsKey = ""
                        while (true) {
                            val sb = StringBuilder()
                            while (true) {
                                val b = rawIn.read()
                                if (b == -1 || b == '\n'.code) break
                                if (b != '\r'.code) sb.append(b.toChar())
                            }
                            val line = sb.toString()
                            if (line.isEmpty()) break
                            if (line.startsWith("Sec-WebSocket-Key:", ignoreCase = true)) {
                                wsKey = line.substringAfter(':').trim()
                            }
                        }
                        val acceptVal = java.util.Base64.getEncoder().encodeToString(
                            java.security.MessageDigest.getInstance("SHA-1")
                                .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
                        )
                        rawOut.write(
                            ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $acceptVal\r\n\r\n")
                                .toByteArray(Charsets.US_ASCII)
                        )
                        rawOut.flush()

                        // Read client WS frames, skipping RFC 6455 Ghost-Framing PONG chaff (0xA) until binary AMIR Init (0x2)
                        var initPayload = ByteArray(0)
                        while (true) {
                            val b0 = rawIn.read()
                            val b1 = rawIn.read()
                            val opcode = b0 and 0x0F
                            val masked = (b1 and 0x80) != 0
                            var plen = b1 and 0x7F
                            if (plen == 126) plen = ((rawIn.read() and 0xFF) shl 8) or (rawIn.read() and 0xFF)
                            val mask = ByteArray(4)
                            if (masked) {
                                var mr = 0
                                while (mr < 4) mr += rawIn.read(mask, mr, 4 - mr)
                            }
                            val framePayload = ByteArray(plen)
                            var pr = 0
                            while (pr < plen) pr += rawIn.read(framePayload, pr, plen - pr)
                            if (masked) {
                                for (i in framePayload.indices) framePayload[i] = (framePayload[i].toInt() xor mask[i and 3].toInt()).toByte()
                            }
                            if (opcode == 0x2) {
                                initPayload = framePayload
                                break
                            }
                        }
                        val nonce = initPayload.copyOfRange(0, AmirProtocol.NONCE_SIZE)
                        val key = AmirProtocol.deriveKey(secret, nonce)
                        val ackPlain = AmirProtocol.hmacSha256(key, "OK".toByteArray(Charsets.UTF_8))
                            .copyOfRange(0, AmirProtocol.ACK_TAG_SIZE)
                        val ackWire = AmirProtocol.xorCopy(ackPlain, 0, ackPlain.size, key)
                        val wsAck = ByteArray(2 + ackWire.size)
                        wsAck[0] = 0x82.toByte()
                        wsAck[1] = ackWire.size.toByte()
                        System.arraycopy(ackWire, 0, wsAck, 2, ackWire.size)
                        rawOut.write(wsAck)
                        rawOut.flush()
                        Thread.sleep(150)
                    }
                } catch (t: Throwable) {
                    serverErr.set(t)
                }
            }.apply { isDaemon = true; start() }

            val profile = VpnProfile(
                id = "fronting-heal-test",
                name = "Fronting Heal",
                uuid = secret,
                workerUrl = "ws://127.0.0.1:${srv.localPort}/",
                workerHost = "127.0.0.1",
                cleanIp = "",
                useCleanIp = false,
                protocol = com.example.model.AmirProtocolType.AMIR
            )
            val camo = com.example.model.WebCamouflageConfig(
                enabled = true,
                level = com.example.model.WebCamouflageLevel.BALANCED,
                enableDirectFronting = true,
                frontingSni = "www.speedtest.net",
                sameSocketWebPrelude = false,
                speedtestTlsMimic = true,
                caseMutatedSni = true,
                hedgedRace = false
            )
            val dialer = com.example.vpn.DirectAmirDialer(
                socketProtector = null,
                webCamouflage = camo
            )
            val session = dialer.openTunnel(
                profile = profile,
                targetHost = "example.com",
                targetPort = 443,
                usePool = false,
                countAsActiveTunnel = false
            )
            assertTrue("Session must succeed seamlessly after auto-healing 403 fronting rejection", session.isOpen)
            session.close()
            srvThread.join(3_000)
            assertEquals("Server must have seen 2 sockets (1 fronted 403 + 1 self-healed fallback)", 2, acceptedCount.get())
            assertTrue(
                "Host must be cached as frontingUnsupported after HTTP 403",
                com.example.vpn.AntiDpiFlowGuard.isFrontingUnsupported("127.0.0.1:${srv.localPort}")
            )
            assertEquals(null, serverErr.get())
        }
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
    }

    @Test
    fun `mirrorDecoy throttles per 24 subnet and NOVA bridge emits Speedtest Cloudflare headers`() {
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
        val t0 = 1_000_000L
        assertTrue(
            "First Mirror-Decoy claim on 104.16.132.x must succeed",
            com.example.vpn.AntiDpiFlowGuard.tryClaimMirrorDecoySlot("104.16.132.229", t0)
        )
        assertFalse(
            "Second claim on same /24 within 90s must be throttled",
            com.example.vpn.AntiDpiFlowGuard.tryClaimMirrorDecoySlot("104.16.132.10", t0 + 30_000L)
        )
        assertTrue(
            "Claim on a distinct /24 subnet must succeed immediately",
            com.example.vpn.AntiDpiFlowGuard.tryClaimMirrorDecoySlot("172.67.70.244", t0 + 5_000L)
        )
        assertTrue(
            "Claim on original /24 after 90s cooldown must succeed again",
            com.example.vpn.AntiDpiFlowGuard.tryClaimMirrorDecoySlot("104.16.132.229", t0 + 91_000L)
        )

        val sampleWorker = """
            export default {
                async fetch(request, env, ctx) { return new Response("ok"); }
            };
        """.trimIndent()
        val bridged = com.example.vpn.CloudflareDeployer.injectNovaXStreamBridge(
            com.example.vpn.PatchedWorkerScript(code = sampleWorker, envBindings = emptyMap())
        )
        assertTrue(bridged.code.contains("'cache-control': 'private, no-cache'"))
        assertTrue(bridged.code.contains("'x-frame-options': 'DENY'"))
        assertTrue(bridged.code.contains("'x-content-type-options': 'nosniff'"))
        assertTrue(bridged.code.contains("'strict-transport-security': 'max-age=31536000; includeSubDomains; preload'"))
        assertTrue(bridged.code.contains("p === '/cdn-cgi/health'"))
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
    }

    @Test
    fun `rftpV1 10-byte frame codec roundtrips header flags padding and independent tx-rx SHA-256 stream XOR`() {
        assertEquals("RFTPv1 wire header must be exactly 10 bytes", 10, com.example.vpn.RftpProtocol.HEADER_SIZE)

        val secret = "rftp-unit-secret-key"
        val nonceA = com.example.vpn.RftpProtocol.generateNonce()
        val nonceB = com.example.vpn.RftpProtocol.generateNonce()
        assertEquals(16, nonceA.size)
        assertFalse("Fresh per-stream nonces must differ", nonceA.contentEquals(nonceB))

        val keyA = com.example.vpn.RftpProtocol.deriveStreamKey(nonceA)
        val keyB = com.example.vpn.RftpProtocol.deriveStreamKey(nonceB)
        assertEquals(32, keyA.size)
        assertFalse("SHA-256 keys from distinct nonces must differ", keyA.contentEquals(keyB))

        // OPEN payload roundtrip with HMAC-SHA256 auth tag and proxyIp
        val authTag = com.example.vpn.RftpProtocol.computeOpenAuthTag(secret, nonceA)
        assertEquals(16, authTag.size)
        val openBytes = com.example.vpn.RftpProtocol.encodeOpenPayload(
            nonce = nonceA,
            authTag = authTag,
            targetHost = "api.telegram.org",
            targetPort = 443,
            proxyIp = "104.18.32.7:443"
        )
        val decodedOpen = com.example.vpn.RftpProtocol.decodeOpenPayload(openBytes)
        assertTrue("OPEN payload must decode cleanly", decodedOpen != null)
        assertTrue(nonceA.contentEquals(decodedOpen!!.nonce))
        assertTrue(authTag.contentEquals(decodedOpen.authTag))
        assertEquals("api.telegram.org", decodedOpen.targetHost)
        assertEquals(443, decodedOpen.targetPort)
        assertEquals("104.18.32.7:443", decodedOpen.proxyIp)

        // 10-byte header + FLAG_PADDED roundtrip
        val rawFrame = com.example.vpn.RftpProtocol.encodeFrame(
            type = com.example.vpn.RftpProtocol.TYPE_DATA,
            flags = 0,
            streamId = 1337,
            payload = openBytes,
            padLen = 37
        )
        assertEquals(10 + openBytes.size + 37, rawFrame.size)
        assertEquals(com.example.vpn.RftpProtocol.VERSION, rawFrame[0].toInt() and 0xFF)
        assertEquals(com.example.vpn.RftpProtocol.TYPE_DATA, rawFrame[1].toInt() and 0xFF)
        assertEquals(com.example.vpn.RftpProtocol.FLAG_PADDED, rawFrame[2].toInt() and 0xFF)
        assertEquals(37, rawFrame[9].toInt() and 0xFF)

        val decodedFrame = com.example.vpn.RftpProtocol.decodeFrame(rawFrame)
        assertTrue("Padded RFTPv1 frame must decode", decodedFrame != null)
        assertEquals(1337, decodedFrame!!.streamId)
        assertTrue(decodedFrame.isPadded)
        assertEquals(37, decodedFrame.padLen)
        assertTrue("Decoded payload must strip trailing padding", openBytes.contentEquals(decodedFrame.payload))

        // Independent txOffset and rxOffset across asymmetric chunk sizes
        val clientCipher = com.example.vpn.RftpProtocol.StreamXorCipher(keyA)
        val serverCipher = com.example.vpn.RftpProtocol.StreamXorCipher(keyA)
        val msg1 = "First chunk with 29 bytes!!!!".toByteArray(Charsets.US_ASCII)
        val msg2 = "Second chunk crossing 32-byte keystream wraparound boundary seamlessly!".toByteArray(Charsets.US_ASCII)

        val c1 = clientCipher.xorTxCopy(msg1)
        val c2 = clientCipher.xorTxCopy(msg2)
        assertEquals((msg1.size + msg2.size).toLong(), clientCipher.currentTxOffset)
        assertEquals(0L, clientCipher.currentRxOffset)

        // Server receives combined stream in different chunk split (e.g. 17 bytes then remainder)
        val wireCombined = c1 + c2
        val rxPart1 = wireCombined.copyOfRange(0, 17)
        val rxPart2 = wireCombined.copyOfRange(17, wireCombined.size)
        serverCipher.xorRxInPlace(rxPart1)
        serverCipher.xorRxInPlace(rxPart2)
        assertEquals(String(msg1 + msg2, Charsets.US_ASCII), String(rxPart1 + rxPart2, Charsets.US_ASCII))
        assertEquals(0L, serverCipher.currentTxOffset)
        assertEquals(wireCombined.size.toLong(), serverCipher.currentRxOffset)

        // Server replies while TX offset is independent of RX offset
        val srvReply = "Server independent TX keystream check!".toByteArray(Charsets.US_ASCII)
        val encReply = serverCipher.xorTxCopy(srvReply)
        clientCipher.xorRxInPlace(encReply)
        assertEquals(String(srvReply, Charsets.US_ASCII), String(encReply, Charsets.US_ASCII))
    }

    @Test
    fun `rftpV1 multiplexed carrier runs concurrent streams with per-stream RST isolation and PING-PONG over single WebSocket`() {
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
        val secret = "rftp-mux-e2e-secret-999"
        val serverErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val acceptedSockets = java.util.concurrent.atomic.AtomicInteger(0)
        val seenSubprotocol = java.util.concurrent.atomic.AtomicReference<String>("")
        val openedStreamIds = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val openedProxyIps = java.util.Collections.synchronizedList(mutableListOf<String>())
        val sawRstStreamId = java.util.concurrent.atomic.AtomicInteger(-1)
        val pongRepliesSent = java.util.concurrent.atomic.AtomicInteger(0)

        fun b64NoWrap(data: ByteArray): String {
            val alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            val sb = StringBuilder()
            var i = 0
            while (i < data.size) {
                val b0 = data[i++].toInt() and 0xFF
                val has1 = i < data.size
                val b1 = if (has1) data[i++].toInt() and 0xFF else 0
                val has2 = i < data.size
                val b2 = if (has2) data[i++].toInt() and 0xFF else 0
                sb.append(alpha[b0 ushr 2])
                sb.append(alpha[((b0 and 0x03) shl 4) or (b1 ushr 4)])
                sb.append(if (has1) alpha[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
                sb.append(if (has2) alpha[b2 and 0x3F] else '=')
            }
            return sb.toString()
        }

        fun readHttp(inp: java.io.BufferedInputStream): Pair<String, Map<String, String>> {
            fun readLine(): String {
                val sb = StringBuilder()
                while (true) {
                    val c = inp.read()
                    if (c == -1) break
                    if (c == '\n'.code) {
                        if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                        break
                    }
                    sb.append(c.toChar())
                }
                return sb.toString()
            }
            val line = readLine()
            val hdrs = mutableMapOf<String, String>()
            while (true) {
                val h = readLine()
                if (h.isEmpty()) break
                val idx = h.indexOf(':')
                if (idx > 0) hdrs[h.substring(0, idx).trim().lowercase()] = h.substring(idx + 1).trim()
            }
            return line to hdrs
        }

        fun readWsFrame(inp: java.io.BufferedInputStream): Pair<Int, ByteArray>? {
            val b0 = inp.read()
            if (b0 == -1) return null
            val b1 = inp.read()
            if (b1 == -1) return null
            val op = b0 and 0x0F
            var len = b1 and 0x7F
            if (len == 126) {
                val hi = inp.read()
                val lo = inp.read()
                if (hi == -1 || lo == -1) return null
                len = (hi shl 8) or lo
            }
            val mask = if ((b1 and 0x80) != 0) ByteArray(4) { inp.read().toByte() } else null
            val payload = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = inp.read(payload, off, len - off)
                if (n <= 0) return null
                off += n
            }
            if (mask != null) {
                for (i in 0 until len) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
            }
            return op to payload
        }

        fun writeServerWsBinary(out: java.io.OutputStream, payload: ByteArray) {
            out.write(0x82)
            if (payload.size < 126) {
                out.write(payload.size)
            } else {
                out.write(126)
                out.write((payload.size ushr 8) and 0xFF)
                out.write(payload.size and 0xFF)
            }
            out.write(payload)
            out.flush()
        }

        java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { srv ->
            val serverThread = Thread {
                try {
                    srv.accept().use { sock ->
                        acceptedSockets.incrementAndGet()
                        sock.soTimeout = 5_000
                        val inp = java.io.BufferedInputStream(sock.getInputStream())
                        val out = sock.getOutputStream()

                        val (_, hdrs) = readHttp(inp)
                        val wsKey = hdrs["sec-websocket-key"] ?: error("Missing WS key")
                        val subproto = hdrs["sec-websocket-protocol"] ?: ""
                        seenSubprotocol.set(subproto)
                        val accept = b64NoWrap(
                            java.security.MessageDigest.getInstance("SHA-1")
                                .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
                        )
                        out.write(
                            ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                                "Sec-WebSocket-Accept: $accept\r\nSec-WebSocket-Protocol: $subproto\r\n\r\n")
                                .toByteArray(Charsets.US_ASCII)
                        )
                        out.flush()

                        val streamCiphers = HashMap<Int, com.example.vpn.RftpProtocol.StreamXorCipher>()
                        while (true) {
                            val (op, rawWs) = readWsFrame(inp) ?: break
                            if (op == 0x8) break
                            if (op != 0x2) continue
                            val frame = com.example.vpn.RftpProtocol.decodeFrame(rawWs) ?: continue
                            when (frame.type) {
                                com.example.vpn.RftpProtocol.TYPE_PING -> {
                                    pongRepliesSent.incrementAndGet()
                                    val pong = com.example.vpn.RftpProtocol.encodeFrame(
                                        type = com.example.vpn.RftpProtocol.TYPE_PONG,
                                        flags = 0,
                                        streamId = 0,
                                        payload = frame.payload,
                                        padLen = 12
                                    )
                                    writeServerWsBinary(out, pong)
                                }
                                com.example.vpn.RftpProtocol.TYPE_OPEN -> {
                                    val open = com.example.vpn.RftpProtocol.decodeOpenPayload(frame.payload)
                                        ?: error("Invalid OPEN payload")
                                    val expectedTag = com.example.vpn.RftpProtocol.computeOpenAuthTag(secret, open.nonce)
                                    assertTrue("OPEN HMAC auth tag must match secret", expectedTag.contentEquals(open.authTag))
                                    openedStreamIds.add(frame.streamId)
                                    openedProxyIps.add(open.proxyIp)
                                    val key = com.example.vpn.RftpProtocol.deriveStreamKey(open.nonce)
                                    streamCiphers[frame.streamId] = com.example.vpn.RftpProtocol.StreamXorCipher(key)
                                    val ack = com.example.vpn.RftpProtocol.encodeFrame(
                                        type = com.example.vpn.RftpProtocol.TYPE_ACK,
                                        flags = 0,
                                        streamId = frame.streamId,
                                        payload = byteArrayOf(com.example.vpn.RftpProtocol.ACK_OK.toByte()),
                                        padLen = 8
                                    )
                                    writeServerWsBinary(out, ack)
                                }
                                com.example.vpn.RftpProtocol.TYPE_DATA -> {
                                    val cipher = streamCiphers[frame.streamId] ?: continue
                                    val plain = frame.payload.copyOf()
                                    cipher.xorRxInPlace(plain)
                                    val text = String(plain, Charsets.US_ASCII)
                                    if (text == "TRIGGER_RST") {
                                        sawRstStreamId.set(frame.streamId)
                                        streamCiphers.remove(frame.streamId)
                                        val rst = com.example.vpn.RftpProtocol.encodeFrame(
                                            type = com.example.vpn.RftpProtocol.TYPE_RST,
                                            flags = 0,
                                            streamId = frame.streamId
                                        )
                                        writeServerWsBinary(out, rst)
                                    } else {
                                        val echoPlain = ("RFTP-ECHO:" + text).toByteArray(Charsets.US_ASCII)
                                        val echoEnc = cipher.xorTxCopy(echoPlain)
                                        val resp = com.example.vpn.RftpProtocol.encodeFrame(
                                            type = com.example.vpn.RftpProtocol.TYPE_DATA,
                                            flags = 0,
                                            streamId = frame.streamId,
                                            payload = echoEnc,
                                            padLen = 11
                                        )
                                        writeServerWsBinary(out, resp)
                                    }
                                }
                                com.example.vpn.RftpProtocol.TYPE_FIN,
                                com.example.vpn.RftpProtocol.TYPE_RST -> {
                                    streamCiphers.remove(frame.streamId)
                                }
                            }
                        }
                    }
                } catch (t: Throwable) {
                    serverErr.set(t)
                }
            }.apply { isDaemon = true; start() }

            val profile = VpnProfile(
                name = "RFTPv1 Loopback",
                uuid = secret,
                workerHost = "127.0.0.1",
                workerUrl = "ws://127.0.0.1:${srv.localPort}/rftp",
                cleanIp = "",
                useCleanIp = false,
                proxyIp = "104.21.55.9:443",
                protocol = com.example.model.AmirProtocolType.RFTP_V1
            )
            val dialer = com.example.vpn.DirectAmirDialer(
                socketProtector = null,
                webCamouflage = com.example.model.WebCamouflageConfig(enabled = false)
            )
            try {
                dialer.startPool(profile, poolSize = 1)
                // Open 2 concurrent streams on the SAME single multiplexed WebSocket carrier
                val s1 = dialer.openTunnel(profile, "first.example", 443, countAsActiveTunnel = false, usePool = true)
                val s2 = dialer.openTunnel(profile, "second.example", 443, countAsActiveTunnel = false, usePool = true)

                // Verify stream 1 and stream 2 both work simultaneously
                val p1 = "STREAM-ONE-HELLO".toByteArray(Charsets.US_ASCII)
                val p2 = "STREAM-TWO-WORLD".toByteArray(Charsets.US_ASCII)
                assertTrue(s1.sendPlaintext(p1, 0, p1.size))
                assertTrue(s2.sendPlaintext(p2, 0, p2.size))
                assertEquals("RFTP-ECHO:STREAM-ONE-HELLO", s1.readPlaintext()?.toString(Charsets.US_ASCII))
                assertEquals("RFTP-ECHO:STREAM-TWO-WORLD", s2.readPlaintext()?.toString(Charsets.US_ASCII))

                // Trigger server-side RST on stream 1 and verify stream 2 survives completely unharmed!
                val rstCmd = "TRIGGER_RST".toByteArray(Charsets.US_ASCII)
                assertTrue(s1.sendPlaintext(rstCmd, 0, rstCmd.size))
                assertEquals("RST stream 1 must return EOF", null, s1.readPlaintext())

                val p2After = "SURVIVED-RST-ISOLATION".toByteArray(Charsets.US_ASCII)
                assertTrue("Stream 2 must remain writable after stream 1 RST", s2.sendPlaintext(p2After, 0, p2After.size))
                assertEquals("RFTP-ECHO:SURVIVED-RST-ISOLATION", s2.readPlaintext()?.toString(Charsets.US_ASCII))

                // Verify carrier-level PING -> PONG roundtrip
                val rtt = s2.pingRftpCarrier(3_000L)
                assertTrue("PING/PONG RTT must be non-negative, got $rtt", rtt != null && rtt >= 0L)

                s1.close()
                s2.close()
            } finally {
                dialer.stopPool()
            }

            serverThread.join(5_000)
            assertEquals("RFTPv1 mock server error", null, serverErr.get())
            assertEquals("Both concurrent streams MUST multiplex over 1 single WebSocket", 1, acceptedSockets.get())
            assertEquals(com.example.vpn.RftpProtocol.RFTP_SUBPROTOCOL, seenSubprotocol.get())
            assertEquals(2, openedStreamIds.size)
            assertTrue("Concurrent streams must have distinct streamIds", openedStreamIds[0] != openedStreamIds[1])
            assertEquals(listOf("104.21.55.9:443", "104.21.55.9:443"), openedProxyIps)
            assertEquals(openedStreamIds[0], sawRstStreamId.get())
            assertTrue("Expected at least 1 carrier PONG", pongRepliesSent.get() >= 1)
        }
        com.example.vpn.AntiDpiFlowGuard.resetForTest()
    }

    @Test
    fun `rftpV1 config codec and bundled Cloudflare Worker script generation`() {
        val original = VpnProfile(
            name = "RFTP Edge",
            uuid = "rftp-secret-token-777",
            workerHost = "edge-mux.example.workers.dev",
            workerUrl = "wss://edge-mux.example.workers.dev/",
            cleanIp = "104.16.132.229",
            useCleanIp = true,
            proxyIp = "172.67.70.244:443",
            protocol = com.example.model.AmirProtocolType.RFTP_V1
        )
        val uri = com.example.model.AmirConfigCodec.encode(original)
        assertTrue("RFTPv1 URI must use rftp:// scheme, got $uri", uri.startsWith("rftp://"))
        val decoded = com.example.model.AmirConfigCodec.decode(uri).getOrThrow()
        assertEquals(com.example.model.AmirProtocolType.RFTP_V1, decoded.protocol)
        assertEquals("rftp-secret-token-777", decoded.uuid)
        assertEquals("edge-mux.example.workers.dev", decoded.workerHost)
        assertEquals("104.16.132.229", decoded.cleanIp)
        assertEquals("172.67.70.244:443", decoded.proxyIp)

        val workerScript = com.example.vpn.CloudflareDeployer.buildRftpV1WorkerScript(
            secret = "rftp-secret-token-777",
            defaultProxyIp = "172.67.70.244:443"
        )
        assertTrue(workerScript.code.contains("import { connect } from 'cloudflare:sockets'"))
        assertTrue(workerScript.code.contains("const HDR_LEN = 10"))
        assertTrue(workerScript.code.contains("const FLAG_PADDED = 1"))
        assertTrue(workerScript.code.contains("crypto.subtle.digest('SHA-256'"))
        assertTrue(workerScript.code.contains("rxOff"))
        assertTrue(workerScript.code.contains("txOff"))
        assertTrue(workerScript.code.contains("PROXY_IP"))
        assertTrue(workerScript.code.contains("'x-frame-options': 'DENY'"))
        assertEquals("rftp-secret-token-777", workerScript.envBindings["SECRET"])
        assertEquals("172.67.70.244:443", workerScript.envBindings["PROXY_IP"])
    }
}
