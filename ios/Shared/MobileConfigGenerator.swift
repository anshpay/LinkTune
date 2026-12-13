import Foundation

public enum DnsProfilePreset: String, CaseIterable, Identifiable {
    case allInOne = "all_in_one"
    case adguard = "adguard"
    case mullvad = "mullvad"
    case controld = "controld"
    case nextdns = "nextdns"
    case custom = "custom"

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .allInOne: return "All-in-One (AdGuard + Mullvad + ControlD)"
        case .adguard: return "AdGuard DNS"
        case .mullvad: return "Mullvad Adblock"
        case .controld: return "ControlD Ads & Trackers"
        case .nextdns: return "NextDNS (Custom ID)"
        case .custom: return "Custom DoH URL"
        }
    }
}

public enum MobileConfigGenerator {

    public struct DnsPayloadSpec {
        public let idSuffix: String
        public let displayName: String
        public let serverUrl: String
        public let serverAddresses: [String]
    }

    public static let builtInPayloads: [DnsPayloadSpec] = [
        DnsPayloadSpec(
            idSuffix: "adguard",
            displayName: "LinkTune DNS (AdGuard)",
            serverUrl: "https://dns.adguard-dns.com/dns-query",
            serverAddresses: ["94.140.14.14", "94.140.15.15", "2a10:50c0::ad1:ff", "2a10:50c0::ad2:ff"]
        ),
        DnsPayloadSpec(
            idSuffix: "mullvad",
            displayName: "LinkTune DNS (Mullvad)",
            serverUrl: "https://adblock.dns.mullvad.net/dns-query",
            serverAddresses: ["194.242.2.3", "2a07:e340::3"]
        ),
        DnsPayloadSpec(
            idSuffix: "controld",
            displayName: "LinkTune DNS (ControlD)",
            serverUrl: "https://freedns.controld.com/p2",
            serverAddresses: ["76.76.2.2", "76.76.10.2", "2606:1a40::2", "2606:1a40:1::2"]
        )
    ]

    public static func generateAllInOneXml() -> String {
        generateXml(
            profileName: "LinkTune Shield",
            payloads: builtInPayloads
        )
    }

    public static func generateXmlForPreset(_ preset: DnsProfilePreset, customInput: String = "") -> String {
        switch preset {
        case .allInOne:
            return generateAllInOneXml()
        case .adguard:
            return generateXml(profileName: "LinkTune Shield", payloads: [builtInPayloads[0]])
        case .mullvad:
            return generateXml(profileName: "LinkTune Shield", payloads: [builtInPayloads[1]])
        case .controld:
            return generateXml(profileName: "LinkTune Shield", payloads: [builtInPayloads[2]])
        case .nextdns:
            let cleanId = customInput.trimmingCharacters(in: .whitespacesAndNewlines)
            let id = cleanId.isEmpty ? "000000" : cleanId
            let spec = DnsPayloadSpec(
                idSuffix: "nextdns",
                displayName: "LinkTune DNS (NextDNS)",
                serverUrl: "https://dns.nextdns.io/\(id)",
                serverAddresses: ["45.90.28.0", "45.90.30.0", "2a07:a8c0::", "2a07:a8c1::"]
            )
            return generateXml(profileName: "LinkTune Shield (NextDNS)", payloads: [spec])
        case .custom:
            let url = customInput.trimmingCharacters(in: .whitespacesAndNewlines)
            let spec = DnsPayloadSpec(
                idSuffix: "custom",
                displayName: "LinkTune DNS (Custom)",
                serverUrl: url.isEmpty ? "https://dns.adguard-dns.com/dns-query" : url,
                serverAddresses: []
            )
            return generateXml(profileName: "LinkTune Shield (Custom)", payloads: [spec])
        }
    }

    public static func generateXml(profileName: String, payloads: [DnsPayloadSpec]) -> String {
        let rootUUID = UUID().uuidString.uppercased()
        let payloadDicts = payloads.map { spec -> String in
            let payloadUUID = UUID().uuidString.uppercased()
            let addressesXml = spec.serverAddresses.isEmpty ? "" : """
                        <key>ServerAddresses</key>
                        <array>
                \(spec.serverAddresses.map { "            <string>\(xmlEscape($0))</string>" }.joined(separator: "\n"))
                        </array>
                """
            return """
                    <dict>
                        <key>DNSSettings</key>
                        <dict>
                            <key>DNSProtocol</key>
                            <string>HTTPS</string>
                            <key>ServerURL</key>
                            <string>\(xmlEscape(spec.serverUrl))</string>
            \(addressesXml)
                        </dict>
                        <key>OnDemandRules</key>
                        <array>
                            <dict>
                                <key>Action</key>
                                <string>EvaluateConnection</string>
                                <key>ActionParameters</key>
                                <array>
                                    <dict>
                                        <key>DomainAction</key>
                                        <string>NeverConnect</string>
                                        <key>Domains</key>
                                        <array>
                                            <string>captive.apple.com</string>
                                            <string>connectivitycheck.gstatic.com</string>
                                            <string>local</string>
                                        </array>
                                    </dict>
                                </array>
                            </dict>
                            <dict>
                                <key>Action</key>
                                <string>Connect</string>
                            </dict>
                        </array>
                        <key>PayloadDescription</key>
                        <string>System-wide encrypted DNS ad and tracker protection without VPN overhead.</string>
                        <key>PayloadDisplayName</key>
                        <string>\(xmlEscape(spec.displayName))</string>
                        <key>PayloadIdentifier</key>
                        <string>dev.linktune.ios.dns.\(spec.idSuffix).\(payloadUUID)</string>
                        <key>PayloadType</key>
                        <string>com.apple.dnsSettings.managed</string>
                        <key>PayloadUUID</key>
                        <string>\(payloadUUID)</string>
                        <key>PayloadVersion</key>
                        <integer>1</integer>
                    </dict>
            """
        }.joined(separator: "\n")

        return """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0">
        <dict>
            <key>PayloadContent</key>
            <array>
        \(payloadDicts)
            </array>
            <key>PayloadDescription</key>
            <string>Encrypted DNS settings for LinkTune. Review the provider in Settings before use.</string>
            <key>PayloadDisplayName</key>
            <string>\(xmlEscape(profileName))</string>
            <key>PayloadIdentifier</key>
            <string>dev.linktune.ios.profile.allinone</string>
            <key>PayloadRemovalDisallowed</key>
            <false/>
            <key>PayloadType</key>
            <string>Configuration</string>
            <key>PayloadUUID</key>
            <string>\(rootUUID)</string>
            <key>PayloadVersion</key>
            <integer>1</integer>
        </dict>
        </plist>
        """
    }

    private static func xmlEscape(_ s: String) -> String {
        s.replacingOccurrences(of: "&", with: "&amp;")
            .replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;")
            .replacingOccurrences(of: "\"", with: "&quot;")
    }
}
