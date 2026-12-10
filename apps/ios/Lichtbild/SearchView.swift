import LichtbildKit
import SwiftUI

struct SearchView: View {
    @Environment(Gallery.self) private var g
    private var asked: String { g.asked }
    private var recent: [String] { g.recentSearches }

    var body: some View {
        Group {
            if asked.isEmpty { suggestions } else { results }
        }
        .navigationTitle("Search")
        .toolbar { SelectionToolbar() }
        .task { if g.people == nil { await g.loadPeople() } }
    }

    private func search(_ q: String) { g.search(q) }

    private var suggestions: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if let p = g.people, !p.isEmpty {
                    SectionHeader(title: "People", route: .people)
                    ScrollView(.horizontal) {
                        LazyHStack(spacing: 16) { ForEach(p.prefix(20)) { PersonCircle(person: $0, size: 64) } }
                            .padding(.horizontal, 16)
                    }
                    .scrollIndicators(.hidden)
                }
                if !recent.isEmpty {
                    SectionHeader(title: "Recent searches")
                    ForEach(recent, id: \.self) { r in
                        Button { search(r) } label: {
                            Label(r, systemImage: "clock.arrow.circlepath").frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .padding(.horizontal, 16).padding(.vertical, 10)
                    }
                }
                SectionHeader(title: "Try")
                FlowChips(words: ["beach", "snow", "dog", "birthday cake", "2024", "July"]) { search($0) }
                Text("Search finds words said in videos, text in pictures, places, dates and names, and pictures that look like what you describe.")
                    .font(.subheadline).foregroundStyle(.secondary).padding(16)
            }
        }
    }

    @ViewBuilder private var results: some View {
        let src = Source.search(asked)
        let hits = g.list(src)
        let looks = g.list(.looks(asked))
        if hits.isEmpty, looks.isEmpty, !g.loading.contains(src) {
            ContentUnavailableView.search(text: asked)
        } else {
            PhotoGrid(source: src, grouping: Grouping.none, maxColumns: 6) {
                VStack(alignment: .leading, spacing: 0) {
                    if !looks.isEmpty {
                        SectionHeader(title: "Looks like “\(asked)”")
                        ThumbStrip(items: looks, source: .looks(asked), height: 140)
                    }
                    if !hits.isEmpty { SectionHeader(title: hits.count == 1 ? "1 match" : "\(hits.count) matches") }
                }
            }
        }
    }
}

/// Words as capsules that wrap onto new lines.
struct FlowChips: View {
    let words: [String]
    let tap: (String) -> Void
    var body: some View {
        FlowLayout(spacing: 8) {
            ForEach(words, id: \.self) { w in
                Button(w) { tap(w) }.buttonStyle(.bordered).buttonBorderShape(.capsule)
            }
        }
        .padding(.horizontal, 16)
    }
}

struct FlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let w = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, widest: CGFloat = 0
        for s in subviews {
            let z = s.sizeThatFits(.unspecified)
            if x > 0 && x + z.width > w { y += line + spacing; x = 0; line = 0 }
            x += z.width + spacing
            line = max(line, z.height)
            widest = max(widest, x - spacing)
        }
        return CGSize(width: min(widest, w), height: y + line)
    }

    func placeSubviews(in b: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = b.minX, y = b.minY, line: CGFloat = 0
        for s in subviews {
            let z = s.sizeThatFits(.unspecified)
            if x > b.minX && x + z.width > b.maxX { y += line + spacing; x = b.minX; line = 0 }
            s.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(z))
            x += z.width + spacing
            line = max(line, z.height)
        }
    }
}
