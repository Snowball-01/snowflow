import SwiftUI

struct RootView: View {
    @ObservedObject var model: AppModel
    @State private var showFilePicker = false

    var body: some View {
        TabView {
            NavigationStack {
                HomeView(model: model, showFilePicker: $showFilePicker)
            }
            .tabItem { Label("Home", systemImage: "house") }

            NavigationStack {
                LibraryView(model: model)
            }
            .tabItem { Label("Library", systemImage: "rectangle.stack") }

            NavigationStack {
                SettingsView(model: model)
            }
            .tabItem { Label("Settings", systemImage: "gearshape") }
        }
        .sheet(isPresented: $showFilePicker) {
            DocumentPicker { url in
                showFilePicker = false
                model.openLocalFile(url)
            }
        }
        .fullScreenCover(item: $model.selection) { selection in
            PlayerScreen(media: selection.media, appModel: model)
        }
        .alert("SnowFlow", isPresented: Binding(
            get: { model.userMessage != nil },
            set: { if !$0 { model.userMessage = nil } }
        )) {
            Button("OK", role: .cancel) { model.userMessage = nil }
        } message: {
            Text(model.userMessage ?? "Something went wrong.")
        }
        .task {
            await model.mediaLibrary.requestAccessAndRefresh()
        }
    }
}
