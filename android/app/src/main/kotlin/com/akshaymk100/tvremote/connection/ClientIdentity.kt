package com.akshaymk100.tvremote.connection

import android.content.Context
import com.akshaymk100.tvremote.protocol.SelfSignedCertificate
import com.akshaymk100.tvremote.protocol.phoneName
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec

/**
 * The key and self-signed certificate that identify this phone. The TV remembers the certificate
 * when it is paired, so the same one has to be used for every connection.
 */
class ClientIdentity private constructor(val privateKey: PrivateKey, val certificate: X509Certificate) {
    val publicKey get() = certificate.publicKey as RSAPublicKey

    companion object {
        private var loaded: ClientIdentity? = null

        /** Reads the key, or creates it the first time. Slow, so call it on a background thread. */
        @Synchronized
        fun get(context: Context): ClientIdentity = loaded ?: run {
            // Only this app can read its own files, and these are also kept out of backups.
            val file = File(context.noBackupFilesDir, "client-key")
            (load(file) ?: create(file)).also { loaded = it }
        }

        private fun load(file: File): ClientIdentity? {
            if (!file.exists()) return null
            return try {
                val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(file.readBytes()))
                make(key as RSAPrivateCrtKey)
            } catch (_: GeneralSecurityException) {
                null
            }
        }

        private fun create(file: File): ClientIdentity {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            // Renaming is atomic, so an interrupted attempt doesn't leave half a key behind.
            val temporary = File(file.path + ".new")
            temporary.writeBytes(pair.private.encoded)
            if (!temporary.renameTo(file)) throw IOException("Couldn't save this phone's key.")
            return make(pair.private as RSAPrivateCrtKey)
        }

        /** The signature has no random part, so the same key always gives the same certificate. */
        private fun make(key: RSAPrivateCrtKey): ClientIdentity {
            val publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(RSAPublicKeySpec(key.modulus, key.publicExponent)) as RSAPublicKey
            val der = SelfSignedCertificate.make(publicKey.phoneName, publicKey) { body ->
                Signature.getInstance("SHA256withRSA").run {
                    initSign(key)
                    update(body)
                    sign()
                }
            }
            val certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der))
            return ClientIdentity(key, certificate as X509Certificate)
        }
    }
}
