import AuthenticationServices
import Foundation
import LichtbildKit

/// Sign-in at the house provider as a native app (REQ-AUTH-004): the system
/// browser with PKCE, a state and a nonce bound to the server's address;
/// the code that comes back goes to the server, which exchanges it. The app
/// never holds the provider's tokens.
enum Login {
    struct Started {
        let url: URL
        let scheme: String
        let state: String
        let pkce: Pkce
        let salt: String
    }

    private struct Discovery: Decodable { let authorization_endpoint: String }

    /// The provider's authorization URL for signing in to `server`.
    static func start(server: String, login: LoginInfo) async throws -> Started {
        let issuer = login.issuer.hasSuffix("/") ? String(login.issuer.dropLast()) : login.issuer
        guard let wellKnown = URL(string: issuer + "/.well-known/openid-configuration") else {
            throw ApiError.http(0, "bad provider address")
        }
        let data: Data
        do {
            (data, _) = try await URLSession.shared.data(from: wellKnown)
        } catch {
            throw transportError(error)
        }
        guard let d = try? JSONDecoder().decode(Discovery.self, from: data),
              var c = URLComponents(string: d.authorization_endpoint)
        else { throw ApiError.http(502, "the provider's configuration can't be read") }
        let pkce = Pkce()
        let salt = newSalt()
        let state = newSalt()
        c.queryItems = (c.queryItems ?? []) + [
            URLQueryItem(name: "response_type", value: "code"),
            URLQueryItem(name: "client_id", value: login.client_id),
            URLQueryItem(name: "redirect_uri", value: login.redirect_uri),
            URLQueryItem(name: "scope", value: login.scopes.joined(separator: " ")),
            URLQueryItem(name: "code_challenge", value: pkce.challenge),
            URLQueryItem(name: "code_challenge_method", value: "S256"),
            URLQueryItem(name: "state", value: state),
            URLQueryItem(name: "nonce", value: appNonce(server: server, salt: salt)),
            URLQueryItem(name: "prompt", value: "select_account"),
        ]
        guard let url = c.url,
              let scheme = URLComponents(string: login.redirect_uri)?.scheme
        else { throw ApiError.http(0, "bad sign-in address") }
        return Started(url: url, scheme: scheme, state: state, pkce: pkce, salt: salt)
    }

    /// The code from the browser's answer, after checking the state.
    static func code(_ callback: URL, _ started: Started) throws -> String {
        let q = URLComponents(url: callback, resolvingAgainstBaseURL: false)?.queryItems ?? []
        func v(_ n: String) -> String? { q.first { $0.name == n }?.value }
        if let e = v("error") { throw ApiError.http(401, v("error_description") ?? e) }
        guard v("state") == started.state else { throw ApiError.http(401, "the sign-in answer doesn't match") }
        guard let code = v("code") else { throw ApiError.http(401, "no code") }
        return code
    }
}
