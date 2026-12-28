import Foundation
import Observation

/// Everything the app remembers between launches, apart from the key in the keychain.
@MainActor
@Observable
final class AppSettings {
    var tvs: [SavedTV] { didSet { save(tvs, "tvs") } }
    var selectedID: SavedTV.ID? { didSet { save(selectedID, "selectedTV") } }
    var shortcuts: [AppShortcut] { didSet { save(shortcuts, "shortcuts") } }
    var usesHaptics: Bool { didSet { save(usesHaptics, "haptics") } }

    @ObservationIgnored private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        func load<T: Decodable>(_ key: String) -> T? {
            defaults.data(forKey: key).flatMap { try? JSONDecoder().decode(T.self, from: $0) }
        }
        tvs = load("tvs") ?? []
        selectedID = load("selectedTV")
        shortcuts = load("shortcuts") ?? AppShortcut.defaults
        usesHaptics = load("haptics") ?? true
    }

    var selectedTV: SavedTV? {
        tvs.first { $0.id == selectedID } ?? tvs.first
    }

    /// Adds a TV, or updates it if it was paired before.
    func add(name: String, host: String, serviceName: String?) -> SavedTV {
        let index = tvs.firstIndex { tv in
            tv.host == host || (serviceName != nil && tv.serviceName == serviceName)
        }
        if let index {
            tvs[index].host = host
            tvs[index].serviceName = serviceName ?? tvs[index].serviceName
            return tvs[index]
        }
        let tv = SavedTV(name: name, host: host, serviceName: serviceName)
        tvs.append(tv)
        return tv
    }

    private func save<T: Encodable>(_ value: T, _ key: String) {
        defaults.set(try? JSONEncoder().encode(value), forKey: key)
    }
}
