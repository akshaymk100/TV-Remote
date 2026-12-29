/// How to open an app on the TV.
///
/// The TV only takes links. `market://launch?id=<package>` is meant to open any app, but a change to
/// the Play Store broke it for many, so apps that have links of their own are opened with those.
public struct AppLinks: Equatable, Sendable {
    /// What to try, best first.
    public let links: [String]
    /// The names the TV may report once the app is open.
    public let packages: Set<String>

    private static let known = [
        AppLinks(["netflix://", "https://www.netflix.com/title"], ["com.netflix.ninja"]),
        AppLinks(["https://www.youtube.com", "vnd.youtube://"], ["com.google.android.youtube.tv"]),
        AppLinks(["https://app.primevideo.com"], ["com.amazon.amazonvideo.livingroom"]),
        AppLinks(["https://www.hotstar.com", "hotstar://"], ["in.startv.hotstar", "in.startv.hotstar.dplus.tv"]),
        AppLinks(["https://www.disneyplus.com"], ["com.disney.disneyplus"]),
        AppLinks(["https://tv.apple.com"], ["com.apple.atve.androidtv.appletv"]),
        AppLinks(["spotify://"], ["com.spotify.tv.android"]),
        AppLinks(["plex://"], ["com.plexapp.android"]),
        AppLinks(["twitch://home"], ["tv.twitch.android.app"]),
    ]

    /// System screens that can come up when a link does not open its app.
    private static let notApps: Set<String> = ["", "android", "com.android.vending"]

    private init(_ links: [String], _ packages: Set<String>) {
        self.links = links
        self.packages = packages
    }

    /// `target` is a link, or an Android package name.
    public init(target: String) {
        if target.contains(":") {
            self.init([target], [])
        } else {
            let own = Self.known.first { $0.packages.contains(target) }
            self.init((own?.links ?? []) + ["market://launch?id=\(target)"], own?.packages ?? [target])
        }
    }

    /// Whether the app has opened, judging by what the TV showed before and shows now.
    public func isOpen(before: String, now: String) -> Bool {
        packages.contains(now) || (now != before && !Self.notApps.contains(now))
    }
}
