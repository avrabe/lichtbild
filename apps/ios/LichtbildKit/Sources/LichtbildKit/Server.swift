import CryptoKit
import Foundation
import Security

/// The emulator/simulator's address for the computer it runs on: plain
/// HTTP is allowed only to such a development host, in debug builds.
public let simulatorHost = "localhost"

/// The server's base URL as typed or announced: https assumed, lower-case
/// scheme and host, no default port, no trailing slash, no query. Nil when
/// it is not a usable address.
public func normalizeServer(_ input: String, devHost: String? = nil) -> String? {
    var s = input.trimmingCharacters(in: .whitespacesAndNewlines)
    if s.isEmpty { return nil }
    if !s.contains("://") { s = "https://" + s }
    guard let u = URLComponents(string: s), let scheme = u.scheme?.lowercased(),
          let host = u.host?.lowercased(), !host.isEmpty, !host.contains(" ")
    else { return nil }
    let dev = devHost != nil && scheme == "http" && host == devHost
    if scheme != "https" && !dev { return nil }
    let defaultPort = scheme == "https" ? 443 : 80
    let port = u.port.flatMap { $0 == defaultPort ? nil : ":\($0)" } ?? ""
    var path = u.percentEncodedPath
    while path.hasSuffix("/") { path.removeLast() }
    return "\(scheme)://\(host)\(port)\(path)"
}

/// The nonce for signing in to the server at `server` (normalised): lower-
/// case hex of SHA-256("lichtbild-app" LF server LF salt). The server
/// recomputes it from its own URL, so a code obtained while talking to
/// another address is refused there (docs/api-v1.md).
public func appNonce(server: String, salt: String) -> String {
    hex(SHA256.hash(data: Data("lichtbild-app\n\(server)\n\(salt)".utf8)))
}

/// 32 URL-safe random characters (24 random bytes).
public func newSalt() -> String { base64url(randomBytes(24)) }

/// PKCE (RFC 7636): a 43-character verifier and its S256 challenge.
public struct Pkce: Sendable {
    public let verifier: String
    public let challenge: String
    public init() {
        verifier = base64url(randomBytes(32))
        challenge = Pkce.challenge(for: verifier)
    }

    public static func challenge(for verifier: String) -> String {
        base64url(Data(SHA256.hash(data: Data(verifier.utf8))))
    }
}

/// A media path from the API ("thumb/1?h=..") resolved against the server.
public func mediaURL(_ server: String, _ path: String) -> URL? {
    var p = Substring(path)
    while p.hasPrefix("/") { p = p.dropFirst() }
    return URL(string: "\(server)/\(p)")
}

/// The server URL from a `_lichtbild._tcp` announcement: only the `url`
/// TXT record counts, never the record's host and port.
public func urlFromTxt(_ txt: [String: Data?]) -> String? {
    guard let v = txt["url"] ?? nil, let s = String(data: v, encoding: .utf8) else { return nil }
    return normalizeServer(s)
}

func randomBytes(_ n: Int) -> Data {
    var b = [UInt8](repeating: 0, count: n)
    let ok = SecRandomCopyBytes(kSecRandomDefault, n, &b)
    precondition(ok == errSecSuccess, "no randomness")
    return Data(b)
}

func base64url(_ d: Data) -> String {
    d.base64EncodedString()
        .replacingOccurrences(of: "+", with: "-")
        .replacingOccurrences(of: "/", with: "_")
        .replacingOccurrences(of: "=", with: "")
}

func hex<D: Sequence>(_ d: D) -> String where D.Element == UInt8 {
    d.map { String(format: "%02x", $0) }.joined()
}
