import Shared
import SwiftUI

struct HomeView: View {
    @ObservedObject var model: AppModel
    @Binding var showFilePicker: Bool
    @State private var showURLSheet = false

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 28) {
                VStack(alignment: .leading, spacing: 3) {
                    Text("SnowFlow")
                        .font(.largeTitle.bold())
                    Text("Your media. Anywhere.")
                        .foregroundStyle(.secondary)
                }

                VStack(alignment: .leading, spacing: 12) {
                    SectionTitle("Quick actions")
                    HStack(spacing: 12) {
                        Button { showFilePicker = true } label: {
                            Label("Open file", systemImage: "folder")
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent)
                        Button { showURLSheet = true } label: {
                            Label("Open URL", systemImage: "link")
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.bordered)
                    }
                }

                VStack(alignment: .leading, spacing: 12) {
                    SectionTitle("Continue watching")
                    if model.continueWatching.isEmpty {
                        Text("Unfinished videos will appear here.")
                            .foregroundStyle(.secondary)
                    } else {
                        ScrollView(.horizontal, showsIndicators: false) {
                            LazyHStack(spacing: 14) {
                                ForEach(Array(model.continueWatching.enumerated()), id: \.element.id) { _, media in
                                    ContinueWatchingCard(media: media) { model.play(media) }
                                }
                            }
                        }
                    }
                }

                VStack(alignment: .leading, spacing: 12) {
                    SectionTitle("Recently played")
                    if model.recentlyPlayed.isEmpty {
                        EmptyMediaState().frame(maxWidth: .infinity)
                    } else {
                        ForEach(Array(model.recentlyPlayed.enumerated()), id: \.element.id) { _, media in
                            RecentMediaRow(media: media) { model.play(media) }
                        }
                    }
                }
            }
            .padding(20)
        }
        .toolbar(.hidden, for: .navigationBar)
        .sheet(isPresented: $showURLSheet) {
            OpenURLSheet(model: model, isPresented: $showURLSheet)
                .presentationDetents([.medium])
        }
    }
}

private struct SectionTitle: View {
    let title: String
    init(_ title: String) { self.title = title }
    var body: some View { Text(title).font(.title2.bold()) }
}

private struct OpenURLSheet: View {
    @ObservedObject var model: AppModel
    @Binding var isPresented: Bool
    @State private var value = ""
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("Media URL") {
                    TextField("https://example.com/video.mp4", text: $value)
                        .textInputAutocapitalization(.never)
                        .keyboardType(.URL)
                        .autocorrectionDisabled()
                    if let error { Text(error).foregroundStyle(.red).font(.caption) }
                }
            }
            .navigationTitle("Open network URL")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { isPresented = false }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Open") {
                        if model.openNetworkURL(value) {
                            isPresented = false
                        } else {
                            error = "Enter a valid network media URL."
                        }
                    }
                }
            }
        }
    }
}
