import SwiftUI

struct SettingsView: View {
    @Environment(TVController.self) private var tv
    @Environment(AppSettings.self) private var settings
    @Environment(\.dismiss) private var dismiss
    @State private var isAddingTV = false

    /// Shown so that it's easy to tell which version is on the phone.
    private static let version = "1.3"

    var body: some View {
        @Bindable var settings = settings
        NavigationStack {
            Form {
                Section("TVs") {
                    ForEach($settings.tvs) { $item in
                        VStack(alignment: .leading) {
                            TextField("Name", text: $item.name)
                            Text(item.host).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                    .onDelete { offsets in
                        for item in offsets.map({ settings.tvs[$0] }) { tv.remove(item) }
                    }
                    Button("Add a TV") { isAddingTV = true }
                }
                Section {
                    ForEach($settings.shortcuts) { $shortcut in
                        NavigationLink(shortcut.name.isEmpty ? "Untitled" : shortcut.name) {
                            ShortcutEditor(shortcut: $shortcut)
                        }
                    }
                    .onDelete { settings.shortcuts.remove(atOffsets: $0) }
                    .onMove { settings.shortcuts.move(fromOffsets: $0, toOffset: $1) }
                    Button("Add a shortcut") {
                        settings.shortcuts.append(AppShortcut(name: "New app", target: tv.currentApp))
                    }
                } header: {
                    Text("App shortcuts")
                } footer: {
                    Text("A new shortcut starts with the app that is open on the TV.")
                }
                Section {
                    Toggle("Vibrate on touch", isOn: $settings.usesHaptics)
                } footer: {
                    Text("TV Remote \(Self.version)")
                }
            }
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { EditButton() }
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
            .sheet(isPresented: $isAddingTV) { AddTVView() }
        }
    }
}

private struct ShortcutEditor: View {
    @Environment(TVController.self) private var tv
    @Binding var shortcut: AppShortcut

    var body: some View {
        Form {
            Section("Name") { TextField("Name", text: $shortcut.name) }
            Section {
                TextField("com.example.app", text: $shortcut.target)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                if !tv.currentApp.isEmpty, tv.currentApp != shortcut.target {
                    Button("Use the open app: \(tv.currentApp)") { shortcut.target = tv.currentApp }
                }
            } header: {
                Text("Android package or link")
            } footer: {
                Text("If a package name doesn't open the app, try its website instead, such as https://www.example.com.")
            }
        }
        .navigationTitle(shortcut.name)
    }
}
