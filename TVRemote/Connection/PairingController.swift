import AndroidTVKit
import CryptoKit
import Foundation
import Network
import Observation

/// Runs one pairing attempt with a TV.
@MainActor
@Observable
final class PairingController {
    enum Phase: Equatable {
        case connecting
        case enteringCode
        case checking
        case paired
        case failed(String)
    }

    private(set) var phase = Phase.connecting
    /// Set when the code was mistyped and can be entered again.
    private(set) var codeWasWrong = false

    @ObservationIgnored private var channel: TLSChannel?
    @ObservationIgnored private var session = PairingSession()
    @ObservationIgnored private var timeout: Task<Void, Never>?

    func start(host: String) {
        cancel()
        phase = .connecting
        codeWasWrong = false
        session = PairingSession()
        do {
            channel = TLSChannel(
                to: .hostPort(host: NWEndpoint.Host(host), port: 6467),
                identity: try ClientIdentity.shared.get()
            ) { [weak self] in self?.handle($0) }
            failAfterTimeout()
        } catch {
            phase = .failed(error.localizedDescription)
        }
    }

    func submit(code text: String) {
        guard phase == .enteringCode, let server = channel?.serverKey,
              let client = try? ClientIdentity.shared.get().publicKey
        else { return }
        let hash: (Data) -> Data = { Data(SHA256.hash(data: $0)) }
        guard let secret = PairingCode(text)?.secret(client: client, server: server, sha256: hash) else {
            codeWasWrong = true
            return
        }
        codeWasWrong = false
        phase = .checking
        channel?.send(session.submit(secret: secret))
        failAfterTimeout()
    }

    func cancel() {
        timeout?.cancel()
        channel?.close()
        channel = nil
    }

    private func handle(_ event: TLSChannel.Event) {
        switch event {
        case .ready:
            guard let name = try? ClientIdentity.shared.get().publicKey.phoneName else { return }
            channel?.send(session.start(clientName: name))
        case .received(let data):
            for event in session.receive(data) { handle(event) }
        case .closed:
            fail(phase == .connecting
                ? "Couldn't reach the TV. Check that it's on and on the same Wi-Fi as this phone."
                : "The TV ended pairing. Try again to get a new code.")
        }
    }

    private func handle(_ event: PairingSession.Event) {
        switch event {
        case .send(let data):
            channel?.send(data)
        case .codeRequested:
            timeout?.cancel()
            phase = .enteringCode
        case .paired:
            cancel()
            phase = .paired
        case .failed:
            fail("The TV didn't accept the pairing. Try again to get a new code.")
        }
    }

    private func fail(_ message: String) {
        guard phase != .paired else { return }
        cancel()
        phase = .failed(message)
    }

    private func failAfterTimeout() {
        timeout?.cancel()
        timeout = Task { [weak self] in
            try? await Task.sleep(for: .seconds(10))
            if !Task.isCancelled { self?.fail("The TV didn't answer. Check that it's on and on the same Wi-Fi as this phone.") }
        }
    }
}
