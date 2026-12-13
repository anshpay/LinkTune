import Foundation

/// Fast IPv4 + UDP + DNS wire-format parser and local error responses for NEPacketTunnelProvider.
public enum DnsWireCodec {

    public struct ParsedQuery {
        public let srcIp: Data
        public let dstIp: Data
        public let srcPort: UInt16
        public let dstPort: UInt16
        public let dnsPayload: Data
        public let txId: UInt16
        public let domain: String
        public let qType: UInt16
        public let qClass: UInt16
        public let questionEndOffset: Int
    }

    public static func parseIpv4UdpDns(_ packet: Data) -> ParsedQuery? {
        guard packet.count >= 40 else { return nil }
        let version = packet[0] >> 4
        guard version == 4 else { return nil }
        let ihl = Int(packet[0] & 0x0F) * 4
        guard ihl >= 20, packet.count >= ihl + 8 + 12 else { return nil }
        guard packet[9] == 17 else { return nil } // UDP only

        let srcIp = packet.subdata(in: 12..<16)
        let dstIp = packet.subdata(in: 16..<20)

        let srcPort = readU16(packet, ihl)
        let dstPort = readU16(packet, ihl + 2)
        guard dstPort == 53 else { return nil }

        let udpLen = Int(readU16(packet, ihl + 4))
        let dnsOffset = ihl + 8
        guard ihl + udpLen == packet.count else { return nil }
        let dnsLen = udpLen - 8
        guard dnsLen >= 12 else { return nil }

        let dnsPayload = packet.subdata(in: dnsOffset..<(dnsOffset + dnsLen))
        guard let q = parseQuestion(dnsPayload) else { return nil }

        return ParsedQuery(
            srcIp: srcIp,
            dstIp: dstIp,
            srcPort: srcPort,
            dstPort: dstPort,
            dnsPayload: dnsPayload,
            txId: readU16(dnsPayload, 0),
            domain: q.domain,
            qType: q.qType,
            qClass: q.qClass,
            questionEndOffset: q.endOffset
        )
    }

    private static func parseQuestion(_ dns: Data) -> (domain: String, qType: UInt16, qClass: UInt16, endOffset: Int)? {
        guard dns.count >= 12, readU16(dns, 4) == 1, dns[2] & 0xf8 == 0 else { return nil }
        var labels: [String] = []
        var offset = 12
        while true {
            guard offset < dns.count, offset - 12 < 255 else { return nil }
            let length = Int(dns[offset])
            offset += 1
            if length == 0 { break }
            guard length <= 63, offset + length <= dns.count,
                  let label = String(data: dns[offset..<(offset + length)], encoding: .ascii) else { return nil }
            labels.append(label.lowercased())
            offset += length
        }
        let endAfterName = offset
        guard endAfterName >= 0, endAfterName + 4 <= dns.count else { return nil }
        let qType = readU16(dns, endAfterName)
        let qClass = readU16(dns, endAfterName + 2)
        return (labels.joined(separator: "."), qType, qClass, endAfterName + 4)
    }

    public static func errorResponse(for query: ParsedQuery, blocked: Bool) -> Data {
        var result = Data(query.dnsPayload.prefix(query.questionEndOffset))
        result[2] = 0x80 | (result[2] & 1)
        result[3] = blocked ? 0x83 : 0x82
        result.resetBytes(in: 6..<12)
        return result
    }

    public static func wrapIpv4UdpResponse(for query: ParsedQuery, dnsResponse: Data) -> Data {
        var payload = dnsResponse
        if payload.count >= 2 {
            payload[0] = UInt8((query.txId >> 8) & 0xFF)
            payload[1] = UInt8(query.txId & 0xFF)
        }
        let udpLen = UInt16(8 + payload.count)
        let totalLen = UInt16(20 + Int(udpLen))
        var pkt = Data(count: Int(totalLen))

        pkt[0] = 0x45
        pkt[1] = 0x00
        writeU16(&pkt, 2, totalLen)
        pkt[6] = 0x40
        pkt[8] = 64
        pkt[9] = 17
        pkt.replaceSubrange(12..<16, with: query.dstIp)
        pkt.replaceSubrange(16..<20, with: query.srcIp)
        let checksum = onesComplementChecksum(pkt, offset: 0, length: 20)
        writeU16(&pkt, 10, checksum)

        writeU16(&pkt, 20, query.dstPort)
        writeU16(&pkt, 22, query.srcPort)
        writeU16(&pkt, 24, udpLen)
        writeU16(&pkt, 26, 0)
        pkt.replaceSubrange(28..<Int(totalLen), with: payload)

        let udpCs = ipv4UdpChecksum(srcIp: query.dstIp, dstIp: query.srcIp, pkt: pkt, udpOffset: 20, udpLen: Int(udpLen))
        writeU16(&pkt, 26, udpCs == 0 ? 0xFFFF : udpCs)
        return pkt
    }

    private static func ipv4UdpChecksum(srcIp: Data, dstIp: Data, pkt: Data, udpOffset: Int, udpLen: Int) -> UInt16 {
        var sum: UInt32 = 0
        sum += UInt32(readU16(srcIp, 0)) + UInt32(readU16(srcIp, 2))
        sum += UInt32(readU16(dstIp, 0)) + UInt32(readU16(dstIp, 2))
        sum += 17
        sum += UInt32(udpLen)
        sum += partialChecksum(pkt, offset: udpOffset, length: udpLen)
        return finalizeChecksum(sum)
    }

    private static func onesComplementChecksum(_ data: Data, offset: Int, length: Int) -> UInt16 {
        finalizeChecksum(partialChecksum(data, offset: offset, length: length))
    }

    private static func partialChecksum(_ data: Data, offset: Int, length: Int) -> UInt32 {
        var sum: UInt32 = 0
        var i = offset
        let end = offset + length
        while i + 1 < end {
            sum += (UInt32(data[i]) << 8) | UInt32(data[i + 1])
            i += 2
        }
        if i < end {
            sum += UInt32(data[i]) << 8
        }
        return sum
    }

    private static func finalizeChecksum(_ raw: UInt32) -> UInt16 {
        var sum = raw
        while (sum >> 16) != 0 {
            sum = (sum & 0xFFFF) + (sum >> 16)
        }
        return UInt16(~sum & 0xFFFF)
    }

    private static func readU16(_ data: Data, _ offset: Int) -> UInt16 {
        (UInt16(data[offset]) << 8) | UInt16(data[offset + 1])
    }

    private static func writeU16(_ data: inout Data, _ offset: Int, _ val: UInt16) {
        data[offset] = UInt8((val >> 8) & 0xFF)
        data[offset + 1] = UInt8(val & 0xFF)
    }
}
