import Foundation

/// Why a request failed, in terms the screens can explain.
public enum ApiError: Error, Equatable {
    /// Not signed in, or the sign-in ended.
    case signedOut
    /// The server's certificate is not trusted on this phone.
    case untrusted(String)
    /// The server could not be reached (no network, wrong address, VPN off).
    case unreachable(String)
    /// The server answered with an error.
    case http(Int, String)
    /// Something that is not lichtbild answered.
    case notLichtbild
}

/// Map a transport failure to an [ApiError].
public func transportError(_ e: Error) -> ApiError {
    let ns = e as NSError
    let tls: Set<Int> = [
        NSURLErrorServerCertificateUntrusted, NSURLErrorServerCertificateHasBadDate,
        NSURLErrorServerCertificateHasUnknownRoot, NSURLErrorServerCertificateNotYetValid,
        NSURLErrorClientCertificateRejected, NSURLErrorClientCertificateRequired,
        NSURLErrorSecureConnectionFailed,
    ]
    if ns.domain == NSURLErrorDomain && tls.contains(ns.code) {
        return .untrusted(ns.localizedDescription)
    }
    return .unreachable(ns.localizedDescription)
}

/// Calls to one server's API v1, signed in with `token` when given.
public struct Api: Sendable {
    public let server: String
    let session: URLSession
    let token: String?

    public init(server: String, session: URLSession = .shared, token: String? = nil) {
        self.server = server
        self.session = session
        self.token = token
    }

    func url(_ path: String, _ query: [String: String?] = [:]) throws -> URL {
        guard var c = URLComponents(string: "\(server)/api/v1/\(path)") else {
            throw ApiError.notLichtbild
        }
        let q = query.compactMap { k, v in v.map { URLQueryItem(name: k, value: $0) } }
            .sorted { $0.name < $1.name }
        if !q.isEmpty { c.queryItems = q }
        guard let u = c.url else { throw ApiError.notLichtbild }
        return u
    }

    func call(_ method: String, _ url: URL, body: Data? = nil) async throws -> Data {
        var r = URLRequest(url: url)
        r.httpMethod = method
        r.setValue("application/json", forHTTPHeaderField: "Accept")
        if let body {
            r.httpBody = body
            r.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        if let token { r.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        let (data, res): (Data, URLResponse)
        do {
            (data, res) = try await session.data(for: r)
        } catch {
            throw transportError(error)
        }
        let code = (res as? HTTPURLResponse)?.statusCode ?? 0
        if code == 401 && token != nil { throw ApiError.signedOut }
        if !(200..<300).contains(code) {
            let msg = (try? JSONDecoder().decode(ErrorAnswer.self, from: data))?.error ?? ""
            throw ApiError.http(code, msg)
        }
        return data
    }

    func send<T: Decodable>(_ method: String, _ path: String, _ body: [String: Any]) async throws -> T {
        let data = try await call(method, url(path), body: try JSONSerialization.data(withJSONObject: body))
        do {
            return try JSONDecoder().decode(T.self, from: data)
        } catch {
            throw ApiError.notLichtbild
        }
    }

    func get<T: Decodable>(_ path: String, _ q: [String: String?] = [:]) async throws -> T {
        let data = try await call("GET", url(path, q))
        do {
            return try JSONDecoder().decode(T.self, from: data)
        } catch {
            throw ApiError.notLichtbild
        }
    }

    public func info() async throws -> Info {
        let i: Info = try await get("info")
        if i.app != "lichtbild" { throw ApiError.notLichtbild }
        return i
    }

    public func signIn(code: String, verifier: String, salt: String) async throws -> SessionAnswer {
        let body = try JSONEncoder().encode(["code": code, "code_verifier": verifier, "nonce_salt": salt])
        let data = try await call("POST", url("session"), body: body)
        do {
            return try JSONDecoder().decode(SessionAnswer.self, from: data)
        } catch {
            throw ApiError.notLichtbild
        }
    }

    public func signOut() async throws { _ = try await call("DELETE", url("session")) }

    public func me() async throws -> Me { try await get("me") }

    public func timeline(_ next: Next?, kind: String? = nil) async throws -> Page {
        try await get("timeline", ["before": next?.before, "id": next.map { String($0.id) }, "kind": kind])
    }

    public func item(_ id: Int64) async throws -> ItemDetail { try await get("items/\(id)") }

    public func setFav(_ id: Int64, _ fav: Bool) async throws {
        _ = try await call(fav ? "PUT" : "DELETE", url("items/\(id)/fav"))
    }

    public func favourites() async throws -> Items { try await get("favourites") }

    public func search(_ q: String) async throws -> SearchAnswer { try await get("search", ["q": q]) }

    public func people() async throws -> People { try await get("people") }

    public func personItems(_ id: Int64) async throws -> Items { try await get("people/\(id)/items") }

    public func albums() async throws -> Albums { try await get("albums") }

    public func albumItems(_ id: Int64) async throws -> Items { try await get("albums/\(id)/items") }

    public func home() async throws -> HomeFeed { try await get("home") }

    public func recent() async throws -> Recent { try await get("recent") }

    /// One day (`from` = `to`), a run of days, or one day in every year (`md`, "12-24").
    public func days(from: String? = nil, to: String? = nil, md: String? = nil) async throws -> Items {
        try await get("days", ["from": from, "to": to, "md": md])
    }

    public func trips() async throws -> Trips { try await get("trips") }

    public func events() async throws -> Events { try await get("events") }

    public func countries() async throws -> Countries { try await get("countries") }

    public func hidden() async throws -> Items { try await get("hidden") }

    public func setHidden(_ id: Int64, _ hidden: Bool) async throws {
        _ = try await call(hidden ? "PUT" : "DELETE", url("items/\(id)/hidden"))
    }

    @discardableResult
    public func setFav(_ ids: [Int64], _ fav: Bool) async throws -> Changed {
        try await send("POST", "items/fav", ["ids": ids, "fav": fav])
    }

    @discardableResult
    public func setHidden(_ ids: [Int64], _ hidden: Bool) async throws -> Changed {
        try await send("POST", "items/hidden", ["ids": ids, "hidden": hidden])
    }

    public func newAlbum(_ name: String, _ ids: [Int64]) async throws -> Created {
        try await send("POST", "albums", ["name": name, "ids": ids])
    }

    @discardableResult
    public func addToAlbum(_ album: Int64, _ ids: [Int64]) async throws -> Changed {
        try await send("POST", "albums/\(album)/items", ["ids": ids])
    }

    @discardableResult
    public func removeFromAlbum(_ album: Int64, _ ids: [Int64]) async throws -> Changed {
        try await send("POST", "albums/\(album)/remove", ["ids": ids])
    }

    public func changeAlbum(_ album: Int64, name: String? = nil, shared: Bool? = nil) async throws {
        var b: [String: Any] = [:]
        if let name { b["name"] = name }
        if let shared { b["shared"] = shared }
        _ = try await call("PATCH", url("albums/\(album)"), body: try JSONSerialization.data(withJSONObject: b))
    }

    public func deleteAlbum(_ album: Int64) async throws { _ = try await call("DELETE", url("albums/\(album)")) }
}
