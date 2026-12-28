import SwiftUI

enum Theme {
    static let background = Color(red: 0.118, green: 0.118, blue: 0.118)
    static let pad = Color(red: 0.18, green: 0.18, blue: 0.18)
    static let button = Color(red: 0.2, green: 0.2, blue: 0.2)
    static let icon = Color(white: 0.86)
    static let accent = Color(red: 0.22, green: 0.52, blue: 0.74)
    static let on = Color(red: 0.3, green: 0.74, blue: 0.36)
}

@MainActor
enum Haptics {
    private static let generator = UIImpactFeedbackGenerator(style: .light)

    static func tap() {
        generator.impactOccurred()
    }
}

/// Acts when touched, and keeps acting while held if `repeats` is set.
struct PressArea<Label: View>: View {
    @Environment(AppSettings.self) private var settings
    let name: String
    var repeats = false
    let action: () -> Void
    @ViewBuilder let label: Label

    @GestureState private var isTouching = false
    @State private var repetition: Task<Void, Never>?

    var body: some View {
        label
            .opacity(isTouching ? 0.45 : 1)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0).updating($isTouching) { _, state, _ in state = true })
            .onChange(of: isTouching) { _, isTouching in
                repetition?.cancel()
                guard isTouching else { return }
                perform()
                if repeats { startRepeating() }
            }
            .onDisappear { repetition?.cancel() }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(name)
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { perform() }
    }

    private func perform() {
        if settings.usesHaptics { Haptics.tap() }
        action()
    }

    private func startRepeating() {
        repetition = Task {
            try? await Task.sleep(for: .milliseconds(400))
            while !Task.isCancelled {
                perform()
                try? await Task.sleep(for: .milliseconds(120))
            }
        }
    }
}

struct RoundButton: View {
    let name: String
    let systemImage: String
    var tint = Theme.icon
    let action: () -> Void

    var body: some View {
        PressArea(name: name, action: action) {
            Image(systemName: systemImage)
                .font(.system(size: 25))
                .foregroundStyle(tint)
                .frame(width: 60, height: 60)
                .background(Theme.button, in: Circle())
        }
    }
}

/// A tall pill with a button at each end, used for volume and channels.
struct Rocker<Middle: View>: View {
    let upName: String
    let upImage: String
    let downName: String
    let downImage: String
    /// How much of the pill is filled, from 0 to 1.
    var level = 0.0
    let up: () -> Void
    let down: () -> Void
    @ViewBuilder let middle: Middle

    var body: some View {
        VStack(spacing: 0) {
            PressArea(name: upName, repeats: true, action: up) { icon(upImage) }
            middle.frame(height: 48)
            PressArea(name: downName, repeats: true, action: down) { icon(downImage) }
        }
        .frame(width: 60, height: 180)
        .background {
            GeometryReader { geometry in
                LinearGradient(colors: [Theme.accent.opacity(0.55), Theme.accent], startPoint: .top, endPoint: .bottom)
                    .frame(height: geometry.size.height * min(max(level, 0), 1))
                    .frame(maxHeight: .infinity, alignment: .bottom)
                    .animation(.easeOut(duration: 0.2), value: level)
            }
        }
        .background(Theme.button)
        .clipShape(Capsule())
    }

    private func icon(_ systemImage: String) -> some View {
        Image(systemName: systemImage)
            .font(.system(size: 20, weight: .medium))
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
