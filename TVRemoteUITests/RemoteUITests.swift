import XCTest

/// Pairs the real app with tools/mock_tv.py over the real protocol, then uses it.
/// The simulator shares the Mac's network and files, so the mock TV is at 127.0.0.1.
@MainActor
final class RemoteUITests: XCTestCase {
    private let state = URL(fileURLWithPath: "/tmp/mock_tv")

    func testPairAndControl() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launch()

        // Pair
        XCTAssertTrue(app.buttons["Add a TV"].waitForExistence(timeout: 20))
        capture("1 No TV")
        app.buttons["Add a TV"].tap()
        let address = app.textFields["address"]
        XCTAssertTrue(address.waitForExistence(timeout: 10))
        address.tap()
        address.typeText("127.0.0.1")
        app.buttons["Connect"].tap()

        let codeField = app.textFields["code"]
        XCTAssertTrue(codeField.waitForExistence(timeout: 20))
        capture("2 Pairing")
        let code = try String(contentsOf: state.appendingPathComponent("code.txt"), encoding: .utf8)
        XCTAssertEqual(code.count, 6)

        // A mistyped code can be corrected without starting over.
        let wrong = (code.hasPrefix("0") ? "1" : "0") + code.dropFirst()
        codeField.typeText(wrong)
        XCTAssertTrue(app.staticTexts["That code doesn't match the one on the TV. Check it and try again."]
            .waitForExistence(timeout: 5))
        codeField.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 6) + code)
        expectEvent("paired")
        expectEvent("pong")

        // Control
        let volume = app.staticTexts["volumeLevel"]
        XCTAssertTrue(volume.waitForExistence(timeout: 10))
        XCTAssertEqual(volume.label, "13")
        app.buttons["Volume up"].tap()
        expectEvent("KEYCODE_VOLUME_UP SHORT")
        expectation(for: NSPredicate(format: "label == '14'"), evaluatedWith: volume)
        waitForExpectations(timeout: 5)

        for (button, event) in [
            ("Home", "KEYCODE_HOME SHORT"), ("Back", "KEYCODE_BACK SHORT"), ("Mute", "KEYCODE_VOLUME_MUTE SHORT"),
            ("Channel down", "KEYCODE_CHANNEL_DOWN SHORT"),
            ("Netflix", "launch netflix://"),
            // The mock TV rejects this app's first link and hangs up, so the second one has to be tried.
            ("JioHotstar", "launch https://www.hotstar.com"),
        ] {
            app.buttons[button].tap()
            expectEvent(event)
        }
        app.buttons["Unmute"].tap()

        let pad = app.descendants(matching: .any)["touchpad"]
        pad.tap()
        expectEvent("KEYCODE_DPAD_CENTER SHORT")
        pad.swipeLeft()
        expectEvent("KEYCODE_DPAD_LEFT SHORT")
        XCTAssertEqual(try events().filter { $0 == "KEYCODE_DPAD_LEFT SHORT" }.count, 1, "One swipe is one step")
        pad.swipeDown()
        expectEvent("KEYCODE_DPAD_DOWN SHORT")
        pad.press(forDuration: 1)
        expectEvent("KEYCODE_DPAD_CENTER START_LONG")
        expectEvent("KEYCODE_DPAD_CENTER END_LONG")
        capture("3 Remote")

        app.buttons["Show arrow buttons"].tap()
        app.buttons["Right"].tap()
        expectEvent("KEYCODE_DPAD_RIGHT SHORT")
        capture("4 Arrows")

        app.buttons["Keyboard"].tap()
        let text = app.textFields["Text for the TV"]
        XCTAssertTrue(text.waitForExistence(timeout: 5))
        text.typeText("cricket")
        capture("5 Keyboard")
        app.buttons["Send"].firstMatch.tap()
        expectEvent("text 3 4 cricket")

        // The pairing has to survive a restart.
        app.terminate()
        app.launch()
        XCTAssertTrue(app.staticTexts["volumeLevel"].waitForExistence(timeout: 15))
        app.buttons["Power"].tap()
        expectEvent("KEYCODE_POWER SHORT")
    }

    private func events() throws -> [Substring] {
        try String(contentsOf: state.appendingPathComponent("events.txt"), encoding: .utf8).split(separator: "\n")
    }

    private func expectEvent(_ event: String, file: StaticString = #filePath, line: UInt = #line) {
        let deadline = Date.now + 8
        var log = ""
        repeat {
            log = (try? String(contentsOf: state.appendingPathComponent("events.txt"), encoding: .utf8)) ?? ""
            if log.split(separator: "\n").contains(Substring(event)) { return }
            Thread.sleep(forTimeInterval: 0.1)
        } while Date.now < deadline
        XCTFail("The TV never got \"\(event)\". It got:\n\(log)", file: file, line: line)
    }

    private func capture(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
