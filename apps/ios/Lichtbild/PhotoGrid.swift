import LichtbildKit
import SwiftUI

enum Grouping { case none, day, month, year }

/// Fewer columns group by day, more by month, the most by year.
func grouping(for columns: Int) -> Grouping {
    columns <= 3 ? .day : columns <= 5 ? .month : .year
}

let densities = [2, 3, 4, 6, 8]

/// A square grid of pictures in sections by date. Pinch changes the
/// number of columns; a long press starts selecting.
struct PhotoGrid<Header: View>: View {
    @Environment(Gallery.self) private var g
    let source: Source
    var grouping: Grouping? = nil
    var maxColumns = 8
    @ViewBuilder var header: () -> Header

    @State private var pinch: CGFloat = 1

    var body: some View {
        let items = g.list(source)
        let columns = min(g.columns, maxColumns)
        let group = grouping ?? LichtbildApp_grouping(columns)
        let sections = Self.sections(items, group)
        ScrollView {
            header()
            LazyVStack(alignment: .leading, spacing: 0, pinnedViews: []) {
                ForEach(sections, id: \.title) { s in
                    if group != .none {
                        Text(s.title)
                            .font(.title3.weight(.semibold))
                            .padding(.horizontal, 16).padding(.top, 20).padding(.bottom, 8)
                    }
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: columns), spacing: 2) {
                        ForEach(s.items, id: \.1.id) { i, item in
                            Tile(item: item, index: i, source: source, small: columns >= 6)
                                .onAppear {
                                    if source.paged && i >= items.count - 30 { Task { await g.more(source) } }
                                }
                        }
                    }
                }
                if g.loading.contains(source) {
                    ProgressView().frame(maxWidth: .infinity).padding(24)
                }
            }
            .padding(.bottom, 24)
        }
        .simultaneousGesture(
            MagnifyGesture()
                .onChanged { pinch = $0.magnification }
                .onEnded { v in
                    guard let at = densities.firstIndex(of: g.columns) ?? densities.firstIndex(of: 4) else { return }
                    if v.magnification > 1.25, at > 0 { withAnimation(.snappy) { g.columns = densities[at - 1] } }
                    if v.magnification < 0.8, at < densities.count - 1 { withAnimation(.snappy) { g.columns = densities[at + 1] } }
                    pinch = 1
                }
        )
    }

    struct Section_ {
        let title: String
        let items: [(Int, Item)]
    }

    static func sections(_ items: [Item], _ g: Grouping) -> [Section_] {
        var out: [Section_] = []
        var cur: [(Int, Item)] = []
        var key = "\u{0}"
        func title(_ it: Item) -> String {
            switch g {
            case .none: return ""
            case .day: return Dates.day(it.taken)
            case .month: return Dates.month(it.taken)
            case .year: return Dates.year(it.taken)
            }
        }
        for (i, it) in items.enumerated() {
            let t = title(it)
            if t != key {
                if !cur.isEmpty { out.append(Section_(title: key, items: cur)) }
                cur = []
                key = t
            }
            cur.append((i, it))
        }
        if !cur.isEmpty { out.append(Section_(title: key, items: cur)) }
        // Titles must be unique for ForEach; a repeat (unsorted lists) gets a suffix.
        var seen: [String: Int] = [:]
        return out.map { s in
            let n = seen[s.title, default: 0]
            seen[s.title] = n + 1
            return n == 0 ? s : Section_(title: s.title + String(repeating: "\u{200B}", count: n), items: s.items)
        }
    }
}

func LichtbildApp_grouping(_ c: Int) -> Grouping { grouping(for: c) }

extension PhotoGrid where Header == EmptyView {
    init(source: Source, grouping: Grouping? = nil, maxColumns: Int = 8) {
        self.init(source: source, grouping: grouping, maxColumns: maxColumns) { EmptyView() }
    }
}

/// One square picture: tap opens (or selects while selecting), long press selects.
struct Tile: View {
    @Environment(Gallery.self) private var g
    let item: Item
    let index: Int
    let source: Source
    var small = false

    var body: some View {
        let selecting = !g.selected.isEmpty
        let on = g.selected.contains(item.id)
        Color.clear
            .aspectRatio(1, contentMode: .fit)
            .overlay { Thumb(path: item.thumb) }
            .clipShape(.rect(cornerRadius: on ? 14 : 2))
            .padding(on ? 8 : 0)
            .overlay(alignment: .bottomTrailing) {
                if item.isVideo, !small {
                    Text(item.duration_ms.map(Dates.duration) ?? "")
                        .font(.caption2.weight(.semibold)).foregroundStyle(.white)
                        .padding(.horizontal, 6).padding(.vertical, 2)
                        .background(.black.opacity(0.45), in: .capsule).padding(6)
                }
            }
            .overlay(alignment: .bottomLeading) {
                if item.isFav, !small {
                    Image(systemName: "heart.fill").font(.caption).foregroundStyle(.white).shadow(radius: 2).padding(6)
                }
            }
            .overlay(alignment: .topLeading) {
                if selecting {
                    Image(systemName: on ? "checkmark.circle.fill" : "circle")
                        .font(.title3).symbolRenderingMode(.palette)
                        .foregroundStyle(.white, on ? Color.accentColor : .black.opacity(0.25))
                        .padding(6)
                }
            }
            .contentShape(.rect)
            .animation(.snappy(duration: 0.2), value: on)
            .accessibilityLabel(Dates.taken(item.taken) + (item.isVideo ? ", video" : ""))
            .accessibilityAddTraits(on ? [.isSelected, .isButton] : .isButton)
            .modifier(TileTap(item: item, index: index, source: source, selecting: selecting))
    }
}

private struct TileTap: ViewModifier {
    @Environment(Gallery.self) private var g
    let item: Item
    let index: Int
    let source: Source
    let selecting: Bool

    func body(content: Content) -> some View {
        if selecting {
            content.onTapGesture { g.toggle(item.id) }
        } else {
            NavigationLink(value: Route.viewer(source, index)) { content }
                .buttonStyle(.plain)
                .simultaneousGesture(LongPressGesture(minimumDuration: 0.4).onEnded { _ in g.toggle(item.id) })
        }
    }
}

/// A row of pictures that scrolls sideways.
struct ThumbStrip: View {
    let items: [Item]
    let source: Source
    var height: CGFloat = 120
    var offset = 0

    var body: some View {
        ScrollView(.horizontal) {
            LazyHStack(spacing: 8) {
                ForEach(Array(items.enumerated()), id: \.1.id) { i, it in
                    NavigationLink(value: Route.viewer(source, i + offset)) {
                        Thumb(path: it.thumb).frame(width: height * 0.8, height: height).clipShape(.rect(cornerRadius: 16))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 16)
        }
        .scrollIndicators(.hidden)
        .frame(height: height)
    }
}
