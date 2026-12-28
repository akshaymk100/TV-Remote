import AndroidTVKit
import Foundation
import Network
import Security

/// A TLS connection to the TV that presents this phone's certificate.
@MainActor
final class TLSChannel {
    enum Event {
        case ready
        case received(Data)
        /// Sent once, unless the channel was closed with `close()`.
        case closed(Reason)
    }

    enum Reason {
        /// The TV refused this phone's certificate: it isn't paired, or was unpaired on the TV.
        case rejected
        case failed
    }

    /// The key in the certificate the TV presented, which pairing needs.
    var serverKey: RSAPublicKey? { serverKeyBox.key }

    private let serverKeyBox: KeyBox
    private let connection: NWConnection
    private var onEvent: ((Event) -> Void)?

    init(to endpoint: NWEndpoint, identity: ClientIdentity, onEvent: @escaping (Event) -> Void) {
        self.onEvent = onEvent

        let tls = NWProtocolTLS.Options()
        let security = tls.securityProtocolOptions
        sec_protocol_options_set_min_tls_protocol_version(security, .TLSv12)
        if let local = sec_identity_create(identity.identity) {
            sec_protocol_options_set_local_identity(security, local)
        }

        let box = KeyBox()
        serverKeyBox = box
        // TVs use self-signed certificates, so there is no authority to check against. What proves
        // the TV's identity is the pairing code, which is derived from the key captured here.
        sec_protocol_options_set_verify_block(security, { _, trust, complete in
            let serverTrust = sec_trust_copy_ref(trust).takeRetainedValue()
            let leaf = (SecTrustCopyCertificateChain(serverTrust) as? [SecCertificate])?.first
            MainActor.assumeIsolated {
                box.key = leaf.flatMap(RSAPublicKey.init(certificate:))
            }
            complete(leaf != nil)
        }, .main)

        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        let parameters = NWParameters(tls: tls, tcp: tcp)
        parameters.prohibitedInterfaceTypes = [.cellular]
        (parameters.defaultProtocolStack.internetProtocol as? NWProtocolIP.Options)?.version = .v4
        connection = NWConnection(to: endpoint, using: parameters)

        connection.stateUpdateHandler = { [weak self] state in
            MainActor.assumeIsolated { self?.stateChanged(state) }
        }
        connection.start(queue: .main)
    }

    /// The TV's address, once connected.
    var remoteHost: String? {
        connection.currentPath?.remoteEndpoint?.hostAddress
    }

    func send(_ data: Data) {
        connection.send(content: data, completion: .contentProcessed { _ in })
    }

    func close() {
        onEvent = nil
        connection.cancel()
    }

    private func stateChanged(_ state: NWConnection.State) {
        switch state {
        case .ready:
            onEvent?(.ready)
            receive()
        case .waiting(let error), .failed(let error):
            // `waiting` would retry by itself, but the callers have their own retry policy.
            finish(error)
        default:
            break
        }
    }

    private func receive() {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { [weak self] data, _, isComplete, error in
            MainActor.assumeIsolated {
                guard let self, self.onEvent != nil else { return }
                if let data, !data.isEmpty { self.onEvent?(.received(data)) }
                if isComplete || error != nil {
                    self.finish(error)
                } else {
                    self.receive()
                }
            }
        }
    }

    private func finish(_ error: NWError?) {
        let handler = onEvent
        close()
        handler?(.closed(error?.isCertificateRejection == true ? .rejected : .failed))
    }
}

@MainActor
private final class KeyBox {
    var key: RSAPublicKey?
}

private extension NWError {
    /// Whether this is one of the TLS alerts a server sends when it doesn't accept the client certificate.
    var isCertificateRejection: Bool {
        guard case .tls(let status) = self else { return false }
        return [
            errSSLPeerHandshakeFail, errSSLPeerBadCert, errSSLPeerUnsupportedCert, errSSLPeerCertRevoked,
            errSSLPeerCertExpired, errSSLPeerCertUnknown, errSSLPeerUnknownCA, errSSLPeerAccessDenied,
        ].contains(status)
    }
}

extension NWEndpoint {
    var hostAddress: String? {
        guard case .hostPort(let host, _) = self else { return nil }
        // Drops the interface that Network adds, as in "192.168.1.20%en0".
        return "\(host)".split(separator: "%").first.map(String.init)
    }
}
