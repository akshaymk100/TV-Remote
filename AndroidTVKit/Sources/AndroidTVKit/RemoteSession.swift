import Foundation

public struct TVInfo: Equatable, Sendable {
    public let manufacturer: String
    public let model: String
}

public struct TVVolume: Equatable, Sendable {
    public let level: Int
    public let maximum: Int
    public let isMuted: Bool

    public init(level: Int, maximum: Int, isMuted: Bool) {
        self.level = level
        self.maximum = maximum
        self.isMuted = isMuted
    }
}

/// The remote control conversation on port 6466. Feed it the bytes the TV sends and act on the events.
public struct RemoteSession {
    public enum Event: Equatable, Sendable {
        case send(Data)
        case info(TVInfo)
        /// The TV accepts commands from now on. Also sent whenever it turns on or off.
        case power(isOn: Bool)
        case volume(TVVolume)
        case currentApp(package: String)
        /// The TV is ready for microphone audio.
        case voiceStarted(session: Int)
        case voiceEnded
        /// The TV couldn't do what it was told, such as open a link. It usually hangs up next.
        case rejected
        /// The stream is corrupt; close the connection.
        case failed
    }

    struct Features: OptionSet {
        let rawValue: Int
        static let ping = Features(rawValue: 1 << 0)
        static let key = Features(rawValue: 1 << 1)
        static let ime = Features(rawValue: 1 << 2)
        static let voice = Features(rawValue: 1 << 3)
        static let power = Features(rawValue: 1 << 5)
        static let volume = Features(rawValue: 1 << 6)
        static let appLink = Features(rawValue: 1 << 9)
        static let all: Features = [.ping, .key, .ime, .voice, .power, .volume, .appLink]
    }

    private enum Field {
        static let configure = 1, setActive = 2, error = 3
        static let pingRequest = 8, pingResponse = 9
        static let keyInject = 10
        static let imeKeyInject = 20, imeBatchEdit = 21, imeShowRequest = 22
        static let voiceBegin = 30, voicePayload = 31, voiceEnd = 32
        static let start = 40
        static let volumeLevel = 50
        static let appLink = 90
    }

    /// Audio the TV expects: 16-bit little-endian mono PCM at this rate.
    public static let voiceSampleRate = 8000.0
    /// Some TVs ignore smaller chunks, and close the connection on ones over 20 KB.
    public static let voiceChunkSize = 8 * 1024

    private var decoder = FrameDecoder()
    private var features = Features.all
    private var imeCounter = 0
    private var fieldCounter = 0
    private var hasIMECounter = false
    private var hasFieldCounter = false

    public init() {}

    public var supportsVoice: Bool { features.contains(.voice) }

    // MARK: Commands

    public func key(_ code: KeyCode, _ direction: KeyDirection = .short) -> Data {
        message(Field.keyInject) {
            $0.varint(1, code.rawValue)
            $0.varint(2, direction.rawValue)
        }
    }

    /// Opens a link, which is how apps are launched. See `AppLinks`.
    public func open(link: String) -> Data {
        message(Field.appLink) { $0.string(1, link) }
    }

    /// Inserts text at the cursor of the text field that has the focus on the TV.
    public func insert(text: String) -> Data {
        let length = text.utf16.count
        return message(Field.imeBatchEdit) {
            $0.varint(1, imeCounter)
            $0.varint(2, fieldCounter)
            $0.message(3) {
                $0.varint(1, 1)
                $0.message(2) {
                    $0.varint(1, length)
                    $0.varint(2, length)
                    $0.string(3, text)
                }
            }
        }
    }

    public func voiceBegin(session: Int) -> Data {
        message(Field.voiceBegin) { $0.varint(1, session) }
    }

    /// Sends one chunk of audio, padded with silence to the size the TV needs.
    public func voice(samples: Data, session: Int) -> Data {
        let padding = Data(count: max(0, Self.voiceChunkSize - samples.count))
        return message(Field.voicePayload) {
            $0.varint(1, session)
            $0.bytes(2, samples + padding)
        }
    }

    public func voiceEnd(session: Int) -> Data {
        message(Field.voiceEnd) { $0.varint(1, session) }
    }

    // MARK: Messages from the TV

    public mutating func receive(_ data: Data) -> [Event] {
        decoder.append(data)
        var events: [Event] = []
        do {
            while let frame = try decoder.next() {
                // A single message that cannot be read is skipped, since the framing is still intact.
                if let incoming = try? ProtoMessage(frame), let handled = try? handle(incoming) {
                    events += handled
                }
            }
        } catch {
            events.append(.failed)
        }
        return events
    }

    private mutating func handle(_ incoming: ProtoMessage) throws -> [Event] {
        if let configure = try incoming.message(Field.configure) {
            features.formIntersection(Features(rawValue: configure.int(1)))
            let device = try configure.message(2)
            let reply = message(Field.configure) {
                $0.varint(1, features.rawValue)
                $0.message(2) {
                    $0.varint(3, 1)
                    $0.string(4, "1")
                    $0.string(5, "atvremote")
                    $0.string(6, "1.0.0")
                }
            }
            let info = TVInfo(manufacturer: device?.string(2) ?? "", model: device?.string(1) ?? "")
            return [.send(reply), .info(info)]
        }
        if incoming.has(Field.setActive) {
            return [.send(message(Field.setActive) { $0.varint(1, features.rawValue) })]
        }
        if let ping = try incoming.message(Field.pingRequest) {
            return [.send(message(Field.pingResponse) { $0.varint(1, ping.int(1)) })]
        }
        if let start = try incoming.message(Field.start) {
            return [.power(isOn: start.bool(1))]
        }
        if let volume = try incoming.message(Field.volumeLevel) {
            return [.volume(TVVolume(level: volume.int(7), maximum: volume.int(6), isMuted: volume.bool(8)))]
        }
        if let inject = try incoming.message(Field.imeKeyInject) {
            let app = try inject.message(1)
            imeCounter = app?.int(1) ?? 0
            fieldCounter = try inject.message(2)?.int(1) ?? 0
            hasIMECounter = imeCounter != 0
            hasFieldCounter = fieldCounter != 0
            return [.currentApp(package: app?.string(12) ?? "")]
        }
        if let show = try incoming.message(Field.imeShowRequest) {
            if let status = try show.message(2) {
                fieldCounter = status.int(1)
                hasFieldCounter = true
            }
            return []
        }
        if let edit = try incoming.message(Field.imeBatchEdit) {
            if !hasIMECounter { imeCounter = edit.int(1) }
            if !hasFieldCounter { fieldCounter = edit.int(2) }
            return []
        }
        if let voice = try incoming.message(Field.voiceBegin) {
            return [.voiceStarted(session: voice.int(1))]
        }
        if incoming.has(Field.error) { return [.rejected] }
        if incoming.has(Field.voiceEnd) { return [.voiceEnded] }
        return []
    }

    private func message(_ field: Int, _ body: (inout ProtoWriter) -> Void) -> Data {
        FrameDecoder.frame(ProtoWriter { $0.message(field, body) }.data)
    }
}
