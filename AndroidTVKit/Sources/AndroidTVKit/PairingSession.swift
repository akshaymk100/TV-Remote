import Foundation

public enum PairingFailure: Error, Equatable, Sendable {
    /// The TV answered with an error status, for example because the code was wrong or cancelled.
    case rejected(status: Int)
    case unexpectedMessage
}

/// The pairing conversation on port 6467. Feed it the bytes the TV sends and act on the events.
public struct PairingSession {
    public enum Event: Equatable, Sendable {
        case send(Data)
        /// The TV is now showing a six-character code.
        case codeRequested
        case paired
        case failed(PairingFailure)
    }

    private enum Field {
        static let version = 1, status = 2
        static let request = 10, requestAck = 11
        static let options = 20
        static let configuration = 30, configurationAck = 31
        static let secret = 40, secretAck = 41
    }

    private static let statusOK = 200
    private static let hexadecimal = 3
    private static let inputRole = 1

    private var decoder = FrameDecoder()

    public init() {}

    /// The first message to send. `clientName` is shown on the TV.
    public func start(clientName: String) -> Data {
        message(Field.request) {
            $0.string(1, "atvremote")
            $0.string(2, clientName)
        }
    }

    /// The message that proves the code was read from the TV. See `PairingCode`.
    public func submit(secret: Data) -> Data {
        message(Field.secret) { $0.bytes(1, secret) }
    }

    public mutating func receive(_ data: Data) -> [Event] {
        decoder.append(data)
        var events: [Event] = []
        do {
            while let frame = try decoder.next() {
                events.append(try handle(ProtoMessage(frame)))
            }
        } catch {
            events.append(.failed(.unexpectedMessage))
        }
        return events
    }

    private func handle(_ incoming: ProtoMessage) throws -> Event {
        let status = incoming.int(Field.status)
        guard status == Self.statusOK else { return .failed(.rejected(status: status)) }

        if incoming.has(Field.requestAck) {
            return .send(message(Field.options) {
                $0.message(1, Self.encoding)
                $0.varint(3, Self.inputRole)
            })
        }
        if incoming.has(Field.options) {
            return .send(message(Field.configuration) {
                $0.message(1, Self.encoding)
                $0.varint(2, Self.inputRole)
            })
        }
        if incoming.has(Field.configurationAck) { return .codeRequested }
        if incoming.has(Field.secretAck) { return .paired }
        return .failed(.unexpectedMessage)
    }

    private static func encoding(_ writer: inout ProtoWriter) {
        writer.varint(1, hexadecimal)
        writer.varint(2, PairingCode.length)
    }

    private func message(_ field: Int, _ body: (inout ProtoWriter) -> Void) -> Data {
        FrameDecoder.frame(ProtoWriter {
            $0.varint(Field.version, 2)
            $0.varint(Field.status, Self.statusOK)
            $0.message(field, body)
        }.data)
    }
}

/// The code the TV shows: one check byte followed by a two-byte nonce, in hexadecimal.
///
/// The secret is the SHA-256 of both sides' public keys and the nonce. Its first byte has to match
/// the check byte, so a mistyped code can be caught before it is sent to the TV.
public struct PairingCode: Equatable, Sendable {
    public static let length = 6

    private let check: UInt8
    private let nonce: Data

    public init?(_ text: String) {
        let digits = text.compactMap { $0.isASCII ? $0.hexDigitValue : nil }
        guard digits.count == Self.length, text.count == Self.length else { return nil }
        let bytes = stride(from: 0, to: Self.length, by: 2).map { UInt8(digits[$0] << 4 | digits[$0 + 1]) }
        check = bytes[0]
        nonce = Data(bytes[1...])
    }

    /// Returns nil if the code does not belong to these two keys, which means it was mistyped.
    public func secret(client: RSAPublicKey, server: RSAPublicKey, sha256: (Data) -> Data) -> Data? {
        let hash = sha256(client.modulus + client.exponent + server.modulus + server.exponent + nonce)
        return hash.first == check ? hash : nil
    }
}
