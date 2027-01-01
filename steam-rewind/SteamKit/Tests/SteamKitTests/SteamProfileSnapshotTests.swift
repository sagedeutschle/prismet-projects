import Foundation
import SteamKit
import XCTest

final class SteamProfileSnapshotTests: XCTestCase {
    func testFixtureDecodesCanonicalSnapshotContract() throws {
        let snapshot = try decodeFixture()

        XCTAssertEqual(snapshot.resolvedID.steamID64, "76561198000000001")
        XCTAssertEqual(snapshot.resolvedID.inputKind, .vanity)
        XCTAssertEqual(snapshot.visibility, .public)
        XCTAssertEqual(snapshot.playerSummary.personaName, "FixtureFox")
        XCTAssertEqual(snapshot.ownedGames.count, 6)
        XCTAssertEqual(snapshot.steamLevel, 42)
        XCTAssertEqual(snapshot.storeMetadata[730]?.genres, ["Action", "Free to Play"])
        XCTAssertEqual(snapshot.ownedGames.first(where: { $0.appID == 620 })?.lastPlayedAt,
                       Date(timeIntervalSince1970: 1_772_323_200))
    }

    func testSnapshotDerivedMetricsAreStableForLensUi() throws {
        let snapshot = try decodeFixture()

        XCTAssertEqual(snapshot.totalLifetimePlaytimeMinutes, 41_205)
        XCTAssertEqual(snapshot.totalRecentPlaytimeMinutes, 810)
        XCTAssertEqual(snapshot.unplayedGames.map(\.appID), [489830])
        XCTAssertEqual(snapshot.hundredPercentClub.map(\.appID), [620])
    }

    private func decodeFixture() throws -> SteamProfileSnapshot {
        let url = Bundle.module.url(
            forResource: "SteamProfileSnapshotFixture",
            withExtension: "json"
        )
        let data = try Data(contentsOf: try XCTUnwrap(url))
        return try SteamProfileSnapshot.decoder.decode(SteamProfileSnapshot.self, from: data)
    }
}
