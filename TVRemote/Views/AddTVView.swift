import Network
import SwiftUI

/// Finds a TV and pairs with it.
struct AddTVView: View {
    private struct Target: Equatable {
        var name: String
        var host: String
        var serviceName: String?
    }

    @Environment(TVController.self) private var tv
    @Environment(AppSettings.self) private var settings
    @Environment(\.dismiss) private var dismiss
    @State private var discovery = TVDiscovery()
    @State private var pairing = PairingController()
    @State private var target: Target?
    @State private var resolving: TVDiscovery.Found?
    @State private var unresolved: String?
    @State private var address = ""
    @State private var code = ""
    @FocusState private var isCodeFocused: Bool

    var body: some View {
        NavigationStack {
            Group {
                if let target { pairingForm(target) } else { tvList }
            }
            .navigationTitle(target?.name ?? "Add a TV")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
        }
        .onAppear { discovery.start() }
        .onDisappear {
            discovery.stop()
            pairing.cancel()
        }
        .onChange(of: pairing.phase) { _, phase in
            switch phase {
            case .enteringCode: isCodeFocused = true
            case .paired: finish()
            default: break
            }
        }
    }

    private var tvList: some View {
        List {
            Section {
                ForEach(discovery.found) { found in
                    Button { choose(found) } label: {
                        HStack {
                            Label(found.name, systemImage: "tv")
                            Spacer()
                            if resolving == found { ProgressView() }
                        }
                    }
                    .disabled(resolving != nil)
                }
                if discovery.found.isEmpty {
                    HStack(spacing: 12) {
                        ProgressView()
                        Text("Looking for TVs…").foregroundStyle(.secondary)
                    }
                }
            } header: {
                Text("On this Wi-Fi")
            } footer: {
                if let unresolved {
                    Text("Couldn't get the address of \(unresolved). Enter it below instead.")
                } else if discovery.isBlocked {
                    Text("If no TV appears, allow Local Network access for TV Remote in the iPhone's Settings app.")
                }
            }
            Section {
                TextField("192.168.1.20", text: $address)
                    .keyboardType(.decimalPad)
                    .accessibilityIdentifier("address")
                Button("Connect") {
                    pair(with: Target(name: "TV", host: trimmedAddress))
                }
                .disabled(IPv4Address(trimmedAddress) == nil)
            } header: {
                Text("Or enter its IP address")
            } footer: {
                Text("On the TV: AppSettings › Network & Internet › your Wi-Fi network.")
            }
        }
    }

    private var trimmedAddress: String {
        // Some regions' number pads have a comma in place of the full stop.
        address.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")
    }

    private func pairingForm(_ target: Target) -> some View {
        Form {
            switch pairing.phase {
            case .connecting, .paired:
                progress("Connecting…")
            case .checking:
                progress("Pairing…")
            case .enteringCode:
                Section {
                    TextField("Code", text: $code)
                        .font(.title.monospaced())
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                        .keyboardType(.asciiCapable)
                        .focused($isCodeFocused)
                        .accessibilityIdentifier("code")
                        .onChange(of: code) { _, new in
                            let cleaned = String(new.uppercased().filter(\.isHexDigit).prefix(6))
                            if cleaned != new {
                                code = cleaned
                            } else if new.count == 6 {
                                pairing.submit(code: new)
                            }
                        }
                } footer: {
                    if pairing.codeWasWrong {
                        Text("That code doesn't match the one on the TV. Check it and try again.").foregroundStyle(.red)
                    } else {
                        Text("Enter the 6-character code shown on the TV.")
                    }
                }
            case .failed(let message):
                Section {
                    Text(message)
                    Button("Try again") { pair(with: target) }
                    Button("Choose another TV") { self.target = nil }
                }
            }
        }
    }

    private func progress(_ text: String) -> some View {
        HStack(spacing: 12) {
            ProgressView()
            Text(text)
        }
    }

    private func choose(_ found: TVDiscovery.Found) {
        resolving = found
        unresolved = nil
        Task {
            let host = await TVDiscovery.resolve(found.endpoint)
            resolving = nil
            if let host {
                pair(with: Target(name: found.name, host: host, serviceName: found.name))
            } else {
                unresolved = found.name
            }
        }
    }

    private func pair(with target: Target) {
        code = ""
        self.target = target
        pairing.start(host: target.host)
    }

    private func finish() {
        guard let target else { return }
        tv.select(settings.add(name: target.name, host: target.host, serviceName: target.serviceName))
        dismiss()
    }
}
