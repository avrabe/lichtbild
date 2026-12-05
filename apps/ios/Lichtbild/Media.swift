import LichtbildKit
import SwiftUI
import UIKit

/// Pictures from the open server, with its token, kept in memory and in
/// the URL cache (thumbnails carry a content hash, so they never go stale).
actor Images {
    static let shared = Images()
    private nonisolated(unsafe) let memory = NSCache<NSURL, UIImage>()
    private var running: [URL: Task<UIImage?, Never>] = [:]

    init() { memory.totalCostLimit = 96 << 20 }

    nonisolated func cached(_ url: URL) -> UIImage? { memory.object(forKey: url as NSURL) }

    /// Forget every picture: on signing out or removing a server, nothing
    /// of that account stays on the phone.
    nonisolated static func forgetAll() {
        shared.memory.removeAllObjects()
        URLCache.shared.removeAllCachedResponses()
        try? FileManager.default.removeItem(at: FileManager.default.temporaryDirectory.appending(path: "shared"))
    }

    func load(_ url: URL, token: String?) async -> UIImage? {
        if let hit = memory.object(forKey: url as NSURL) { return hit }
        if let t = running[url] { return await t.value }
        let t = Task<UIImage?, Never> {
            var r = URLRequest(url: url)
            if let token { r.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
            guard let (data, res) = try? await URLSession.shared.data(for: r),
                  (res as? HTTPURLResponse)?.statusCode == 200,
                  let img = UIImage(data: data)
            else { return nil }
            return await img.byPreparingForDisplay() ?? img
        }
        running[url] = t
        let img = await t.value
        running[url] = nil
        if let img { memory.setObject(img, forKey: url as NSURL, cost: Int(img.size.width * img.size.height * 4)) }
        return img
    }

    /// The file behind `path`, downloaded into the caches folder for sharing or saving.
    func file(_ signed: Signed, _ item: Item) async throws -> URL {
        guard let url = mediaURL(signed.server.url, item.full) else { throw ApiError.notLichtbild }
        var r = URLRequest(url: url)
        if let t = signed.token(for: url) { r.setValue("Bearer \(t)", forHTTPHeaderField: "Authorization") }
        let (tmp, res): (URL, URLResponse)
        do { (tmp, res) = try await URLSession.shared.download(for: r) } catch { throw transportError(error) }
        let code = (res as? HTTPURLResponse)?.statusCode ?? 0
        guard code == 200 else { throw ApiError.http(code, "") }
        let ext = res.suggestedFilename.map { ($0 as NSString).pathExtension }.flatMap { $0.isEmpty ? nil : $0 }
            ?? (item.isVideo ? "mp4" : "jpg")
        let dir = FileManager.default.temporaryDirectory.appending(path: "shared", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let out = dir.appending(path: "lichtbild-\(item.id).\(ext)")
        try? FileManager.default.removeItem(at: out)
        try FileManager.default.moveItem(at: tmp, to: out)
        return out
    }
}

/// A picture of the open server, filled to its frame.
struct Thumb: View {
    @Environment(Gallery.self) private var g
    let path: String?
    var mode: ContentMode = .fill

    @State private var image: UIImage?

    var body: some View {
        let url = path.flatMap { mediaURL(g.signed.server.url, $0) }
        // The picture never sizes its frame: a filled image is cropped to it.
        Rectangle().fill(.quaternary)
            .overlay {
                if let img = image ?? url.flatMap({ Images.shared.cached($0) }) {
                    Image(uiImage: img).resizable().aspectRatio(contentMode: mode)
                }
            }
            .clipped()
        .task(id: url) {
            guard let url else { return }
            image = await Images.shared.load(url, token: g.signed.token(for: url))
        }
    }
}

/// "Thursday, 4 December 2025" style titles, in the phone's language.
enum Dates {
    static func parse(_ s: String?) -> Date? {
        guard let s, s.count >= 10 else { return nil }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = .current
        for p in ["yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd"] {
            f.dateFormat = p
            if let d = f.date(from: String(s.prefix(p.replacingOccurrences(of: "'", with: "").count))) { return d }
        }
        return nil
    }

    static func day(_ s: String?) -> String {
        parse(s)?.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated).year()) ?? "Date unknown"
    }

    static func month(_ s: String?) -> String {
        parse(s)?.formatted(.dateTime.month(.wide).year()) ?? "Date unknown"
    }

    static func year(_ s: String?) -> String { s.map { String($0.prefix(4)) } ?? "Date unknown" }

    static func taken(_ s: String?) -> String {
        parse(s)?.formatted(date: .long, time: .shortened) ?? "Date unknown"
    }

    /// "6–14 Jul 2024" for a run of days.
    static func range(_ from: String, _ to: String) -> String {
        guard let a = parse(from), let b = parse(to) else { return from }
        let cal = Calendar.current
        if cal.isDate(a, inSameDayAs: b) { return b.formatted(.dateTime.day().month(.abbreviated).year()) }
        if cal.component(.year, from: a) == cal.component(.year, from: b) {
            if cal.component(.month, from: a) == cal.component(.month, from: b) {
                return "\(a.formatted(.dateTime.day()))–\(b.formatted(.dateTime.day().month(.abbreviated).year()))"
            }
            return "\(a.formatted(.dateTime.day().month(.abbreviated))) – \(b.formatted(.dateTime.day().month(.abbreviated).year()))"
        }
        return "\(a.formatted(.dateTime.day().month(.abbreviated).year())) – \(b.formatted(.dateTime.day().month(.abbreviated).year()))"
    }

    static func duration(_ ms: Int64) -> String {
        let s = ms / 1000
        return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
    }
}
