import AuthenticationServices
import LichtbildKit
import SwiftUI

/// Pick a server: the ones signed in to before, the ones announced on the
/// local network, or a typed address (REQ-APP-001). Then sign in.
struct ServersView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.webAuthenticationSession) private var webAuth
    @State private var discovery = Discovery()
    @State private var typed = ""
    @State private var busy: String?
    @State private var error: String?
    @State private var confirm: Confirm?

    /// A first sign-in to a server, waiting for the person's yes.
    struct Confirm: Identifiable {
        let server: String
        let provider: String
        let go: () -> Void
        var id: String { server }
    }

    private var devHost: String? {
        #if DEBUG
        return simulatorHost
        #else
        return nil
        #endif
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    VStack(alignment: .leading, spacing: 6) {
                        Image(systemName: "photo.stack").font(.system(size: 44)).foregroundStyle(.tint)
                        Text("Your family's photos, from the server at home.").foregroundStyle(.secondary)
                    }
                    .padding(.vertical, 8)
                    .listRowBackground(Color.clear)
                }
                if !model.servers.isEmpty {
                    Section("Signed in before") {
                        ForEach(model.servers) { s in
                            Button { Task { await connect(s.url) } } label: {
                                row(s.name, s.user.isEmpty ? s.url : "\(s.user) · \(s.url)", url: s.url, icon: "server.rack")
                            }
                            .swipeActions { Button("Forget", role: .destructive) { model.remove(s.url) } }
                        }
                    }
                }
                Section {
                    if discovery.found.isEmpty {
                        Label(discovery.denied ? "Allow local network access in Settings to find servers at home."
                              : "Looking for servers at home…", systemImage: "wifi")
                            .foregroundStyle(.secondary)
                    }
                    ForEach(discovery.found) { f in
                        Button { Task { await connect(f.url) } } label: { row(f.name, f.url, url: f.url, icon: "house") }
                    }
                } header: { Text("On this network") } footer: {
                    Text("Away from home, connect over the VPN; servers you signed in to stay in the list above.")
                }
                Section("Address") {
                    HStack {
                        TextField("photos.example.org", text: $typed)
                            .textContentType(.URL).keyboardType(.URL)
                            .textInputAutocapitalization(.never).autocorrectionDisabled()
                            .submitLabel(.go).onSubmit { Task { await connectTyped() } }
                        Button("Connect") { Task { await connectTyped() } }.disabled(typed.isEmpty || busy != nil)
                    }
                }
                if let error {
                    Section { Label(error, systemImage: "exclamationmark.triangle").foregroundStyle(.red) }
                }
            }
            .navigationTitle("lichtbild")
            .alert(item: $confirm) { c in
                Alert(
                    title: Text("Sign in to this server?"),
                    message: Text("Server: \(c.server)\nSign-in page: \(c.provider)\n\nContinue only if this is your household's server."),
                    primaryButton: .default(Text("Sign in"), action: c.go),
                    secondaryButton: .cancel())
            }
            .onAppear { discovery.start() }
            .onDisappear { discovery.stop() }
        }
    }

    private func row(_ title: String, _ sub: String, url: String, icon: String) -> some View {
        HStack(spacing: 14) {
            Image(systemName: icon).font(.title3).foregroundStyle(.tint).frame(width: 30)
            VStack(alignment: .leading) {
                Text(title).foregroundStyle(.primary)
                Text(sub).font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }
            Spacer()
            if busy == url { ProgressView() }
        }
    }

    private func connectTyped() async {
        guard let url = normalizeServer(typed, devHost: devHost) else {
            error = "That is not a server address. Use https://, or just the host name."
            return
        }
        await connect(url)
    }

    /// Ask the server who it is, then sign in at its provider.
    private func connect(_ url: String) async {
        error = nil
        busy = url
        defer { busy = nil }
        do {
            var base = url
            var info = try await Api(server: url).info()
            // The server names its own public URL; sign in only there, with
            // what that address itself answers (the nonce is bound to it).
            if let own = info.url.flatMap({ normalizeServer($0, devHost: devHost) }), own != base {
                base = own
                busy = own
                info = try await Api(server: own).info()
                guard info.url.flatMap({ normalizeServer($0, devHost: devHost) }) == own else { throw ApiError.notLichtbild }
            }
            let name = info.name ?? URL(string: base)?.host ?? base
            guard let login = info.login else {
                #if DEBUG
                // A development server without login, only on this computer.
                if URL(string: base)?.host == simulatorHost {
                    model.put(SavedServer(url: base, name: name, user: "", expires: 0), token: nil)
                    return
                }
                #endif
                throw ApiError.http(0, "This server does not accept the app yet: its app login is not set up.")
            }
            // A server not signed in to before may be an impostor announced on
            // the network: it would get the sign-in code, and could name its
            // own sign-in page. The person checks both addresses first, and the
            // sign-in then uses exactly what was shown.
            if !model.servers.contains(where: { $0.url == base }) {
                let provider = URL(string: login.issuer)?.host ?? login.issuer
                confirm = Confirm(server: base, provider: provider) {
                    Task { try? await signIn(base: base, name: name, login: login) }
                }
                return
            }
            try await signIn(base: base, name: name, login: login, rethrow: true)
        } catch {
            self.error = explain(error)
        }
    }

    /// Sign in to `base` at the provider `login` names.
    private func signIn(base: String, name: String, login: LoginInfo, rethrow: Bool = false) async throws {
        do {
            busy = base
            defer { busy = nil }
            let started = try await Login.start(server: base, login: login)
            let callback = try await webAuth.authenticate(using: started.url, callbackURLScheme: started.scheme,
                                                          preferredBrowserSession: .shared)
            let code = try Login.code(callback, started)
            let s = try await Api(server: base).signIn(code: code, verifier: started.pkce.verifier, salt: started.salt)
            model.put(SavedServer(url: base, name: name, user: s.name, expires: s.expires), token: s.token)
        } catch {
            if rethrow { throw error }
            self.error = explain(error)
        }
    }
}
