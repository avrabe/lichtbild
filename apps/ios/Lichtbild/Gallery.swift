import Foundation
import LichtbildKit
import Observation

/// A list of pictures the screens show and the viewer swipes through.
enum Source: Hashable, Codable {
    case timeline, videos, favourites, recent, hidden, onThisDay
    case album(Int64), person(Int64), birthday(Int64)
    case search(String), looks(String)
    case days(String, String)

    /// Lists that come in pages, newest first.
    var paged: Bool { self == .timeline || self == .videos }
}

/// What a snackbar-like message says, with an optional undo.
struct Notice: Identifiable {
    let id = UUID()
    let text: String
    var undo: (() -> Void)?
}

/// The open server's pictures and memories, shared by every screen.
@MainActor
@Observable
final class Gallery {
    let signed: Signed
    var api: Api { signed.api }

    private(set) var lists: [Source: [Item]] = [:]
    private(set) var loading: Set<Source> = []
    private(set) var errors: [Source: String] = [:]
    private var next: [Source: Next] = [:]
    private var ended: Set<Source> = []

    private(set) var home: HomeFeed?
    private(set) var homeError: String?
    private(set) var trips: [TripRow] = []
    private(set) var events: [EventRow] = []
    private(set) var albums: [AlbumRow]?
    private(set) var people: [PersonRow]?
    private(set) var countries: [CountryRow]?

    var columns = 4

    /// The search field's text, and the search last asked.
    var query = ""
    var asked = ""
    private(set) var recentSearches: [String] = UserDefaults.standard.stringArray(forKey: "recentSearches") ?? []

    func search(_ q: String) {
        let t = q.trimmingCharacters(in: .whitespaces)
        guard !t.isEmpty else { return }
        query = t
        asked = t
        recentSearches = Array(([t] + recentSearches.filter { $0 != t }).prefix(8))
        UserDefaults.standard.set(recentSearches, forKey: "recentSearches")
        Task { await load(.search(t)) }
    }
    var selected: Set<Int64> = []
    var notice: Notice?
    private(set) var signedOut = false

    init(signed: Signed) { self.signed = signed }

    func list(_ s: Source) -> [Item] { lists[s] ?? [] }

    private func fail(_ e: Error) -> String {
        if case ApiError.signedOut = e { signedOut = true }
        return explain(e)
    }

    /// Load (or reload) a list from its start.
    func load(_ s: Source) async {
        if loading.contains(s) { return }
        loading.insert(s)
        defer { loading.remove(s) }
        errors[s] = nil
        do {
            switch s {
            case .timeline, .videos:
                let p = try await api.timeline(nil, kind: s == .videos ? "video" : nil)
                lists[s] = p.items
                next[s] = p.next
                if p.next == nil { ended.insert(s) } else { ended.remove(s) }
            case .favourites: lists[s] = try await api.favourites().items
            case .recent: lists[s] = try await api.recent().groups.flatMap(\.items)
            case .hidden: lists[s] = try await api.hidden().items
            case .onThisDay:
                if home == nil { await loadHome() }
                lists[s] = home?.on_this_day ?? []
            case .birthday(let id):
                if home == nil { await loadHome() }
                lists[s] = home?.birthdays?.first { $0.id == id }?.items ?? []
            case .album(let id): lists[s] = try await api.albumItems(id).items
            case .person(let id): lists[s] = try await api.personItems(id).items
            case .days(let from, let to): lists[s] = try await api.days(from: from, to: to).items
            case .search(let q), .looks(let q):
                let a = try await api.search(q)
                lists[.search(q)] = a.items
                lists[.looks(q)] = a.looks ?? []
            }
        } catch {
            errors[s] = fail(error)
        }
    }

    /// The next page of a paged list.
    func more(_ s: Source) async {
        guard s.paged, !loading.contains(s), !ended.contains(s), let n = next[s] else { return }
        loading.insert(s)
        defer { loading.remove(s) }
        do {
            let p = try await api.timeline(n, kind: s == .videos ? "video" : nil)
            let have = Set(list(s).map(\.id))
            lists[s, default: []].append(contentsOf: p.items.filter { !have.contains($0.id) })
            next[s] = p.next
            if p.next == nil { ended.insert(s) }
        } catch {
            errors[s] = fail(error)
        }
    }

    func loadHome() async {
        do {
            async let h = api.home()
            async let t = api.trips()
            async let e = api.events()
            home = try await h
            trips = (try? await t.trips) ?? []
            events = (try? await e.events) ?? []
            homeError = nil
        } catch {
            homeError = fail(error)
        }
    }

    func loadAlbums() async {
        do { albums = try await api.albums().albums } catch { _ = fail(error); if albums == nil { albums = [] } }
    }

    func loadPeople() async {
        people = (try? await api.people().people) ?? people ?? []
    }

    func loadCountries() async {
        countries = (try? await api.countries().countries) ?? countries ?? []
    }

    // MARK: - Changes, shown at once and undone when the server refuses.

    private func update(_ ids: Set<Int64>, _ f: (inout Item) -> Void) {
        for k in lists.keys {
            for i in lists[k]!.indices where ids.contains(lists[k]![i].id) { f(&lists[k]![i]) }
        }
    }

    func items(_ ids: Set<Int64>) -> [Item] {
        var seen = Set<Int64>()
        return lists.values.joined().filter { ids.contains($0.id) && seen.insert($0.id).inserted }
    }

    func setFav(_ ids: Set<Int64>, _ fav: Bool) {
        update(ids) { $0.fav = fav }
        if fav == false { lists[.favourites]?.removeAll { ids.contains($0.id) } }
        Task {
            do {
                if ids.count == 1, let id = ids.first { try await api.setFav(id, fav) } else { try await api.setFav(Array(ids), fav) }
                if fav { await load(.favourites) }
            } catch {
                update(ids) { $0.fav = !fav }
                notice = Notice(text: fail(error))
            }
        }
    }

    func hide(_ ids: Set<Int64>) {
        let before = lists
        for k in lists.keys where k != .hidden { lists[k]!.removeAll { ids.contains($0.id) } }
        Task {
            do {
                try await api.setHidden(Array(ids), true)
                notice = Notice(text: ids.count == 1 ? "Hidden for you" : "\(ids.count) hidden for you") { [weak self] in
                    self?.unhide(ids, restore: before)
                }
            } catch {
                lists = before
                notice = Notice(text: fail(error))
            }
        }
    }

    func unhide(_ ids: Set<Int64>, restore: [Source: [Item]]? = nil) {
        if let restore { lists = restore }
        lists[.hidden]?.removeAll { ids.contains($0.id) }
        Task {
            do {
                try await api.setHidden(Array(ids), false)
                if restore == nil { notice = Notice(text: "Shown again") }
            } catch {
                notice = Notice(text: fail(error))
            }
        }
    }

    /// Add to an album, or to a new one when `album` is nil.
    func addToAlbum(_ album: Int64?, newName: String? = nil, _ ids: Set<Int64>) async {
        do {
            if let album {
                let c = try await api.addToAlbum(album, Array(ids))
                let name = albums?.first { $0.id == album }?.name ?? "the album"
                notice = Notice(text: "\(c.changed ?? ids.count) added to \(name)")
                lists[.album(album)] = nil
            } else if let newName {
                _ = try await api.newAlbum(newName, Array(ids))
                notice = Notice(text: ids.isEmpty ? "Album “\(newName)” created" : "Added to the new album “\(newName)”")
            }
            await loadAlbums()
        } catch {
            notice = Notice(text: fail(error))
        }
    }

    func removeFromAlbum(_ album: Int64, _ ids: Set<Int64>) async {
        lists[.album(album)]?.removeAll { ids.contains($0.id) }
        do { try await api.removeFromAlbum(album, Array(ids)) } catch { notice = Notice(text: fail(error)) }
        await loadAlbums()
    }

    func renameAlbum(_ album: Int64, _ name: String) async {
        do { try await api.changeAlbum(album, name: name) } catch { notice = Notice(text: fail(error)) }
        await loadAlbums()
    }

    func shareAlbum(_ album: Int64, _ shared: Bool) async {
        do {
            try await api.changeAlbum(album, shared: shared)
            notice = Notice(text: shared ? "Shared with the household" : "Only you see it now")
        } catch { notice = Notice(text: fail(error)) }
        await loadAlbums()
    }

    func deleteAlbum(_ album: Int64) async {
        do { try await api.deleteAlbum(album) } catch { notice = Notice(text: fail(error)) }
        await loadAlbums()
    }

    func toggle(_ id: Int64) {
        if selected.contains(id) { selected.remove(id) } else { selected.insert(id) }
    }
}
