package com.example

import com.example.model.AmirConfigCodec
import com.example.model.VpnProfile
import com.example.util.UpdateChecker
import com.example.vpn.PacketCodec
import com.example.vpn.WorkerProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerProtocolTest {

    @Test
    fun deriveKey_matchesRustXorLogic() {
        val uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd"
        val nonce = ByteArray(16) { it.toByte() }
        val key = WorkerProtocol.deriveKey(uuid, nonce)

        val uuidBytes = uuid.toByteArray(Charsets.UTF_8)
        assertEquals(16, key.size)
        for (i in 0 until 16) {
            val expected = (uuidBytes[i % uuidBytes.size].toInt() xor nonce[i].toInt()).toByte()
            assertEquals(expected, key[i])
        }
    }

    @Test
    fun buildInitPacket_ipv4_domain_and_ackVerification() {
        val uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd"
        val nonce = ByteArray(16) { (0xA0 + it).toByte() }

        // Test IPv4 framing
        val ipv4Frame = WorkerProtocol.buildInitPacket(uuid, "1.1.1.1", 443, nonce)
        // nonce(16) + [1, portHi, portLo, 1, 1,1,1,1](8) + tag(8) = 32 bytes
        assertEquals(32, ipv4Frame.payload.size)
        val encIpv4 = ipv4Frame.payload.copyOfRange(16, 24)
        val decIpv4 = WorkerProtocol.xorBytes(encIpv4, encIpv4.size, ipv4Frame.key)
        assertArrayEquals(byteArrayOf(1, 0x01, 0xBB.toByte(), 1, 1, 1, 1, 1), decIpv4)
        val expectedTag = WorkerProtocol.hmacSha256(ipv4Frame.key, encIpv4).copyOfRange(0, 8)
        assertArrayEquals(expectedTag, ipv4Frame.payload.copyOfRange(24, 32))

        // Test Domain framing
        val domainFrame = WorkerProtocol.buildInitPacket(uuid, "example.com", 80, nonce)
        val encDomain = domainFrame.payload.copyOfRange(16, domainFrame.payload.size - 8)
        val decDomain = WorkerProtocol.xorBytes(encDomain, encDomain.size, domainFrame.key)
        assertEquals(1.toByte(), decDomain[0])
        assertEquals(0.toByte(), decDomain[1])
        assertEquals(80.toByte(), decDomain[2])
        assertEquals(2.toByte(), decDomain[3])
        assertEquals(11.toByte(), decDomain[4])
        assertEquals("example.com", String(decDomain, 5, 11, Charsets.UTF_8))

        // Test ACK verification
        val expectedMac = WorkerProtocol.hmacSha256(ipv4Frame.key, "OK".toByteArray(Charsets.UTF_8))
            .copyOfRange(0, 16)
        val validAck = WorkerProtocol.xorBytes(expectedMac, 16, ipv4Frame.key)
        assertTrue(WorkerProtocol.verifyAck(validAck, ipv4Frame.key))

        val badAck = validAck.copyOf().apply { this[0] = (this[0].toInt() xor 0xFF).toByte() }
        assertFalse(WorkerProtocol.verifyAck(badAck, ipv4Frame.key))
    }

    @Test
    fun packetCodec_roundTripsTcpAndUdpPackets() {
        val srcIp = (10 shl 24) or (8 shl 16) or 2
        val dstIp = (1 shl 24) or (1 shl 16) or (1 shl 8) or 1
        val payload = "hello tunnel".toByteArray(Charsets.UTF_8)

        val tcpRaw = PacketCodec.buildTcpPacket(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = 51234,
            dstPort = 443,
            seqNum = 1000L,
            ackNum = 2000L,
            flags = PacketCodec.TCP_PSH or PacketCodec.TCP_ACK,
            payload = payload
        )
        val ipHeader = PacketCodec.parseIpv4Header(tcpRaw, tcpRaw.size)
        assertNotNull(ipHeader)
        assertEquals(PacketCodec.PROTO_TCP, ipHeader!!.protocol)
        val parsedTcp = PacketCodec.parseTcp(tcpRaw, ipHeader)
        assertNotNull(parsedTcp)
        assertEquals(51234, parsedTcp!!.srcPort)
        assertEquals(443, parsedTcp.dstPort)
        assertEquals(1000L, parsedTcp.seqNum)
        assertEquals(2000L, parsedTcp.ackNum)
        assertEquals(payload.size, parsedTcp.payloadLength)
        assertArrayEquals(
            payload,
            tcpRaw.copyOfRange(parsedTcp.payloadOffset, parsedTcp.payloadOffset + parsedTcp.payloadLength)
        )

        val udpRaw = PacketCodec.buildUdpPacket(
            srcIp = dstIp,
            dstIp = srcIp,
            srcPort = 53,
            dstPort = 54321,
            payload = payload
        )
        val udpIp = PacketCodec.parseIpv4Header(udpRaw, udpRaw.size)!!
        val parsedUdp = PacketCodec.parseUdp(udpRaw, udpIp)!!
        assertEquals(53, parsedUdp.srcPort)
        assertEquals(54321, parsedUdp.dstPort)
        assertEquals(payload.size, parsedUdp.payloadLength)

        // Verify ICMP Port Unreachable packet for QUIC UDP:443 fallback
        val icmpRaw = PacketCodec.buildIcmpPortUnreachable(udpRaw, udpIp)
        val icmpIp = PacketCodec.parseIpv4Header(icmpRaw, icmpRaw.size)!!
        assertEquals(PacketCodec.PROTO_ICMP, icmpIp.protocol)
        assertEquals(3, icmpRaw[20].toInt() and 0xFF) // Type 3: Destination Unreachable
        assertEquals(3, icmpRaw[21].toInt() and 0xFF) // Code 3: Port Unreachable

        // Verify RFC 7323 TCP Window Scale option in SYN-ACK
        val synAckRaw = PacketCodec.buildTcpPacket(
            srcIp = dstIp,
            dstIp = srcIp,
            srcPort = 443,
            dstPort = 51234,
            seqNum = 5000L,
            ackNum = 1001L,
            flags = PacketCodec.TCP_SYN or PacketCodec.TCP_ACK,
            mssOption = 4000,
            windowScaleOption = 4
        )
        val synAckIp = PacketCodec.parseIpv4Header(synAckRaw, synAckRaw.size)!!
        val parsedSynAck = PacketCodec.parseTcp(synAckRaw, synAckIp)!!
        assertEquals(4, parsedSynAck.windowScaleOption)
    }

    @Test
    fun amirConfigCodec_roundTripsExactFormat() {
        val profile = VpnProfile(
            id = "amir-1",
            name = "PalaNG Fast",
            uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd",
            workerHost = "twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev",
            workerUrl = "wss://twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev/",
            cleanIp = "172.67.70.244",
            useCleanIp = true
        )

        val encoded = AmirConfigCodec.encode(profile)
        assertEquals(
            "amir://63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd?wss://twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev/&172.67.70.244#PalaNG%20Fast",
            encoded
        )

        val decoded = AmirConfigCodec.decode(encoded).getOrThrow()
        assertEquals(profile.uuid, decoded.uuid)
        assertEquals(profile.workerHost, decoded.workerHost)
        assertEquals(profile.workerUrl, decoded.workerUrl)
        assertEquals(profile.cleanIp, decoded.cleanIp)
        assertTrue(decoded.useCleanIp)
        assertEquals("PalaNG Fast", decoded.name)

        // Multi-line clipboard import
        val batchText = """
            $encoded
            amir://11111111-2222-3333-4444-555555555555?myworker.workers.dev&104.16.1.1#Server2
        """.trimIndent()
        val parsedBatch = AmirConfigCodec.decodeMany(batchText)
        assertEquals(2, parsedBatch.size)
        assertEquals("Server2", parsedBatch[1].name)
        assertEquals("myworker.workers.dev", parsedBatch[1].workerHost)
        assertEquals("wss://myworker.workers.dev/", parsedBatch[1].workerUrl)
        assertEquals("104.16.1.1", parsedBatch[1].cleanIp)
    }

    @Test
    fun xorBytesInPlace_matchesAllocatingXor() {
        val key = ByteArray(16) { (0x5A xor it).toByte() }
        val original = "PalaNG AMIR high-speed zero-copy payload!".toByteArray(Charsets.UTF_8)
        val expected = WorkerProtocol.xorBytes(original, original.size, key)

        val inPlace = original.copyOf()
        WorkerProtocol.xorBytesInPlace(inPlace, inPlace.size, key)
        assertArrayEquals(expected, inPlace)

        // XOR again restores original
        WorkerProtocol.xorBytesInPlace(inPlace, inPlace.size, key)
        assertArrayEquals(original, inPlace)
    }

    @Test
    fun updateChecker_comparesGitHubReleaseTagsAccurately() {
        assertTrue(UpdateChecker.isRemoteNewer("v1.1.5", "1.1.0", 2))
        assertTrue(UpdateChecker.isRemoteNewer("v2.0.0", "1.9.9", 109))
        assertFalse(UpdateChecker.isRemoteNewer("v1.1.0", "1.1.0", 2))
        assertFalse(UpdateChecker.isRemoteNewer("v1.0.9", "1.1.0", 2))
        assertTrue(UpdateChecker.isRemoteNewer("debug-apk-build-15-1", "1.1.0", 110))
        assertFalse(UpdateChecker.isRemoteNewer("debug-apk-build-8-1", "1.1.0", 110))
    }
}
