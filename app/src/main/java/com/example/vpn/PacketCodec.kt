package com.example.vpn

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-Kotlin IPv4 / TCP / UDP / ICMP / DNS packet parsing, crafting, and RFC 1071 checksum utilities.
 */
object PacketCodec {
    const val PROTO_ICMP = 1
    const val PROTO_TCP = 6
    const val PROTO_UDP = 17

    const val TCP_FIN = 0x01
    const val TCP_SYN = 0x02
    const val TCP_RST = 0x04
    const val TCP_PSH = 0x08
    const val TCP_ACK = 0x10

    private val ipIdentification = AtomicInteger(1)

    data class Ipv4Header(
        val ihlBytes: Int,
        val totalLength: Int,
        val protocol: Int,
        val srcIp: Int,
        val dstIp: Int
    )

    data class TcpPacket(
        val ip: Ipv4Header,
        val srcPort: Int,
        val dstPort: Int,
        val seqNum: Long,
        val ackNum: Long,
        val flags: Int,
        val window: Int,
        val windowScaleOption: Int?,
        val payloadOffset: Int,
        val payloadLength: Int
    )

    data class UdpPacket(
        val ip: Ipv4Header,
        val srcPort: Int,
        val dstPort: Int,
        val payloadOffset: Int,
        val payloadLength: Int
    )

    data class DnsQuestion(
        val transactionId: Int,
        val qName: String,
        val qType: Int,
        val qClass: Int,
        val questionEndOffset: Int
    )

    fun parseIpv4Header(buf: ByteArray, length: Int): Ipv4Header? {
        if (length < 20) return null
        val verIhl = buf[0].toInt() and 0xFF
        val version = verIhl ushr 4
        if (version != 4) return null
        val ihlBytes = (verIhl and 0x0F) * 4
        if (ihlBytes < 20 || length < ihlBytes) return null

        val totalLen = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
        if (totalLen < ihlBytes || totalLen > length) return null

        val protocol = buf[9].toInt() and 0xFF
        val srcIp = readInt(buf, 12)
        val dstIp = readInt(buf, 16)
        return Ipv4Header(ihlBytes, totalLen, protocol, srcIp, dstIp)
    }

    fun parseTcp(buf: ByteArray, ip: Ipv4Header): TcpPacket? {
        val off = ip.ihlBytes
        if (ip.totalLength < off + 20) return null
        val srcPort = readUShort(buf, off)
        val dstPort = readUShort(buf, off + 2)
        val seqNum = readUInt(buf, off + 4)
        val ackNum = readUInt(buf, off + 8)
        val dataOffBytes = (((buf[off + 12].toInt() and 0xFF) ushr 4) * 4)
        if (dataOffBytes < 20 || ip.totalLength < off + dataOffBytes) return null
        val flags = buf[off + 13].toInt() and 0xFF
        val window = readUShort(buf, off + 14)
        val windowScaleOption = if ((flags and TCP_SYN) != 0 && dataOffBytes > 20) {
            parseTcpWindowScale(buf, off + 20, off + dataOffBytes)
        } else {
            null
        }
        val payloadOffset = off + dataOffBytes
        val payloadLength = ip.totalLength - payloadOffset
        return TcpPacket(
            ip = ip,
            srcPort = srcPort,
            dstPort = dstPort,
            seqNum = seqNum,
            ackNum = ackNum,
            flags = flags,
            window = window,
            windowScaleOption = windowScaleOption,
            payloadOffset = payloadOffset,
            payloadLength = payloadLength
        )
    }

    private fun parseTcpWindowScale(buf: ByteArray, start: Int, end: Int): Int? {
        var idx = start
        while (idx < end) {
            val kind = buf[idx].toInt() and 0xFF
            if (kind == 0) break // End of options
            if (kind == 1) {
                idx++
                continue
            }
            if (idx + 1 >= end) break
            val len = buf[idx + 1].toInt() and 0xFF
            if (len < 2 || idx + len > end) break
            if (kind == 3 && len == 3) {
                return (buf[idx + 2].toInt() and 0xFF).coerceAtMost(14)
            }
            idx += len
        }
        return null
    }

    fun parseUdp(buf: ByteArray, ip: Ipv4Header): UdpPacket? {
        val off = ip.ihlBytes
        if (ip.totalLength < off + 8) return null
        val srcPort = readUShort(buf, off)
        val dstPort = readUShort(buf, off + 2)
        val udpLen = readUShort(buf, off + 4)
        if (udpLen < 8 || off + udpLen > ip.totalLength) return null
        return UdpPacket(
            ip = ip,
            srcPort = srcPort,
            dstPort = dstPort,
            payloadOffset = off + 8,
            payloadLength = udpLen - 8
        )
    }

    fun buildTcpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        seqNum: Long,
        ackNum: Long,
        flags: Int,
        window: Int = 65535,
        payload: ByteArray = ByteArray(0),
        payloadOffset: Int = 0,
        payloadLength: Int = payload.size,
        mssOption: Int? = null,
        windowScaleOption: Int? = null
    ): ByteArray {
        val optionsLen = (if (mssOption != null) 4 else 0) + (if (windowScaleOption != null) 4 else 0)
        val tcpHeaderLen = 20 + optionsLen
        val totalLen = 20 + tcpHeaderLen + payloadLength
        val out = ByteArray(totalLen)

        writeIpv4Header(out, totalLen, PROTO_TCP, srcIp, dstIp)

        val off = 20
        writeShort(out, off, srcPort)
        writeShort(out, off + 2, dstPort)
        writeInt(out, off + 4, seqNum.toInt())
        writeInt(out, off + 8, ackNum.toInt())
        out[off + 12] = ((tcpHeaderLen / 4) shl 4).toByte()
        out[off + 13] = (flags and 0xFF).toByte()
        writeShort(out, off + 14, window.coerceIn(0, 65535))

        var optPos = off + 20
        if (mssOption != null) {
            out[optPos] = 2 // Kind = MSS
            out[optPos + 1] = 4 // Length = 4
            writeShort(out, optPos + 2, mssOption)
            optPos += 4
        }
        if (windowScaleOption != null) {
            out[optPos] = 1 // NOP padding for 4-byte alignment
            out[optPos + 1] = 3 // Kind = Window Scale
            out[optPos + 2] = 3 // Length = 3
            out[optPos + 3] = windowScaleOption.coerceIn(0, 14).toByte()
        }

        if (payloadLength > 0) {
            System.arraycopy(payload, payloadOffset, out, off + tcpHeaderLen, payloadLength)
        }

        val tcpChecksum = transportChecksum(srcIp, dstIp, PROTO_TCP, out, off, tcpHeaderLen + payloadLength)
        writeShort(out, off + 16, tcpChecksum)
        return out
    }

    fun buildUdpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val udpLen = 8 + payload.size
        val totalLen = 20 + udpLen
        val out = ByteArray(totalLen)

        writeIpv4Header(out, totalLen, PROTO_UDP, srcIp, dstIp)

        val off = 20
        writeShort(out, off, srcPort)
        writeShort(out, off + 2, dstPort)
        writeShort(out, off + 4, udpLen)
        System.arraycopy(payload, 0, out, off + 8, payload.size)

        val udpChecksum = transportChecksum(srcIp, dstIp, PROTO_UDP, out, off, udpLen)
        writeShort(out, off + 6, if (udpChecksum == 0) 0xFFFF else udpChecksum)
        return out
    }

    /**
     * Builds an ICMP Destination Unreachable / Port Unreachable (Type 3, Code 3) reply.
     * Causes QUIC (UDP 443) clients like Chrome/YouTube to immediately fall back to TCP 443
     * instead of stalling for 10-30 seconds on UDP timeouts.
     */
    fun buildIcmpPortUnreachable(originalPacket: ByteArray, ip: Ipv4Header): ByteArray {
        val quotedLen = minOf(ip.ihlBytes + 8, ip.totalLength, originalPacket.size)
        val icmpLen = 8 + quotedLen
        val totalLen = 20 + icmpLen
        val out = ByteArray(totalLen)

        writeIpv4Header(out, totalLen, PROTO_ICMP, srcIp = ip.dstIp, dstIp = ip.srcIp)

        val off = 20
        out[off] = 3 // Type: Destination Unreachable
        out[off + 1] = 3 // Code: Port Unreachable
        // Checksum at off+2..3, unused 4 bytes at off+4..7
        System.arraycopy(originalPacket, 0, out, off + 8, quotedLen)

        val icmpCsum = checksum(out, off, icmpLen)
        writeShort(out, off + 2, icmpCsum)
        return out
    }

    fun parseDnsQuestion(dns: ByteArray): DnsQuestion? {
        if (dns.size < 12) return null
        val txId = readUShort(dns, 0)
        val qdCount = readUShort(dns, 4)
        if (qdCount < 1) return null
        val pos = intArrayOf(12)
        val name = readDnsName(dns, pos) ?: return null
        if (pos[0] + 4 > dns.size) return null
        val qType = readUShort(dns, pos[0])
        val qClass = readUShort(dns, pos[0] + 2)
        return DnsQuestion(txId, name, qType, qClass, pos[0] + 4)
    }

    /**
     * Builds an empty NOERROR DNS response (used for AAAA IPv6 queries in IPv4-only VPN mode
     * so Android apps use IPv4 through the TUN instead of leaking/stalling on IPv6).
     */
    fun buildEmptyDnsNoErrorResponse(query: ByteArray, questionEndOffset: Int): ByteArray {
        val len = minOf(questionEndOffset, query.size)
        val out = query.copyOf(len)
        // Flags: QR=1, RD preserved, RA=1, RCODE=0
        val reqRd = query[2].toInt() and 0x01
        out[2] = (0x80 or reqRd).toByte()
        out[3] = 0x80.toByte()
        // QDCOUNT = 1, ANCOUNT = 0, NSCOUNT = 0, ARCOUNT = 0
        writeShort(out, 4, 1)
        writeShort(out, 6, 0)
        writeShort(out, 8, 0)
        writeShort(out, 10, 0)
        return out
    }

    fun patchDnsTransactionId(response: ByteArray, txId: Int): ByteArray {
        if (response.size < 2) return response
        val copy = response.copyOf()
        writeShort(copy, 0, txId)
        return copy
    }

    /**
     * Parses a DNS response to extract IPv4 (A record) -> domain mappings for domain-aware tunneling.
     */
    fun extractDnsARecords(dns: ByteArray): List<Pair<String, String>> {
        if (dns.size < 12) return emptyList()
        val qdCount = readUShort(dns, 4)
        val anCount = readUShort(dns, 6)
        if (qdCount == 0 || anCount == 0) return emptyList()

        val results = mutableListOf<Pair<String, String>>()
        val pos = intArrayOf(12)

        var primaryQuestionName: String? = null
        for (q in 0 until qdCount) {
            val name = readDnsName(dns, pos) ?: return results
            if (q == 0) primaryQuestionName = name
            if (pos[0] + 4 > dns.size) return results
            pos[0] += 4 // QTYPE + QCLASS
        }

        for (a in 0 until anCount) {
            val recName = readDnsName(dns, pos) ?: break
            if (pos[0] + 10 > dns.size) break
            val type = readUShort(dns, pos[0])
            val clazz = readUShort(dns, pos[0] + 2)
            val rdLength = readUShort(dns, pos[0] + 8)
            pos[0] += 10
            if (pos[0] + rdLength > dns.size) break
            if (type == 1 && clazz == 1 && rdLength == 4) {
                val ip = "${dns[pos[0]].toInt() and 0xFF}.${dns[pos[0] + 1].toInt() and 0xFF}." +
                    "${dns[pos[0] + 2].toInt() and 0xFF}.${dns[pos[0] + 3].toInt() and 0xFF}"
                val domain = primaryQuestionName ?: recName
                if (domain.isNotBlank()) {
                    results.add(ip to domain)
                }
            }
            pos[0] += rdLength
        }
        return results
    }

    private fun readDnsName(dns: ByteArray, pos: IntArray): String? {
        val sb = StringBuilder()
        var idx = pos[0]
        var jumped = false
        var guard = 0
        while (idx < dns.size && guard++ < 64) {
            val len = dns[idx].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) pos[0] = idx + 1
                return sb.toString()
            }
            if ((len and 0xC0) == 0xC0) {
                if (idx + 1 >= dns.size) return null
                val ptr = ((len and 0x3F) shl 8) or (dns[idx + 1].toInt() and 0xFF)
                if (!jumped) pos[0] = idx + 2
                idx = ptr
                jumped = true
            } else {
                idx++
                if (idx + len > dns.size) return null
                if (sb.isNotEmpty()) sb.append('.')
                sb.append(String(dns, idx, len, Charsets.US_ASCII))
                idx += len
            }
        }
        return null
    }

    fun ipToString(ip: Int): String =
        "${(ip ushr 24) and 0xFF}.${(ip ushr 16) and 0xFF}.${(ip ushr 8) and 0xFF}.${ip and 0xFF}"

    private fun writeIpv4Header(buf: ByteArray, totalLen: Int, protocol: Int, srcIp: Int, dstIp: Int) {
        buf[0] = 0x45 // Version 4, IHL 5 (20 bytes)
        buf[1] = 0x00 // DSCP/ECN
        writeShort(buf, 2, totalLen)
        writeShort(buf, 4, ipIdentification.getAndIncrement() and 0xFFFF)
        buf[6] = 0x40 // Don't Fragment
        buf[7] = 0x00
        buf[8] = 64 // TTL
        buf[9] = protocol.toByte()
        buf[10] = 0
        buf[11] = 0
        writeInt(buf, 12, srcIp)
        writeInt(buf, 16, dstIp)
        val csum = checksum(buf, 0, 20)
        writeShort(buf, 10, csum)
    }

    private fun checksum(buf: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        val fastEnd = end - 7
        while (i < fastEnd) {
            sum += (((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)) +
                (((buf[i + 2].toInt() and 0xFF) shl 8) or (buf[i + 3].toInt() and 0xFF)) +
                (((buf[i + 4].toInt() and 0xFF) shl 8) or (buf[i + 5].toInt() and 0xFF)) +
                (((buf[i + 6].toInt() and 0xFF) shl 8) or (buf[i + 7].toInt() and 0xFF))
            i += 8
        }
        while (i + 1 < end) {
            sum += ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (buf[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFF).toInt()
    }

    private fun transportChecksum(
        srcIp: Int,
        dstIp: Int,
        protocol: Int,
        buf: ByteArray,
        offset: Int,
        length: Int
    ): Int {
        var sum = 0L
        sum += (srcIp ushr 16) and 0xFFFF
        sum += srcIp and 0xFFFF
        sum += (dstIp ushr 16) and 0xFFFF
        sum += dstIp and 0xFFFF
        sum += protocol and 0xFF
        sum += length and 0xFFFF

        var i = offset
        val end = offset + length
        val fastEnd = end - 7
        while (i < fastEnd) {
            sum += (((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)) +
                (((buf[i + 2].toInt() and 0xFF) shl 8) or (buf[i + 3].toInt() and 0xFF)) +
                (((buf[i + 4].toInt() and 0xFF) shl 8) or (buf[i + 5].toInt() and 0xFF)) +
                (((buf[i + 6].toInt() and 0xFF) shl 8) or (buf[i + 7].toInt() and 0xFF))
            i += 8
        }
        while (i + 1 < end) {
            sum += ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (buf[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFF).toInt()
    }

    private fun readUShort(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 8) or (buf[off + 1].toInt() and 0xFF)

    private fun readInt(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 24) or
            ((buf[off + 1].toInt() and 0xFF) shl 16) or
            ((buf[off + 2].toInt() and 0xFF) shl 8) or
            (buf[off + 3].toInt() and 0xFF)

    private fun readUInt(buf: ByteArray, off: Int): Long =
        readInt(buf, off).toLong() and 0xFFFFFFFFL

    private fun writeShort(buf: ByteArray, off: Int, value: Int) {
        buf[off] = ((value ushr 8) and 0xFF).toByte()
        buf[off + 1] = (value and 0xFF).toByte()
    }

    private fun writeInt(buf: ByteArray, off: Int, value: Int) {
        buf[off] = ((value ushr 24) and 0xFF).toByte()
        buf[off + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[off + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[off + 3] = (value and 0xFF).toByte()
    }

    fun wrapUInt32(value: Long): Long = value and 0xFFFFFFFFL

    fun seqDiff(a: Long, b: Long): Long {
        val diff = (a - b) and 0xFFFFFFFFL
        return if (diff >= 0x80000000L) diff - 0x100000000L else diff
    }

    @Suppress("unused")
    fun toByteBuffer(bytes: ByteArray): ByteBuffer = ByteBuffer.wrap(bytes)
}
