import AndroidTVKit
import SwiftUI

/// Swipe to move the selection by exactly one step, however long the swipe is. Tap to select, hold for a long press.
struct TouchPad: View {
    @Environment(AppSettings.self) private var settings
    @AppStorage("hasUsedTouchPad") private var hasUsedTouchPad = false
    let press: (KeyCode, KeyDirection) -> Void

    private static let swipeDistance = 24.0

    @GestureState private var isTouching = false
    /// Where the finger went down. Nil when there is no touch.
    @State private var start: CGPoint?
    @State private var hasMoved = false
    @State private var isLongPress = false
    @State private var longPressTimer: Task<Void, Never>?

    var body: some View {
        RoundedRectangle(cornerRadius: 32)
            .fill(Theme.pad)
            .overlay {
                if !hasUsedTouchPad {
                    Text("Swipe to move\nTap to select")
                        .multilineTextAlignment(.center)
                        .foregroundStyle(.secondary)
                }
            }
            .gesture(
                DragGesture(minimumDistance: 0)
                    .updating($isTouching) { _, state, _ in state = true }
                    .onChanged { moved(to: $0.location) }
                    .onEnded { _ in ended(isCancelled: false) }
            )
            // A gesture the system interrupts never reaches onEnded.
            .onChange(of: isTouching) { _, isTouching in
                if !isTouching { ended(isCancelled: true) }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Touchpad")
            .accessibilityIdentifier("touchpad")
            .accessibilityAddTraits(.allowsDirectInteraction)
    }

    private func moved(to location: CGPoint) {
        guard let start else {
            self.start = location
            hasMoved = false
            isLongPress = false
            longPressTimer = Task {
                try? await Task.sleep(for: .milliseconds(500))
                guard !Task.isCancelled else { return }
                isLongPress = true
                send(.dpadCenter, .startLong)
            }
            return
        }
        guard !hasMoved, !isLongPress else { return }

        let dx = location.x - start.x, dy = location.y - start.y
        guard max(abs(dx), abs(dy)) >= Self.swipeDistance else { return }
        hasMoved = true
        longPressTimer?.cancel()
        if abs(dx) > abs(dy) {
            send(dx > 0 ? .dpadRight : .dpadLeft, .short)
        } else {
            send(dy > 0 ? .dpadDown : .dpadUp, .short)
        }
    }

    private func ended(isCancelled: Bool) {
        guard start != nil else { return }
        start = nil
        longPressTimer?.cancel()
        if isLongPress {
            press(.dpadCenter, .endLong)
        } else if !hasMoved, !isCancelled {
            send(.dpadCenter, .short)
        }
        hasUsedTouchPad = true
    }

    private func send(_ key: KeyCode, _ direction: KeyDirection) {
        if settings.usesHaptics { Haptics.tap() }
        press(key, direction)
    }
}

/// Arrow buttons around an OK button, for people who prefer them to swiping.
struct DirectionPad: View {
    let press: (KeyCode, KeyDirection) -> Void

    var body: some View {
        GeometryReader { geometry in
            let size = min(geometry.size.width, geometry.size.height)
            ZStack {
                Circle().fill(Theme.pad)
                VStack(spacing: 0) {
                    arrow("Up", "chevron.up", .dpadUp, size)
                    HStack(spacing: 0) {
                        arrow("Left", "chevron.left", .dpadLeft, size)
                        PressArea(name: "OK", action: { press(.dpadCenter, .short) }) {
                            Text("OK")
                                .font(.title3.weight(.medium))
                                .frame(width: size * 0.36, height: size * 0.36)
                                .background(Theme.background, in: Circle())
                        }
                        arrow("Right", "chevron.right", .dpadRight, size)
                    }
                    arrow("Down", "chevron.down", .dpadDown, size)
                }
            }
            .frame(width: size, height: size)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private func arrow(_ name: String, _ image: String, _ key: KeyCode, _ size: Double) -> some View {
        PressArea(name: name, repeats: true, action: { press(key, .short) }) {
            Image(systemName: image)
                .font(.title2.weight(.medium))
                .foregroundStyle(Theme.icon)
                .frame(width: size * 0.32, height: size * 0.32)
        }
    }
}
