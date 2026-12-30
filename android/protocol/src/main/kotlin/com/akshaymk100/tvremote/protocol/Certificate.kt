package com.akshaymk100.tvremote.protocol

import java.math.BigInteger
import java.security.interfaces.RSAPublicKey

/**
 * Builds the self-signed certificate that identifies this phone to the TV.
 *
 * Android can only create certificates for keys inside its hardware keystore, and whether those work
 * for TLS depends on the phone. So the key is an ordinary one, and the DER is assembled here.
 */
object SelfSignedCertificate {
    /** [sign] returns the RSA PKCS#1 v1.5 SHA-256 signature of its argument. */
    fun make(commonName: String, publicKey: RSAPublicKey, sign: (ByteArray) -> ByteArray): ByteArray {
        val sha256WithRSA = algorithm(0x0B)
        val rsaEncryption = algorithm(0x01)
        val name = sequence(
            der(0x31, sequence(der(0x06, bytes(0x55, 0x04, 0x03)), der(0x0C, commonName.toByteArray()))),
        )
        // Fixed, wide dates: a TV whose clock is wrong should still accept the certificate.
        val validity = sequence(utcTime("200101000000Z"), utcTime("491231235959Z"))
        val basicConstraints = sequence(
            der(0x06, bytes(0x55, 0x1D, 0x13)),
            der(0x04, sequence(der(0x01, bytes(0xFF)), integer(BigInteger.ZERO))),
        )
        val key = sequence(integer(publicKey.modulus), integer(publicKey.publicExponent))

        val body = sequence(
            der(0xA0, integer(BigInteger.TWO)), // X.509 v3
            integer(BigInteger.ONE),
            sha256WithRSA,
            name,
            validity,
            name,
            sequence(rsaEncryption, bitString(key)),
            der(0xA3, sequence(basicConstraints)),
        )
        return sequence(body, sha256WithRSA, bitString(sign(body)))
    }

    private fun algorithm(pkcs1: Int) = sequence(
        der(0x06, bytes(0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, pkcs1)),
        der(0x05, ByteArray(0)),
    )

    private fun der(tag: Int, content: ByteArray): ByteArray {
        val length = if (content.size < 0x80) {
            bytes(content.size)
        } else {
            val size = content.size.toBigInteger().unsignedBytes()
            bytes(0x80 or size.size) + size
        }
        return bytes(tag) + length + content
    }

    private fun sequence(vararg parts: ByteArray) = der(0x30, parts.fold(ByteArray(0), ByteArray::plus))

    private fun integer(value: BigInteger) = der(0x02, value.toByteArray())

    private fun utcTime(text: String) = der(0x17, text.toByteArray())

    private fun bitString(content: ByteArray) = der(0x03, bytes(0) + content)

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}

/**
 * The name by which the TV knows the phone with this key.
 *
 * It has to be different for every phone: TVs can take a second phone with the same name for a
 * replacement of the first, and forget the first one.
 */
val RSAPublicKey.phoneName: String
    get() = "TV Remote " + modulus.unsignedBytes().takeLast(4).joinToString("") { "%02X".format(java.util.Locale.ROOT, it) }

/** Big-endian without leading zeros. */
internal fun BigInteger.unsignedBytes(): ByteArray = toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
