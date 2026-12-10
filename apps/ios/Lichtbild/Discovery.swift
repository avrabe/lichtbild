import Foundation
import LichtbildKit
import Network
import Observation

/// A lichtbild server announced on the local network.
struct Found: Identifiable, Hashable {
    let name: String
    let url: String
    var id: String { url }
}

/// Browses for `_lichtbild._tcp` (REQ-NET-001). The address comes only from
/// the `url` TXT record. iOS asks the person for local network access the
/// first time this runs.
@Observable
final class Discovery {
    private(set) var found: [Found] = []
    private(set) var denied = false
    private var browser: NWBrowser?

    func start() {
        guard browser == nil else { return }
        let b = NWBrowser(for: .bonjourWithTXTRecord(type: "_lichtbild._tcp", domain: nil), using: .tcp)
        b.browseResultsChangedHandler = { [weak self] results, _ in
            MainActor.assumeIsolated { self?.update(results) }
        }
        b.stateUpdateHandler = { [weak self] state in
            MainActor.assumeIsolated {
                if case .waiting(let e) = state, case .dns(let code) = e, code == -65570 {
                    // kDNSServiceErr_PolicyDenied: local network access refused.
                    self?.denied = true
                } else if case .ready = state {
                    self?.denied = false
                }
            }
        }
        b.start(queue: .main)
        browser = b
    }

    func stop() {
        browser?.cancel()
        browser = nil
    }

    private func update(_ results: Set<NWBrowser.Result>) {
        var out: [Found] = []
        for r in results {
            guard case .bonjour(let txt) = r.metadata else { continue }
            let entries = txt.dictionary.mapValues { Optional(Data($0.utf8)) }
            guard let url = urlFromTxt(entries) else { continue }
            var name = url
            if case .service(let n, _, _, _) = r.endpoint { name = n }
            if !out.contains(where: { $0.url == url }) { out.append(Found(name: name, url: url)) }
        }
        found = out.sorted { $0.name < $1.name }
    }
}
