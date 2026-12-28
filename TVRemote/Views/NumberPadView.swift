import AndroidTVKit
import SwiftUI

struct NumberPadView: View {
    @Environment(TVController.self) private var tv

    var body: some View {
        Grid(horizontalSpacing: 24, verticalSpacing: 14) {
            ForEach([1, 4, 7], id: \.self) { first in
                GridRow {
                    ForEach(first..<first + 3, id: \.self) { digit($0) }
                }
            }
            GridRow {
                RoundButton(name: "Input", systemImage: "rectangle.on.rectangle") { tv.press(.tvInput) }
                digit(0)
                RoundButton(name: "Enter", systemImage: "return") { tv.press(.enter) }
            }
            Divider().gridCellUnsizedAxes(.horizontal)
            GridRow {
                RoundButton(name: "Rewind", systemImage: "backward.fill") { tv.press(.rewind) }
                RoundButton(name: "Play or pause", systemImage: "playpause.fill") { tv.press(.playPause) }
                RoundButton(name: "Fast forward", systemImage: "forward.fill") { tv.press(.fastForward) }
            }
        }
        .padding(.top, 24)
        .frame(maxHeight: .infinity, alignment: .top)
    }

    private func digit(_ value: Int) -> some View {
        PressArea(name: "\(value)", action: { if let key = KeyCode.digit(value) { tv.press(key) } }) {
            Text("\(value)")
                .font(.title.weight(.medium))
                .frame(width: 60, height: 60)
                .background(Theme.button, in: Circle())
        }
    }
}
