import Foundation
import LichtbildKit
import Observation
import Security

/// A server this phone signed in to; the token itself is in the keychain.
nonisolated struct SavedServer: Codable, Identifiable, Hashable, Sendable {
    var url: String
    var name: String
    var user: String
    /// Unix seconds; 0 for a development server without login.
    var expires: Int64
    var id: String { url }
}

/// The open server and how to reach it.
nonisolated struct Signed: Equatable, Sendable {
    let server: SavedServer
    let token: String?

    var api: Api { Api(server: server.url, token: token) }

    /// The token, only for addresses on the open server's origin.
    func token(for url: URL) -> String? {
        guard let token, let base = URL(string: server.url) else { return nil }
        let same = url.scheme == base.scheme && url.host == base.host && url.port == base.port
        return same ? token : nil
    }
}

/// The servers signed in to (REQ-APP-001), so the app still connects over a
/// VPN, where announcements on the local network do not arrive.
@Observable
final class AppModel {
    private(set) var servers: [SavedServer] = []
    private(set) var current: String?

    private let defaults = UserDefaults.standard

    init() {
        if let d = defaults.data(forKey: "servers"),
           let s = try? JSONDecoder().decode([SavedServer].self, from: d) {
            servers = s
        }
        current = defaults.string(forKey: "current")
    }

    /// The open server, while its sign-in lasts.
    var signed: Signed? {
        guard let url = current, let s = servers.first(where: { $0.url == url }) else { return nil }
        if s.expires == 0 {
            #if DEBUG
            return Signed(server: s, token: nil)
            #else
            return nil
            #endif
        }
        guard s.expires > Int64(Date().timeIntervalSince1970), let t = Keychain.get(s.url) else { return nil }
        return Signed(server: s, token: t)
    }

    func put(_ s: SavedServer, token: String?) {
        if let token { Keychain.set(token, for: s.url) }
        servers.removeAll { $0.url == s.url }
        servers.insert(s, at: 0)
        current = s.url
        save()
    }

    func open(_ url: String?) {
        current = url
        save()
    }

    func signOut(_ url: String) {
        Keychain.delete(url)
        Images.forgetAll()
        if let i = servers.firstIndex(where: { $0.url == url }) { servers[i].expires = -1 }
        if current == url { current = nil }
        save()
    }

    func remove(_ url: String) {
        Keychain.delete(url)
        Images.forgetAll()
        servers.removeAll { $0.url == url }
        if current == url { current = nil }
        save()
    }

    private func save() {
        defaults.set(try? JSONEncoder().encode(servers), forKey: "servers")
        defaults.set(current, forKey: "current")
    }
}

/// App tokens in the keychain, only on this device and only after the
/// first unlock.
enum Keychain {
    private static func query(_ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: "lichtbild-token",
         kSecAttrAccount as String: account]
    }

    static func set(_ token: String, for account: String) {
        delete(account)
        var q = query(account)
        q[kSecValueData as String] = Data(token.utf8)
        q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(q as CFDictionary, nil)
    }

    static func get(_ account: String) -> String? {
        var q = query(account)
        q[kSecReturnData as String] = true
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }

    static func delete(_ account: String) {
        SecItemDelete(query(account) as CFDictionary)
    }
}
