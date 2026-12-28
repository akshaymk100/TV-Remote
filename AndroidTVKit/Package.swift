// swift-tools-version:5.9
import PackageDescription

// The Android TV Remote v2 protocol, with no networking, UI or platform dependencies.
// It builds and tests on Linux as well as on Apple platforms.
let package = Package(
    name: "AndroidTVKit",
    platforms: [.iOS(.v17), .macOS(.v13)],
    products: [.library(name: "AndroidTVKit", targets: ["AndroidTVKit"])],
    targets: [
        .target(name: "AndroidTVKit"),
        .testTarget(name: "AndroidTVKitTests", dependencies: ["AndroidTVKit"]),
    ]
)
