import Foundation

public enum SteamProfileInputKind: String, Codable, Hashable {
    case steamID64
    case vanity
    case profileURL
}

public enum SteamSnapshotVisibility: String, Codable, Hashable {
    case `public`
    case `private`
    case partial
    case rateLimited
}

public struct SteamResolvedID: Codable, Hashable {
    public var originalInput: String
    public var inputKind: SteamProfileInputKind
    public var steamID64: String
    public var vanityName: String?
    public var profileURL: URL?
}

public struct SteamPlayerSummary: Codable, Hashable {
    public var steamID64: String
    public var personaName: String
    public var profileURL: URL?
    public var avatarFullURL: URL?
    public var countryCode: String?
    public var createdAt: Date?
    public var lastLogoffAt: Date?
}

public struct SteamOwnedGame: Codable, Hashable, Identifiable {
    public var appID: Int
    public var name: String?
    public var playtimeForeverMinutes: Int
    public var playtimeTwoWeeksMinutes: Int
    public var playtimeDeckMinutes: Int?
    public var lastPlayedAt: Date?
    public var iconHash: String?

    public var id: Int { appID }

    enum CodingKeys: String, CodingKey {
        case appID = "appid"
        case name
        case playtimeForeverMinutes = "playtime_forever"
        case playtimeTwoWeeksMinutes = "playtime_2weeks"
        case playtimeDeckMinutes = "playtime_deck"
        case lastPlayedAt = "last_played_at"
        case iconHash = "img_icon_url"
    }
}

public struct SteamGameAchievementSummary: Codable, Hashable, Identifiable {
    public var appID: Int
    public var total: Int
    public var unlocked: Int
    public var rarestUnlockedPercent: Double?

    public var id: Int { appID }

    enum CodingKeys: String, CodingKey {
        case appID = "appid"
        case total
        case unlocked
        case rarestUnlockedPercent
    }
}

public struct SteamStoreMetadata: Codable, Hashable {
    public var name: String
    public var genres: [String]
    public var tags: [String]
    public var releaseDate: String?
    public var price: String?
    public var header: URL?
}

public struct SteamProfileSnapshot: Codable, Hashable {
    public var resolvedID: SteamResolvedID
    public var snapshotGeneratedAt: Date
    public var visibility: SteamSnapshotVisibility
    public var playerSummary: SteamPlayerSummary
    public var ownedGames: [SteamOwnedGame]
    public var achievements: [SteamGameAchievementSummary]
    public var steamLevel: Int?
    public var storeMetadata: [Int: SteamStoreMetadata]

    public var totalLifetimePlaytimeMinutes: Int {
        ownedGames.reduce(0) { $0 + $1.playtimeForeverMinutes }
    }

    public var totalRecentPlaytimeMinutes: Int {
        ownedGames.reduce(0) { $0 + $1.playtimeTwoWeeksMinutes }
    }

    public var unplayedGames: [SteamOwnedGame] {
        ownedGames.filter { $0.playtimeForeverMinutes == 0 }
    }

    public var hundredPercentClub: [SteamGameAchievementSummary] {
        achievements.filter { $0.total > 0 && $0.unlocked == $0.total }
    }

    public static let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .secondsSince1970
        return decoder
    }()

    public static let encoder: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .secondsSince1970
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        return encoder
    }()
}
