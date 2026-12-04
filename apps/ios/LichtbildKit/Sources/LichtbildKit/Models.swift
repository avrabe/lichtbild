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

public struct ItemDetail: Codable, Sendable {
    public var item: Item
    public var place: String?
    public var lat: Double?
    public var lon: Double?
    public var estimated_place: Bool?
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
