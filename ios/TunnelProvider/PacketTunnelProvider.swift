import Foundation
import NetworkExtension

class PacketTunnelProvider: NEPacketTunnelProvider {

    private let ruleStore = RuleStore()
    private let dohSession: URLSession = {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = 4
        return URLSession(configuration: cfg)
    }()
    private let upstreamDohUrl = URL(string: "https://1.1.1.1/dns-query")!
    private let queue = DispatchQueue(label: "dev.linktune.tunnel")
    private let defaults = UserDefaults(suiteName: RuleStore.appGroupId) ?? .standard
    private var pending = 0
    private var isRunning = false

    override func startTunnel(options: [String: NSObject]?, completionHandler: @escaping (Error?) -> Void) {
        ruleStore.loadFromDiskOrDefaults()

        let settings = NEPacketTunnelNetworkSettings(tunnelRemoteAddress: "198.18.0.1")
        let ipv4 = NEIPv4Settings(addresses: ["198.18.0.2"], subnetMasks: ["255.255.255.255"])
        ipv4.includedRoutes = [NEIPv4Route(destinationAddress: "198.18.0.1", subnetMask: "255.255.255.255")]
        settings.ipv4Settings = ipv4

        let dns = NEDNSSettings(servers: ["198.18.0.1"])
        dns.matchDomains = [""]
        settings.dnsSettings = dns
        settings.mtu = 1500

        setTunnelNetworkSettings(settings) { [weak self] error in
            if let error {
                completionHandler(error)
                return
            }
            self?.queue.async {
                self?.isRunning = true
                self?.readPacketsLoop()
            }
            completionHandler(nil)
        }
    }

    override func stopTunnel(with reason: NEProviderStopReason, completionHandler: @escaping () -> Void) {
        queue.async {
            self.isRunning = false
            self.dohSession.invalidateAndCancel()
            completionHandler()
        }
    }

    private func readPacketsLoop() {
        packetFlow.readPackets { [weak self] packets, protocols in
            self?.queue.async {
                guard let self, self.isRunning else { return }
                for (packet, proto) in zip(packets, protocols) where proto.int32Value == AF_INET {
                    if let query = DnsWireCodec.parseIpv4UdpDns(packet) {
                        self.handleDnsQuery(query, proto: proto)
                    }
                }
                self.readPacketsLoop()
            }
        }
    }

    private func handleDnsQuery(_ query: DnsWireCodec.ParsedQuery, proto: NSNumber) {
        func reply(_ data: Data) {
            let packet = DnsWireCodec.wrapIpv4UdpResponse(for: query, dnsResponse: data)
            self.packetFlow.writePackets([packet], withProtocols: [proto])
        }
        if ruleStore.isBlocked(query.domain) {
            reply(DnsWireCodec.errorResponse(for: query, blocked: true))
            defaults.set(defaults.integer(forKey: "lt_blocked_count") + 1, forKey: "lt_blocked_count")
            return
        }
        guard pending < 64 else {
            reply(DnsWireCodec.errorResponse(for: query, blocked: false))
            return
        }
        pending += 1
        var req = URLRequest(url: upstreamDohUrl)
        req.httpMethod = "POST"
        req.setValue("application/dns-message", forHTTPHeaderField: "Content-Type")
        req.setValue("application/dns-message", forHTTPHeaderField: "Accept")
        req.httpBody = query.dnsPayload

        dohSession.dataTask(with: req) { data, response, _ in
            self.queue.async {
                self.pending -= 1
                guard self.isRunning else { return }
                guard let data, (query.questionEndOffset...4096).contains(data.count),
                      (response as? HTTPURLResponse)?.statusCode == 200,
                      data[2] & 0x80 != 0, data.prefix(2) == query.dnsPayload.prefix(2),
                      data[12..<query.questionEndOffset] == query.dnsPayload[12..<query.questionEndOffset] else {
                    reply(DnsWireCodec.errorResponse(for: query, blocked: false))
                    return
                }
                reply(data)
            }
        }.resume()
    }
}
