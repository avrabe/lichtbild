import Foundation

// The JSON of lichtbild's API v1 (docs/api-v1.md). Unknown fields are
// ignored; optional fields may be missing or null.

public struct LoginInfo: Codable, Sendable, Equatable {
    public var issuer: String
    public var client_id: String
    public var redirect_uri: String
    public var scopes: [String]

    public init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        issuer = try c.decode(String.self, forKey: .issuer)
        client_id = try c.decode(String.self, forKey: .client_id)
        redirect_uri = try c.decode(String.self, forKey: .redirect_uri)
        scopes = try c.decodeIfPresent([String].self, forKey: .scopes) ?? ["openid", "profile", "email"]
    }
}

public struct Info: Codable, Sendable {
    public var app: String
    public var version: String
    public var api: Int
    public var name: String?
    /// The server's public URL; the app signs in only there.
    public var url: String?
    public var login: LoginInfo?
}

public struct SessionAnswer: Codable, Sendable {
    public var token: String
    public var name: String
    public var expires: Int64
}

public struct Me: Codable, Sendable {
    public var name: String?
    public var libraries: [String]?
}

public struct Item: Codable, Sendable, Identifiable, Hashable {
    public var id: Int64
    public var library: String
    public var taken: String?
    public var date_estimated: Bool?
    public var kind: String?
    public var width: Int?
    public var height: Int?
    public var duration_ms: Int64?
    public var fav: Bool?
    public var live: String?
    public var copies: Int?
    public var thumb: String
    public var full: String

    public var isVideo: Bool { kind == "video" }
    public var isFav: Bool { fav ?? false }

    /// "2024-07" from the date taken; empty when unknown.
    public var month: String {
        let t = taken ?? ""
        return t.count >= 7 ? String(t.prefix(7)) : ""
    }
}

public struct Next: Codable, Sendable, Equatable {
    public var before: String
    public var id: Int64
    public init(before: String, id: Int64) {
        self.before = before
        self.id = id
    }
}

public struct Page: Codable, Sendable {
    public var items: [Item]
    public var next: Next?
}

public struct Items: Codable, Sendable {
    public var items: [Item]
}

public struct SearchAnswer: Codable, Sendable {
    public var items: [Item]
    public var looks: [Item]?
}

public struct Labeled: Codable, Sendable, Hashable {
    public var label: String
    public var value: String
}

public struct FaceRow: Codable, Sendable, Hashable {
    public var face: String
    public var key: Int?
    public var person: Int64?
    public var name: String?
    public var confirmed: Bool?
}

public struct Thing: Codable, Sendable, Hashable {
    public var name: String
    public var count: Int?
}

public struct Said: Codable, Sendable, Hashable {
    public var start: Double
    public var end: Double?
    public var text: String
}

public struct ItemDetail: Codable, Sendable {
    public var item: Item
    public var place: String?
    public var lat: Double?
    public var lon: Double?
    public var estimated_place: Bool?
    public var taken_offset: String?
    public var date_source: String?
    public var camera: [Labeled]?
    public var faces: [FaceRow]?
    public var things: [Thing]?
    public var text: [String]?
    public var transcript: [Said]?
    public var copies: Int?
}

public struct BirthdayRow: Codable, Sendable, Identifiable, Hashable {
    public var id: Int64
    public var name: String
    public var turns: Int?
    public var items: [Item]?
}

/// The memories of the home page (GET /home).
public struct HomeFeed: Codable, Sendable {
    public var on_this_day: [Item]?
    public var birthdays: [BirthdayRow]?
}

public struct RecentGroup: Codable, Sendable, Hashable {
    public var day: String?
    public var items: [Item]
}

public struct Recent: Codable, Sendable {
    public var groups: [RecentGroup]
}

public struct TripRow: Codable, Sendable, Hashable, Identifiable {
    public var from: String
    public var to: String
    public var places: [String]?
    public var items: Int?
    public var cover: String?
    public var id: String { from + to }
}

public struct Trips: Codable, Sendable {
    public var trips: [TripRow]
}

public struct EventRow: Codable, Sendable, Hashable, Identifiable {
    public var from: String
    public var to: String
    public var place: String?
    public var items: Int?
    public var cover: String?
    public var people: [String]?
    public var id: String { from + to }
}

public struct Events: Codable, Sendable {
    public var events: [EventRow]
}

public struct CountryRow: Codable, Sendable, Hashable, Identifiable {
    public var code: String
    public var name: String
    public var items: Int?
    public var days: Int?
    public var cover: String?
    public var id: String { code }
}

public struct Countries: Codable, Sendable {
    public var countries: [CountryRow]
}

public struct Changed: Codable, Sendable {
    public var changed: Int?
}

public struct Created: Codable, Sendable {
    public var id: Int64
}

public struct PersonRow: Codable, Sendable, Identifiable, Hashable {
    public var id: Int64
    public var name: String
    public var photos: Int?
    public var face: String?
}

public struct People: Codable, Sendable {
    public var people: [PersonRow]
}

public struct AlbumRow: Codable, Sendable, Identifiable, Hashable {
    public var id: Int64
    public var name: String
    public var items: Int?
    public var cover: Int64?
    public var mine: Bool?
    public var shared: Bool?
}

public struct Albums: Codable, Sendable {
    public var albums: [AlbumRow]
}

struct ErrorAnswer: Codable {
    var error: String?
}
