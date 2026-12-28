import SwiftUI

struct ShortcutTile: View {
    let shortcut: AppShortcut
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 8) {
                artwork
                    .frame(width: 80, height: 80)
                    .clipShape(RoundedRectangle(cornerRadius: 16))
                Text(shortcut.name)
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(.white)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
            }
            .frame(width: 84)
        }
        .accessibilityLabel(shortcut.name)
    }

    @ViewBuilder
    private var artwork: some View {
        switch shortcut.target {
        case let target where target.contains("netflix"):
            tile(Color(white: 0.08)) {
                Text("N")
                    .font(.system(size: 58, weight: .black).width(.compressed))
                    .foregroundStyle(Color(red: 0.9, green: 0.04, blue: 0.08))
            }
        case let target where target.contains("youtube"):
            tile(Color(white: 0.08)) {
                Image(systemName: "play.rectangle.fill")
                    .font(.system(size: 46))
                    .foregroundStyle(.white, .red)
            }
        case let target where target.contains("amazonvideo") || target.contains("primevideo"):
            tile(Color(red: 0.04, green: 0.47, blue: 1)) {
                Text("prime\nvideo")
                    .font(.system(size: 21, weight: .bold))
                    .multilineTextAlignment(.center)
                    .foregroundStyle(.white)
            }
        case let target where target.contains("hotstar"):
            tile(LinearGradient(
                colors: [.cyan, .blue, .purple, .pink], startPoint: .topLeading, endPoint: .bottomTrailing
            )) {
                Image(systemName: "sparkle")
                    .font(.system(size: 42))
                    .foregroundStyle(.white)
            }
        default:
            tile(Theme.button) {
                Text(shortcut.name.prefix(1).uppercased())
                    .font(.system(size: 38, weight: .semibold, design: .rounded))
                    .foregroundStyle(Theme.icon)
            }
        }
    }

    private func tile(_ background: some ShapeStyle, @ViewBuilder content: () -> some View) -> some View {
        content()
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(background)
    }
}
