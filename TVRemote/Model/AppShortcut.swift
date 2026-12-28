import Foundation

struct AppShortcut: Codable, Identifiable, Hashable {
    var id = UUID()
    var name: String
    /// An Android package name, or a link that the app opens.
    var target: String

    static let defaults = [
        AppShortcut(name: "Netflix", target: "com.netflix.ninja"),
        AppShortcut(name: "YouTube", target: "com.google.android.youtube.tv"),
        AppShortcut(name: "Prime Video", target: "com.amazon.amazonvideo.livingroom"),
        AppShortcut(name: "JioHotstar", target: "in.startv.hotstar"),
    ]
}
