import Foundation

struct SavedTV: Codable, Identifiable, Hashable {
    var id = UUID()
    var name: String
    /// The last known IP address. The router can change it, so `serviceName` is tried as well.
    var host: String
    /// The Bonjour name, or nil if the address was typed in.
    var serviceName: String?
}
