package com.akshaymk100.tvremote.protocol

import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey

/** The pairing conversation on port 6467. Feed it the bytes the TV sends and act on the events. */
class PairingSession {
    sealed interface Event {
        class Send(val data: ByteArray) : Event {
            override fun equals(other: Any?) = other is Send && data.contentEquals(other.data)
            override fun hashCode() = data.contentHashCode()
        }

        /** The TV is now showing a six-character code. */
        data object CodeRequested : Event
        data object Paired : Event

        /** The TV answered with an error [status], for example because the code was cancelled, or with nonsense. */
        data class Failed(val status: Int?) : Event
    }

    private val decoder = FrameDecoder()

    /** The first message to send. [clientName] is shown on the TV. */
    fun start(clientName: String): ByteArray = message(REQUEST) {
        string(1, "atvremote")
        string(2, clientName)
    }

    /** The message that proves the code was read from the TV. See [PairingCode]. */
    fun submit(secret: ByteArray): ByteArray = message(SECRET) { bytes(1, secret) }

    fun receive(data: ByteArray): List<Event> = buildList {
        decoder.append(data)
        try {
            while (true) add(handle(ProtoMessage(decoder.next() ?: break)))
        } catch (_: ProtoException) {
            add(Event.Failed(status = null))
        }
    }

    private fun handle(incoming: ProtoMessage): Event {
        val status = incoming.int(STATUS)
        return when {
            status != STATUS_OK -> Event.Failed(status)
            incoming.has(REQUEST_ACK) -> Event.Send(message(OPTIONS) {
                message(1) { encoding() }
                varint(3, INPUT_ROLE)
            })
            incoming.has(OPTIONS) -> Event.Send(message(CONFIGURATION) {
                message(1) { encoding() }
                varint(2, INPUT_ROLE)
            })
            incoming.has(CONFIGURATION_ACK) -> Event.CodeRequested
            incoming.has(SECRET_ACK) -> Event.Paired
            else -> Event.Failed(status = null)
        }
    }

    private fun ProtoWriter.encoding() {
        varint(1, HEXADECIMAL)
        varint(2, PairingCode.LENGTH)
    }

    private fun message(field: Int, body: ProtoWriter.() -> Unit): ByteArray =
        FrameDecoder.frame(ProtoWriter().apply {
            varint(VERSION, 2)
            varint(STATUS, STATUS_OK)
            message(field, body)
        }.data)

    private companion object {
        const val VERSION = 1
        const val STATUS = 2
        const val REQUEST = 10
        const val REQUEST_ACK = 11
        const val OPTIONS = 20
        const val CONFIGURATION = 30
        const val CONFIGURATION_ACK = 31
        const val SECRET = 40
        const val SECRET_ACK = 41

        const val STATUS_OK = 200
        const val HEXADECIMAL = 3
        const val INPUT_ROLE = 1
    }
}

/**
 * The code the TV shows: one check byte followed by a two-byte nonce, in hexadecimal.
 *
 * The secret is the SHA-256 of both sides' public keys and the nonce. Its first byte has to match
 * the check byte, so a mistyped code can be caught before it is sent to the TV.
 */
class PairingCode private constructor(private val check: Byte, private val nonce: ByteArray) {
    /** Null if the code does not belong to these two keys, which means it was mistyped. */
    fun secret(
        client: RSAPublicKey,
        server: RSAPublicKey,
        sha256: (ByteArray) -> ByteArray = { MessageDigest.getInstance("SHA-256").digest(it) },
    ): ByteArray? = sha256(client.numbers() + server.numbers() + nonce).takeIf { it[0] == check }

    private fun RSAPublicKey.numbers() = modulus.unsignedBytes() + publicExponent.unsignedBytes()

    companion object {
        const val LENGTH = 6

        fun parse(text: String): PairingCode? {
            if (text.length != LENGTH || !text.all(::isDigit)) return null
            val bytes = text.chunked(2) { it.toString().toInt(16).toByte() }
            return PairingCode(bytes[0], byteArrayOf(bytes[1], bytes[2]))
        }

        fun isDigit(char: Char) = char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F'
    }
}
