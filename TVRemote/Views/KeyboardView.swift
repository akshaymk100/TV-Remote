import AndroidTVKit
import SwiftUI

struct KeyboardView: View {
    @Environment(TVController.self) private var tv
    @State private var text = ""
    @FocusState private var isFocused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Select a text field on the TV first, then type here.")
                .font(.footnote)
                .foregroundStyle(.secondary)
            HStack {
                TextField("Text for the TV", text: $text)
                    .textFieldStyle(.roundedBorder)
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)
                    .focused($isFocused)
                    .submitLabel(.send)
                    .onSubmit(send)
                Button("Send", action: send)
                    .buttonStyle(.borderedProminent)
                    .disabled(text.isEmpty)
            }
            HStack(spacing: 12) {
                key("Delete on TV", "delete.left", repeats: true) { tv.press(.delete) }
                key("Enter on TV", "return") { tv.press(.enter) }
            }
        }
        .padding(20)
        .frame(maxHeight: .infinity, alignment: .top)
        .onAppear { isFocused = true }
    }

    private func key(_ name: String, _ image: String, repeats: Bool = false, action: @escaping () -> Void) -> some View {
        PressArea(name: name, repeats: repeats, action: action) {
            Label(name, systemImage: image)
                .font(.subheadline)
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(Theme.button, in: RoundedRectangle(cornerRadius: 12))
        }
    }

    private func send() {
        guard tv.isConnected else { return }
        tv.type(text)
        text = ""
        isFocused = true
    }
}
