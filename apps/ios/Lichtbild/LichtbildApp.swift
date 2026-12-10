import LichtbildKit
import SwiftUI

@main
struct LichtbildApp: App {
    @State private var model = AppModel()

    init() {
        // Thumbnails carry a content hash, so they can be kept a long time.
        URLCache.shared = URLCache(memoryCapacity: 64 << 20, diskCapacity: 512 << 20)
    }

    var body: some Scene {
        WindowGroup {
            Group {
                if let signed = model.signed {
                    MainView(signed: signed)
                        .id(signed.server.url)
                } else {
                    ServersView()
                }
            }
            .environment(model)
        }
    }
}
