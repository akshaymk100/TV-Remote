/// How to open an app on the TV.
///
/// The TV only takes links. `market://launch?id=<package>` is meant to open any app, but a change to
/// the Play Store broke it for many, so it is only used for apps whose own links aren't known.
public struct AppLinks: Equatable, Sendable {
    /// What to try, best first.
    public let links: [String]
    /// The names the TV may report once the app is open.
    public let packages: Set<String>
    /// The app's page in the Play Store, as a last resort.
    public let storeLink: String?

    static let playStore = "com.android.vending"

    private static let known = [
        AppLinks(["netflix://", "https://www.netflix.com/title"], ["com.netflix.ninja"]),
        AppLinks(["https://www.youtube.com", "vnd.youtube://"], ["com.google.android.youtube.tv"]),
        AppLinks(["https://app.primevideo.com"], ["com.amazon.amazonvideo.livingroom"]),
        AppLinks(["hotstar://", "https://www.hotstar.com"], ["in.startv.hotstar", "in.startv.hotstar.dplus.tv"]),
        AppLinks(["https://www.disneyplus.com"], ["com.disney.disneyplus"]),
        AppLinks(["https://tv.apple.com"], ["com.apple.atve.androidtv.appletv"]),
        AppLinks(["spotify://"], ["com.spotify.tv.android"]),
        AppLinks(["plex://"], ["com.plexapp.android"]),
        AppLinks(["twitch://home"], ["tv.twitch.android.app"]),
    ]

    /// System screens that can come up when a link does not open its app.
    private static let notApps: Set<String> = ["", "android", playStore]

    private init(_ links: [String], _ packages: Set<String>, storeLink: String? = nil) {
        self.links = links
        self.packages = packages
        self.storeLink = storeLink
    }

    /// `target` is a link, or an Android package name.
    public init(target: String) {
        if target.contains(":") {
            self.init([target], [])
        } else {
            let own = Self.known.first { $0.packages.contains(target) }
            self.init(
                own?.links ?? ["market://launch?id=\(target)"], own?.packages ?? [target],
                storeLink: "https://play.google.com/store/apps/details?id=\(target)"
            )
        }
    }

    /// Whether the app has opened, judging by what the TV showed before and shows now.
    public func isOpen(before: String, now: String) -> Bool {
        packages.contains(now) || (now != before && !Self.notApps.contains(now))
    }
}
