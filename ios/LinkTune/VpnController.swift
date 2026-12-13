import Combine
import Foundation
#if LINKTUNE_FULL_VPN
import NetworkExtension
#endif

@MainActor
final class VpnController: ObservableObject {
    @Published var isVpnActive = false
    @Published var statusText = "Inactive"
    @Published var blockedCount = 0
    @Published var busy = false

    #if LINKTUNE_FULL_VPN
    let isVpnAvailable = true
    private var manager: NETunnelProviderManager?
    private var observation: AnyCancellable?
    #else
    let isVpnAvailable = false
    #endif

    init() {
        #if LINKTUNE_FULL_VPN
        busy = true
        Task {
            defer { busy = false }
            do {
                let managers = try await NETunnelProviderManager.loadAllFromPreferences()
                if let existing = managers.first { observe(existing) }
            } catch { statusText = error.localizedDescription }
        }
        #endif
    }

    func refreshBlockedCount() {
        guard isVpnAvailable else { return }
        let defaults = UserDefaults(suiteName: RuleStore.appGroupId) ?? .standard
        blockedCount = defaults.integer(forKey: "lt_blocked_count")
    }

    func toggleVpn() {
        #if LINKTUNE_FULL_VPN
        guard !busy else { return }
        busy = true
        Task {
            defer { busy = false }
            do {
                let mgr = manager ?? NETunnelProviderManager()
                if mgr.connection.status == .connected || mgr.connection.status == .connecting {
                    mgr.connection.stopVPNTunnel()
                    return
                }
                if manager == nil || !mgr.isEnabled {
                    let proto = NETunnelProviderProtocol()
                    proto.providerBundleIdentifier = "dev.linktune.ios.vpn.tunnel"
                    proto.serverAddress = "LinkTune Local"
                    mgr.protocolConfiguration = proto
                    mgr.localizedDescription = "LinkTune"
                    mgr.isEnabled = true
                    try await mgr.saveToPreferences()
                    try await mgr.loadFromPreferences()
                    observe(mgr)
                }
                try mgr.connection.startVPNTunnel()
                syncStatus()
            } catch { statusText = error.localizedDescription }
        }
        #endif
    }

    #if LINKTUNE_FULL_VPN
    private func observe(_ mgr: NETunnelProviderManager) {
        manager = mgr
        observation = NotificationCenter.default.publisher(for: .NEVPNStatusDidChange, object: mgr.connection)
            .receive(on: DispatchQueue.main)
            .sink { [weak self] _ in self?.syncStatus() }
        syncStatus()
    }

    private func syncStatus() {
        let status = manager?.connection.status
        isVpnActive = status == .connected
        switch status {
        case .connected: statusText = "Local DNS filtering is active"
        case .connecting, .reasserting: statusText = "Connecting…"
        case .disconnecting: statusText = "Disconnecting…"
        default: statusText = "Inactive"
        }
        refreshBlockedCount()
    }
    #endif
}
