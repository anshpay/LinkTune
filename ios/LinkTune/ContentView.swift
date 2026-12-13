import SwiftUI
import SafariServices

struct ContentView: View {
    @StateObject private var vpn = VpnController()
    @State private var safariEnabled: Bool = false
    @Environment(\.scenePhase) private var phase
    @State private var ruleCount: Int = 0
    @State private var isSyncing: Bool = false
    @State private var statusBanner: String?
    @State private var showSettings: Bool = false

    // Optional advanced overrides
    @State private var selectedPreset: DnsProfilePreset = .allInOne
    @State private var customInput: String = ""
    @State private var allowlist: [String] = []
    @State private var newAllowDomain: String = ""

    @State private var ruleStore = RuleStore()
    @State private var profileServer = LocalProfileServer()

    private var safariExtensionId: String {
        #if LINKTUNE_FULL_VPN
        return "dev.linktune.ios.vpn.safari-blocker"
        #else
        return "dev.linktune.ios.safari-blocker"
        #endif
    }

    private var isProtected: Bool {
        vpn.isVpnAvailable ? vpn.isVpnActive : safariEnabled
    }

    var body: some View {
        ZStack {
            Color(red: 0.043, green: 0.055, blue: 0.078).ignoresSafeArea()

            VStack {
                // Minimal Top Bar
                HStack {
                    Text("LinkTune")
                        .font(.title2.bold())
                        .foregroundColor(.white)
                    Spacer()
                    Button(action: { showSettings = true }) {
                        Image(systemName: "gearshape.fill")
                            .font(.system(size: 18))
                            .foregroundColor(.gray)
                            .padding(10)
                            .background(Color.white.opacity(0.06))
                            .clipShape(Circle())
                    }
                }
                .padding(.horizontal, 22)
                .padding(.top, 14)

                Spacer()

                VStack(spacing: 22) {
                    Button(action: primaryAction) {
                        ZStack {
                            Circle()
                                .fill(
                                    RadialGradient(
                                        colors: [(isProtected ? Color.green : Color.cyan).opacity(0.28), .clear],
                                        center: .center,
                                        startRadius: 20,
                                        endRadius: 110
                                    )
                                )
                                .frame(width: 210, height: 210)

                            Circle()
                                .fill(Color(red: 0.08, green: 0.10, blue: 0.14))
                                .frame(width: 154, height: 154)
                                .overlay(
                                    Circle()
                                        .stroke(isProtected ? Color.green : Color.white.opacity(0.2), lineWidth: 3)
                                )

                            VStack(spacing: 6) {
                                Image(systemName: "power")
                                    .font(.system(size: 46, weight: .semibold))
                                    .foregroundColor(isProtected ? .green : .white)
                                Text(primaryButtonLabel)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(isProtected ? .green : .gray)
                            }
                        }
                    }
                    .disabled(vpn.busy)

                    VStack(spacing: 6) {
                        Text(vpn.isVpnAvailable ? "Local DNS filter" : "Encrypted DNS profile")
                            .font(.title3.weight(.semibold))
                            .foregroundColor(.white)

                        Text(subtitleText)
                            .font(.caption)
                            .foregroundColor(.gray)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 36)
                    }
                }

                Spacer()

                // Compact live status strip
                HStack(spacing: 12) {
                    if vpn.isVpnAvailable {
                        miniStat(label: "Blocked", value: "\(vpn.blockedCount)", color: .green)
                    } else {
                        miniStat(label: "System DNS", value: "Settings", color: .cyan)
                    }
                    miniStat(label: "Safari", value: safariEnabled ? "Active" : "Optional", color: safariEnabled ? .green : .gray)
                    if vpn.isVpnAvailable { miniStat(label: "Rules", value: formatCompact(ruleCount), color: .white) }
                }
                .padding(.horizontal, 22)

                if let statusBanner {
                    Text(statusBanner)
                        .font(.caption2)
                        .foregroundColor(.cyan)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                        .padding(.top, 8)
                }

                Spacer().frame(height: 24)
            }
        }
        .sheet(isPresented: $showSettings) {
            settingsSheet
        }
        .onChange(of: phase) { phase in
            if phase == .active {
                checkSafariStatus()
                vpn.refreshBlockedCount()
            }
        }
        .task {
            checkSafariStatus()
            guard vpn.isVpnAvailable else { return }
            vpn.refreshBlockedCount()
            let store = ruleStore
            await Task.detached { store.loadFromDiskOrDefaults() }.value
            ruleCount = store.ruleCount
            allowlist = store.getAllowlist()
            if ruleCount < 500 { syncFiltersSilently() }
        }
    }

    private var primaryButtonLabel: String {
        vpn.isVpnAvailable ? (vpn.isVpnActive ? "STOP" : "START") : "SET UP"
    }

    private var subtitleText: String {
        vpn.isVpnAvailable ? vpn.statusText : "Download the profile, then install and verify it in Settings."
    }

    private func primaryAction() {
        if vpn.isVpnAvailable {
            vpn.toggleVpn()
            reloadSafariRules()
        } else {
            installProfile(preset: selectedPreset)
            reloadSafariRules()
        }
    }

    private var settingsSheet: some View {
        NavigationView {
            List {
                Section("DNS Profile") {
                    Picker("Profile", selection: $selectedPreset) {
                        ForEach(DnsProfilePreset.allCases) { p in
                            Text(p.title).tag(p)
                        }
                    }
                    if selectedPreset == .nextdns || selectedPreset == .custom {
                        TextField(
                            selectedPreset == .nextdns ? "NextDNS ID (e.g. a1b2c3)" : "https://dns.example.com/dns-query",
                            text: $customInput
                        )
                        .textInputAutocapitalization(.never)
                        .disableAutocorrection(true)
                    }
                    Button("Install Selected DNS Profile") {
                        installProfile(preset: selectedPreset)
                    }
                }

                if vpn.isVpnAvailable {
                    Section("VPN filters · reconnect after changes") {
                        Button(action: syncFiltersSilently) {
                            HStack {
                                if isSyncing {
                                    ProgressView().padding(.trailing, 6)
                                    Text("Updating rules…")
                                } else {
                                    Text("Update Filter Lists (\(formatCompact(ruleCount)) rules)")
                                }
                            }
                        }
                        .disabled(isSyncing)

                    }

                    Section("Custom Allowlist") {
                        HStack {
                            TextField("example.com", text: $newAllowDomain)
                                .textInputAutocapitalization(.never)
                                .disableAutocorrection(true)
                            Button("Add") {
                                let d = newAllowDomain.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                                if d.contains(".") && !allowlist.contains(d) {
                                    allowlist.append(d)
                                    allowlist.sort()
                                    ruleStore.saveAllowlist(allowlist)
                                    newAllowDomain = ""
                                }
                            }
                        }
                        ForEach(allowlist, id: \.self) { dom in
                            Text(dom)
                        }
                        .onDelete { idx in
                            allowlist.remove(atOffsets: idx)
                            ruleStore.saveAllowlist(allowlist)
                        }
                    }
                }
                Button("Reload Safari Blocker") { reloadSafariRules() }
            }
            .navigationTitle("Advanced")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { showSettings = false }
                }
            }
        }
    }

    private func miniStat(label: String, value: String, color: Color) -> some View {
        VStack(spacing: 3) {
            Text(value).font(.headline).foregroundColor(color)
            Text(label).font(.caption2).foregroundColor(.gray)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 12)
        .background(Color(red: 0.08, green: 0.10, blue: 0.14))
        .cornerRadius(14)
    }

    private func installProfile(preset: DnsProfilePreset) {
        let input = customInput.trimmingCharacters(in: .whitespacesAndNewlines)
        if preset == .custom && (URL(string: input)?.scheme != "https" || URL(string: input)?.host == nil) {
            statusBanner = "Enter a valid HTTPS resolver URL."
            return
        }
        if preset == .nextdns && (input.isEmpty || !input.allSatisfy({ $0.isHexDigit })) {
            statusBanner = "Enter a valid NextDNS ID."
            return
        }
        let xml = MobileConfigGenerator.generateXmlForPreset(preset, customInput: customInput)
        profileServer.startAndServe(xml: xml) { url in
            guard let url else {
                statusBanner = "Could not prepare the profile. Try again."
                return
            }
            statusBanner = "Tap Allow in Safari → Settings → VPN & Device Management → LinkTune Shield → Install."
            UIApplication.shared.open(url)
        }
    }

    private func checkSafariStatus() {
        SFContentBlockerManager.getStateOfContentBlocker(withIdentifier: safariExtensionId) { state, _ in
            DispatchQueue.main.async {
                self.safariEnabled = state?.isEnabled ?? false
            }
        }
    }

    private func reloadSafariRules() {
        SFContentBlockerManager.reloadContentBlocker(withIdentifier: safariExtensionId) { _ in
            DispatchQueue.main.async { self.checkSafariStatus() }
        }
    }

    private func syncFiltersSilently() {
        isSyncing = true
        Task {
            defer { isSyncing = false }
            do {
                ruleCount = try await ruleStore.syncRemoteList()
                statusBanner = "Rules saved. Reconnect the VPN to apply them."
            } catch {
                statusBanner = "Update failed. Previous rules are still available."
            }
        }
    }

    private func formatCompact(_ n: Int) -> String {
        n >= 1000 ? "\(n / 1000)k" : "\(n)"
    }
}
