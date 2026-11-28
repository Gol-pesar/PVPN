package com.example.vpn

import java.util.concurrent.atomic.AtomicInteger

/**
 * Compact, fast IPv4 / TCP / UDP / ICMP / DNS packet parser and serializer.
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

    private val ipId = AtomicInteger(1)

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
        val questionEndOffset: Int
    )

    fun parseIpv4Header(buf: ByteArray, length: Int): Ipv4Header? {
        if (length < 20) return null
        val verIhl = buf[0].toInt() and 0xFF
        if ((verIhl ushr 4) != 4) return null
        val ihlBytes = (verIhl and 0x0F) * 4
        if (ihlBytes < 20 || length < ihlBytes) return null
        val totalLen = readUShort(buf, 2)
        if (totalLen < ihlBytes || totalLen > length) return null
        return Ipv4Header(
            ihlBytes = ihlBytes,
            totalLength = totalLen,
            protocol = buf[9].toInt() and 0xFF,
            srcIp = readInt(buf, 12),
            dstIp = readInt(buf, 16)
        )
    }

    fun parseTcp(buf: ByteArray, ip: Ipv4Header): TcpPacket? {
        val off = ip.ihlBytes
        if (ip.totalLength < off + 20) return null
        val dataOff = ((buf[off + 12].toInt() and 0xFF) ushr 4) * 4
        if (dataOff < 20 || ip.totalLength < off + dataOff) return null
        val flags = buf[off + 13].toInt() and 0xFF
        val wscale = if ((flags and TCP_SYN) != 0 && dataOff > 20) {
            parseTcpWindowScale(buf, off + 20, off + dataOff)
        } else {
            null
        }
        val payloadOff = off + dataOff
        return TcpPacket(
            ip = ip,
            srcPort = readUShort(buf, off),
            dstPort = readUShort(buf, off + 2),
            seqNum = readUInt(buf, off + 4),
            ackNum = readUInt(buf, off + 8),
            flags = flags,
            window = readUShort(buf, off + 14),
            windowScaleOption = wscale,
            payloadOffset = payloadOff,
            payloadLength = ip.totalLength - payloadOff
        )
    }

    private fun parseTcpWindowScale(buf: ByteArray, start: Int, end: Int): Int? {
        var idx = start
        while (idx < end) {
            val kind = buf[idx].toInt() and 0xFF
            if (kind == 0) break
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
        val udpLen = readUShort(buf, off + 4)
        if (udpLen < 8 || off + udpLen > ip.totalLength) return null
        return UdpPacket(
            ip = ip,
            srcPort = readUShort(buf, off),
            dstPort = readUShort(buf, off + 2),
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
        val optLen = (if (mssOption != null) 4 else 0) + (if (windowScaleOption != null) 4 else 0)
        val tcpLen = 20 + optLen
        val totalLen = 20 + tcpLen + payloadLength
        val out = ByteArray(totalLen)

        writeIpv4Header(out, totalLen, PROTO_TCP, srcIp, dstIp)

        val off = 20
        writeShort(out, off, srcPort)
        writeShort(out, off + 2, dstPort)
        writeInt(out, off + 4, seqNum.toInt())
        writeInt(out, off + 8, ackNum.toInt())
        out[off + 12] = ((tcpLen / 4) shl 4).toByte()
        out[off + 13] = (flags and 0xFF).toByte()
        writeShort(out, off + 14, window.coerceIn(0, 65535))

        var optPos = off + 20
        if (mssOption != null) {
            out[optPos] = 2
            out[optPos + 1] = 4
            writeShort(out, optPos + 2, mssOption)
            optPos += 4
        }
        if (windowScaleOption != null) {
            out[optPos] = 1
            out[optPos + 1] = 3
            out[optPos + 2] = 3
            out[optPos + 3] = windowScaleOption.coerceIn(0, 14).toByte()
        }

        if (payloadLength > 0) {
            System.arraycopy(payload, payloadOffset, out, off + tcpLen, payloadLength)
        }
        val csum = transportChecksum(srcIp, dstIp, PROTO_TCP, out, off, tcpLen + payloadLength)
        writeShort(out, off + 16, csum)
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
        val csum = transportChecksum(srcIp, dstIp, PROTO_UDP, out, off, udpLen)
        writeShort(out, off + 6, if (csum == 0) 0xFFFF else csum)
        return out
    }

    fun buildIcmpPortUnreachable(original: ByteArray, ip: Ipv4Header): ByteArray {
        val quoted = minOf(ip.ihlBytes + 8, ip.totalLength, original.size)
        val icmpLen = 8 + quoted
        val totalLen = 20 + icmpLen
        val out = ByteArray(totalLen)
        writeIpv4Header(out, totalLen, PROTO_ICMP, srcIp = ip.dstIp, dstIp = ip.srcIp)
        val off = 20
        out[off] = 3
        out[off + 1] = 3
        System.arraycopy(original, 0, out, off + 8, quoted)
        writeShort(out, off + 2, checksum(out, off, icmpLen))
        return out
    }

    fun parseDnsQuestion(dns: ByteArray): DnsQuestion? {
        if (dns.size < 12 || readUShort(dns, 4) < 1) return null
        val pos = intArrayOf(12)
        val name = readDnsName(dns, pos) ?: return null
        if (pos[0] + 4 > dns.size) return null
        return DnsQuestion(
            transactionId = readUShort(dns, 0),
            qName = name,
            qType = readUShort(dns, pos[0]),
            questionEndOffset = pos[0] + 4
        )
    }

    fun buildEmptyDnsNoErrorResponse(query: ByteArray, questionEndOffset: Int): ByteArray {
        val len = minOf(questionEndOffset, query.size)
        val out = query.copyOf(len)
        val rd = query[2].toInt() and 0x01
        out[2] = (0x80 or rd).toByte()
        out[3] = 0x80.toByte()
        writeShort(out, 4, 1)
        writeShort(out, 6, 0)
        writeShort(out, 8, 0)
        writeShort(out, 10, 0)
        return out
    }

    /**
     * Builds a 0ms RFC 1035 DNS A-record response pointing directly to a Fake-IP (198.18.x.x),
     * letting the VPN tunnel dial the Worker directly by domain name (identical to SOCKS5).
     */
    fun buildDnsFakeIpResponse(
        query: ByteArray,
        questionEndOffset: Int,
        ipv4: Int,
        ttlSeconds: Int = 1
    ): ByteArray {
        val qEnd = minOf(questionEndOffset, query.size)
        val out = ByteArray(qEnd + 16)
        System.arraycopy(query, 0, out, 0, qEnd)
        val rd = query[2].toInt() and 0x01
        out[2] = (0x80 or rd).toByte() // QR=1, Opcode=0, RD preserved
        out[3] = 0x80.toByte() // RA=1, RCODE=0 (NOERROR)
        writeShort(out, 4, 1) // QDCOUNT=1
        writeShort(out, 6, 1) // ANCOUNT=1
        writeShort(out, 8, 0) // NSCOUNT=0
        writeShort(out, 10, 0) // ARCOUNT=0
        // Answer RR: pointer to QNAME at offset 12 (0xC00C)
        out[qEnd] = 0xC0.toByte()
        out[qEnd + 1] = 0x0C.toByte()
        writeShort(out, qEnd + 2, 1) // TYPE=A
        writeShort(out, qEnd + 4, 1) // CLASS=IN
        writeInt(out, qEnd + 6, ttlSeconds)
        writeShort(out, qEnd + 10, 4) // RDLENGTH=4
        writeInt(out, qEnd + 12, ipv4)
        return out
    }

    fun patchDnsTransactionId(response: ByteArray, txId: Int): ByteArray {
        if (response.size < 2) return response
        val copy = response.copyOf()
        writeShort(copy, 0, txId)
        return copy
    }

    fun extractDnsARecords(dns: ByteArray): List<Pair<String, String>> {
        if (dns.size < 12) return emptyList()
        val qdCount = readUShort(dns, 4)
        val anCount = readUShort(dns, 6)
        if (qdCount == 0 || anCount == 0) return emptyList()

        val out = mutableListOf<Pair<String, String>>()
        val pos = intArrayOf(12)
        var primaryName: String? = null
        for (q in 0 until qdCount) {
            val name = readDnsName(dns, pos) ?: return out
            if (q == 0) primaryName = name
            if (pos[0] + 4 > dns.size) return out
            pos[0] += 4
        }
        for (a in 0 until anCount) {
            val recName = readDnsName(dns, pos) ?: break
            if (pos[0] + 10 > dns.size) break
            val type = readUShort(dns, pos[0])
            val clazz = readUShort(dns, pos[0] + 2)
            val rdLen = readUShort(dns, pos[0] + 8)
            pos[0] += 10
            if (pos[0] + rdLen > dns.size) break
            if (type == 1 && clazz == 1 && rdLen == 4) {
                val ip = "${dns[pos[0]].toInt() and 0xFF}.${dns[pos[0] + 1].toInt() and 0xFF}." +
                    "${dns[pos[0] + 2].toInt() and 0xFF}.${dns[pos[0] + 3].toInt() and 0xFF}"
                val domain = primaryName ?: recName
                if (domain.isNotBlank()) out.add(ip to domain)
            }
            pos[0] += rdLen
        }
        return out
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

    private fun writeIpv4Header(buf: ByteArray, totalLen: Int, proto: Int, srcIp: Int, dstIp: Int) {
        buf[0] = 0x45
        buf[1] = 0x00
        writeShort(buf, 2, totalLen)
        writeShort(buf, 4, ipId.getAndIncrement() and 0xFFFF)
        buf[6] = 0x40
        buf[7] = 0x00
        buf[8] = 64
        buf[9] = proto.toByte()
        buf[10] = 0
        buf[11] = 0
        writeInt(buf, 12, srcIp)
        writeInt(buf, 16, dstIp)
        writeShort(buf, 10, checksum(buf, 0, 20))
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
        if (i < end) sum += (buf[i].toInt() and 0xFF) shl 8
        while ((sum ushr 16) != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
        return (sum.inv() and 0xFFFF).toInt()
    }

    private fun transportChecksum(srcIp: Int, dstIp: Int, proto: Int, buf: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        sum += (srcIp ushr 16) and 0xFFFF
        sum += srcIp and 0xFFFF
        sum += (dstIp ushr 16) and 0xFFFF
        sum += dstIp and 0xFFFF
        sum += proto and 0xFF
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
        if (i < end) sum += (buf[i].toInt() and 0xFF) shl 8
        while ((sum ushr 16) != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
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

    private fun writeShort(buf: ByteArray, off: Int, v: Int) {
        buf[off] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 1] = (v and 0xFF).toByte()
    }

    private fun writeInt(buf: ByteArray, off: Int, v: Int) {
        buf[off] = ((v ushr 24) and 0xFF).toByte()
        buf[off + 1] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 3] = (v and 0xFF).toByte()
    }

    fun wrapUInt32(v: Long): Long = v and 0xFFFFFFFFL

    fun seqDiff(a: Long, b: Long): Long {
        val d = (a - b) and 0xFFFFFFFFL
        return if (d >= 0x80000000L) d - 0x100000000L else d
    }

    fun isPrivateOrPoisonedIp(ip: Int): Boolean {
        val b0 = (ip ushr 24) and 0xFF
        val b1 = (ip ushr 16) and 0xFF
        return b0 == 10 ||
            b0 == 127 ||
            (b0 == 172 && b1 in 16..31) ||
            (b0 == 192 && b1 == 168) ||
            (b0 == 198 && (b1 == 18 || b1 == 19)) ||
            (b0 == 100 && b1 in 64..127)
    }

    private fun isValidHostname(host: String): Boolean {
        if (host.isEmpty() || host.length > 253 || !host.contains('.')) return false
        if (AmirProtocol.parseIpv4Literal(host) != null) return false
        return host.all { ch ->
            (ch in 'a'..'z') || (ch in 'A'..'Z') || (ch in '0'..'9') || ch == '-' || ch == '.'
        }
    }

    fun extractTlsSni(data: ByteArray): String? {
        if (data.size < 43 || data[0].toInt() != 0x16 || data[1].toInt() != 0x03) return null
        val recLen = readUShort(data, 3)
        val end = minOf(5 + recLen, data.size)
        if (end < 43 || data[5].toInt() != 0x01) return null
        var pos = 43
        if (pos >= end) return null
        val sidLen = data[pos].toInt() and 0xFF
        pos += 1 + sidLen
        if (pos + 2 > end) return null
        val csLen = readUShort(data, pos)
        pos += 2 + csLen
        if (pos + 1 > end) return null
        val cmLen = data[pos].toInt() and 0xFF
        pos += 1 + cmLen
        if (pos + 2 > end) return null
        val extTotal = readUShort(data, pos)
        pos += 2
        val extEnd = minOf(pos + extTotal, end)
        while (pos + 4 <= extEnd) {
            val extType = readUShort(data, pos)
            val extLen = readUShort(data, pos + 2)
            pos += 4
            if (pos + extLen > extEnd) break
            if (extType == 0x0000 && extLen >= 5) {
                var p = pos + 2
                val sniEnd = pos + extLen
                while (p + 3 <= sniEnd) {
                    val nameType = data[p].toInt() and 0xFF
                    val nameLen = readUShort(data, p + 1)
                    p += 3
                    if (p + nameLen > sniEnd) break
                    if (nameType == 0x00) {
                        val host = String(data, p, nameLen, Charsets.US_ASCII)
                            .trim()
                            .trimEnd('.')
                            .lowercase()
                        if (isValidHostname(host)) return host
                    }
                    p += nameLen
                }
            }
            pos += extLen
        }
        return null
    }

    fun extractHttpHost(data: ByteArray): String? {
        val len = minOf(data.size, 2048)
        if (len < 12) return null
        val text = String(data, 0, len, Charsets.ISO_8859_1)
        val isHttp = text.startsWith("GET ") ||
            text.startsWith("POST ") ||
            text.startsWith("HEAD ") ||
            text.startsWith("PUT ") ||
            text.startsWith("DELETE ") ||
            text.startsWith("OPTIONS ") ||
            text.startsWith("PATCH ") ||
            text.startsWith("CONNECT ")
        if (!isHttp) return null
        val lines = text.split("\r\n")
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0 && line.substring(0, colon).trim().equals("Host", ignoreCase = true)) {
                val raw = line.substring(colon + 1).trim()
                val hostOnly = raw.substringBefore(':').trim().lowercase()
                if (isValidHostname(hostOnly)) return hostOnly
            }
        }
        return null
    }
}
