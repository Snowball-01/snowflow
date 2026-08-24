import PhotosUI
import Shared
import SwiftUI
import UIKit

struct LibraryView: View {
    @ObservedObject var model: AppModel
    @ObservedObject private var library: IOSMediaLibrary

    @State private var selectedCollectionID: String?
    @State private var selectionMode = false
    @State private var selectedVideoIDs = Set<String>()
    @State private var actionVideo: IOSLibraryVideo?
    @State private var detailsVideo: IOSLibraryVideo?
    @State private var renameVideo: IOSLibraryVideo?
    @State private var renameValue = ""
    @State private var showRenameAlert = false
    @State private var renamePlaylist: IOSMediaPlaylist?
    @State private var renamePlaylistValue = ""
    @State private var showRenamePlaylistAlert = false
    @State private var showCreatePlaylistAlert = false
    @State private var newPlaylistName = ""
    @State private var playlistPicker: PlaylistPickerRequest?
    @State private var deleteRequest: DeleteRequest?
    @State private var sharePayload: SharePayload?
    @State private var searchQuery = ""

    init(model: AppModel) {
        self.model = model
        self.library = model.mediaLibrary
    }

    var body: some View {
        Group {
            if showingVideos {
                videosContent
            } else {
                libraryOverview
            }
        }
        .navigationTitle(navigationTitle)
        .navigationBarTitleDisplayMode(.large)
        .searchable(text: $searchQuery, prompt: "Search videos")
        .toolbar { toolbarContent }
        .safeAreaInset(edge: .bottom) {
            if selectionMode { selectionBar }
        }
        .task {
            await library.requestAccessAndRefresh()
        }
        .onChange(of: selectedCollectionID) { _, _ in closeSelection() }
        .onChange(of: allVideos.map(\.id)) { _, availableIDs in
            selectedVideoIDs.formIntersection(Set(availableIDs))
        }
        .sheet(item: $actionVideo) { video in
            LibraryActionsSheet(
                video: video,
                onPlay: { model.playLibraryVideo(video) },
                onPlaylist: { presentPlaylistPicker(videoIDs: [video.id]) },
                onShare: { prepareShare([video]) },
                onRename: { presentRename(video) },
                onCopy: { Task { await model.duplicateLibraryVideos([video]) } },
                onDetails: { presentDetails(video) },
                onDelete: { presentDelete([video]) }
            )
            .presentationDetents([.medium])
            .presentationDragIndicator(.visible)
        }
        .sheet(item: $detailsVideo) { VideoDetailsSheet(video: $0) }
        .sheet(item: $playlistPicker) { request in
            PlaylistPickerSheet(
                playlists: library.playlists,
                onSelect: { playlistID in
                    library.add(
                        request.videoIDs,
                        to: playlistID,
                        removingFrom: request.moveFromPlaylistID
                    )
                    playlistPicker = nil
                    closeSelection()
                },
                onCreate: {
                    playlistPicker = nil
                    Task {
                        try? await Task.sleep(for: .milliseconds(220))
                        showCreatePlaylistAlert = true
                    }
                }
            )
            .presentationDetents([.medium, .large])
        }
        .sheet(item: $sharePayload) { payload in
            ActivityShareSheet(items: payload.urls)
        }
        .alert("Create playlist", isPresented: $showCreatePlaylistAlert) {
            TextField("Playlist name", text: $newPlaylistName)
            Button("Create") {
                let initial = selectedVideos.map(\.id)
                library.createPlaylist(named: newPlaylistName, videoIDs: initial)
                newPlaylistName = ""
                closeSelection()
            }
            Button("Cancel", role: .cancel) { newPlaylistName = "" }
        } message: {
            Text("Give this playlist a memorable name.")
        }
        .alert("Rename video", isPresented: $showRenameAlert) {
            TextField("Video name", text: $renameValue)
            Button("Rename") {
                if let renameVideo { model.renameLibraryVideo(renameVideo, title: renameValue) }
                renameVideo = nil
                renameValue = ""
            }
            Button("Cancel", role: .cancel) {
                renameVideo = nil
                renameValue = ""
            }
        } 
        .alert("Rename playlist", isPresented: $showRenamePlaylistAlert) {
            TextField("Playlist name", text: $renamePlaylistValue)
            Button("Rename") {
                if let renamePlaylist {
                    library.renamePlaylist(renamePlaylist.id, name: renamePlaylistValue)
                }
                renamePlaylist = nil
                renamePlaylistValue = ""
            }
            Button("Cancel", role: .cancel) {
                renamePlaylist = nil
                renamePlaylistValue = ""
            }
        } message: {
            Text("Choose a clear name for this playlist.")
        }
        .alert(item: $deleteRequest) { request in
            Alert(
                title: Text(request.videos.count == 1 ? "Delete video?" : "Delete \(request.videos.count) videos?"),
                message: Text("Photos may show a second system confirmation. This action cannot be undone."),
                primaryButton: .destructive(Text("Delete")) {
                    Task {
                        await model.deleteLibraryVideos(request.videos)
                        closeSelection()
                    }
                },
                secondaryButton: .cancel()
            )
        }
    }

    private var libraryOverview: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 24) {
                if library.access == .denied {
                    PermissionCard(onOpenSettings: openSettings)
                } else if library.access == .limited {
                    LimitedAccessCard {
                        PHPhotoLibrary.shared().presentLimitedLibraryPicker(from: topViewController())
                    }
                }

                SectionHeader(title: "Playlists") {
                    showCreatePlaylistAlert = true
                }
                if library.playlists.isEmpty {
                    Button {
                        showCreatePlaylistAlert = true
                    } label: {
                        Label("Create your first playlist", systemImage: "text.badge.plus")
                            .font(.headline)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(18)
                            .background(Color.accentColor.opacity(0.1), in: RoundedRectangle(cornerRadius: 20))
                    }
                    .buttonStyle(.plain)
                } else {
                    ForEach(library.playlists) { playlist in
                        CollectionRow(
                            title: playlist.name,
                            subtitle: videoCount(playlist.videoIDs.count),
                            systemImage: "text.line.first.and.arrowtriangle.forward",
                            badge: playlist.videoIDs.count,
                            onTap: { selectedCollectionID = "playlist:\(playlist.id)" },
                            onRename: { presentRenamePlaylist(playlist) },
                            onDelete: { library.deletePlaylist(playlist.id) }
                        )
                    }
                }

                Text("Folders").font(.title2.bold())
                CollectionRow(
                    title: "All videos",
                    subtitle: videoCount(allVideos.count),
                    systemImage: "folder",
                    badge: allVideos.count,
                    onTap: { selectedCollectionID = IOSMediaLibrary.allVideosFolderID }
                )
                if !photoVideos.isEmpty {
                    CollectionRow(
                        title: "Photos",
                        subtitle: videoCount(photoVideos.count),
                        systemImage: "photo.on.rectangle",
                        badge: photoVideos.count,
                        onTap: { selectedCollectionID = IOSMediaLibrary.photosFolderID }
                    )
                }
                if !importedVideos.isEmpty {
                    CollectionRow(
                        title: "SnowFlow Imports",
                        subtitle: videoCount(importedVideos.count),
                        systemImage: "folder.fill",
                        badge: importedVideos.count,
                        onTap: { selectedCollectionID = IOSMediaLibrary.importsFolderID }
                    )
                }
                if !streamVideos.isEmpty {
                    CollectionRow(
                        title: "Streams",
                        subtitle: videoCount(streamVideos.count),
                        systemImage: "network",
                        badge: streamVideos.count,
                        onTap: { selectedCollectionID = IOSMediaLibrary.streamsFolderID }
                    )
                }
                ForEach(library.photoFolders) { folder in
                    CollectionRow(
                        title: folder.title,
                        subtitle: videoCount(folder.videoIDs.count),
                        systemImage: folder.systemImage,
                        badge: folder.videoIDs.count,
                        onTap: { selectedCollectionID = folder.id }
                    )
                }

                if library.isLoading {
                    HStack { Spacer(); ProgressView(); Spacer() }.padding(.vertical, 20)
                } else if allVideos.isEmpty && library.access != .denied {
                    ContentUnavailableView(
                        "No videos yet",
                        systemImage: "film.stack",
                        description: Text("Videos from Photos and files imported into SnowFlow appear automatically.")
                    )
                    .frame(maxWidth: .infinity)
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 10)
            .padding(.bottom, 130)
        }
    }

    private var videosContent: some View {
        ScrollView {
            if visibleVideos.isEmpty {
                ContentUnavailableView.search(text: searchQuery)
                    .padding(.top, 100)
            } else if library.layout == .grid {
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 16) {
                    ForEach(visibleVideos) { video in
                        LibraryVideoGridCard(
                            video: video,
                            progress: progress(for: video),
                            selected: selectedVideoIDs.contains(video.id),
                            selectionMode: selectionMode,
                            onTap: { tapped(video) },
                            onLongPress: { beginSelection(with: video) },
                            onMore: { actionVideo = video }
                        )
                    }
                }
                .padding(18)
                .padding(.bottom, selectionMode ? 90 : 20)
            } else {
                LazyVStack(spacing: 4) {
                    ForEach(visibleVideos) { video in
                        LibraryVideoRow(
                            video: video,
                            progress: progress(for: video),
                            selected: selectedVideoIDs.contains(video.id),
                            selectionMode: selectionMode,
                            onTap: { tapped(video) },
                            onLongPress: { beginSelection(with: video) },
                            onMore: { actionVideo = video }
                        )
                    }
                }
                .padding(.horizontal, 18)
                .padding(.bottom, selectionMode ? 90 : 20)
            }
        }
    }

    @ToolbarContentBuilder
    private var toolbarContent: some ToolbarContent {
        if showingVideos {
            ToolbarItem(placement: .topBarLeading) {
                Button {
                    selectedCollectionID = nil
                    searchQuery = ""
                } label: { Image(systemName: "chevron.left") }
            }
            ToolbarItemGroup(placement: .topBarTrailing) {
                if selectionMode {
                    Button(selectedVideoIDs.count == visibleVideos.count ? "Clear" : "All") {
                        selectedVideoIDs = selectedVideoIDs.count == visibleVideos.count
                            ? []
                            : Set(visibleVideos.map(\.id))
                    }
                } else {
                    Button { selectionMode = true } label: { Image(systemName: "checklist") }
                    Menu {
                        Picker("Sort", selection: $library.sort) {
                            ForEach(IOSLibrarySort.allCases) { Text($0.title).tag($0) }
                        }
                    } label: { Image(systemName: "line.3.horizontal.decrease") }
                    Button {
                        library.layout = library.layout == .list ? .grid : .list
                    } label: {
                        Image(systemName: library.layout == .list ? "square.grid.2x2" : "list.bullet")
                    }
                }
            }
        }
    }

    private var selectionBar: some View {
        HStack(spacing: 4) {
            SelectionAction(icon: "xmark", title: "Done") { closeSelection() }
            SelectionAction(icon: "text.badge.plus", title: "Playlist") {
                presentPlaylistPicker(videoIDs: selectedVideos.map(\.id))
            }
            SelectionAction(icon: "square.and.arrow.up", title: "Share") { prepareShare(selectedVideos) }
            SelectionAction(icon: "doc.on.doc", title: "Copy") {
                Task { await model.duplicateLibraryVideos(selectedVideos) }
            }
            SelectionAction(icon: "arrow.up.arrow.down.square", title: "Move") {
                presentPlaylistPicker(
                    videoIDs: selectedVideos.map(\.id),
                    moveFrom: selectedPlaylist?.id
                )
            }
            SelectionAction(icon: "trash", title: "Delete", destructive: true) {
                deleteRequest = DeleteRequest(videos: selectedVideos)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(.ultraThinMaterial)
    }

    private var navigationTitle: String {
        if let selectedPlaylist { return selectedPlaylist.name }
        if selectedCollectionID == IOSMediaLibrary.allVideosFolderID { return "All Videos" }
        if selectedCollectionID == IOSMediaLibrary.photosFolderID { return "Photos" }
        if selectedCollectionID == IOSMediaLibrary.importsFolderID { return "Imports" }
        if selectedCollectionID == IOSMediaLibrary.streamsFolderID { return "Streams" }
        if let folder = library.photoFolders.first(where: { $0.id == selectedCollectionID }) { return folder.title }
        return "Library"
    }

    private var showingVideos: Bool { selectedCollectionID != nil || !searchQuery.isEmpty }

    private var photoVideos: [IOSLibraryVideo] {
        let history = Dictionary(uniqueKeysWithValues: model.recentlyPlayed.map { ($0.id, $0) })
        return library.photoVideos.map { video in
            IOSLibraryVideo(
                id: video.id,
                title: library.customTitles[video.id] ?? video.title,
                durationMs: video.durationMs,
                createdAtEpochMs: video.createdAtEpochMs,
                fileSizeBytes: video.fileSizeBytes,
                resolution: video.resolution,
                assetIdentifier: video.assetIdentifier,
                playableMedia: history[video.id],
                collectionIDs: video.collectionIDs
            )
        }
    }

    private var importedVideos: [IOSLibraryVideo] {
        model.recentlyPlayed
            .filter { $0.sourceType == SourceType.local && !$0.id.hasPrefix("photo:") }
            .map { IOSLibraryVideo.imported($0, title: library.customTitles[$0.id]) }
    }

    private var streamVideos: [IOSLibraryVideo] {
        model.recentlyPlayed
            .filter { $0.sourceType == SourceType.network }
            .map { media in
                let base = IOSLibraryVideo.imported(media, title: library.customTitles[media.id])
                return IOSLibraryVideo(
                    id: base.id,
                    title: base.title,
                    durationMs: base.durationMs,
                    createdAtEpochMs: base.createdAtEpochMs,
                    fileSizeBytes: base.fileSizeBytes,
                    resolution: base.resolution,
                    assetIdentifier: nil,
                    playableMedia: media,
                    collectionIDs: [IOSMediaLibrary.streamsFolderID]
                )
            }
    }

    private var allVideos: [IOSLibraryVideo] {
        var seen = Set<String>()
        return (photoVideos + importedVideos + streamVideos).filter { seen.insert($0.id).inserted }
    }

    private var selectedPlaylist: IOSMediaPlaylist? {
        guard let selectedCollectionID, selectedCollectionID.hasPrefix("playlist:") else { return nil }
        let id = String(selectedCollectionID.dropFirst("playlist:".count))
        return library.playlists.first { $0.id == id }
    }

    private var baseVideos: [IOSLibraryVideo] {
        guard let id = selectedCollectionID else { return allVideos }
        if id == IOSMediaLibrary.allVideosFolderID { return allVideos }
        if id == IOSMediaLibrary.photosFolderID { return photoVideos }
        if id == IOSMediaLibrary.importsFolderID { return importedVideos }
        if id == IOSMediaLibrary.streamsFolderID { return streamVideos }
        if let selectedPlaylist {
            let ids = Set(selectedPlaylist.videoIDs)
            return allVideos.filter { ids.contains($0.id) }
        }
        return allVideos.filter { $0.collectionIDs.contains(id) }
    }

    private var visibleVideos: [IOSLibraryVideo] {
        let query = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        let filtered = baseVideos.filter { query.isEmpty || $0.title.localizedCaseInsensitiveContains(query) }
        switch library.sort {
        case .newest: return filtered.sorted { $0.createdAtEpochMs > $1.createdAtEpochMs }
        case .oldest: return filtered.sorted { $0.createdAtEpochMs < $1.createdAtEpochMs }
        case .title: return filtered.sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
        case .duration: return filtered.sorted { $0.durationMs > $1.durationMs }
        }
    }

    private var selectedVideos: [IOSLibraryVideo] {
        visibleVideos.filter { selectedVideoIDs.contains($0.id) }
    }

    private func progress(for video: IOSLibraryVideo) -> PlayableMedia? {
        video.playableMedia ?? model.recentlyPlayed.first { $0.id == video.id }
    }

    private func tapped(_ video: IOSLibraryVideo) {
        if selectionMode {
            if selectedVideoIDs.contains(video.id) { selectedVideoIDs.remove(video.id) }
            else { selectedVideoIDs.insert(video.id) }
        } else {
            model.playLibraryVideo(video)
        }
    }

    private func closeSelection() {
        selectionMode = false
        selectedVideoIDs.removeAll()
    }

    private func beginSelection(with video: IOSLibraryVideo) {
        selectionMode = true
        selectedVideoIDs.insert(video.id)
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
    }

    private func presentRename(_ video: IOSLibraryVideo) {
        actionVideo = nil
        renameVideo = video
        renameValue = video.title
        Task {
            try? await Task.sleep(for: .milliseconds(220))
            showRenameAlert = true
        }
    }

    private func presentRenamePlaylist(_ playlist: IOSMediaPlaylist) {
        renamePlaylist = playlist
        renamePlaylistValue = playlist.name
        showRenamePlaylistAlert = true
    }

    private func presentDetails(_ video: IOSLibraryVideo) {
        actionVideo = nil
        Task {
            try? await Task.sleep(for: .milliseconds(220))
            detailsVideo = video
        }
    }

    private func presentDelete(_ videos: [IOSLibraryVideo]) {
        actionVideo = nil
        Task {
            try? await Task.sleep(for: .milliseconds(220))
            deleteRequest = DeleteRequest(videos: videos)
        }
    }

    private func presentPlaylistPicker(videoIDs: [String], moveFrom: String? = nil) {
        guard !videoIDs.isEmpty else { return }
        actionVideo = nil
        Task {
            try? await Task.sleep(for: .milliseconds(180))
            playlistPicker = PlaylistPickerRequest(videoIDs: videoIDs, moveFromPlaylistID: moveFrom)
        }
    }

    private func prepareShare(_ videos: [IOSLibraryVideo]) {
        guard !videos.isEmpty else { return }
        actionVideo = nil
        Task {
            let urls = await model.shareURLs(for: videos)
            if urls.isEmpty { model.userMessage = "These videos aren't currently available for sharing." }
            else { sharePayload = SharePayload(urls: urls) }
        }
    }

    private func openSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }

    private func videoCount(_ count: Int) -> String { "\(count) \(count == 1 ? "video" : "videos")" }
}

private struct LibraryVideoRow: View {
    let video: IOSLibraryVideo
    let progress: PlayableMedia?
    let selected: Bool
    let selectionMode: Bool
    let onTap: () -> Void
    let onLongPress: () -> Void
    let onMore: () -> Void

    var body: some View {
        HStack(spacing: 13) {
            LibraryArtwork(video: video)
                .frame(width: 132, height: 76)
                .clipShape(RoundedRectangle(cornerRadius: 13))
                .overlay(alignment: .topTrailing) {
                    if selected {
                        Image(systemName: "checkmark.circle.fill")
                            .foregroundStyle(.white, Color.accentColor)
                            .font(.title2)
                            .padding(5)
                    }
                }
            VStack(alignment: .leading, spacing: 5) {
                Text(video.title).font(.headline).lineLimit(2)
                Text(metadata(video)).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                if let progress, progress.completionPercentage > 0 {
                    ProgressView(value: min(max(progress.completionPercentage, 0), 1)).tint(.accentColor)
                    Text(progress.completionPercentage >= 0.95 ? "Watched" : "\(Int(progress.completionPercentage * 100))% watched")
                        .font(.caption2.bold()).foregroundStyle(.tint)
                }
            }
            Spacer(minLength: 4)
            if !selectionMode {
                Button(action: onMore) { Image(systemName: "ellipsis").frame(width: 36, height: 44) }
                    .buttonStyle(.plain)
            }
        }
        .padding(.vertical, 8)
        .contentShape(Rectangle())
        .background(selected ? Color.accentColor.opacity(0.1) : .clear, in: RoundedRectangle(cornerRadius: 16))
        .onTapGesture(perform: onTap)
        .onLongPressGesture(perform: onLongPress)
    }
}

private struct LibraryVideoGridCard: View {
    let video: IOSLibraryVideo
    let progress: PlayableMedia?
    let selected: Bool
    let selectionMode: Bool
    let onTap: () -> Void
    let onLongPress: () -> Void
    let onMore: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            LibraryArtwork(video: video)
                .aspectRatio(16 / 9, contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: 14))
                .overlay(alignment: .topTrailing) {
                    if selected {
                        Image(systemName: "checkmark.circle.fill")
                            .foregroundStyle(.white, Color.accentColor).font(.title2).padding(6)
                    }
                }
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(video.title).font(.subheadline.bold()).lineLimit(2)
                    Text(formattedDuration(milliseconds: video.durationMs)).font(.caption).foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
                if !selectionMode {
                    Button(action: onMore) { Image(systemName: "ellipsis") }.buttonStyle(.plain)
                }
            }
            if let progress, progress.completionPercentage > 0 {
                ProgressView(value: min(max(progress.completionPercentage, 0), 1)).tint(.accentColor)
            }
        }
        .padding(10)
        .background(selected ? Color.accentColor.opacity(0.12) : Color.secondary.opacity(0.07), in: RoundedRectangle(cornerRadius: 18))
        .contentShape(RoundedRectangle(cornerRadius: 18))
        .onTapGesture(perform: onTap)
        .onLongPressGesture(perform: onLongPress)
    }
}

private struct LibraryArtwork: View {
    let video: IOSLibraryVideo
    var body: some View {
        if let assetIdentifier = video.assetIdentifier {
            PhotoLibraryThumbnail(assetIdentifier: assetIdentifier)
        } else if let media = video.playableMedia {
            MediaArtwork(media: media)
        } else {
            ZStack { Color.secondary.opacity(0.12); Image(systemName: "film").foregroundStyle(.tint) }
        }
    }
}

private struct SectionHeader: View {
    let title: String
    let onAdd: () -> Void
    var body: some View {
        HStack {
            Text(title).font(.title2.bold())
            Spacer()
            Button(action: onAdd) { Label("New", systemImage: "plus").padding(.horizontal, 12).padding(.vertical, 8) }
                .buttonStyle(.bordered)
                .clipShape(Capsule())
        }
    }
}

private struct CollectionRow: View {
    let title: String
    let subtitle: String
    let systemImage: String
    let badge: Int
    let onTap: () -> Void
    var onRename: (() -> Void)?
    var onDelete: (() -> Void)?

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 15) {
                Image(systemName: systemImage)
                    .font(.system(size: 27, weight: .semibold))
                    .foregroundStyle(.tint)
                    .frame(width: 62, height: 62)
                    .background(Color.accentColor.opacity(0.1), in: RoundedRectangle(cornerRadius: 18))
                    .overlay(alignment: .topTrailing) {
                        if badge > 0 {
                            Text("\(badge)").font(.caption2.bold()).foregroundStyle(.white)
                                .padding(6).background(Color.accentColor, in: Circle()).offset(x: 5, y: -5)
                        }
                    }
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(.headline)
                    Text(subtitle).font(.subheadline).foregroundStyle(.secondary)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.caption.bold()).foregroundStyle(.tertiary)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .contextMenu {
            if let onRename { Button("Rename", systemImage: "pencil", action: onRename) }
            if let onDelete { Button("Delete", systemImage: "trash", role: .destructive, action: onDelete) }
        }
    }
}

private struct LibraryActionsSheet: View {
    let video: IOSLibraryVideo
    let onPlay: () -> Void
    let onPlaylist: () -> Void
    let onShare: () -> Void
    let onRename: () -> Void
    let onCopy: () -> Void
    let onDetails: () -> Void
    let onDelete: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                    ActionCard(icon: "play.fill", title: "Play", action: { dismiss(); onPlay() })
                    ActionCard(icon: "text.badge.plus", title: "Add to playlist", action: { dismiss(); onPlaylist() })
                    ActionCard(icon: "square.and.arrow.up", title: "Share", action: { dismiss(); onShare() })
                    ActionCard(icon: "pencil", title: "Rename", action: { dismiss(); onRename() })
                    ActionCard(icon: "doc.on.doc", title: "Copy to SnowFlow", action: { dismiss(); onCopy() })
                    ActionCard(icon: "info.circle", title: "Details", action: { dismiss(); onDetails() })
                    ActionCard(icon: "trash", title: "Delete", destructive: true, action: { dismiss(); onDelete() })
                }
                .padding(18)
            }
            .navigationTitle(video.title)
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

private struct ActionCard: View {
    let icon: String
    let title: String
    var destructive = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 15) {
                Image(systemName: icon).font(.title2)
                Text(title).font(.headline).frame(maxWidth: .infinity, alignment: .leading)
            }
            .foregroundStyle(destructive ? Color.red : Color.primary)
            .padding(16)
            .frame(maxWidth: .infinity, minHeight: 96)
            .background(Color.secondary.opacity(0.09), in: RoundedRectangle(cornerRadius: 19))
        }
        .buttonStyle(.plain)
    }
}

private struct PlaylistPickerSheet: View {
    let playlists: [IOSMediaPlaylist]
    let onSelect: (String) -> Void
    let onCreate: () -> Void
    var body: some View {
        NavigationStack {
            List {
                Button(action: onCreate) { Label("Create new playlist", systemImage: "plus.circle.fill") }
                ForEach(playlists) { playlist in
                    Button { onSelect(playlist.id) } label: {
                        Label {
                            VStack(alignment: .leading) {
                                Text(playlist.name).font(.headline)
                                Text("\(playlist.videoIDs.count) videos").font(.caption).foregroundStyle(.secondary)
                            }
                        } icon: { Image(systemName: "text.line.first.and.arrowtriangle.forward") }
                    }
                }
            }
            .navigationTitle("Choose playlist")
        }
    }
}

private struct VideoDetailsSheet: View {
    let video: IOSLibraryVideo
    var body: some View {
        NavigationStack {
            List {
                LabeledContent("Name", value: video.title)
                LabeledContent("Duration", value: formattedDuration(milliseconds: video.durationMs))
                if let resolution = video.resolution { LabeledContent("Resolution", value: resolution) }
                if let size = video.fileSizeBytes { LabeledContent("Size", value: ByteCountFormatter.string(fromByteCount: size, countStyle: .file)) }
                LabeledContent("Source", value: video.isPhotoAsset ? "Photos" : "SnowFlow")
            }
            .navigationTitle("Video details")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

private struct SelectionAction: View {
    let icon: String
    let title: String
    var destructive = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 3) {
                Image(systemName: icon).font(.body.bold())
                Text(title).font(.caption2)
            }
            .foregroundStyle(destructive ? Color.red : Color.primary)
            .frame(maxWidth: .infinity, minHeight: 48)
        }
        .buttonStyle(.plain)
    }
}

private struct PermissionCard: View {
    let onOpenSettings: () -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("Photos access is off", systemImage: "photo.badge.exclamationmark").font(.headline)
            Text("Allow Photos access to discover videos automatically. Imported files remain available without it.")
                .font(.subheadline).foregroundStyle(.secondary)
            Button("Open Settings", action: onOpenSettings).buttonStyle(.borderedProminent)
        }
        .padding(18)
        .background(Color.orange.opacity(0.1), in: RoundedRectangle(cornerRadius: 20))
    }
}

private struct LimitedAccessCard: View {
    let onManage: () -> Void
    var body: some View {
        HStack {
            VStack(alignment: .leading, spacing: 4) {
                Text("Limited Photos access").font(.headline)
                Text("Only selected videos are visible.").font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            Button("Manage", action: onManage).buttonStyle(.bordered)
        }
        .padding(16)
        .background(Color.accentColor.opacity(0.09), in: RoundedRectangle(cornerRadius: 18))
    }
}

private struct ActivityShareSheet: UIViewControllerRepresentable {
    let items: [URL]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}

private struct PlaylistPickerRequest: Identifiable {
    let id = UUID()
    let videoIDs: [String]
    let moveFromPlaylistID: String?
}

private struct SharePayload: Identifiable {
    let id = UUID()
    let urls: [URL]
}

private struct DeleteRequest: Identifiable {
    let id = UUID()
    let videos: [IOSLibraryVideo]
}

private func metadata(_ video: IOSLibraryVideo) -> String {
    var values = [formattedDuration(milliseconds: video.durationMs)]
    if let resolution = video.resolution { values.append(resolution) }
    if let size = video.fileSizeBytes { values.append(ByteCountFormatter.string(fromByteCount: size, countStyle: .file)) }
    return values.joined(separator: " · ")
}

@MainActor
private func topViewController() -> UIViewController {
    let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
    var controller = scene?.windows.first(where: \.isKeyWindow)?.rootViewController ?? UIViewController()
    while let presented = controller.presentedViewController { controller = presented }
    return controller
}
