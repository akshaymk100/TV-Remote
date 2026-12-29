import AndroidTVKit
import Foundation
import Network
import Observation

/// Keeps the selected TV connected while the app is open, and sends it commands.
@MainActor
@Observable
final class TVController: LaunchTarget {
    enum Status {
        case noTV
        case connecting
        case connected
        /// Not found on the network. Attempts to connect go on in the background.
        case unreachable
        /// The TV doesn't know this phone (any more).
        case notPaired
        /// This phone has no usable key, so it can't connect to anything.
        case unusable(String)
    }

    struct LaunchProblem {
        let title: String
        let message: String
    }

    enum Voice {
        case idle, starting, listening
    }

    private(set) var status = Status.noTV
    private(set) var isOn = false
    private(set) var volume: TVVolume?
    private(set) var currentApp = ""
    private(set) var voice = Voice.idle
    var launchProblem: LaunchProblem?

    let settings: AppSettings

    @ObservationIgnored private var isActive = false
    @ObservationIgnored private var channel: TLSChannel?
    @ObservationIgnored private var session = RemoteSession()
    @ObservationIgnored private var failedAttempts = 0
    /// Whether the TV completed the TLS handshake but has not said anything yet.
    @ObservationIgnored private var isAwaitingFirstMessage = false
    @ObservationIgnored private var silentRefusals = 0
    @ObservationIgnored private var retry: Task<Void, Never>?
    @ObservationIgnored private var watchdog: Task<Void, Never>?

    @ObservationIgnored private let launcher = AppLauncher()
    /// Outlives a lost connection, because the TV hangs up when it can't open a link.
    @ObservationIgnored private var launching: Task<Void, Never>?

    @ObservationIgnored private var recorder: VoiceRecorder?
    @ObservationIgnored private var voiceSession: Int?
    @ObservationIgnored private var voiceTimeout: Task<Void, Never>?

    init(settings: AppSettings) {
        self.settings = settings
    }

    var isConnected: Bool {
        if case .connected = status { true } else { false }
    }

    // MARK: Connecting

    /// Call when the app comes to the front. iOS drops connections of apps in the background.
    func activate() {
        guard !isActive else { return }
        isActive = true
        connectAfresh()
    }

    func deactivate() {
        isActive = false
        launching?.cancel()
        disconnect()
    }

    func select(_ tv: SavedTV) {
        settings.selectedID = tv.id
        connectAfresh()
    }

    func remove(_ tv: SavedTV) {
        let wasSelected = settings.selectedTV?.id == tv.id
        settings.tvs.removeAll { $0.id == tv.id }
        if wasSelected {
            settings.selectedID = settings.tvs.first?.id
            connectAfresh()
        }
    }

    func connectAfresh() {
        failedAttempts = 0
        silentRefusals = 0
        launching?.cancel()
        volume = nil
        currentApp = ""
        isOn = false
        connect()
    }

    private func connect() {
        disconnect()
        isAwaitingFirstMessage = false
        guard isActive else { return }
        guard let tv = settings.selectedTV else {
            status = .noTV
            return
        }
        if failedAttempts == 0 { status = .connecting }

        // Alternates between the last address and the Bonjour name, in case the address has changed.
        let endpoint: NWEndpoint = if let name = tv.serviceName, failedAttempts % 2 == 1 {
            TVDiscovery.endpoint(forService: name)
        } else {
            .hostPort(host: NWEndpoint.Host(tv.host), port: 6466)
        }
        do {
            session = RemoteSession()
            channel = TLSChannel(to: endpoint, identity: try ClientIdentity.shared.get()) { [weak self] in
                self?.handle($0)
            }
            expectData(within: 6)
        } catch {
            status = .unusable(error.localizedDescription)
        }
    }

    private func disconnect() {
        retry?.cancel()
        watchdog?.cancel()
        stopVoice(notifyTV: isConnected)
        channel?.close()
        channel = nil
    }

    private func connectionFailed() {
        // A connection that worked gets a quick, silent first retry.
        let wasConnected = isConnected
        launcher.linkRejected()
        disconnect()
        failedAttempts += 1
        // Some TVs just hang up on a phone they don't know, instead of refusing its certificate.
        if isAwaitingFirstMessage { silentRefusals += 1 }
        isAwaitingFirstMessage = false
        guard silentRefusals < 3 else {
            status = .notPaired
            return
        }
        status = wasConnected ? .connecting : .unreachable
        let delay = wasConnected ? 0.3 : min(pow(2, Double(failedAttempts - 1)), 8)
        retry = Task { [weak self] in
            try? await Task.sleep(for: .seconds(delay))
            if !Task.isCancelled { self?.connect() }
        }
    }

    /// The TV pings every 5 seconds, so a longer silence means that the connection is dead.
    private func expectData(within seconds: Double) {
        watchdog?.cancel()
        watchdog = Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            if !Task.isCancelled { self?.connectionFailed() }
        }
    }

    private func handle(_ event: TLSChannel.Event) {
        switch event {
        case .ready:
            isAwaitingFirstMessage = true
            if let tv = settings.selectedTV, let host = channel?.remoteHost, host != tv.host,
               let index = settings.tvs.firstIndex(where: { $0.id == tv.id }) {
                settings.tvs[index].host = host
            }
        case .received(let data):
            isAwaitingFirstMessage = false
            silentRefusals = 0
            expectData(within: 16)
            for event in session.receive(data) { handle(event) }
        case .closed(.rejected):
            disconnect()
            status = .notPaired
        case .closed(.failed):
            connectionFailed()
        }
    }

    private func handle(_ event: RemoteSession.Event) {
        switch event {
        case .send(let data):
            channel?.send(data)
        case .info:
            break
        case .power(let isOn):
            self.isOn = isOn
            failedAttempts = 0
            status = .connected
        case .volume(let volume):
            self.volume = volume
        case .currentApp(let package):
            currentApp = package
        case .voiceStarted(let id):
            voiceStarted(id)
        case .voiceEnded:
            stopVoice(notifyTV: false)
        case .rejected:
            launcher.linkRejected()
        case .failed:
            connectionFailed()
        }
    }

    // MARK: Commands

    func press(_ key: KeyCode, _ direction: KeyDirection = .short) {
        // Whoever is already navigating doesn't want another attempt to open an app to interrupt.
        launching?.cancel()
        send(session.key(key, direction))
    }

    func launch(_ shortcut: AppShortcut) {
        launching?.cancel()
        guard isConnected else { return reconnectIfUnreachable() }
        launching = Task {
            switch await launcher.launch(shortcut.target, on: self) {
            case .opened, .unconfirmed, .cancelled:
                break
            case .storePage:
                launchProblem = LaunchProblem(
                    title: "\(shortcut.name) can't be opened directly",
                    message: "Its Play Store page is on the TV instead. Select Open there."
                )
            case .failed:
                launchProblem = LaunchProblem(
                    title: "\(shortcut.name) didn't open",
                    message: "Check that it's installed on the TV. You can change how it's opened under App shortcuts in Settings."
                )
            }
        }
    }

    func open(link: String) {
        send(session.open(link: link))
    }

    func type(_ text: String) {
        guard !text.isEmpty else { return }
        send(session.insert(text: text))
    }

    private func send(_ command: Data) {
        if isConnected {
            channel?.send(command)
        } else {
            reconnectIfUnreachable()
        }
    }

    /// The person is trying to use the remote, so don't wait for the next scheduled attempt.
    private func reconnectIfUnreachable() {
        if case .unreachable = status { connect() }
    }

    // MARK: Voice

    func toggleVoice() {
        guard voice == .idle else { return stopVoice(notifyTV: true) }
        guard isConnected, session.supportsVoice else {
            // Opens the TV's own search or assistant.
            return press(.search)
        }
        voice = .starting
        Task {
            guard await VoiceRecorder.requestPermission() else {
                voice = .idle
                return press(.search)
            }
            guard voice == .starting, isConnected else { return voice = .idle }
            press(.search)
            endVoice(after: 2)
        }
    }

    private func voiceStarted(_ id: Int) {
        guard voice == .starting else { return }
        let recorder = VoiceRecorder { [weak self] chunk in
            guard let self, voiceSession == id else { return }
            channel?.send(session.voice(samples: chunk, session: id))
        }
        channel?.send(session.voiceBegin(session: id))
        self.recorder = recorder
        voiceSession = id
        do {
            try recorder.start()
            voice = .listening
            endVoice(after: 10)
        } catch {
            stopVoice(notifyTV: true)
        }
    }

    private func stopVoice(notifyTV: Bool) {
        voiceTimeout?.cancel()
        let rest = recorder?.stop() ?? Data()
        if notifyTV, let id = voiceSession {
            if !rest.isEmpty { channel?.send(session.voice(samples: rest, session: id)) }
            channel?.send(session.voiceEnd(session: id))
        }
        recorder = nil
        voiceSession = nil
        if voice != .idle { voice = .idle }
    }

    private func endVoice(after seconds: Double) {
        voiceTimeout?.cancel()
        voiceTimeout = Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            if !Task.isCancelled { self?.stopVoice(notifyTV: true) }
        }
    }
}
