import AndroidTVKit
import Foundation
import Security

/// The key and self-signed certificate that identify this phone. The TV remembers the certificate
/// when it is paired, so the same one has to be used for every connection.
struct ClientIdentity {
    let identity: SecIdentity
    let publicKey: RSAPublicKey

    private static let keyTag = Data("tvremote.client-key".utf8)

    static let shared = Result { try load() ?? create() }

    private static func load() throws -> ClientIdentity? {
        let query: [CFString: Any] = [
            kSecClass: kSecClassIdentity,
            kSecReturnRef: true,
            kSecMatchLimit: kSecMatchLimitAll,
        ]
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        try check(status)

        for identity in result as? [SecIdentity] ?? [] {
            var copied: SecCertificate?
            guard SecIdentityCopyCertificate(identity, &copied) == errSecSuccess, let certificate = copied,
                  let publicKey = RSAPublicKey(certificate: certificate),
                  // Up to version 1.2 every phone had the same name. Those certificates are replaced.
                  SecCertificateCopySubjectSummary(certificate) as String? == publicKey.phoneName
            else { continue }
            return ClientIdentity(identity: identity, publicKey: publicKey)
        }
        return nil
    }

    private static func create() throws -> ClientIdentity {
        // Clears a key left over from an attempt that was interrupted.
        SecItemDelete([kSecClass: kSecClassKey, kSecAttrApplicationTag: keyTag] as CFDictionary)

        let attributes: [CFString: Any] = [
            kSecAttrKeyType: kSecAttrKeyTypeRSA,
            kSecAttrKeySizeInBits: 2048,
            kSecPrivateKeyAttrs: [
                kSecAttrIsPermanent: true,
                kSecAttrApplicationTag: keyTag,
                kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            ] as [CFString: Any],
        ]
        let privateKey = try unwrap { SecKeyCreateRandomKey(attributes as CFDictionary, $0) }
        guard let publicKey = SecKeyCopyPublicKey(privateKey) else { throw IdentityError.unavailable }
        let publicKeyData = try unwrap { SecKeyCopyExternalRepresentation(publicKey, $0) } as Data
        guard let name = RSAPublicKey(pkcs1: publicKeyData)?.phoneName else { throw IdentityError.unavailable }

        let der = try SelfSignedCertificate.make(commonName: name, publicKey: publicKeyData) { body in
            try unwrap {
                SecKeyCreateSignature(privateKey, .rsaSignatureMessagePKCS1v15SHA256, body as CFData, $0)
            } as Data
        }
        guard let certificate = SecCertificateCreateWithData(nil, der as CFData) else {
            throw IdentityError.unavailable
        }
        try check(SecItemAdd([
            kSecClass: kSecClassCertificate,
            kSecValueRef: certificate,
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ] as [CFString: Any] as CFDictionary, nil))

        guard let created = try load() else { throw IdentityError.unavailable }
        return created
    }

    private static func check(_ status: OSStatus) throws {
        guard status == errSecSuccess else { throw IdentityError.keychain(status) }
    }

    private static func unwrap<T>(_ body: (UnsafeMutablePointer<Unmanaged<CFError>?>) -> T?) throws -> T {
        var error: Unmanaged<CFError>?
        if let value = body(&error) { return value }
        throw error?.takeRetainedValue() ?? IdentityError.unavailable
    }
}

enum IdentityError: LocalizedError {
    case unavailable
    case keychain(OSStatus)

    var errorDescription: String? {
        switch self {
        case .unavailable: "Couldn't create this phone's key."
        case .keychain(let status): "The keychain refused this phone's key (\(status))."
        }
    }
}

extension RSAPublicKey {
    init?(certificate: SecCertificate) {
        guard let key = SecCertificateCopyKey(certificate),
              let data = SecKeyCopyExternalRepresentation(key, nil) as Data?
        else { return nil }
        self.init(pkcs1: data)
    }
}
