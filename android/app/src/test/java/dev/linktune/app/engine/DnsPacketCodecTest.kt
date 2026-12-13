package dev.linktune.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.*
import okio.ByteString.Companion.toByteString
import org.junit.Test
import java.io.ByteArrayOutputStream

class DnsPacketCodecTest {

    private fun buildSampleDnsQuery(domain: String, qType: Int, txId: Int = 0x1A2B): ByteArray {
        val out = ByteArrayOutputStream()
        out.write((txId ushr 8) and 0xFF)
        out.write(txId and 0xFF)
        out.write(0x01); out.write(0x00) // Standard query, RD=1
        out.write(0x00); out.write(0x01) // QDCOUNT=1
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x00)
        for (label in domain.split('.')) {
            out.write(label.length)
            out.write(label.toByteArray(Charsets.US_ASCII))
        }
        out.write(0x00)
        out.write((qType ushr 8) and 0xFF); out.write(qType and 0xFF)
        out.write(0x00); out.write(0x01) // IN
        return out.toByteArray()
    }

    @Test
    fun blockedIpv4FailsImmediatelyWithoutSinkAddress() {
        val dnsQuery = buildSampleDnsQuery("ads.doubleclick.net", DnsPacketCodec.TYPE_A, txId = 0x4242)
        val rawPkt = DnsPacketCodec.buildIpv4UdpPacket(
            srcIp = byteArrayOf(10, 215.toByte(), 173.toByte(), 2),
            dstIp = byteArrayOf(10, 215.toByte(), 173.toByte(), 1),
            srcPort = 54321,
            dstPort = 53,
            udpPayload = dnsQuery
        )

        val parsed = DnsPacketCodec.parseIpUdpDns(rawPkt)
        assertNotNull(parsed)
        assertEquals("ads.doubleclick.net", parsed!!.queryDomain)
        assertEquals(DnsPacketCodec.TYPE_A, parsed.queryType)
        assertEquals(0x4242, parsed.transactionId)

        val blockedResp = DnsPacketCodec.buildBlockedDnsResponse(parsed)
        assertEquals(0x42.toByte(), blockedResp[0])
        assertEquals(0x42.toByte(), blockedResp[1])
        assertEquals(3, blockedResp[3].toInt() and 15)
        assertEquals(0, blockedResp[7].toInt())
        assertEquals(dnsQuery.size, blockedResp.size)
        assertEquals(2, DnsPacketCodec.buildFailureDnsResponse(parsed)[3].toInt() and 15)

        val wrapped = DnsPacketCodec.wrapDnsResponsePacket(parsed, blockedResp)
        assertEquals(4, (wrapped[0].toInt() ushr 4) and 0x0F)
        assertEquals(17, wrapped[9].toInt() and 0xFF)
    }

    @Test
    fun parsesIpv6UdpDnsAndSynthesizesNxDomain() {
        val dnsQuery = buildSampleDnsQuery("use-application-dns.net", DnsPacketCodec.TYPE_AAAA, txId = 0xBEEF)
        val src = ByteArray(16).also { it[0] = 0xFD.toByte(); it[15] = 2 }
        val dst = ByteArray(16).also { it[0] = 0xFD.toByte(); it[15] = 1 }
        val rawPkt = DnsPacketCodec.buildIpv6UdpPacket(src, dst, 50000, 53, dnsQuery)

        val parsed = DnsPacketCodec.parseIpUdpDns(rawPkt)
        assertNotNull(parsed)
        assertEquals(6, parsed!!.ipVersion)
        assertEquals("use-application-dns.net", parsed.queryDomain)

        val nxResp = DnsPacketCodec.buildBlockedDnsResponse(parsed)
        assertEquals(3, nxResp[3].toInt() and 0x0F) // RCODE = NXDOMAIN (3)
    }

    @Test
    fun buildsTcpRstAckForIpv4SynProbe() {
        val syn = ByteArray(40)
        syn[0] = 0x45.toByte()
        syn[3] = 40.toByte()
        syn[9] = 6.toByte() // TCP
        syn[12] = 10; syn[15] = 2
        syn[16] = 8; syn[17] = 8; syn[18] = 8; syn[19] = 8
        syn[20] = 0xC0.toByte(); syn[21] = 0x01.toByte() // srcPort
        syn[22] = 0x03.toByte(); syn[23] = 0x55.toByte() // dstPort 853
        syn[32] = 0x50.toByte()
        syn[33] = 0x02.toByte() // SYN

        val rst = DnsPacketCodec.buildTcpRstIfSyn(syn)
        assertNotNull(rst)
        assertEquals(0x14.toByte(), rst!![33]) // RST | ACK
        assertEquals(8.toByte(), rst[12])      // swapped srcIp = 8.8.8.8
        assertEquals(10.toByte(), rst[16])     // swapped dstIp = 10.0.0.2
    }

    private fun packet() = DnsPacketCodec.buildIpv4UdpPacket(
        byteArrayOf(10, 0, 0, 2), byteArrayOf(10, 0, 0, 1), 40000, 53,
        buildSampleDnsQuery("www.example.org", 1)
    )

    @Test
    fun malformedPacketsAreIgnored() {
        val packet = packet()
        for (i in 0 until packet.size) assertNull(DnsPacketCodec.parseIpUdpDns(packet, i))
        assertNull(DnsPacketCodec.parseIpUdpDns(packet, packet.size + 1))
        assertNull(DnsPacketCodec.parseIpUdpDns(packet.clone().apply { this[6] = 0x20 }))
        assertNull(DnsPacketCodec.parseIpUdpDns(packet.clone().apply { this[33] = 2 }))
        assertNull(DnsPacketCodec.parseIpUdpDns(packet.clone().apply { this[40] = 64 }))
        assertNull(DnsPacketCodec.parseIpUdpDns(packet.clone().apply { this[40] = 0xc0.toByte() }))
    }

    @Test
    fun cacheAgesAnswersScopesResolversAndRewritesIdsWithoutMutation() {
        val q = DnsPacketCodec.parseIpUdpDns(packet())!!
        val key = DnsCache.Key("first", q.dnsPayload.toByteString(2, q.dnsPayload.size - 2))
        val answer = q.dnsPayload.clone().apply {
            this[2] = 0x81.toByte()
            this[7] = 1
        } + byteArrayOf(0xc0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 5, 0, 4, 1, 2, 3, 4)
        assertTrue(DnsCache.matches(q, answer))
        assertFalse(DnsCache.matches(q, answer.clone().apply { this[0]++ }))
        var now = 0L
        val cache = DnsCache(2) { now }
        val end = q.questionEndOffset
        cache.put(key, end, answer)
        now = 2_000_000_000L
        val hit = cache.get(key)!!
        assertEquals(3, hit[end + 9].toInt())
        assertEquals(5, answer[end + 9].toInt())
        val wrapped = DnsPacketCodec.wrapDnsResponsePacket(q.copy(transactionId = 42), hit)
        assertEquals(42, DnsPacketCodec.readU16(wrapped, 28))
        assertEquals(q.transactionId, DnsPacketCodec.readU16(hit, 0))
        assertNull(cache.get(key.copy(resolver = "second")))
        now = 5_000_000_000L
        assertNull(cache.get(key))
        for (bad in listOf(answer.copyOf(answer.size - 1), answer.clone().apply { this[end + 9] = 0 },
            answer.clone().apply { this[2] = 0x83.toByte() }, DnsPacketCodec.buildFailureDnsResponse(q))) {
            cache.put(key, end, bad)
            assertNull(cache.get(key))
        }
    }
}
