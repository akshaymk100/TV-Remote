import AndroidTVKit
import SwiftUI

struct RemoteView: View {
    private enum Sheet: String, Identifiable {
        case addTV, settings, keyboard, numbers
        var id: String { rawValue }
    }

    @Environment(TVController.self) private var tv
    @Environment(AppSettings.self) private var settings
    @AppStorage("showsArrowPad") private var showsArrows = false
    @State private var sheet: Sheet?

    var body: some View {
        VStack(spacing: 20) {
            header
            shortcuts
            pad
            controls
        }
        .padding(.vertical, 12)
        .background(Theme.background.ignoresSafeArea())
        .alert(
            "\(tv.failedLaunch ?? "The app") didn't open",
            isPresented: Binding { tv.failedLaunch != nil } set: { if !$0 { tv.failedLaunch = nil } }
        ) {
            Button("OK") {}
        } message: {
            Text("Check that it's installed on the TV. You can change how it's opened under App shortcuts in Settings.")
        }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .addTV: AddTVView()
            case .settings: SettingsView()
            case .keyboard: KeyboardView().presentationDetents([.height(260)])
            case .numbers: NumberPadView().presentationDetents([.height(480)])
            }
        }
    }

    private var header: some View {
        HStack {
            Button { sheet = .settings } label: {
                Image(systemName: "gearshape.fill").font(.system(size: 26)).foregroundStyle(Theme.icon)
                    .frame(width: 48, height: 48)
            }
            .accessibilityLabel("Settings")
            Spacer()
            tvMenu
            Spacer()
            PressArea(name: "Power", action: { tv.press(.power) }) {
                Image(systemName: "power")
                    .font(.system(size: 26, weight: .medium))
                    .foregroundStyle(tv.isConnected && tv.isOn ? Theme.on : Theme.icon)
                    .frame(width: 48, height: 48)
            }
        }
        .padding(.horizontal, 24)
    }

    private var tvMenu: some View {
        Menu {
            ForEach(settings.tvs) { item in
                Button { tv.select(item) } label: {
                    if item.id == settings.selectedTV?.id {
                        Label(item.name, systemImage: "checkmark")
                    } else {
                        Text(item.name)
                    }
                }
            }
            Button("Add a TV", systemImage: "plus") { sheet = .addTV }
        } label: {
            HStack(spacing: 10) {
                Circle().fill(statusColor).frame(width: 8, height: 8)
                Text(settings.selectedTV?.name ?? "No TV").font(.title3.weight(.medium)).lineLimit(1)
                Image(systemName: "arrowtriangle.down.fill").font(.system(size: 10))
            }
            .foregroundStyle(.white)
            .frame(minHeight: 48)
        }
        .accessibilityIdentifier("tvMenu")
        .accessibilityValue(tv.isConnected ? "Connected" : "Not connected")
    }

    private var statusColor: Color {
        switch tv.status {
        case .connected: Theme.on
        case .connecting: .yellow
        case .noTV: .gray
        case .unreachable, .notPaired, .unusable: .red
        }
    }

    private var shortcuts: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(alignment: .top, spacing: 10) {
                ForEach(settings.shortcuts) { shortcut in
                    ShortcutTile(shortcut: shortcut) {
                        if settings.usesHaptics { Haptics.tap() }
                        tv.launch(shortcut)
                    }
                }
            }
            .padding(.horizontal, 20)
        }
        .frame(height: 126, alignment: .top)
    }

    private var pad: some View {
        VStack(spacing: 4) {
            Group {
                if showsArrows {
                    DirectionPad { tv.press($0, $1) }
                } else {
                    TouchPad { tv.press($0, $1) }
                }
            }
            .overlay { notice }
            HStack(spacing: 0) {
                pageDot(name: "Touchpad", arrows: false)
                pageDot(name: "Arrow buttons", arrows: true)
            }
        }
        .padding(.horizontal, 18)
    }

    private func pageDot(name: String, arrows: Bool) -> some View {
        Button { showsArrows = arrows } label: {
            Circle()
                .fill(showsArrows == arrows ? Theme.icon : Color(white: 0.35))
                .frame(width: 8, height: 8)
                .frame(width: 32, height: 32)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("Show \(name.lowercased())")
        .accessibilityAddTraits(showsArrows == arrows ? .isSelected : [])
    }

    /// Explains why the remote isn't working, on top of the pad that wouldn't do anything anyway.
    @ViewBuilder
    private var notice: some View {
        switch tv.status {
        case .connected, .connecting:
            EmptyView()
        case .noTV:
            noticeCard("Add your TV to get started.", button: "Add a TV") { sheet = .addTV }
        case .unreachable:
            noticeCard(
                "Can't reach the TV. Check that it's on and on the same Wi-Fi as this phone.", button: "Try again"
            ) { tv.connectAfresh() }
        case .notPaired:
            noticeCard("The TV needs to be paired with this phone again.", button: "Pair") { sheet = .addTV }
        case .unusable(let message):
            noticeCard(message, button: "Try again") { tv.connectAfresh() }
        }
    }

    private func noticeCard(_ text: String, button: String, action: @escaping () -> Void) -> some View {
        VStack(spacing: 16) {
            Text(text).multilineTextAlignment(.center)
            Button(button, action: action).buttonStyle(.borderedProminent)
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Theme.pad, in: RoundedRectangle(cornerRadius: 32))
    }

    private var controls: some View {
        HStack {
            Rocker(
                upName: "Volume up", upImage: "plus", downName: "Volume down", downImage: "minus",
                level: volumeFraction, up: { tv.press(.volumeUp) }, down: { tv.press(.volumeDown) }
            ) {
                VStack(spacing: 2) {
                    Text("VOL")
                    if let volume = tv.volume, volume.maximum > 0 {
                        Text("\(volume.level)").accessibilityIdentifier("volumeLevel")
                    }
                }
                .font(.callout)
            }
            Spacer()
            Grid(horizontalSpacing: 12, verticalSpacing: 24) {
                GridRow {
                    RoundButton(name: "Keyboard", systemImage: "keyboard.fill") { sheet = .keyboard }
                    RoundButton(name: "Home", systemImage: "house") { tv.press(.home) }
                    RoundButton(name: "Number pad", systemImage: "circle.grid.3x3.fill") { sheet = .numbers }
                }
                GridRow {
                    RoundButton(
                        name: tv.volume?.isMuted == true ? "Unmute" : "Mute",
                        systemImage: tv.volume?.isMuted == true ? "speaker.slash" : "speaker.wave.2"
                    ) { tv.press(.volumeMute) }
                    RoundButton(
                        name: tv.voice == .idle ? "Voice search" : "Stop listening",
                        systemImage: "mic.fill", tint: tv.voice == .idle ? Theme.icon : .red
                    ) { tv.toggleVoice() }
                    .symbolEffect(.pulse, isActive: tv.voice == .listening)
                    RoundButton(name: "Back", systemImage: "arrow.uturn.backward") { tv.press(.back) }
                }
            }
            Spacer()
            Rocker(
                upName: "Channel up", upImage: "chevron.up", downName: "Channel down", downImage: "chevron.down",
                up: { tv.press(.channelUp) }, down: { tv.press(.channelDown) }
            ) {
                Text("CH").font(.callout)
            }
        }
        .padding(.horizontal, 24)
    }

    private var volumeFraction: Double {
        guard let volume = tv.volume, volume.maximum > 0, !volume.isMuted else { return 0 }
        return Double(volume.level) / Double(volume.maximum)
    }
}
