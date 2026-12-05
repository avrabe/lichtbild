import LichtbildKit
import SwiftUI

/// A flag for a two-letter country code.
func flag(_ code: String) -> String {
    guard code.count == 2, code.allSatisfy({ $0.isASCII && $0.isUppercase }) else { return "" }
    return String(String.UnicodeScalarView(code.unicodeScalars.compactMap { UnicodeScalar(0x1F1E6 + $0.value - 65) }))
}

struct CollectionsView: View {
    @Environment(Gallery.self) private var g
    @State private var creating = false
    @State private var name = ""

    private let grid = [GridItem(.adaptive(minimum: 150), spacing: 14)]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible())], spacing: 12) {
                    Shortcut(title: "Favourites", icon: "heart", route: .list(title: "Favourites", source: .favourites))
                    Shortcut(title: "Videos", icon: "video", route: .list(title: "Videos", source: .videos))
                    Shortcut(title: "Recently added", icon: "clock.badge", route: .list(title: "Recently added", source: .recent))
                    Shortcut(title: "Hidden", icon: "eye.slash", route: .list(title: "Hidden for you", source: .hidden))
                }
                .padding(.horizontal, 16)

                if let p = g.people, !p.isEmpty {
                    SectionHeader(title: "People", route: .people)
                    ScrollView(.horizontal) {
                        LazyHStack(spacing: 16) { ForEach(p.prefix(20)) { PersonCircle(person: $0, size: 76) } }
                            .padding(.horizontal, 16)
                    }
                    .scrollIndicators(.hidden)
                }
                if let c = g.countries, !c.isEmpty {
                    SectionHeader(title: "Places", route: .places)
                    ScrollView(.horizontal) {
                        LazyHStack(spacing: 12) {
                            ForEach(c.prefix(12)) { CountryCover(country: $0).frame(width: 150) }
                        }
                        .padding(.horizontal, 16)
                    }
                    .scrollIndicators(.hidden)
                }

                HStack {
                    Text("Albums").font(.title2.weight(.bold))
                    Spacer()
                    Button("New album", systemImage: "plus") { name = ""; creating = true }.labelStyle(.iconOnly)
                }
                .padding(.horizontal, 16).padding(.top, 24).padding(.bottom, 8)
                switch g.albums {
                case nil: ProgressView().frame(maxWidth: .infinity)
                case let a? where a.isEmpty:
                    Text("No albums yet. Select pictures in Photos and add them to a new album.")
                        .foregroundStyle(.secondary).padding(.horizontal, 16)
                case let a?:
                    LazyVGrid(columns: grid, spacing: 18) {
                        ForEach(a) { AlbumTile(album: $0) }
                    }
                    .padding(.horizontal, 16)
                }
            }
            .padding(.bottom, 24)
        }
        .navigationTitle("Collections")
        .refreshable { await reload() }
        .task { await reload() }
        .alert("New album", isPresented: $creating) {
            TextField("Name", text: $name)
            Button("Cancel", role: .cancel) {}
            Button("Create") {
                let n = name.trimmingCharacters(in: .whitespaces)
                if !n.isEmpty { Task { await g.addToAlbum(nil, newName: n, []) } }
            }
        }
    }

    private func reload() async {
        async let a: Void = g.loadAlbums()
        async let p: Void = g.loadPeople()
        async let c: Void = g.loadCountries()
        _ = await (a, p, c)
    }
}

private struct Shortcut: View {
    let title: String
    let icon: String
    let route: Route
    var body: some View {
        NavigationLink(value: route) {
            HStack(spacing: 12) {
                Image(systemName: icon).font(.title3).foregroundStyle(.tint).frame(width: 28)
                Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(.primary).lineLimit(2)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16).padding(.vertical, 18)
            .background(.fill.tertiary, in: .rect(cornerRadius: 20))
        }
        .buttonStyle(.plain)
    }
}

struct PersonCircle: View {
    let person: PersonRow
    var size: CGFloat = 76
    var body: some View {
        NavigationLink(value: Route.list(title: person.name, source: .person(person.id), subtitle: "\(person.photos ?? 0) photos")) {
            VStack(spacing: 6) {
                Thumb(path: person.face).frame(width: size, height: size).clipShape(.circle)
                Text(person.name).font(.caption.weight(.medium)).lineLimit(1).frame(width: size + 12)
            }
        }
        .buttonStyle(.plain)
    }
}

private struct Cover: View {
    let title: String
    let subtitle: String
    let cover: String?
    let icon: String
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Color.clear.aspectRatio(1, contentMode: .fit)
                .overlay {
                    if cover != nil { Thumb(path: cover) } else {
                        ZStack { Rectangle().fill(.fill.tertiary); Image(systemName: icon).font(.largeTitle).foregroundStyle(.tint) }
                    }
                }
                .clipShape(.rect(cornerRadius: 22))
            Text(title).font(.subheadline.weight(.semibold)).lineLimit(1).padding(.top, 4)
            if !subtitle.isEmpty { Text(subtitle).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
        }
    }
}

private struct CountryCover: View {
    let country: CountryRow
    var body: some View {
        NavigationLink(value: Route.list(title: country.name, source: .search(country.name))) {
            Cover(title: "\(flag(country.code)) \(country.name)", subtitle: "\(country.items ?? 0) pictures · \(country.days ?? 0) days",
                  cover: country.cover, icon: "globe")
        }
        .buttonStyle(.plain)
    }
}

private struct AlbumTile: View {
    let album: AlbumRow
    var body: some View {
        let sub = "\(album.items ?? 0) pictures" + (album.mine == false ? " · shared with you" : album.shared == true ? " · shared" : "")
        NavigationLink(value: Route.list(title: album.name, source: .album(album.id), subtitle: sub)) {
            Cover(title: album.name, subtitle: sub, cover: album.cover.map { "thumb/\($0)" }, icon: "rectangle.stack")
        }
        .buttonStyle(.plain)
    }
}

struct PeopleView: View {
    @Environment(Gallery.self) private var g
    var body: some View {
        ScrollView {
            if let p = g.people {
                if p.isEmpty {
                    EmptyText(text: "No named people yet. Name faces on the server's web pages.", systemImage: "person.2")
                }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 8)], spacing: 20) {
                    ForEach(p) { PersonCircle(person: $0, size: 88) }
                }
                .padding(16)
            } else {
                ProgressView().padding(80)
            }
        }
        .navigationTitle("People")
        .task { await g.loadPeople() }
    }
}

struct PlacesView: View {
    @Environment(Gallery.self) private var g
    var body: some View {
        ScrollView {
            if let c = g.countries {
                if c.isEmpty { EmptyText(text: "No places yet: no picture has a position.", systemImage: "globe") }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 14)], spacing: 18) {
                    ForEach(c) { CountryCover(country: $0) }
                }
                .padding(16)
            } else {
                ProgressView().padding(80)
            }
        }
        .navigationTitle("Places")
        .task { await g.loadCountries() }
    }
}

/// A titled grid of one list, with what can be done with it.
struct ListView: View {
    @Environment(Gallery.self) private var g
    @Environment(\.dismiss) private var dismiss
    let title: String
    let source: Source
    let subtitle: String

    @State private var renaming = false
    @State private var deleting = false
    @State private var name = ""

    private var album: AlbumRow? {
        if case .album(let id) = source { return g.albums?.first { $0.id == id } }
        return nil
    }

    var body: some View {
        let items = g.list(source)
        Group {
            if items.isEmpty, !g.loading.contains(source) {
                EmptyText(text: g.errors[source] ?? empty)
            } else {
                PhotoGrid(source: source, grouping: grouping, maxColumns: 6) {
                    if !subtitle.isEmpty {
                        Text(subtitle).font(.subheadline).foregroundStyle(.secondary)
                            .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 16)
                    }
                }
            }
        }
        .navigationTitle(album?.name ?? title)
        .toolbar {
            if g.selected.isEmpty, let a = album, a.mine ?? true {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        Button("Rename", systemImage: "pencil") { name = a.name; renaming = true }
                        Button(a.shared == true ? "Stop sharing" : "Share with the household", systemImage: "person.2") {
                            Task { await g.shareAlbum(a.id, !(a.shared ?? false)) }
                        }
                        Button("Delete album", systemImage: "trash", role: .destructive) { deleting = true }
                    } label: { Image(systemName: "ellipsis.circle") }
                }
            }
            SelectionToolbar(extra: extra)
        }
        .refreshable { await g.load(source) }
        .task {
            await g.load(source)
            if case .album = source, g.albums == nil { await g.loadAlbums() }
        }
        .alert("Rename album", isPresented: $renaming) {
            TextField("Name", text: $name)
            Button("Cancel", role: .cancel) {}
            Button("Save") {
                let n = name.trimmingCharacters(in: .whitespaces)
                if let a = album, !n.isEmpty { Task { await g.renameAlbum(a.id, n) } }
            }
        }
        .confirmationDialog("Delete “\(album?.name ?? "")”?", isPresented: $deleting, titleVisibility: .visible) {
            Button("Delete album", role: .destructive) {
                if let a = album { Task { await g.deleteAlbum(a.id) }; dismiss() }
            }
        } message: { Text("The album goes away. Its pictures stay in Photos.") }
    }

    private var grouping: Grouping? {
        switch source {
        case .favourites, .search, .looks: return Grouping.none
        default: return nil
        }
    }

    private var empty: String {
        switch source {
        case .hidden: return "Nothing hidden. Pictures you hide disappear only for you."
        case .favourites: return "No favourites yet. Tap the heart on a picture."
        default: return "Nothing here yet."
        }
    }

    /// Show again (Hidden) or remove from the album (own album), while selecting.
    private var extra: (() -> AnyView)? {
        if source == .hidden {
            return { AnyView(Button("Show again", systemImage: "eye") { g.unhide(g.selected); g.selected = [] }) }
        }
        if let a = album, a.mine ?? true {
            return { AnyView(Button("Remove from album", systemImage: "minus.circle") {
                let ids = g.selected
                g.selected = []
                Task { await g.removeFromAlbum(a.id, ids) }
            }) }
        }
        return nil
    }
}
