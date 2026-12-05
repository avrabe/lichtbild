import LichtbildKit
import SwiftUI

/// A memory card: what it is, its picture and where it leads.
struct Memory: Identifiable {
    let title: String
    let subtitle: String
    let cover: String?
    let route: Route
    var id: String { title + subtitle }
}

extension Gallery {
    /// Birthdays, on this day, the latest trips and days to remember.
    var memories: [Memory] {
        guard let h = home else { return [] }
        var out: [Memory] = []
        for b in h.birthdays ?? [] {
            out.append(Memory(title: "Happy birthday, \(b.name)", subtitle: b.turns.map { "Turns \($0) today" } ?? "Today",
                              cover: b.items?.first?.thumb, route: .list(title: "\(b.name)'s birthday", source: .birthday(b.id))))
        }
        let otd = h.on_this_day ?? []
        if let first = otd.first {
            let years = Set(otd.compactMap { $0.taken.flatMap { Int($0.prefix(4)) } }).sorted()
            let now = Calendar.current.component(.year, from: Date())
            let sub = years.count > 1 ? "\(years.count) years, back to \(years[0])"
                : years.first.map { now - $0 == 1 ? "1 year ago" : "\(now - $0) years ago" } ?? ""
            out.append(Memory(title: "On this day", subtitle: sub, cover: first.thumb, route: .list(title: "On this day", source: .onThisDay)))
        }
        for t in trips.prefix(3) { out.append(t.memory) }
        for e in events.prefix(3) { out.append(e.memory) }
        return out
    }
}

extension TripRow {
    var title: String { (places ?? []).prefix(2).joined(separator: ", ").isEmpty ? "A trip" : (places ?? []).prefix(2).joined(separator: ", ") }
    var memory: Memory {
        Memory(title: title, subtitle: Dates.range(from, to), cover: cover,
               route: .list(title: title, source: .days(String(from.prefix(10)), String(to.prefix(10))), subtitle: Dates.range(from, to)))
    }
}

extension EventRow {
    var title: String {
        if let place { return place }
        let p = (people ?? []).prefix(2).joined(separator: " & ")
        return p.isEmpty ? "A day to remember" : p
    }
    var memory: Memory {
        Memory(title: title, subtitle: Dates.range(from, to), cover: cover,
               route: .list(title: title, source: .days(String(from.prefix(10)), String(to.prefix(10))), subtitle: Dates.range(from, to)))
    }
}

/// A large picture card with its title over a scrim.
struct MemoryCard: View {
    let m: Memory
    var body: some View {
        NavigationLink(value: m.route) {
            Thumb(path: m.cover)
                .overlay {
                    LinearGradient(stops: [.init(color: .clear, location: 0.45), .init(color: .black.opacity(0.7), location: 1)],
                                   startPoint: .top, endPoint: .bottom)
                }
                .overlay(alignment: .bottomLeading) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(m.title).font(.title3.weight(.bold)).lineLimit(2)
                        if !m.subtitle.isEmpty { Text(m.subtitle).font(.subheadline).opacity(0.85).lineLimit(1) }
                    }
                    .foregroundStyle(.white).padding(16)
                }
                .clipShape(.rect(cornerRadius: 28))
                .contentShape(.rect(cornerRadius: 28))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(m.title), \(m.subtitle)")
    }
}

/// Memory cards that scroll sideways and snap; one card fills the width.
struct MemoryCarousel: View {
    let items: [Memory]
    var height: CGFloat = 240

    var body: some View {
        if items.count == 1 {
            MemoryCard(m: items[0]).frame(height: height).padding(.horizontal, 16)
        } else if !items.isEmpty {
            ScrollView(.horizontal) {
                LazyHStack(spacing: 10) {
                    ForEach(items) { m in
                        MemoryCard(m: m)
                            .containerRelativeFrame(.horizontal, count: 5, span: 3, spacing: 10)
                            .frame(height: height)
                            .scrollTransition { c, phase in c.scaleEffect(phase.isIdentity ? 1 : 0.94) }
                    }
                }
                .scrollTargetLayout()
            }
            .safeAreaPadding(.horizontal, 16)
            .scrollTargetBehavior(.viewAligned)
            .scrollIndicators(.hidden)
            .frame(height: height)
        }
    }
}

/// A section heading with an optional "See all".
struct SectionHeader: View {
    let title: String
    var route: Route?
    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(title).font(.title2.weight(.bold))
            Spacer()
            if let route {
                NavigationLink(value: route) { Text("See all") }
            }
        }
        .padding(.horizontal, 16).padding(.top, 24).padding(.bottom, 8)
    }
}

struct PhotosView: View {
    @Environment(Gallery.self) private var g
    @Environment(AppModel.self) private var model

    var body: some View {
        let items = g.list(.timeline)
        Group {
            if items.isEmpty, !g.loading.contains(.timeline) {
                EmptyText(text: g.errors[.timeline] ?? "No photos yet. The server is still looking through the libraries.")
            } else {
                PhotoGrid(source: .timeline) {
                    MemoryCarousel(items: g.memories).padding(.top, 4)
                }
            }
        }
        .navigationTitle("Photos")
        .toolbar {
            if g.selected.isEmpty {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        Text("Signed in as \(g.signed.server.user) on \(g.signed.server.name)")
                        Button("Other server", systemImage: "server.rack") { model.open(nil) }
                        Button("Sign out", systemImage: "rectangle.portrait.and.arrow.right", role: .destructive) {
                            let s = g.signed
                            Task { try? await s.api.signOut() }
                            model.signOut(s.server.url)
                        }
                    } label: { Image(systemName: "person.crop.circle") }
                }
            }
            SelectionToolbar()
        }
        .refreshable { await g.load(.timeline); await g.loadHome() }
        .task {
            if items.isEmpty { await g.load(.timeline) }
            if g.home == nil { await g.loadHome() }
        }
    }
}

struct MemoriesView: View {
    @Environment(Gallery.self) private var g

    var body: some View {
        ScrollView {
            if let h = g.home {
                VStack(alignment: .leading, spacing: 0) {
                    MemoryCarousel(items: g.memories, height: 300)
                    let otd = h.on_this_day ?? []
                    if !otd.isEmpty {
                        SectionHeader(title: "On this day", route: .list(title: "On this day", source: .onThisDay))
                        let now = Calendar.current.component(.year, from: Date())
                        ForEach(Array(Set(otd.map { Dates.year($0.taken) })).sorted(by: >), id: \.self) { year in
                            let ago = Int(year).map { now - $0 }
                            Text(ago.map { $0 == 1 ? "1 year ago · \(year)" : "\($0) years ago · \(year)" } ?? year)
                                .font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
                                .padding(.horizontal, 16).padding(.top, 8).padding(.bottom, 6)
                            let of = otd.filter { Dates.year($0.taken) == year }
                            ThumbStrip(items: of, source: .onThisDay, height: 150,
                                       offset: otd.firstIndex { $0.id == of.first?.id } ?? 0)
                        }
                    }
                    if !g.trips.isEmpty {
                        SectionHeader(title: "Trips", route: .trips)
                        MemoryCarousel(items: g.trips.prefix(6).map(\.memory), height: 200)
                    }
                    if !g.events.isEmpty {
                        SectionHeader(title: "Days to remember", route: .events)
                        VStack(spacing: 12) {
                            ForEach(g.events.prefix(4)) { e in
                                MemoryCard(m: e.memory).frame(height: 190)
                            }
                        }
                        .padding(.horizontal, 16)
                    }
                    let recent = g.list(.recent)
                    if !recent.isEmpty {
                        SectionHeader(title: "Recently added", route: .list(title: "Recently added", source: .recent))
                        ThumbStrip(items: Array(recent.prefix(20)), source: .recent, height: 150)
                    }
                    if otd.isEmpty && (h.birthdays ?? []).isEmpty && g.trips.isEmpty && g.events.isEmpty {
                        EmptyText(text: "No memories yet. They appear as the libraries fill: earlier years on today's date, birthdays, trips and busy days.",
                                  systemImage: "sparkles")
                    }
                }
                .padding(.bottom, 24)
            } else if let e = g.homeError {
                EmptyText(text: e)
            } else {
                ProgressView().padding(80)
            }
        }
        .navigationTitle("Memories")
        .refreshable { await g.loadHome(); await g.load(.recent) }
        .task {
            if g.home == nil { await g.loadHome() }
            if g.list(.recent).isEmpty { await g.load(.recent) }
        }
    }
}

struct TripsView: View {
    @Environment(Gallery.self) private var g
    var body: some View {
        ScrollView {
            if g.trips.isEmpty {
                EmptyText(text: "No trips yet. A trip is a run of days with pictures far from home.", systemImage: "airplane")
            }
            LazyVStack(spacing: 12) {
                ForEach(g.trips) { t in
                    MemoryCard(m: Memory(title: t.title, subtitle: "\(Dates.range(t.from, t.to)) · \(t.items ?? 0) pictures",
                                         cover: t.cover, route: t.memory.route)).frame(height: 200)
                }
            }
            .padding(16)
        }
        .navigationTitle("Trips")
        .task { if g.home == nil { await g.loadHome() } }
    }
}

struct EventsView: View {
    @Environment(Gallery.self) private var g
    var body: some View {
        ScrollView {
            if g.events.isEmpty {
                EmptyText(text: "Nothing yet. A day to remember is a burst of pictures at one place.", systemImage: "calendar")
            }
            LazyVStack(spacing: 12) {
                ForEach(g.events) { e in
                    MemoryCard(m: Memory(title: e.title, subtitle: "\(Dates.range(e.from, e.to)) · \(e.items ?? 0) pictures",
                                         cover: e.cover, route: e.memory.route)).frame(height: 200)
                }
            }
            .padding(16)
        }
        .navigationTitle("Days to remember")
        .task { if g.home == nil { await g.loadHome() } }
    }
}
