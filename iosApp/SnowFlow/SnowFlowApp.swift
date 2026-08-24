import SwiftUI

@main
struct SnowFlowApp: App {
    @StateObject private var model = AppModel()

    var body: some Scene {
        WindowGroup {
            RootView(model: model)
                .preferredColorScheme(model.preferredColorScheme)
        }
    }
}

