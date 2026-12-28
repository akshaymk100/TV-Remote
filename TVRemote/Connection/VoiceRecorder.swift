import AndroidTVKit
import AVFoundation

/// Records the microphone in the format and chunk size the TV expects.
final class VoiceRecorder: @unchecked Sendable {
    private let engine = AVAudioEngine()
    private let onChunk: @MainActor (Data) -> Void
    /// Only touched by the audio tap while recording, and by `stop` after the tap is removed.
    private var pending = Data()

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
        defer { pending = Data() }
        return pending
    }

    private func convert(_ buffer: AVAudioPCMBuffer, with converter: AVAudioConverter, to format: AVAudioFormat) {
        let ratio = format.sampleRate / buffer.format.sampleRate
        let capacity = AVAudioFrameCount(Double(buffer.frameLength) * ratio) + 64
        guard let output = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: capacity) else { return }

        var isConsumed = false
        converter.convert(to: output, error: nil) { _, status in
            status.pointee = isConsumed ? .noDataNow : .haveData
            defer { isConsumed = true }
            return isConsumed ? nil : buffer
        }
        guard output.frameLength > 0, let samples = output.int16ChannelData?[0] else { return }
        pending.append(Data(bytes: samples, count: Int(output.frameLength) * MemoryLayout<Int16>.size))

        while pending.count >= RemoteSession.voiceChunkSize {
            let chunk = Data(pending.prefix(RemoteSession.voiceChunkSize))
            pending = Data(pending.dropFirst(RemoteSession.voiceChunkSize))
            DispatchQueue.main.async { [onChunk] in
                MainActor.assumeIsolated { onChunk(chunk) }
            }
        }
    }
}
