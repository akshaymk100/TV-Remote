import XCTest
@testable import AndroidTVKit

final class PairingTests: XCTestCase {
    func testWholeConversation() {
        var session = PairingSession()
        XCTAssertEqual(session.start(clientName: "My iPhone"), Vectors.pairingRequest)
        XCTAssertEqual(session.receive(Vectors.tvPairingAck), [.send(Vectors.pairingOptions)])
        XCTAssertEqual(session.receive(Vectors.tvOptions), [.send(Vectors.pairingConfiguration)])
        XCTAssertEqual(session.receive(Vectors.tvConfigurationAck), [.codeRequested])
        XCTAssertEqual(session.submit(secret: Data(0..<32)), Vectors.pairingSecret)
        XCTAssertEqual(session.receive(Vectors.tvSecretAck), [.paired])
    }

    func testRejectedCode() {
        var session = PairingSession()
        XCTAssertEqual(session.receive(Vectors.tvBadSecret), [.failed(.rejected(status: 402))])
    }

    func testSecret() throws {
        let client = try XCTUnwrap(RSAPublicKey(pkcs1: Vectors.clientKey))
        let server = try XCTUnwrap(RSAPublicKey(pkcs1: Vectors.serverKey))
        var hashed = Data()
        let secret = PairingCode(Vectors.code.lowercased())?.secret(client: client, server: server) {
            hashed = $0
            return Vectors.secret
        }
        XCTAssertEqual(hashed, Vectors.secretInput)
        XCTAssertEqual(secret, Vectors.secret)
    }

    func testMistypedCodeIsCaughtLocally() throws {
        let key = try XCTUnwrap(RSAPublicKey(pkcs1: Vectors.clientKey))
        let code = try XCTUnwrap(PairingCode("00BEEF"))
        XCTAssertNil(code.secret(client: key, server: key) { _ in Data([0xFF]) })
    }

    func testCodeFormat() {
        XCTAssertNotNil(PairingCode("a1B2c3"))
        for bad in ["", "12345", "1234567", "12345G", "１２３４５６"] {
            XCTAssertNil(PairingCode(bad), bad)
        }
    }
}

final class CertificateTests: XCTestCase {
    func testMatchesReferenceByteForByte() {
        let certificate = SelfSignedCertificate.make(commonName: "TV Remote", publicKey: Vectors.clientKey) { body in
            XCTAssertEqual(body, Vectors.certificateBody)
            return Vectors.certificateSignature
        }
        XCTAssertEqual(certificate, Vectors.certificate)
    }

    func testEveryPhoneHasItsOwnName() throws {
        let one = try XCTUnwrap(RSAPublicKey(pkcs1: Vectors.clientKey)).phoneName
        let other = try XCTUnwrap(RSAPublicKey(pkcs1: Vectors.serverKey)).phoneName
        XCTAssertNotNil(one.range(of: "^TV Remote [0-9A-F]{8}$", options: .regularExpression), one)
        XCTAssertNotEqual(one, other)
    }

    func testRejectsMalformedKeys() {
        XCTAssertNil(RSAPublicKey(pkcs1: Data()))
        for length in 0..<Vectors.clientKey.count {
            XCTAssertNil(RSAPublicKey(pkcs1: Vectors.clientKey.prefix(length)))
        }
    }
}

final class RemoteTests: XCTestCase {
    func testHandshakeAgreesOnSharedFeatures() {
        var session = RemoteSession()
        XCTAssertTrue(session.supportsVoice)
        XCTAssertEqual(session.receive(Vectors.tvConfigure), [
            .send(Vectors.configureReply), .info(TVInfo(manufacturer: "Sony", model: "BRAVIA 4K")),
        ])
        XCTAssertEqual(session.receive(Vectors.tvSetActive), [.send(Vectors.setActiveReply)])
        XCTAssertEqual(session.receive(Vectors.tvOn), [.power(isOn: true)])
        XCTAssertEqual(session.receive(Vectors.tvOff), [.power(isOn: false)])
        XCTAssertTrue(session.supportsVoice)
    }

    func testTVWithoutVoice() {
        var session = RemoteSession()
        _ = session.receive(Vectors.tvConfigureNoVoice)
        XCTAssertFalse(session.supportsVoice)
    }

    func testStatusUpdates() {
        var session = RemoteSession()
        XCTAssertEqual(session.receive(Vectors.tvPing), [.send(Vectors.pingReply)])
        XCTAssertEqual(session.receive(Vectors.tvVolume), [.volume(TVVolume(level: 13, maximum: 100, isMuted: true))])
        XCTAssertEqual(session.receive(Vectors.tvApp), [.currentApp(package: "com.netflix.ninja")])
        XCTAssertEqual(session.receive(Vectors.tvVoiceBegin), [.voiceStarted(session: 42)])
        XCTAssertEqual(session.receive(Vectors.tvError), [.rejected])
    }

    func testCommands() {
        var session = RemoteSession()
        XCTAssertEqual(session.key(.home), Vectors.keyHome)
        XCTAssertEqual(session.key(.dpadCenter, .startLong), Vectors.keyCenterLong)
        XCTAssertEqual(session.open(link: "https://www.youtube.com"), Vectors.launchLink)
        XCTAssertEqual(session.voiceBegin(session: 42), Vectors.voiceBegin)
        XCTAssertEqual(session.voice(samples: Data([1, 2]), session: 42), Vectors.voicePayload)
        XCTAssertEqual(session.voiceEnd(session: 42), Vectors.voiceEnd)
        _ = session.receive(Vectors.tvApp) // carries the counters that text has to echo
        XCTAssertEqual(session.insert(text: "नमस्ते tv"), Vectors.insertText)
    }

    func testMessagesSplitAndJoinedAcrossPackets() {
        var session = RemoteSession()
        let stream = Vectors.tvVolume + Vectors.tvApp + Vectors.tvOn
        let expected: [RemoteSession.Event] = [
            .volume(TVVolume(level: 13, maximum: 100, isMuted: true)),
            .currentApp(package: "com.netflix.ninja"),
            .power(isOn: true),
        ]
        XCTAssertEqual(session.receive(stream), expected)
        XCTAssertEqual(stream.flatMap { session.receive(Data([$0])) }, expected)
    }

    func testBadInput() {
        var skipsOne = RemoteSession()
        XCTAssertEqual(skipsOne.receive(Data([0x02, 0x0A, 0x7F]) + Vectors.tvOn), [.power(isOn: true)])
        var tooLarge = RemoteSession()
        XCTAssertEqual(tooLarge.receive(Data([0xFF, 0xFF, 0xFF, 0xFF, 0x7F])), [.failed])
        var endless = RemoteSession()
        XCTAssertEqual(endless.receive(Data(repeating: 0xFF, count: 12)), [.failed])
    }

    func testSurvivesRandomBytes() {
        var generator = SystemRandomNumberGenerator()
        for _ in 0..<5000 {
            var session = RemoteSession()
            let body = Data((0..<Int.random(in: 0..<60)).map { _ in UInt8.random(in: 0...255, using: &generator) })
            _ = session.receive(FrameDecoder.frame(body))
            _ = session.receive(body)
        }
    }
}

final class AppLinksTests: XCTestCase {
    func testKnownAppsUseTheirOwnLinksFirst() {
        XCTAssertEqual(AppLinks(target: "com.netflix.ninja").links, ["netflix://", "https://www.netflix.com/title"])
        for package in ["com.google.android.youtube.tv", "com.amazon.amazonvideo.livingroom", "in.startv.hotstar"] {
            XCTAssertFalse(AppLinks(target: package).links[0].hasPrefix("market:"), package)
        }
    }

    func testOtherTargets() {
        XCTAssertEqual(AppLinks(target: "com.example.app").links, ["market://launch?id=com.example.app"])
        XCTAssertEqual(AppLinks(target: "https://example.com").links, ["https://example.com"])
    }

    func testRecognisesThatTheAppOpened() {
        let hotstar = AppLinks(target: "in.startv.hotstar")
        XCTAssertFalse(hotstar.isOpen(before: "launcher", now: "launcher"))
        XCTAssertFalse(hotstar.isOpen(before: "launcher", now: "com.android.vending"))
        XCTAssertTrue(hotstar.isOpen(before: "launcher", now: "in.startv.hotstar.dplus.tv"))
        XCTAssertTrue(hotstar.isOpen(before: "launcher", now: "a.renamed.app"))
        XCTAssertTrue(hotstar.isOpen(before: "in.startv.hotstar", now: "in.startv.hotstar"))
    }
}

/// A TV that opens some links, and rejects others the way real ones do: an error, then hanging up.
@MainActor
private final class FakeTV: LaunchTarget {
    var isConnected = true
    var currentApp: String
    let apps: [String: String]
    let ignored: Set<String>
    let hangsUpAfterOpening: Bool
    private(set) var links: [String] = []
    let launcher: AppLauncher

    init(showing: String = "launcher", apps: [String: String], ignores: Set<String> = [], hangsUpAfterOpening: Bool = false) {
        currentApp = showing
        self.apps = apps
        ignored = ignores
        self.hangsUpAfterOpening = hangsUpAfterOpening
        var timing = AppLauncher.Timing()
        timing.confirm = 0.3
        timing.error = 0.2
        timing.reconnect = 1
        timing.settle = 0.2
        launcher = AppLauncher(timing: timing)
    }

    func open(link: String) {
        XCTAssertTrue(isConnected, "\(link) was sent without a connection")
        links.append(link)
        if ignored.contains(link) { return }
        let app = apps[link]
        Task {
            try await Task.sleep(nanoseconds: 20_000_000)
            if let app, !hangsUpAfterOpening { return currentApp = currentApp.isEmpty ? "" : app }
            isConnected = false
            launcher.linkRejected()
            try await Task.sleep(nanoseconds: 200_000_000)
            isConnected = true
            if let app { currentApp = app }
        }
    }
}

@MainActor
final class AppLauncherTests: XCTestCase {
    private let hotstar = "in.startv.hotstar"

    func testFirstLinkWorks() async {
        let tv = FakeTV(apps: ["https://www.youtube.com": "com.google.android.youtube.tv"])
        let outcome = await tv.launcher.launch("com.google.android.youtube.tv", on: tv)
        XCTAssertEqual(outcome, .opened)
        XCTAssertEqual(tv.links, ["https://www.youtube.com"])
    }

    func testGoesOnAfterTheTVHangsUp() async {
        let tv = FakeTV(apps: ["https://www.hotstar.com": hotstar])
        let outcome = await tv.launcher.launch(hotstar, on: tv)
        XCTAssertEqual(outcome, .opened)
        XCTAssertEqual(tv.links, ["hotstar://", "https://www.hotstar.com"])
    }

    func testHangingUpAfterOpeningIsNotAFailure() async {
        let tv = FakeTV(apps: ["hotstar://": hotstar], hangsUpAfterOpening: true)
        let outcome = await tv.launcher.launch(hotstar, on: tv)
        XCTAssertEqual(outcome, .opened)
        XCTAssertEqual(tv.links, ["hotstar://"])
    }

    func testFallsBackToTheStorePage() async {
        let store = "https://play.google.com/store/apps/details?id=\(hotstar)"
        let tv = FakeTV(apps: [store: "com.android.vending"], ignores: ["https://www.hotstar.com"])
        let outcome = await tv.launcher.launch(hotstar, on: tv)
        XCTAssertEqual(outcome, .storePage)
        XCTAssertEqual(tv.links, ["hotstar://", "https://www.hotstar.com", store])
    }

    func testReportsFailure() async {
        let tv = FakeTV(apps: [:])
        let outcome = await tv.launcher.launch("https://example.com", on: tv)
        XCTAssertEqual(outcome, .failed)
    }

    func testTVThatDoesNotReportApps() async {
        let working = FakeTV(showing: "", apps: ["netflix://": "com.netflix.ninja"])
        let sent = await working.launcher.launch("com.netflix.ninja", on: working)
        XCTAssertEqual(sent, .unconfirmed)
        XCTAssertEqual(working.links, ["netflix://"])

        let rejecting = FakeTV(showing: "", apps: ["https://www.netflix.com/title": "com.netflix.ninja"])
        let second = await rejecting.launcher.launch("com.netflix.ninja", on: rejecting)
        XCTAssertEqual(second, .unconfirmed)
        XCTAssertEqual(rejecting.links, ["netflix://", "https://www.netflix.com/title"])
    }

    func testCancelling() async {
        let tv = FakeTV(apps: [:], ignores: ["hotstar://"])
        let launch = Task { await tv.launcher.launch(hotstar, on: tv) }
        try? await Task.sleep(nanoseconds: 100_000_000)
        launch.cancel()
        let outcome = await launch.value
        XCTAssertEqual(outcome, .cancelled)
        XCTAssertEqual(tv.links, ["hotstar://"])
    }
}

final class KeyCodeTests: XCTestCase {
    func testImplicitValues() {
        XCTAssertEqual(KeyCode.digit9.rawValue, 16)
        XCTAssertEqual(KeyCode.dpadCenter.rawValue, 23)
        XCTAssertEqual(KeyCode.digit(0), .digit0)
        XCTAssertNil(KeyCode.digit(10))
    }
}
