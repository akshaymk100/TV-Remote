package com.akshaymk100.tvremote.protocol

import java.io.ByteArrayOutputStream

/** The small part of the protobuf wire format that the TV protocol uses. */
internal class ProtoWriter {
    private val out = ByteArrayOutputStream()

    val data: ByteArray get() = out.toByteArray()

    fun varint(field: Int, value: Int) {
        out.writeVarint(field.toLong() shl 3)
        // Negative int32 values are sign-extended to 64 bits on the wire.
        out.writeVarint(value.toLong())
    }

    fun bytes(field: Int, value: ByteArray) {
        out.writeVarint((field.toLong() shl 3) or 2)
        out.writeVarint(value.size.toLong())
        out.write(value, 0, value.size)
    }

    fun string(field: Int, value: String) = bytes(field, value.toByteArray())

    fun message(field: Int, build: ProtoWriter.() -> Unit = {}) = bytes(field, ProtoWriter().apply(build).data)
}

internal class ProtoException(message: String) : Exception(message)

/** A decoded message: the last value seen for each field, which is all this protocol needs. */
internal class ProtoMessage(data: ByteArray) {
    private val varints = mutableMapOf<Int, Long>()
    private val blobs = mutableMapOf<Int, ByteArray>()

    init {
        val reader = ByteReader(data)
        while (reader.remaining > 0) {
            val tag = reader.requireVarint()
            val field = tag ushr 3
            if (field !in 1 until (1L shl 29)) throw ProtoException("bad field number")
            when ((tag and 7).toInt()) {
                0 -> varints[field.toInt()] = reader.requireVarint()
                1 -> reader.take(8)
                2 -> blobs[field.toInt()] = reader.take(reader.requireVarint())
                5 -> reader.take(4)
                else -> throw ProtoException("bad wire type")
            }
        }
    }

    fun has(field: Int) = field in varints || field in blobs

    fun int(field: Int): Int = (varints[field] ?: 0).toInt()

    fun bool(field: Int): Boolean = (varints[field] ?: 0) != 0L

    fun string(field: Int): String = blobs[field]?.decodeToString() ?: ""

    fun message(field: Int): ProtoMessage? = blobs[field]?.let(::ProtoMessage)
}

/** Splits the TLS byte stream into messages. Every message is prefixed by its length as a varint. */
internal class FrameDecoder {
    private var buffer = ByteArray(0)

    fun append(data: ByteArray) {
        buffer += data
    }

    /** The next complete message, or null if more bytes are needed. */
    fun next(): ByteArray? {
        val reader = ByteReader(buffer)
        val count = reader.varint() ?: return null
        if (count !in 0..MAXIMUM_FRAME_SIZE) throw ProtoException("frame too large")
        if (reader.remaining < count) return null
        val message = reader.take(count)
        buffer = reader.take(reader.remaining.toLong())
        return message
    }

    companion object {
        const val MAXIMUM_FRAME_SIZE = 1L shl 20

        fun frame(message: ByteArray): ByteArray = ByteArrayOutputStream().run {
            writeVarint(message.size.toLong())
            write(message, 0, message.size)
            toByteArray()
        }
    }
}

private class ByteReader(private val data: ByteArray) {
    private var position = 0

    val remaining get() = data.size - position

    /** Null if the varint is incomplete. */
    fun varint(): Long? {
        var result = 0L
        for (offset in 0 until remaining) {
            if (offset == MAXIMUM_VARINT_SIZE) break
            val byte = data[position + offset].toLong()
            result = result or ((byte and 0x7F) shl (7 * offset))
            if (byte >= 0) {
                position += offset + 1
                return result
            }
        }
        if (remaining >= MAXIMUM_VARINT_SIZE) throw ProtoException("varint too long")
        return null
    }

    fun requireVarint(): Long = varint() ?: throw ProtoException("truncated varint")

    fun take(length: Long): ByteArray {
        if (length !in 0..remaining) throw ProtoException("truncated field")
        return data.copyOfRange(position, position + length.toInt()).also { position += length.toInt() }
    }

    private companion object {
        const val MAXIMUM_VARINT_SIZE = 10
    }
}

private fun ByteArrayOutputStream.writeVarint(value: Long) {
    var rest = value
    while (rest and 0x7FL.inv() != 0L) {
        write(((rest and 0x7F) or 0x80).toInt())
        rest = rest ushr 7
    }
    write(rest.toInt())
}
