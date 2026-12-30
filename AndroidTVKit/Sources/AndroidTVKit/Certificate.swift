import Foundation

/// An RSA public key as big-endian integers without leading zeros.
public struct RSAPublicKey: Equatable, Sendable {
    public let modulus: Data
    public let exponent: Data

    /// Parses a PKCS#1 `RSAPublicKey`, which is what `SecKeyCopyExternalRepresentation` returns.
    public init?(pkcs1 der: Data) {
        var outer = Data(der)[...]
        guard var body = DER.pop(tag: 0x30, from: &outer),
              let modulus = DER.pop(tag: 0x02, from: &body),
              let exponent = DER.pop(tag: 0x02, from: &body)
        else { return nil }
        self.modulus = Data(modulus.drop { $0 == 0 })
        self.exponent = Data(exponent.drop { $0 == 0 })
        guard !self.modulus.isEmpty, !self.exponent.isEmpty else { return nil }
    }

    /// The name by which the TV knows the phone with this key.
    ///
    /// It has to be different for every phone: TVs can take a second phone with the same name for a
    /// replacement of the first, and forget the first one.
    public var phoneName: String {
        "TV Remote " + modulus.suffix(4).map { String(format: "%02X", $0) }.joined()
    }
}

/// Builds the self-signed certificate that identifies this phone to the TV.
///
/// iOS can create keys but has no API to create a certificate, so the DER is assembled here.
public enum SelfSignedCertificate {
    /// - Parameters:
    ///   - publicKey: The key in PKCS#1 form.
    ///   - sign: Returns the RSA PKCS#1 v1.5 SHA-256 signature of its argument.
    public static func make(commonName: String, publicKey: Data, sign: (Data) throws -> Data) rethrows -> Data {
        let sha256WithRSA = DER.sequence(DER.oid([0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B]), DER.null)
        let rsaEncryption = DER.sequence(DER.oid([0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x01]), DER.null)
        let name = DER.sequence(
            DER.encode(0x31, DER.sequence(DER.oid([0x55, 0x04, 0x03]), DER.encode(0x0C, Data(commonName.utf8))))
        )
        // Fixed, wide dates: a TV whose clock is wrong should still accept the certificate.
        let validity = DER.sequence(DER.utcTime("200101000000Z"), DER.utcTime("491231235959Z"))
        let basicConstraints = DER.sequence(
            DER.oid([0x55, 0x1D, 0x13]),
            DER.encode(0x04, DER.sequence(DER.encode(0x01, Data([0xFF])), DER.integer(0)))
        )

        let body = DER.sequence(
            DER.encode(0xA0, DER.integer(2)), // X.509 v3
            DER.integer(1),
            sha256WithRSA,
            name,
            validity,
            name,
            DER.sequence(rsaEncryption, DER.bitString(publicKey)),
            DER.encode(0xA3, DER.sequence(basicConstraints))
        )
        return DER.sequence(body, sha256WithRSA, DER.bitString(try sign(body)))
    }
}

enum DER {
    static let null = Data([0x05, 0x00])

    static func encode(_ tag: UInt8, _ content: Data) -> Data {
        var out = Data([tag])
        if content.count < 0x80 {
            out.append(UInt8(content.count))
        } else {
            let length = withUnsafeBytes(of: UInt64(content.count).bigEndian) { Data($0.drop { $0 == 0 }) }
            out.append(0x80 | UInt8(length.count))
            out.append(length)
        }
        return out + content
    }

    static func sequence(_ parts: Data...) -> Data {
        encode(0x30, parts.reduce(Data(), +))
    }

    static func integer(_ value: UInt8) -> Data {
        precondition(value < 0x80)
        return encode(0x02, Data([value]))
    }

    static func oid(_ body: [UInt8]) -> Data {
        encode(0x06, Data(body))
    }

    static func utcTime(_ text: String) -> Data {
        encode(0x17, Data(text.utf8))
    }

    static func bitString(_ content: Data) -> Data {
        encode(0x03, Data([0]) + content)
    }

    /// Removes one element with the given tag from the front and returns its content.
    static func pop(tag: UInt8, from data: inout Data) -> Data? {
        var rest = data
        guard rest.popFirst() == tag, let first = rest.popFirst() else { return nil }
        var length = Int(first)
        if first & 0x80 != 0 {
            let size = Int(first & 0x7F)
            guard (1...4).contains(size), rest.count >= size else { return nil }
            length = rest.prefix(size).reduce(0) { $0 << 8 | Int($1) }
            rest.removeFirst(size)
        }
        guard rest.count >= length else { return nil }
        let content = Data(rest.prefix(length))
        data = rest.dropFirst(length)
        return content
    }
}
