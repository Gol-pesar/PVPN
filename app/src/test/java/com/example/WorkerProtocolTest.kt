package com.example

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
    fun xorInPlace_matchesByteWiseXorAcrossAllLengths() {
        val key = ByteArray(16) { (it * 13 + 7).toByte() }
        val lengths = listOf(0, 1, 7, 15, 16, 17, 31, 32, 33, 255, 1024, 65_536)
        for (len in lengths) {
            val original = ByteArray(len) { ((it * 31) and 0xFF).toByte() }
            val expected = ByteArray(len) { i -> (original[i].toInt() xor key[i % 16].toInt()).toByte() }

            val actual = original.copyOf()
            WorkerProtocol.xorInPlace(actual, 0, actual.size, key)
            assertArrayEquals("Mismatch for length $len", expected, actual)

            // Double XOR restores original
            WorkerProtocol.xorInPlace(actual, 0, actual.size, key)
            assertArrayEquals("Round-trip mismatch for length $len", original, actual)
        }
    }

    @Test
    fun verifyAck_accepts16OrMoreBytes_andRejectsShortOrCorrupt() {
        val uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd"
        val nonce = ByteArray(16) { (0x10 + it).toByte() }
        val key = WorkerProtocol.deriveKey(uuid, nonce)

        val mac16 = WorkerProtocol.hmacSha256(key, "OK".toByteArray(Charsets.UTF_8)).copyOfRange(0, 16)
        val valid16 = WorkerProtocol.xorBytes(mac16, 16, key)
        assertTrue(WorkerProtocol.verifyAck(valid16, key))

        // Extra trailing bytes (>= 16) should also pass per main.rs: ack.len() >= 16 && ack[..16] == mac[..16]
        val valid20 = valid16 + byteArrayOf(1, 2, 3, 4)
        assertTrue(WorkerProtocol.verifyAck(valid20, key))

        // Shorter than 16 bytes must fail
        assertFalse(WorkerProtocol.verifyAck(valid16.copyOfRange(0, 15), key))
    }

    @Test
    fun randomChunkSize_and_defaultProfilePools_matchNewRustSpec() {
        repeat(200) {
            val size = WorkerProtocol.randomChunkSize()
            assertTrue(size in WorkerProtocol.MIN_CHUNK_SIZE..WorkerProtocol.MAX_CHUNK_SIZE)
        }

        val defaultProfile = com.example.model.VpnProfile.DEFAULT
        assertEquals(
            listOf("172.67.70.244", "104.16.132.229", "104.17.70.14", "188.114.96.1"),
            defaultProfile.cleanIpList
        )
        assertEquals(
            listOf("chat.v2", "chat", "superchat", "echo"),
            defaultProfile.subprotocolList
        )
    }
}
