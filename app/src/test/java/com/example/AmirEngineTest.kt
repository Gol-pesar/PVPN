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
    fun `leopard stage resolves moods and scales running speed inversely with ping`() {
        val connected = com.example.model.VpnState.Connected(
            profileName = "Test",
            mode = com.example.model.TunnelMode.VPN_AND_SOCKS5,
            socksEndpoint = "127.0.0.1:10808",
            routeLabel = "Clean IP"
        )
        val connecting = com.example.model.VpnState.Connecting(
            profileName = "Test",
            mode = com.example.model.TunnelMode.VPN_AND_SOCKS5
        )

        assertEquals(30, com.example.ui.components.LEOPARD_RUNNING_FRAMES)
        assertEquals(3, com.example.ui.components.LeopardMood.entries.size)

        // Offline ALWAYS puts the leopard to sleep — even if VPN state was still Connected/Connecting
        assertEquals(
            com.example.ui.components.LeopardMood.SLEEPING,
            com.example.ui.components.resolveLeopardMood(false, com.example.model.VpnState.Disconnected)
        )
        assertEquals(
            com.example.ui.components.LeopardMood.SLEEPING,
            com.example.ui.components.resolveLeopardMood(false, connecting)
        )
        assertEquals(
            com.example.ui.components.LeopardMood.SLEEPING,
            com.example.ui.components.resolveLeopardMood(false, connected)
        )
        // Online + not connected (including Connecting -> no crouch/leap before connect) -> SITTING
        assertEquals(
            com.example.ui.components.LeopardMood.SITTING,
            com.example.ui.components.resolveLeopardMood(true, com.example.model.VpnState.Disconnected)
        )
        assertEquals(
            com.example.ui.components.LeopardMood.SITTING,
            com.example.ui.components.resolveLeopardMood(true, connecting)
        )
        // Online + Connected -> RUNNING
        assertEquals(
            com.example.ui.components.LeopardMood.RUNNING,
            com.example.ui.components.resolveLeopardMood(true, connected)
        )

        val fast = com.example.ui.components.leopardCyclesPerSecondForPing(80L)
        val medium = com.example.ui.components.leopardCyclesPerSecondForPing(300L)
        val slow = com.example.ui.components.leopardCyclesPerSecondForPing(800L)
        val verySlow = com.example.ui.components.leopardCyclesPerSecondForPing(1400L)
        assertTrue("Expected fast ($fast) > medium ($medium)", fast > medium)
        assertTrue("Expected medium ($medium) > slow ($slow)", medium > slow)
        assertTrue("Expected slow ($slow) > verySlow ($verySlow)", slow > verySlow)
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
    fun `leopard motion state transitions smoothly through sitting without abrupt jumps`() {
        var state = com.example.ui.components.LeopardMotionState(
            fromMood = com.example.ui.components.LeopardMood.SLEEPING,
            toMood = com.example.ui.components.LeopardMood.SLEEPING,
            transitionProgress = 1f
        )

        // Jumping directly from SLEEPING -> RUNNING must chain through SITTING first
        state = com.example.ui.components.stepLeopardMotion(
            state = state,
            desiredMood = com.example.ui.components.LeopardMood.RUNNING,
            targetRunRate = 2.0f,
            dtSec = 0.016f
        )
        assertEquals(com.example.ui.components.LeopardMood.SLEEPING, state.fromMood)
        assertEquals(com.example.ui.components.LeopardMood.SITTING, state.toMood)
        assertTrue(state.isTransitioning)
        assertTrue("sleepWeight should still be dominant at start", state.sleepWeight > 0.9f)
        assertEquals(0f, state.runWeight, 0.0001f)

        // Advance ~1.52s (95 frames @ 16ms): finishes slow SLEEPING -> SITTING (1.35s) and chains cleanly into SITTING -> RUNNING
        repeat(95) {
            state = com.example.ui.components.stepLeopardMotion(
                state = state,
                desiredMood = com.example.ui.components.LeopardMood.RUNNING,
                targetRunRate = 2.0f,
                dtSec = 0.016f
            )
        }
        assertEquals(com.example.ui.components.LeopardMood.SITTING, state.fromMood)
        assertEquals(com.example.ui.components.LeopardMood.RUNNING, state.toMood)
        assertTrue(state.isTransitioning)

        // Reversing mid-transition smoothly flips progress instead of popping
        val prevRunWeight = state.runWeight
        state = com.example.ui.components.stepLeopardMotion(
            state = state,
            desiredMood = com.example.ui.components.LeopardMood.SITTING,
            targetRunRate = 2.0f,
            dtSec = 0.001f
        )
        assertEquals(com.example.ui.components.LeopardMood.RUNNING, state.fromMood)
        assertEquals(com.example.ui.components.LeopardMood.SITTING, state.toMood)
        assertEquals(prevRunWeight, state.runWeight, 0.05f)

        // Advance to settle smoothly into SITTING
        repeat(90) {
            state = com.example.ui.components.stepLeopardMotion(
                state = state,
                desiredMood = com.example.ui.components.LeopardMood.SITTING,
                targetRunRate = 2.0f,
                dtSec = 0.016f
            )
        }
        assertFalse(state.isTransitioning)
        assertEquals(com.example.ui.components.LeopardMood.SITTING, state.toMood)
        assertEquals(1f, state.sitWeight, 0.0001f)

        // Transition slowly from SITTING -> SLEEPING (~1.45s)
        state = com.example.ui.components.stepLeopardMotion(
            state = state,
            desiredMood = com.example.ui.components.LeopardMood.SLEEPING,
            targetRunRate = 2.0f,
            dtSec = 0.016f
        )
        assertEquals(com.example.ui.components.LeopardMood.SITTING, state.fromMood)
        assertEquals(com.example.ui.components.LeopardMood.SLEEPING, state.toMood)
        assertTrue(state.isTransitioning)
        repeat(100) {
            state = com.example.ui.components.stepLeopardMotion(
                state = state,
                desiredMood = com.example.ui.components.LeopardMood.SLEEPING,
                targetRunRate = 2.0f,
                dtSec = 0.016f
            )
        }
        assertFalse(state.isTransitioning)
        assertEquals(com.example.ui.components.LeopardMood.SLEEPING, state.toMood)
        assertEquals(1f, state.sleepWeight, 0.0001f)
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
    fun `moonPhaseCalculator accurately computes known astronomical new, quarter, and full moons`() {
        // Real NASA/USNO UTC instants from January-February 2024 lunation:
        // New Moon: 2024-01-11 11:57 UTC -> 1704974220000L
        val newMoon = com.example.util.MoonPhaseCalculator.calculate(1_704_974_220_000L)
        assertTrue("Expected New Moon illumination < 0.03, got ${newMoon.illumination}", newMoon.illumination < 0.03f)

        // First Quarter: 2024-01-18 03:52 UTC -> 1705549920000L
        val firstQuarter = com.example.util.MoonPhaseCalculator.calculate(1_705_549_920_000L)
        assertTrue("Expected First Quarter waxing", firstQuarter.isWaxing)
        assertEquals(0.5f, firstQuarter.illumination, 0.05f)

        // Full Moon: 2024-01-25 17:54 UTC -> 1706205240000L
        val fullMoon = com.example.util.MoonPhaseCalculator.calculate(1_706_205_240_000L)
        assertTrue("Expected Full Moon illumination > 0.97, got ${fullMoon.illumination}", fullMoon.illumination > 0.97f)

        // Last Quarter: 2024-02-02 23:18 UTC -> 1706915880000L
        val lastQuarter = com.example.util.MoonPhaseCalculator.calculate(1_706_915_880_000L)
        assertFalse("Expected Last Quarter waning", lastQuarter.isWaxing)
        assertEquals(0.5f, lastQuarter.illumination, 0.05f)
    }

    @Test
    fun `leopard running to sitting finishes airborne stride onto grounded paws before sitting`() {
        // Start mid-air at full horizontal extension (pose 1 -> phase 0.15)
        var state = com.example.ui.components.LeopardMotionState(
            fromMood = com.example.ui.components.LeopardMood.RUNNING,
            toMood = com.example.ui.components.LeopardMood.RUNNING,
            transitionProgress = 1f,
            gallopPhase01 = 0.15f,
            smoothRunRate = 2.0f
        )

        // First frame requesting SITTING enters stride-aware braking instead of abruptly fading mid-air
        state = com.example.ui.components.stepLeopardMotion(
            state = state,
            desiredMood = com.example.ui.components.LeopardMood.SITTING,
            targetRunRate = 2.0f,
            dtSec = 0.016f
        )
        assertTrue("Should be braking toward grounded paws", state.brakingToGroundSec > 0f)
        assertTrue(state.isTransitioning)

        // Advance smoothly (~1.8s total including braking + 1.25s slow settle) until settled into SITTING
        repeat(115) {
            state = com.example.ui.components.stepLeopardMotion(
                state = state,
                desiredMood = com.example.ui.components.LeopardMood.SITTING,
                targetRunRate = 2.0f,
                dtSec = 0.016f
            )
        }
        assertFalse(state.isTransitioning)
        assertEquals(0f, state.brakingToGroundSec, 0.0001f)
        assertEquals(com.example.ui.components.LeopardMood.SITTING, state.toMood)
        assertEquals(1f, state.sitWeight, 0.0001f)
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
    fun `leopardSkeletonRenderer produces continuous finite poses with zero jumps across all four transitions`() {
        val rig = com.example.ui.components.LeopardVectorRig()
        var motion = com.example.ui.components.LeopardMotionState(
            fromMood = com.example.ui.components.LeopardMood.SLEEPING,
            toMood = com.example.ui.components.LeopardMood.SLEEPING,
            transitionProgress = 1f
        )

        fun assertPoseValidAndSmooth(
            prev: com.example.ui.components.MutableLeopardPose?,
            cur: com.example.ui.components.MutableLeopardPose,
            maxStepDeltaU: Float,
            label: String
        ) {
            val coords = floatArrayOf(
                cur.hipX, cur.hipY, cur.waistX, cur.waistY, cur.chestX, cur.chestY,
                cur.neckX, cur.neckY, cur.headX, cur.headY, cur.headAngleDeg,
                cur.tail0X, cur.tail0Y, cur.tail1X, cur.tail1Y, cur.tail2X, cur.tail2Y, cur.tail3X, cur.tail3Y,
                cur.nearHindPawX, cur.nearHindPawY, cur.farHindPawX, cur.farHindPawY,
                cur.nearForePawX, cur.nearForePawY, cur.farForePawX, cur.farForePawY
            )
            for (v in coords) {
                assertTrue("$label produced non-finite coordinate: $v", v.isFinite())
            }
            assertTrue("$label eyeOpen01 out of [0,1]: ${cur.eyeOpen01}", cur.eyeOpen01 in 0f..1f)
            // Paws must never clip below ground (y = 0, negative is up)
            assertTrue("$label nearHindPaw clipped ground: ${cur.nearHindPawY}", cur.nearHindPawY <= -1.3f)
            assertTrue("$label farHindPaw clipped ground: ${cur.farHindPawY}", cur.farHindPawY <= -1.3f)
            assertTrue("$label nearForePaw clipped ground: ${cur.nearForePawY}", cur.nearForePawY <= -1.3f)
            assertTrue("$label farForePaw clipped ground: ${cur.farForePawY}", cur.farForePawY <= -1.3f)

            if (prev != null) {
                val headDelta = kotlin.math.hypot(cur.headX - prev.headX, cur.headY - prev.headY)
                val hipDelta = kotlin.math.hypot(cur.hipX - prev.hipX, cur.hipY - prev.hipY)
                assertTrue(
                    "$label head jumped too far in 16ms frame: $headDelta > $maxStepDeltaU",
                    headDelta <= maxStepDeltaU
                )
                assertTrue(
                    "$label hip jumped too far in 16ms frame: $hipDelta > $maxStepDeltaU",
                    hipDelta <= maxStepDeltaU
                )
            }
        }

        val prevSnapshot = com.example.ui.components.MutableLeopardPose()
        var hasPrev = false

        fun runPhase(desired: com.example.ui.components.LeopardMood, frames: Int, maxDelta: Float, label: String) {
            repeat(frames) {
                motion = com.example.ui.components.stepLeopardMotion(
                    state = motion,
                    desiredMood = desired,
                    targetRunRate = 1.85f,
                    dtSec = 0.016f
                )
                val pose = com.example.ui.components.LeopardSkeletonRenderer.evaluatePose(motion, rig)
                assertPoseValidAndSmooth(if (hasPrev) prevSnapshot else null, pose, maxDelta, label)
                prevSnapshot.copyFrom(pose)
                hasPrev = true
            }
        }

        // 1. Sleeping -> Sitting (slow 1.35s wake-up)
        val initialSleep = com.example.ui.components.LeopardSkeletonRenderer.evaluatePose(motion, rig)
        assertEquals(0f, initialSleep.eyeOpen01, 0.001f)
        runPhase(com.example.ui.components.LeopardMood.SITTING, 100, 1.8f, "SLEEP->SIT")
        assertEquals(com.example.ui.components.LeopardMood.SITTING, motion.toMood)
        assertFalse(motion.isTransitioning)
        assertTrue("Seated head should be much higher than sleeping head", prevSnapshot.headY < -35f)

        // 2. Sitting -> Running (slow 1.18s crouch & spring launch + 1s steady gallop)
        runPhase(com.example.ui.components.LeopardMood.RUNNING, 140, 3.2f, "SIT->RUN")
        assertEquals(com.example.ui.components.LeopardMood.RUNNING, motion.toMood)
        assertFalse(motion.isTransitioning)

        // 3. Running -> Sitting (stride-aware braking + slow 1.25s settle)
        runPhase(com.example.ui.components.LeopardMood.SITTING, 120, 3.2f, "RUN->SIT")
        assertEquals(com.example.ui.components.LeopardMood.SITTING, motion.toMood)
        assertFalse(motion.isTransitioning)

        // 4. Sitting -> Sleeping (slow 1.45s curl down)
        runPhase(com.example.ui.components.LeopardMood.SLEEPING, 105, 1.8f, "SIT->SLEEP")
        assertEquals(com.example.ui.components.LeopardMood.SLEEPING, motion.toMood)
        assertFalse(motion.isTransitioning)
        assertEquals(0f, prevSnapshot.eyeOpen01, 0.001f)
    }

    @Test
    fun `leopard locomotion reproduces authentic feline rotary gallop overlap flight and diagonal trot`() {
        val rig = com.example.ui.components.LeopardVectorRig()

        // A. Fast Rotary Gallop (low latency / fast sprint)
        var maxHindAheadOfFore = Float.NEGATIVE_INFINITY
        var hadExtendedFlight = false
        var hadGatheredFlight = false
        var minSpineSpan = Float.POSITIVE_INFINITY
        var maxSpineSpan = Float.NEGATIVE_INFINITY
        var extensionArch = 0f
        var flexionArch = 0f

        var maxLegDist = 0f
        var minLegDist = Float.POSITIVE_INFINITY

        for (i in 0 until 100) {
            val phase = i / 100f
            val m = com.example.ui.components.LeopardMotionState(
                fromMood = com.example.ui.components.LeopardMood.RUNNING,
                toMood = com.example.ui.components.LeopardMood.RUNNING,
                transitionProgress = 1f,
                gallopPhase01 = phase,
                smoothRunRate = 2.55f
            )
            val p = com.example.ui.components.LeopardSkeletonRenderer.evaluatePose(m, rig)

            val hindAhead = minOf(p.nearHindPawX, p.farHindPawX) - maxOf(p.nearForePawX, p.farForePawX)
            if (hindAhead > maxHindAheadOfFore) maxHindAheadOfFore = hindAhead

            val allFourAirborne = p.nearHindPawY < -3.0f && p.farHindPawY < -3.0f &&
                p.nearForePawY < -3.0f && p.farForePawY < -3.0f
            if (allFourAirborne && (phase < 0.12f || phase > 0.90f)) hadExtendedFlight = true
            if (allFourAirborne && phase in 0.42f..0.60f) hadGatheredFlight = true

            val spineSpan = p.chestX - p.hipX
            if (spineSpan < minSpineSpan) minSpineSpan = spineSpan
            if (spineSpan > maxSpineSpan) maxSpineSpan = spineSpan

            val midY = (p.hipY + p.chestY) * 0.5f
            val arch = midY - p.waistY
            if (i == 0) extensionArch = arch
            if (i == 50) flexionArch = arch

            val legDists = floatArrayOf(
                kotlin.math.hypot(p.nearHindPawX - p.hipX, p.nearHindPawY - p.hipY),
                kotlin.math.hypot(p.farHindPawX - p.hipX, p.farHindPawY - p.hipY),
                kotlin.math.hypot(p.nearForePawX - p.nearForeShoulderX, p.nearForePawY - p.nearForeShoulderY),
                kotlin.math.hypot(p.farForePawX - p.farForeShoulderX, p.farForePawY - p.farForeShoulderY)
            )
            for (d in legDists) {
                if (d > maxLegDist) maxLegDist = d
                if (d < minLegDist) minLegDist = d
            }
        }

        val spineSpanDelta = maxSpineSpan - minSpineSpan
        assertTrue(
            "In fast rotary gallop, hind paws must sweep forward ahead of forepaws during flexion (got $maxHindAheadOfFore)",
            maxHindAheadOfFore > 4.0f
        )
        assertTrue("Fast rotary gallop must have an extended airborne flight phase", hadExtendedFlight)
        assertTrue("Fast rotary gallop must have a gathered airborne suspension phase", hadGatheredFlight)
        assertTrue(
            "Constant-arc-length spine must NOT accordion (expected chord delta in 1.2..6.5u, got $spineSpanDelta)",
            spineSpanDelta in 1.2f..6.5f
        )
        assertTrue(
            "Spine must arch upward during flexion ($flexionArch) compared to flat extension ($extensionArch)",
            flexionArch > extensionArch + 3.0f
        )
        assertTrue(
            "Limbs must keep realistic anatomical reach with zero spaghetti overshoot (min=$minLegDist, max=$maxLegDist)",
            minLegDist >= 12.0f && maxLegDist <= 28.5f
        )

        // B. Slow Diagonal Trot (high latency / slow cruise)
        var maxTrotHindAhead = Float.NEGATIVE_INFINITY
        for (i in 0 until 100) {
            val phase = i / 100f
            val m = com.example.ui.components.LeopardMotionState(
                fromMood = com.example.ui.components.LeopardMood.RUNNING,
                toMood = com.example.ui.components.LeopardMood.RUNNING,
                transitionProgress = 1f,
                gallopPhase01 = phase,
                smoothRunRate = 0.95f
            )
            val p = com.example.ui.components.LeopardSkeletonRenderer.evaluatePose(m, rig)
            val hindAhead = maxOf(p.nearHindPawX, p.farHindPawX) - minOf(p.nearForePawX, p.farForePawX)
            if (hindAhead > maxTrotHindAhead) maxTrotHindAhead = hindAhead
        }
        assertTrue(
            "In slow diagonal trot, hind paws must not cross ahead of forepaws (got $maxTrotHindAhead)",
            maxTrotHindAhead < 0f
        )
    }
}




