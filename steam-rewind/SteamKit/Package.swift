// swift-tools-version: 5.9

import PackageDescription

let package = Package(
    name: "SteamKit",
    platforms: [
        .macOS(.v14)
    ],
    products: [
        .library(name: "SteamKit", targets: ["SteamKit"])
    ],
    targets: [
        .target(name: "SteamKit"),
        .testTarget(
            name: "SteamKitTests",
            dependencies: ["SteamKit"],
            resources: [
                .process("Resources")
            ]
        )
    ]
)
