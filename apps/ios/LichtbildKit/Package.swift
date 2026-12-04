// swift-tools-version: 6.2
import PackageDescription

// The app's logic without UI: the API client, the address and sign-in
// rules. It builds and tests on the Mac (`swift test`), no simulator needed.
let package = Package(
    name: "LichtbildKit",
    platforms: [.iOS(.v18), .macOS(.v15)],
    products: [.library(name: "LichtbildKit", targets: ["LichtbildKit"])],
    targets: [
        .target(name: "LichtbildKit"),
        .testTarget(name: "LichtbildKitTests", dependencies: ["LichtbildKit"]),
    ]
)
