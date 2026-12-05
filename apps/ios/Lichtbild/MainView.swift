import LichtbildKit
import SwiftUI

/// Where a tab's navigation can lead.
enum Route: Hashable {
    case list(title: String, source: Source, subtitle: String = "")
    case viewer(Source, Int)
    case people, places, trips, events
}

/// The signed-in app: Photos, Memories, Collections and Search, as in the
/// design brief (docs/apps-design.md).
struct MainView: View {
    @Environment(AppModel.self) private var model
    @State private var gallery: Gallery
    @State private var tab = 0
    @State private var paths: [NavigationPath] = Array(repeating: NavigationPath(), count: 4)
    @State private var albumFor: Set<Int64>?
    @State private var searching = false

    init(signed: Signed) {
        _gallery = State(initialValue: Gallery(signed: signed))
        #if DEBUG
        // `-startTab N` opens another tab first (screenshots on the simulator).
        _tab = State(initialValue: UserDefaults.standard.integer(forKey: "startTab"))
        #endif
    }

    var body: some View {
        TabView(selection: $tab) {
            Tab("Photos", systemImage: "photo.on.rectangle", value: 0) { stack(0) { PhotosView() } }
            Tab("Memories", systemImage: "sparkles", value: 1) { stack(1) { MemoriesView() } }
            Tab("Collections", systemImage: "rectangle.stack", value: 2) { stack(2) { CollectionsView() } }
            Tab("Search", systemImage: "magnifyingglass", value: 3, role: .search) { stack(3) { SearchView() } }
        }
        .searchable(text: Bindable(gallery).query, isPresented: $searching, prompt: "Places, dates, things, words")
        .onSubmit(of: .search) { gallery.search(gallery.query) }
        .onChange(of: gallery.query) { _, q in if q.isEmpty { gallery.asked = "" } }
        .tabBarMinimizeBehavior(.onScrollDown)
        .sheet(item: Binding(get: { albumFor.map(IdSet.init) }, set: { albumFor = $0?.ids })) { s in
            AlbumPicker(ids: s.ids).presentationDetents([.medium, .large])
        }
        .overlay(alignment: .bottom) { NoticeBar() }
        .onChange(of: gallery.signedOut) { _, out in if out { model.signOut(gallery.signed.server.url) } }
        .onChange(of: tab) { _, t in
            gallery.selected = []
            if t == 3, gallery.asked.isEmpty { searching = true }
        }
        .task {
            if tab == 3 { searching = true }
            #if DEBUG
            // `-startViewer YES` opens the first photo (screenshots on the simulator).
            if UserDefaults.standard.bool(forKey: "startViewer") {
                await gallery.load(.timeline)
                paths[0].append(Route.viewer(.timeline, 0))
            }
            #endif
        }
        .environment(\.addToAlbum) { albumFor = $0 }
        .environment(gallery)
    }

    private func stack<V: View>(_ i: Int, @ViewBuilder _ root: () -> V) -> some View {
        NavigationStack(path: $paths[i]) {
            root()
                .navigationDestination(for: Route.self) { r in
                    switch r {
                    case .list(let title, let source, let subtitle): ListView(title: title, source: source, subtitle: subtitle)
                    case .viewer(let source, let index): ViewerView(source: source, start: index)
                    case .people: PeopleView()
                    case .places: PlacesView()
                    case .trips: TripsView()
                    case .events: EventsView()
                    }
                }
        }
    }
}

struct IdSet: Identifiable {
    let ids: Set<Int64>
    var id: Int { ids.hashValue }
}

private struct AddToAlbumKey: EnvironmentKey {
    static let defaultValue: (Set<Int64>) -> Void = { _ in }
}

extension EnvironmentValues {
    /// Opens the album picker for these pictures.
    var addToAlbum: (Set<Int64>) -> Void {
        get { self[AddToAlbumKey.self] }
        set { self[AddToAlbumKey.self] = newValue }
    }
}

/// A short message at the bottom, with Undo when the change can be undone.
struct NoticeBar: View {
    @Environment(Gallery.self) private var g

    var body: some View {
        if let n = g.notice {
            HStack {
                Text(n.text).font(.subheadline)
                Spacer()
                if let undo = n.undo {
                    Button("Undo") { undo(); g.notice = nil }.bold()
                }
            }
            .padding(.horizontal, 20).padding(.vertical, 14)
            .glassEffect(.regular, in: .capsule)
            .padding(.horizontal, 16).padding(.bottom, 90)
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .task(id: n.id) {
                try? await Task.sleep(for: .seconds(4))
                if g.notice?.id == n.id { withAnimation { g.notice = nil } }
            }
        }
    }
}

/// What can be done with the selected pictures: a toolbar while selecting.
struct SelectionToolbar: ToolbarContent {
    @Environment(Gallery.self) private var g
    @Environment(\.addToAlbum) private var addToAlbum
    var extra: (() -> AnyView)?

    var body: some ToolbarContent {
        if !g.selected.isEmpty {
            ToolbarItem(placement: .topBarLeading) {
                Button("Done") { g.selected = [] }
            }
            ToolbarItem(placement: .principal) {
                Text(g.selected.count == 1 ? "1 selected" : "\(g.selected.count) selected").font(.headline)
            }
            ToolbarItemGroup(placement: .bottomBar) {
                ShareButton(items: g.items(g.selected))
                Spacer()
                Button("Favourite", systemImage: "heart") { g.setFav(g.selected, true); g.selected = [] }
                Spacer()
                Button("Add to album", systemImage: "rectangle.stack.badge.plus") { addToAlbum(g.selected) }
                Spacer()
                Button("Hide", systemImage: "eye.slash") { g.hide(g.selected); g.selected = [] }
                if let extra { Spacer(); extra() }
            }
        }
    }
}

/// Choose an album, or name a new one.
struct AlbumPicker: View {
    @Environment(Gallery.self) private var g
    @Environment(\.dismiss) private var dismiss
    let ids: Set<Int64>
    @State private var name = ""

    var body: some View {
        NavigationStack {
            List {
                Section {
                    HStack {
                        TextField("New album", text: $name).submitLabel(.done).onSubmit(create)
                        Button("Create", action: create).disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                }
                Section("Albums") {
                    ForEach((g.albums ?? []).filter { $0.mine ?? true }) { a in
                        Button {
                            Task { await g.addToAlbum(a.id, ids); g.selected = [] }
                            dismiss()
                        } label: {
                            HStack(spacing: 12) {
                                Thumb(path: a.cover.map { "thumb/\($0)" }).frame(width: 48, height: 48)
                                    .clipShape(.rect(cornerRadius: 10))
                                VStack(alignment: .leading) {
                                    Text(a.name).foregroundStyle(.primary)
                                    Text("\(a.items ?? 0) pictures").font(.caption).foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("Add to album")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            .task { if g.albums == nil { await g.loadAlbums() } }
        }
    }

    private func create() {
        let n = name.trimmingCharacters(in: .whitespaces)
        guard !n.isEmpty else { return }
        Task { await g.addToAlbum(nil, newName: n, ids); g.selected = [] }
        dismiss()
    }
}

/// Share pictures: downloads them, then the system share sheet.
struct ShareButton: View {
    @Environment(Gallery.self) private var g
    let items: [Item]
    var label = true
    @State private var files: [URL]?
    @State private var busy = false

    var body: some View {
        Button {
            busy = true
            Task {
                var out: [URL] = []
                for it in items.prefix(30) {
                    do { out.append(try await Images.shared.file(g.signed, it)) } catch { g.notice = Notice(text: explain(error)); break }
                }
                busy = false
                if !out.isEmpty { files = out }
            }
        } label: {
            if busy { ProgressView() } else { Label("Share", systemImage: "square.and.arrow.up") }
        }
        .disabled(items.isEmpty || busy)
        .sheet(item: Binding(get: { files.map(Files.init) }, set: { files = $0?.urls })) { f in
            ActivitySheet(items: f.urls).presentationDetents([.medium, .large])
        }
    }
}

struct Files: Identifiable {
    let urls: [URL]
    var id: String { urls.map(\.path).joined() }
}

struct ActivitySheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}

/// A message in the middle of an empty screen.
struct EmptyText: View {
    let text: String
    var systemImage = "photo.on.rectangle.angled"
    var body: some View {
        ContentUnavailableView { Label("", systemImage: systemImage) } description: { Text(text) }
    }
}
