import AVKit
import LichtbildKit
import Photos
import SwiftUI

/// Full-screen pictures of one list, swiped through.
struct ViewerView: View {
    @Environment(Gallery.self) private var g
    @Environment(\.dismiss) private var dismiss
    @Environment(\.addToAlbum) private var addToAlbum
    let source: Source
    let start: Int

    @State private var current: Int64?
    @State private var chrome = true
    @State private var info: Item?
    @State private var drag: CGFloat = 0
    @State private var zoomed = false

    var body: some View {
        let items = g.list(source)
        let index = items.firstIndex { $0.id == current } ?? min(start, max(items.count - 1, 0))
        let item = items.indices.contains(index) ? items[index] : nil
        ScrollView(.horizontal) {
            LazyHStack(spacing: 0) {
                ForEach(items) { it in
                    Page(item: it, active: it.id == item?.id, zoomed: $zoomed, onTap: { withAnimation(.easeInOut(duration: 0.2)) { chrome.toggle() } })
                        .containerRelativeFrame([.horizontal, .vertical])
                        .id(it.id)
                }
            }
            .scrollTargetLayout()
        }
        .scrollTargetBehavior(.paging)
        .scrollPosition(id: $current)
        .scrollDisabled(zoomed)
        .scrollIndicators(.hidden)
        .ignoresSafeArea()
        .offset(y: drag)
        .background(Color.black.opacity(1 - min(abs(drag) / 600, 0.7)).ignoresSafeArea())
        .simultaneousGesture(
            DragGesture(minimumDistance: 20)
                .onChanged { v in
                    guard !zoomed, abs(v.translation.height) > abs(v.translation.width) else { return }
                    drag = v.translation.height
                }
                .onEnded { _ in
                    if abs(drag) > 140 { dismiss() } else { withAnimation(.snappy) { drag = 0 } }
                }
        )
        .onAppear { if current == nil, items.indices.contains(start) { current = items[start].id } }
        .onChange(of: index) { _, i in
            if source.paged, i >= items.count - 10 { Task { await g.more(source) } }
        }
        .onChange(of: items.isEmpty) { _, empty in if empty { dismiss() } }
        .navigationTitle(item.map { Dates.taken($0.taken) } ?? "")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(chrome ? .visible : .hidden, for: .navigationBar, .bottomBar)
        .toolbar(.hidden, for: .tabBar)
        .statusBarHidden(!chrome)
        .persistentSystemOverlays(chrome ? .automatic : .hidden)
        .toolbarBackground(.hidden, for: .navigationBar)
        .preferredColorScheme(.dark)
        .toolbar {
            if let item {
                ToolbarItemGroup(placement: .bottomBar) {
                    ShareButton(items: [item])
                    Spacer()
                    Button(item.isFav ? "Not a favourite" : "Favourite", systemImage: item.isFav ? "heart.fill" : "heart") {
                        g.setFav([item.id], !item.isFav)
                    }
                    .symbolEffect(.bounce, value: item.isFav)
                    Spacer()
                    Button("Details", systemImage: "info.circle") { info = item }
                    Spacer()
                    Menu {
                        Button("Add to album", systemImage: "rectangle.stack.badge.plus") { addToAlbum([item.id]) }
                        Button("Save to Photos", systemImage: "square.and.arrow.down") { Task { await save(item) } }
                        Button("Hide for me", systemImage: "eye.slash", role: .destructive) { g.hide([item.id]) }
                    } label: { Label("More", systemImage: "ellipsis.circle") }
                }
            }
        }
        .sheet(item: $info) { InfoSheet(item: $0).presentationDetents([.medium, .large]) }
    }

    private func save(_ item: Item) async {
        let ok = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard ok == .authorized || ok == .limited else {
            g.notice = Notice(text: "Allow lichtbild to add to Photos in Settings to save pictures.")
            return
        }
        do {
            let file = try await Images.shared.file(g.signed, item)
            try await PHPhotoLibrary.shared().performChanges {
                if item.isVideo {
                    PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: file)
                } else {
                    PHAssetChangeRequest.creationRequestForAssetFromImage(atFileURL: file)
                }
            }
            g.notice = Notice(text: "Saved to Photos")
        } catch {
            g.notice = Notice(text: explain(error))
        }
    }
}

/// One page: a zoomable photo, or a video.
private struct Page: View {
    @Environment(Gallery.self) private var g
    let item: Item
    let active: Bool
    @Binding var zoomed: Bool
    let onTap: () -> Void

    @State private var scale: CGFloat = 1
    @State private var base: CGFloat = 1
    @State private var offset: CGSize = .zero
    @State private var last: CGSize = .zero
    @State private var full: UIImage?
    @State private var live = false

    var body: some View {
        Group {
            if item.isVideo || (live && item.live != nil) {
                VideoPage(url: mediaURL(g.signed.server.url, live ? item.live! : item.full), active: active, onEnd: { live = false })
                    .onTapGesture(perform: onTap)
            } else {
                photo
            }
        }
        .onChange(of: active) { _, a in if !a { reset(); live = false } }
    }

    private var photo: some View {
        ZStack {
            if let full {
                Image(uiImage: full).resizable().scaledToFit()
            } else {
                Thumb(path: item.thumb, mode: .fit)
                ProgressView().tint(.white)
            }
        }
        .scaleEffect(scale)
        .offset(offset)
        .contentShape(.rect)
        .onTapGesture(count: 2) {
            withAnimation(.snappy) {
                if scale > 1 { reset() } else { scale = 2.5; base = 2.5; zoomed = true }
            }
        }
        .onTapGesture(perform: onTap)
        .onLongPressGesture { if item.live != nil { live = true } }
        .gesture(
            MagnifyGesture()
                .onChanged { scale = min(max(base * $0.magnification, 1), 6) }
                .onEnded { _ in
                    base = scale
                    if scale <= 1.01 { withAnimation(.snappy) { reset() } } else { zoomed = true }
                }
        )
        .simultaneousGesture(
            DragGesture()
                .onChanged { v in
                    guard scale > 1 else { return }
                    offset = CGSize(width: last.width + v.translation.width, height: last.height + v.translation.height)
                }
                .onEnded { _ in last = offset },
            including: scale > 1 ? .all : .subviews
        )
        .task(id: active) {
            guard active, full == nil, let url = mediaURL(g.signed.server.url, item.full) else { return }
            full = await Images.shared.load(url, token: g.signed.token(for: url))
        }
        .accessibilityLabel(Dates.taken(item.taken))
    }

    private func reset() {
        scale = 1; base = 1; offset = .zero; last = .zero; zoomed = false
    }
}

/// A video (or a Live Photo's clip) with the app's token.
private struct VideoPage: View {
    @Environment(Gallery.self) private var g
    let url: URL?
    let active: Bool
    let onEnd: () -> Void
    @State private var player: AVPlayer?

    var body: some View {
        ZStack {
            if let player { VideoPlayer(player: player) } else { ProgressView().tint(.white) }
        }
        .task(id: active) {
            guard let url else { return }
            if !active { player?.pause(); return }
            if player == nil {
                var opts: [String: Any] = [:]
                if let t = g.signed.token(for: url) { opts["AVURLAssetHTTPHeaderFieldsKey"] = ["Authorization": "Bearer \(t)"] }
                let p = AVPlayer(playerItem: AVPlayerItem(asset: AVURLAsset(url: url, options: opts)))
                player = p
            }
            player?.play()
            for await _ in NotificationCenter.default.notifications(named: AVPlayerItem.didPlayToEndTimeNotification, object: player?.currentItem) {
                onEnd()
            }
        }
        .onDisappear { player?.pause() }
    }
}

/// Everything the server knows about a picture.
private struct InfoSheet: View {
    @Environment(Gallery.self) private var g
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    let item: Item
    @State private var detail: ItemDetail?
    @State private var error: String?

    var body: some View {
        NavigationStack {
            List {
                Section {
                    LabeledContent {
                        Text(source(detail?.date_source))
                    } label: {
                        Label(Dates.taken(item.taken) + (detail?.taken_offset.map { " (UTC\($0))" } ?? ""), systemImage: "calendar")
                    }
                    if let d = detail, let lat = d.lat, let lon = d.lon {
                        Button {
                            if let u = URL(string: "maps://?ll=\(lat),\(lon)&q=\(lat),\(lon)") { openURL(u) }
                        } label: {
                            Label {
                                VStack(alignment: .leading) {
                                    Text(d.place.map { (d.estimated_place == true ? "About " : "Near ") + $0 } ?? String(format: "%.5f, %.5f", lat, lon))
                                    Text(d.estimated_place == true ? "Estimated from pictures taken shortly before or after" : "Open in Maps")
                                        .font(.caption).foregroundStyle(.secondary)
                                }
                            } icon: { Image(systemName: "mappin.and.ellipse") }
                        }
                    }
                }
                if let e = error { Text(e).foregroundStyle(.secondary) }
                if detail == nil, error == nil { ProgressView().frame(maxWidth: .infinity) }
                if let d = detail {
                    if let faces = d.faces, !faces.isEmpty {
                        Section("People") {
                            ScrollView(.horizontal) {
                                HStack(spacing: 14) {
                                    ForEach(faces, id: \.face) { f in
                                        let cell = VStack(spacing: 4) {
                                            Thumb(path: f.face).frame(width: 60, height: 60).clipShape(.circle)
                                            Text(f.name ?? "Not named").font(.caption).lineLimit(1)
                                                .foregroundStyle(f.name == nil ? .secondary : .primary)
                                        }.frame(width: 76)
                                        if let p = f.person {
                                            NavigationLink(value: Route.list(title: f.name ?? "", source: .person(p))) { cell }.buttonStyle(.plain)
                                        } else { cell }
                                    }
                                }
                            }
                            .scrollIndicators(.hidden)
                        }
                    }
                    if let things = d.things, !things.isEmpty {
                        Section("In the picture") {
                            FlowLayout(spacing: 8) {
                                ForEach(things, id: \.name) { t in
                                    NavigationLink(value: Route.list(title: t.name, source: .search(t.name))) {
                                        Text((t.count ?? 1) > 1 ? "\(t.count!) × \(t.name)" : t.name)
                                            .font(.subheadline).padding(.horizontal, 12).padding(.vertical, 6)
                                            .background(.fill.tertiary, in: .capsule)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                    }
                    if let text = d.text, !text.isEmpty {
                        Section("Text in the picture") { Text(text.joined(separator: "\n")).textSelection(.enabled) }
                    }
                    if let said = d.transcript, !said.isEmpty {
                        Section("What was said") {
                            ForEach(said, id: \.start) { s in
                                LabeledContent(Dates.duration(Int64(s.start * 1000))) { Text(s.text) }
                            }
                        }
                    }
                    if let cam = d.camera, !cam.isEmpty {
                        Section("Camera") { ForEach(cam, id: \.label) { LabeledContent($0.label, value: $0.value) } }
                    }
                }
                Section {
                    LabeledContent(item.isVideo ? "Video" : "Photo") {
                        Text([
                            (item.width ?? 0) > 0 ? "\(item.width!) × \(item.height ?? 0)" : nil,
                            item.duration_ms.map(Dates.duration),
                        ].compactMap { $0 }.joined(separator: " · "))
                    }
                    LabeledContent("Library", value: item.library)
                    if let c = detail?.copies ?? item.copies, c > 1 { LabeledContent("Copies", value: "\(c)") }
                }
            }
            .navigationTitle("Details")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .navigationDestination(for: Route.self) { r in
                if case .list(let title, let source, let subtitle) = r { ListView(title: title, source: source, subtitle: subtitle) }
            }
            .task {
                do { detail = try await g.api.item(item.id) } catch { self.error = explain(error) }
            }
        }
    }

    private func source(_ s: String?) -> String {
        switch s {
        case "exif", "video", "video-utc": return "From the camera"
        case "exif-other": return "From the camera (not the moment it was taken)"
        case "file-name": return "Estimated from the file name"
        case "file-time": return "Estimated from the file's time"
        default: return item.date_estimated == true ? "Estimated" : ""
        }
    }
}
