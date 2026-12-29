import Foundation

/// The TV, as far as opening apps is concerned.
@MainActor
public protocol LaunchTarget: AnyObject {
    var isConnected: Bool { get }
    /// The package the TV says is open, or an empty string if it doesn't say.
    var currentApp: String { get }
    func open(link: String)
}

/// Opens an app by trying its links until one works.
///
/// A TV that can't open a link sends an error and then hangs up, so a launch has to continue on the
/// next connection. A website that no app handles gets no reaction at all.
@MainActor
public final class AppLauncher {
    public enum Outcome: Equatable, Sendable {
        case opened
        /// Nothing went wrong, but this TV doesn't say which app is open.
        case unconfirmed
        /// None of the links worked, so the app's Play Store page is open instead. It has an Open button.
        case storePage
        case failed
        case cancelled
    }

    public struct Timing: Sendable {
        /// Apps that weren't running can take this long to be reported.
        var confirm = 8.0
        /// How long to look out for an error from a TV that doesn't report apps.
        var error = 3.0
        var reconnect = 10.0
        /// How long the TV takes to hang up after an error, or to report the open app after reconnecting.
        var settle = 1.5

        public init() {}
    }

    private let timing: Timing
    private var wasRejected = false

    public init(timing: Timing = Timing()) {
        self.timing = timing
    }

    /// Call when the TV reports an error or the connection is lost.
    public func linkRejected() {
        wasRejected = true
    }

    public func launch(_ target: String, on tv: LaunchTarget) async -> Outcome {
        let app = AppLinks(target: target)
        let before = tv.currentApp
        for link in app.links {
            let outcome = await attempt(link, on: tv) { app.isOpen(before: before, now: $0) }
            if outcome != .failed { return outcome }
        }
        guard let storeLink = app.storeLink else { return .failed }
        let outcome = await attempt(storeLink, on: tv) { $0 == AppLinks.playStore }
        return outcome == .opened ? .storePage : outcome
    }

    private func attempt(_ link: String, on tv: LaunchTarget, isOpen: (String) -> Bool) async -> Outcome {
        guard await wait(timing.reconnect, for: { tv.isConnected }) else {
            return Task.isCancelled ? .cancelled : .failed
        }
        let reportsApps = !tv.currentApp.isEmpty
        wasRejected = false
        tv.open(link: link)
        _ = await wait(reportsApps ? timing.confirm : timing.error) { isOpen(tv.currentApp) || wasRejected }

        if wasRejected, !isOpen(tv.currentApp) {
            // Some TVs also hang up after opening an app, so see what is open before going on.
            _ = await wait(timing.settle) { !tv.isConnected }
            _ = await wait(timing.reconnect) { tv.isConnected }
            _ = await wait(timing.settle) { isOpen(tv.currentApp) }
        }
        if Task.isCancelled { return .cancelled }
        if isOpen(tv.currentApp) { return .opened }
        return reportsApps || wasRejected ? .failed : .unconfirmed
    }

    /// Returns whether the condition became true in time.
    private func wait(_ seconds: Double, for condition: () -> Bool) async -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        while !Task.isCancelled {
            if condition() { return true }
            if Date() >= deadline { return false }
            try? await Task.sleep(nanoseconds: 50_000_000)
        }
        return false
    }
}
