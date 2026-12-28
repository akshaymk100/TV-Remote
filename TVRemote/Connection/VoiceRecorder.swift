import AndroidTVKit
import AVFoundation

/// Records the microphone in the format and chunk size the TV expects.
final class VoiceRecorder: @unchecked Sendable {
    private let engine = AVAudioEngine()
    private let onChunk: @MainActor (Data) -> Void
    /// Converted audio that doesn't fill a chunk yet. The audio thread adds to it, so `lock` protects it.
    private var pending = Data()
    private let lock = NSLock()

    init(onChunk: @escaping @MainActor (Data) -> Void) {
        self.onChunk = onChunk
    }

    static func requestPermission() async -> Bool {
        await AVAudioApplication.requestRecordPermission()
    }

    func start() throws {
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.record, mode: .measurement)
        try session.setActive(true)

        let input = engine.inputNode
        let inputFormat = input.outputFormat(forBus: 0)
        guard inputFormat.sampleRate > 0, inputFormat.channelCount > 0,
              let outputFormat = AVAudioFormat(
                  commonFormat: .pcmFormatInt16, sampleRate: RemoteSession.voiceSampleRate, channels: 1, interleaved: true
              ),
              let converter = AVAudioConverter(from: inputFormat, to: outputFormat)
        else { throw CocoaError(.featureUnsupported) }

        input.installTap(onBus: 0, bufferSize: 4096, format: inputFormat) { [weak self] buffer, _ in
            self?.convert(buffer, with: converter, to: outputFormat)
        }
        engine.prepare()
        try engine.start()
    }

    /// Stops recording and returns the audio that had not filled a chunk yet.
    func stop() -> Data {
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        return lock.withLock {
            defer { pending = Data() }
            return pending
        }
    }

    private func convert(_ buffer: AVAudioPCMBuffer, with converter: AVAudioConverter, to format: AVAudioFormat) {
        let ratio = format.sampleRate / buffer.format.sampleRate
        let capacity = AVAudioFrameCount(Double(buffer.frameLength) * ratio) + 64
        guard let output = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: capacity) else { return }

        nonisolated(unsafe) var isConsumed = false
        converter.convert(to: output, error: nil) { _, status in
            status.pointee = isConsumed ? .noDataNow : .haveData
            defer { isConsumed = true }
            return isConsumed ? nil : buffer
        }
        guard output.frameLength > 0, let samples = output.int16ChannelData?[0] else { return }
        let converted = Data(bytes: samples, count: Int(output.frameLength) * MemoryLayout<Int16>.size)

        let chunks = lock.withLock {
            pending.append(converted)
            var chunks: [Data] = []
            while pending.count >= RemoteSession.voiceChunkSize {
                chunks.append(Data(pending.prefix(RemoteSession.voiceChunkSize)))
                pending = Data(pending.dropFirst(RemoteSession.voiceChunkSize))
            }
            return chunks
        }
        for chunk in chunks {
            DispatchQueue.main.async { [onChunk] in
                MainActor.assumeIsolated { onChunk(chunk) }
            }
        }
    }
}
