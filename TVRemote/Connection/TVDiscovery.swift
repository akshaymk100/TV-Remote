import Foundation
import Network
import Observation

/// Finds Android TVs on the Wi-Fi network with Bonjour.
@MainActor
@Observable
final class TVDiscovery {
    struct Found: Identifiable, Hashable {
        let name: String
        let endpoint: NWEndpoint
        var id: String { name }
    }

    nonisolated static let serviceType = "_androidtvremote2._tcp"

    private(set) var found: [Found] = []
    /// iOS blocks the search until the person allows access to the local network.
    private(set) var isBlocked = false

    @ObservationIgnored private var browser: NWBrowser?

    func start() {
        guard browser == nil else { return }
        let browser = NWBrowser(for: .bonjour(type: Self.serviceType, domain: nil), using: .tcp)
        browser.stateUpdateHandler = { [weak self] state in
            MainActor.assumeIsolated {
                if case .waiting = state { self?.isBlocked = true } else { self?.isBlocked = false }
            }
        }
        browser.browseResultsChangedHandler = { [weak self] results, _ in
            MainActor.assumeIsolated {
                self?.found = results.compactMap { result in
                    guard case .service(let name, _, _, _) = result.endpoint else { return nil }
                    return Found(name: name, endpoint: result.endpoint)
                }
                .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
            }
        }
        browser.start(queue: .main)
        self.browser = browser
    }

    func stop() {
        browser?.cancel()
        browser = nil
    }

    static func endpoint(forService name: String) -> NWEndpoint {
        .service(name: name, type: serviceType, domain: "local.", interface: nil)
    }

    /// Looks up a TV's IP address, which pairing needs because it uses a port Bonjour doesn't announce.
    static func resolve(_ endpoint: NWEndpoint) async -> String? {
        let parameters = NWParameters.tcp
        parameters.prohibitedInterfaceTypes = [.cellular]
        (parameters.defaultProtocolStack.internetProtocol as? NWProtocolIP.Options)?.version = .v4
        let connection = NWConnection(to: endpoint, using: parameters)

        let states = AsyncStream<NWConnection.State> { continuation in
            connection.stateUpdateHandler = { continuation.yield($0) }
            connection.start(queue: .main)
        }
        let timeout = Task {
            try await Task.sleep(for: .seconds(6))
            connection.cancel()
        }
        defer {
            timeout.cancel()
            connection.cancel()
        }
        for await state in states {
            switch state {
            case .ready: return connection.currentPath?.remoteEndpoint?.hostAddress
            case .failed, .cancelled: return nil
            default: continue
            }
        }
        return nil
    }
}
