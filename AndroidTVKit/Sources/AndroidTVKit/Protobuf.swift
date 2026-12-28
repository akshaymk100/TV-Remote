import Foundation

/// The small part of the protobuf wire format that the TV protocol uses.
struct ProtoWriter {
    private(set) var data = Data()

    init() {}

    init(_ build: (inout ProtoWriter) -> Void) {
        build(&self)
    }

    mutating func varint(_ field: Int, _ value: Int) {
        data.appendVarint(UInt64(field) << 3)
        // Negative int32 values are sign-extended to 64 bits on the wire.
        data.appendVarint(UInt64(bitPattern: Int64(value)))
    }

    mutating func bytes(_ field: Int, _ value: Data) {
        data.appendVarint(UInt64(field) << 3 | 2)
        data.appendVarint(UInt64(value.count))
        data.append(value)
    }

    mutating func string(_ field: Int, _ value: String) {
        bytes(field, Data(value.utf8))
    }

    mutating func message(_ field: Int, _ build: (inout ProtoWriter) -> Void = { _ in }) {
        bytes(field, ProtoWriter(build).data)
    }
}

public enum ProtoError: Error, Equatable {
    case malformed
    case frameTooLarge
}

/// A decoded message: the last value seen for each field, which is all this protocol needs.
struct ProtoMessage {
    private var varints: [Int: UInt64] = [:]
    private var blobs: [Int: Data] = [:]

    init(_ data: Data) throws {
        var bytes = Data(data)[...]
        while !bytes.isEmpty {
            guard let tag = try bytes.popVarint() else { throw ProtoError.malformed }
            guard tag >> 3 > 0, tag >> 3 < 1 << 29 else { throw ProtoError.malformed }
            let field = Int(tag >> 3)
            switch tag & 7 {
            case 0:
                guard let value = try bytes.popVarint() else { throw ProtoError.malformed }
                varints[field] = value
            case 1:
                _ = try bytes.pop(8)
            case 2:
                guard let count = try bytes.popVarint(), count <= UInt64(bytes.count) else {
                    throw ProtoError.malformed
                }
                blobs[field] = try bytes.pop(Int(count))
            case 5:
                _ = try bytes.pop(4)
            default:
                throw ProtoError.malformed
            }
        }
    }

    func has(_ field: Int) -> Bool {
        varints[field] != nil || blobs[field] != nil
    }

    func int(_ field: Int) -> Int {
        Int(Int32(truncatingIfNeeded: varints[field] ?? 0))
    }

    func bool(_ field: Int) -> Bool {
        (varints[field] ?? 0) != 0
    }

    func string(_ field: Int) -> String {
        String(decoding: blobs[field] ?? Data(), as: UTF8.self)
    }

    func message(_ field: Int) throws -> ProtoMessage? {
        try blobs[field].map { try ProtoMessage($0) }
    }
}

/// Splits the TLS byte stream into messages. Every message is prefixed by its length as a varint.
struct FrameDecoder {
    static let maximumFrameSize = 1 << 20
    private var buffer = Data()

    static func frame(_ message: Data) -> Data {
        var framed = Data()
        framed.appendVarint(UInt64(message.count))
        framed.append(message)
        return framed
    }

    mutating func append(_ data: Data) {
        buffer.append(data)
    }

    /// The next complete message, or nil if more bytes are needed.
    mutating func next() throws -> Data? {
        var rest = buffer[...]
        guard let count = try rest.popVarint() else { return nil }
        guard count <= UInt64(Self.maximumFrameSize) else { throw ProtoError.frameTooLarge }
        guard rest.count >= Int(count) else { return nil }
        let message = try rest.pop(Int(count))
        buffer = Data(rest)
        return message
    }
}

extension Data {
    mutating func appendVarint(_ value: UInt64) {
        var value = value
        while value >= 0x80 {
            append(UInt8(value & 0x7F) | 0x80)
            value >>= 7
        }
        append(UInt8(value))
    }

    /// Removes a varint from the front. Returns nil, leaving the data as it was, if it is incomplete.
    mutating func popVarint() throws -> UInt64? {
        var result: UInt64 = 0
        var shift: UInt64 = 0
        for (offset, byte) in enumerated() {
            guard offset < 10 else { throw ProtoError.malformed }
            result |= UInt64(byte & 0x7F) << shift
            shift += 7
            if byte & 0x80 == 0 {
                removeFirst(offset + 1)
                return result
            }
        }
        if count >= 10 { throw ProtoError.malformed }
        return nil
    }

    mutating func pop(_ length: Int) throws -> Data {
        guard length <= count else { throw ProtoError.malformed }
        let head = Data(prefix(length))
        removeFirst(length)
        return head
    }
}
