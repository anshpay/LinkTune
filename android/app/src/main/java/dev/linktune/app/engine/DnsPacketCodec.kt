package dev.linktune.app.engine


/**
 * Pure IPv4/IPv6 + UDP + DNS wire-format parser and synthesizer.
 * Handles DNS packets routed into our split-route TUN interface with zero external dependencies.
 */
object DnsPacketCodec {

    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val TYPE_HTTPS = 65
    const val TYPE_SVCB = 64

    data class ParsedDnsPacket(
        val ipVersion: Int,
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val dnsPayload: ByteArray,
        val transactionId: Int,
        val queryDomain: String,
        val queryType: Int,
        val queryClass: Int,
        val questionEndOffset: Int
    )

    fun parseIpUdpDns(packet: ByteArray, length: Int = packet.size): ParsedDnsPacket? {
        if (length !in 28..packet.size) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        return when (version) {
            4 -> parseIpv4(packet, length)
            6 -> parseIpv6(packet, length)
            else -> null
        }
    }

    /**
     * Builds an immediate TCP RST+ACK packet when Android's netd probes our virtual DNS IP
     * over TCP (e.g. port 853 Private DNS opportunistic check), avoiding 5-second SYN timeouts.
     */
    fun buildTcpRstIfSyn(packet: ByteArray, length: Int = packet.size): ByteArray? {
        if (length !in 40..packet.size) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version == 4) {
            val ihl = (packet[0].toInt() and 0x0F) * 4
            if (ihl < 20 || length < ihl + 20) return null
            if ((packet[9].toInt() and 0xFF) != 6) return null // TCP only
            val flags = packet[ihl + 13].toInt() and 0xFF
            if ((flags and 0x02) == 0 || (flags and 0x04) != 0) return null // Only respond to SYN (not RST)

            val srcIp = packet.copyOfRange(12, 16)
            val dstIp = packet.copyOfRange(16, 20)
            val srcPort = readU16(packet, ihl)
            val dstPort = readU16(packet, ihl + 2)
            val seqNum = readU32(packet, ihl + 4)

            val pkt = ByteArray(40)
            pkt[0] = 0x45.toByte()
            writeU16(pkt, 2, 40)
            pkt[6] = 0x40.toByte()
            pkt[8] = 64.toByte()
            pkt[9] = 6.toByte() // TCP
            System.arraycopy(dstIp, 0, pkt, 12, 4)
            System.arraycopy(srcIp, 0, pkt, 16, 4)
            writeU16(pkt, 10, onesComplementChecksum(pkt, 0, 20))

            writeU16(pkt, 20, dstPort)
            writeU16(pkt, 22, srcPort)
            writeU32(pkt, 24, 0)
            writeU32(pkt, 28, seqNum + 1)
            pkt[32] = 0x50.toByte() // Data offset = 5 (20 bytes)
            pkt[33] = 0x14.toByte() // RST | ACK
            val tcpCs = ipv4TcpChecksum(dstIp, srcIp, pkt, 20, 20)
            writeU16(pkt, 36, tcpCs)
            return pkt
        } else if (version == 6) {
            if (length < 60) return null
            if ((packet[6].toInt() and 0xFF) != 6) return null // Next Header = TCP
            val flags = packet[40 + 13].toInt() and 0xFF
            if ((flags and 0x02) == 0 || (flags and 0x04) != 0) return null

            val srcIp = packet.copyOfRange(8, 24)
            val dstIp = packet.copyOfRange(24, 40)
            val srcPort = readU16(packet, 40)
            val dstPort = readU16(packet, 42)
            val seqNum = readU32(packet, 44)

            val pkt = ByteArray(60)
            pkt[0] = 0x60.toByte()
            writeU16(pkt, 4, 20) // Payload length = 20 bytes TCP
            pkt[6] = 6.toByte()  // Next Header: TCP
            pkt[7] = 64.toByte() // Hop limit
            System.arraycopy(dstIp, 0, pkt, 8, 16)
            System.arraycopy(srcIp, 0, pkt, 24, 16)

            writeU16(pkt, 40, dstPort)
            writeU16(pkt, 42, srcPort)
            writeU32(pkt, 44, 0)
            writeU32(pkt, 48, seqNum + 1)
            pkt[52] = 0x50.toByte()
            pkt[53] = 0x14.toByte() // RST | ACK
            val tcpCs = ipv6TcpChecksum(dstIp, srcIp, pkt, 40, 20)
            writeU16(pkt, 56, tcpCs)
            return pkt
        }
        return null
    }

    private fun parseIpv4(packet: ByteArray, length: Int): ParsedDnsPacket? {
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8 + 12) return null
        if (readU16(packet, 2) != length || readU16(packet, 6) and 0x3fff != 0) return null
        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return null // UDP only

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)
        return parseUdpAndDns(4, srcIp, dstIp, packet, ihl, length)
    }

    private fun parseIpv6(packet: ByteArray, length: Int): ParsedDnsPacket? {
        if (length < 40 + 8 + 12) return null
        if (readU16(packet, 4) != length - 40) return null
        val nextHeader = packet[6].toInt() and 0xFF
        if (nextHeader != 17) return null // UDP only

        val srcIp = packet.copyOfRange(8, 24)
        val dstIp = packet.copyOfRange(24, 40)
        return parseUdpAndDns(6, srcIp, dstIp, packet, 40, length)
    }

    private fun parseUdpAndDns(
        ipVersion: Int,
        srcIp: ByteArray,
        dstIp: ByteArray,
        packet: ByteArray,
        udpOffset: Int,
        length: Int
    ): ParsedDnsPacket? {
        val srcPort = readU16(packet, udpOffset)
        val dstPort = readU16(packet, udpOffset + 2)
        if (dstPort != 53) return null
        val udpLen = readU16(packet, udpOffset + 4)
        val dnsOffset = udpOffset + 8
        if (udpOffset + udpLen != length) return null
        val dnsLen = udpLen - 8
        if (dnsLen < 12) return null

        val dnsPayload = packet.copyOfRange(dnsOffset, dnsOffset + dnsLen)
        if (dnsPayload[2].toInt() and 0xf8 != 0) return null
        val parsedQ = parseDnsQuestion(dnsPayload) ?: return null

        return ParsedDnsPacket(
            ipVersion = ipVersion,
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = srcPort,
            dstPort = dstPort,
            dnsPayload = dnsPayload,
            transactionId = readU16(dnsPayload, 0),
            queryDomain = parsedQ.domain,
            queryType = parsedQ.qType,
            queryClass = parsedQ.qClass,
            questionEndOffset = parsedQ.endOffset
        )
    }

    data class DnsQuestion(
        val domain: String,
        val qType: Int,
        val qClass: Int,
        val endOffset: Int
    )

    fun parseDnsQuestion(dns: ByteArray): DnsQuestion? {
        if (dns.size < 12) return null
        val qdCount = readU16(dns, 4)
        if (qdCount != 1) return null

        val sb = StringBuilder(64)
        var offset = 12
        // The single question has no prior names to reference with a compression pointer.
        while (true) {
            if (offset >= dns.size || offset - 12 >= 255) return null
            val len = dns[offset++].toInt() and 0xff
            if (len == 0) break
            if (len > 63 || offset + len > dns.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            repeat(len) { sb.append((dns[offset++].toInt() and 0xff).toChar()) }
        }
        val endAfterName = offset
        if (endAfterName + 4 > dns.size) return null
        val qType = readU16(dns, endAfterName)
        val qClass = readU16(dns, endAfterName + 2)
        return DnsQuestion(
            domain = sb.toString().lowercase(),
            qType = qType,
            qClass = qClass,
            endOffset = endAfterName + 4
        )
    }

    fun buildBlockedDnsResponse(query: ParsedDnsPacket) = errorResponse(query, 3) // NXDOMAIN
    fun buildFailureDnsResponse(query: ParsedDnsPacket) = errorResponse(query, 2) // SERVFAIL

    private fun errorResponse(query: ParsedDnsPacket, code: Int): ByteArray {
        val result = query.dnsPayload.copyOf(query.questionEndOffset)
        result[2] = (0x80 or (result[2].toInt() and 1)).toByte()
        result[3] = (0x80 or code).toByte()
        result.fill(0, 6, 12)
        return result
    }

    /**
     * Wraps a DNS wire response payload back into an IPv4/IPv6 + UDP packet addressed to the original requester.
     */
    fun wrapDnsResponsePacket(query: ParsedDnsPacket, dnsResponse: ByteArray): ByteArray {
        // Ensure transaction ID matches the requester's query ID (important for cached DNS responses)
        val payload = dnsResponse.copyOf()
        if (payload.size >= 2) {
            payload[0] = ((query.transactionId ushr 8) and 0xFF).toByte()
            payload[1] = (query.transactionId and 0xFF).toByte()
        }
        return if (query.ipVersion == 4) {
            buildIpv4UdpPacket(
                srcIp = query.dstIp,
                dstIp = query.srcIp,
                srcPort = query.dstPort,
                dstPort = query.srcPort,
                udpPayload = payload
            )
        } else {
            buildIpv6UdpPacket(
                srcIp = query.dstIp,
                dstIp = query.srcIp,
                srcPort = query.dstPort,
                dstPort = query.srcPort,
                udpPayload = payload
            )
        }
    }

    fun buildIpv4UdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        udpPayload: ByteArray
    ): ByteArray {
        val udpLen = 8 + udpPayload.size
        val totalLen = 20 + udpLen
        val pkt = ByteArray(totalLen)

        // IPv4 Header
        pkt[0] = 0x45.toByte()
        pkt[1] = 0x00
        writeU16(pkt, 2, totalLen)
        writeU16(pkt, 4, 0)
        pkt[6] = 0x40.toByte() // Don't fragment
        pkt[7] = 0x00
        pkt[8] = 64.toByte()   // TTL
        pkt[9] = 17.toByte()   // UDP
        System.arraycopy(srcIp, 0, pkt, 12, 4)
        System.arraycopy(dstIp, 0, pkt, 16, 4)
        val ipChecksum = onesComplementChecksum(pkt, 0, 20)
        writeU16(pkt, 10, ipChecksum)

        // UDP Header
        writeU16(pkt, 20, srcPort)
        writeU16(pkt, 22, dstPort)
        writeU16(pkt, 24, udpLen)
        writeU16(pkt, 26, 0) // Checksum placeholder
        System.arraycopy(udpPayload, 0, pkt, 28, udpPayload.size)

        val udpChecksum = ipv4UdpChecksum(srcIp, dstIp, pkt, 20, udpLen)
        writeU16(pkt, 26, if (udpChecksum == 0) 0xFFFF else udpChecksum)
        return pkt
    }

    fun buildIpv6UdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        udpPayload: ByteArray
    ): ByteArray {
        val udpLen = 8 + udpPayload.size
        val totalLen = 40 + udpLen
        val pkt = ByteArray(totalLen)

        // IPv6 Header
        pkt[0] = 0x60.toByte()
        writeU16(pkt, 4, udpLen)
        pkt[6] = 17.toByte() // Next Header: UDP
        pkt[7] = 64.toByte() // Hop limit
        System.arraycopy(srcIp, 0, pkt, 8, 16)
        System.arraycopy(dstIp, 0, pkt, 24, 16)

        // UDP Header
        writeU16(pkt, 40, srcPort)
        writeU16(pkt, 42, dstPort)
        writeU16(pkt, 44, udpLen)
        writeU16(pkt, 46, 0)
        System.arraycopy(udpPayload, 0, pkt, 48, udpPayload.size)

        val udpChecksum = ipv6UdpChecksum(srcIp, dstIp, pkt, 40, udpLen)
        writeU16(pkt, 46, if (udpChecksum == 0) 0xFFFF else udpChecksum)
        return pkt
    }

    private fun ipv4UdpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        pkt: ByteArray,
        udpOffset: Int,
        udpLen: Int
    ): Int {
        var sum = 0L
        sum += readU16(srcIp, 0) + readU16(srcIp, 2)
        sum += readU16(dstIp, 0) + readU16(dstIp, 2)
        sum += 17L // protocol UDP
        sum += udpLen.toLong()
        sum += partialChecksum(pkt, udpOffset, udpLen)
        return finalizeChecksum(sum)
    }

    private fun ipv6UdpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        pkt: ByteArray,
        udpOffset: Int,
        udpLen: Int
    ): Int {
        var sum = 0L
        for (i in 0 until 16 step 2) sum += readU16(srcIp, i)
        for (i in 0 until 16 step 2) sum += readU16(dstIp, i)
        sum += (udpLen ushr 16) and 0xFFFF
        sum += udpLen and 0xFFFF
        sum += 17L
        sum += partialChecksum(pkt, udpOffset, udpLen)
        return finalizeChecksum(sum)
    }

    private fun onesComplementChecksum(buf: ByteArray, offset: Int, length: Int): Int =
        finalizeChecksum(partialChecksum(buf, offset, length))

    private fun partialChecksum(buf: ByteArray, offset: Int, length: Int): Long {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (buf[i].toInt() and 0xFF) shl 8
        }
        return sum
    }

    private fun finalizeChecksum(rawSum: Long): Int {
        var sum = rawSum
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    private fun ipv4TcpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        pkt: ByteArray,
        tcpOffset: Int,
        tcpLen: Int
    ): Int {
        var sum = 0L
        sum += readU16(srcIp, 0) + readU16(srcIp, 2)
        sum += readU16(dstIp, 0) + readU16(dstIp, 2)
        sum += 6L // protocol TCP
        sum += tcpLen.toLong()
        sum += partialChecksum(pkt, tcpOffset, tcpLen)
        return finalizeChecksum(sum)
    }

    private fun ipv6TcpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        pkt: ByteArray,
        tcpOffset: Int,
        tcpLen: Int
    ): Int {
        var sum = 0L
        for (i in 0 until 16 step 2) sum += readU16(srcIp, i)
        for (i in 0 until 16 step 2) sum += readU16(dstIp, i)
        sum += (tcpLen ushr 16) and 0xFFFF
        sum += tcpLen and 0xFFFF
        sum += 6L // protocol TCP
        sum += partialChecksum(pkt, tcpOffset, tcpLen)
        return finalizeChecksum(sum)
    }

    internal fun readU16(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)

    internal fun readU32(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)

    private fun writeU16(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 1] = (value and 0xFF).toByte()
    }

    internal fun writeU32(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }
}
