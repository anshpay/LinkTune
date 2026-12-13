import Foundation

/// DNS rules shared by the VPN app and its packet tunnel.
public final class RuleStore {
    public static let appGroupId = "group.dev.linktune.ios"

    private let lock = NSLock()
    private var blockedDomains = Set<String>()
    private var allowedDomains = Set<String>()

    public init() {}

    public var ruleCount: Int {
        lock.lock()
        defer { lock.unlock() }
        return blockedDomains.count
    }

    public static func sharedContainerDirectory() -> URL {
        if let groupUrl = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: appGroupId) {
            return groupUrl
        }
        return FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
            .appendingPathComponent("LinkTune", isDirectory: true)
    }

    public static func domainsCacheUrl() -> URL {
        let dir = sharedContainerDirectory()
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("domains.txt")
    }

    public static func allowlistCacheUrl() -> URL {
        let dir = sharedContainerDirectory()
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("allowlist.txt")
    }

    public func isBlocked(_ rawHost: String) -> Bool {
        var host = rawHost.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        while host.hasSuffix(".") { host.removeLast() }
        guard !host.isEmpty else { return false }

        lock.lock()
        defer { lock.unlock() }

        if matchesSet(host, allowedDomains) { return false }
        return matchesSet(host, blockedDomains)
    }

    private func matchesSet(_ host: String, _ set: Set<String>) -> Bool {
        if set.contains(host) { return true }
        var idx = host.firstIndex(of: ".")
        while let dot = idx {
            let next = host.index(after: dot)
            if next >= host.endIndex { break }
            let suffix = String(host[next...])
            if set.contains(suffix) { return true }
            idx = host[next...].firstIndex(of: ".")
        }
        return false
    }

    public func loadFromDiskOrDefaults() {
        var blocked = Set(DefaultRules.domains)
        var allowed = Set<String>()

        if let text = try? String(contentsOf: Self.domainsCacheUrl(), encoding: .utf8) {
            for line in text.split(separator: "\n") {
                let d = line.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if d.contains(".") { blocked.insert(d) }
            }
        }
        if let allowText = try? String(contentsOf: Self.allowlistCacheUrl(), encoding: .utf8) {
            for line in allowText.split(separator: "\n") {
                let d = line.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if d.contains(".") { allowed.insert(d) }
            }
        }

        lock.lock()
        self.blockedDomains = blocked
        self.allowedDomains = allowed
        lock.unlock()
    }

    public func saveAllowlist(_ domains: [String]) {
        let clean = domains.map { $0.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }.filter { $0.contains(".") }
        try? clean.joined(separator: "\n").write(to: Self.allowlistCacheUrl(), atomically: true, encoding: .utf8)
        lock.lock()
        allowedDomains = Set(clean)
        lock.unlock()
    }

    public func getAllowlist() -> [String] {
        lock.lock()
        defer { lock.unlock() }
        return allowedDomains.sorted()
    }

    public func syncRemoteList() async throws -> Int {
        let url = URL(string: "https://small.oisd.nl/domainswild2")!
        let (data, response) = try await URLSession.shared.data(for: URLRequest(url: url, timeoutInterval: 25))
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              (100_000...6_000_000).contains(data.count),
              let text = String(data: data, encoding: .utf8) else { throw URLError(.badServerResponse) }
        var collected = Set(DefaultRules.domains)
        for line in text.split(whereSeparator: { $0.isNewline }) where !line.hasPrefix("#") {
            let domain = line.lowercased()
            if isValidDomain(domain) { collected.insert(domain) }
        }
        guard collected.count > 1_000 else { throw URLError(.cannotParseResponse) }
        try collected.joined(separator: "\n").write(to: Self.domainsCacheUrl(), atomically: true, encoding: .utf8)
        publish(collected)
        return collected.count
    }

    private func publish(_ domains: Set<String>) {
        lock.lock()
        blockedDomains = domains
        lock.unlock()
    }

    private func isValidDomain(_ d: String) -> Bool {
        guard d.count >= 3, d.count <= 253, d.contains(".") else { return false }
        return d.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "." || $0 == "-") }
    }
}
