import Foundation
import Photos
import Shared
import SwiftUI

enum IOSMediaLibraryAccess: Equatable {
    case unknown
    case denied
    case limited
    case full
}

enum IOSLibraryLayout: String, CaseIterable, Codable {
    case list
    case grid
}

enum IOSLibrarySort: String, CaseIterable, Codable, Identifiable {
    case newest
    case oldest
    case title
    case duration

    var id: String { rawValue }
    var title: String { rawValue.capitalized }
}

struct IOSLibraryVideo: Identifiable {
    let id: String
    let title: String
    let durationMs: Int64
    let createdAtEpochMs: Int64
    let fileSizeBytes: Int64?
    let resolution: String?
    let assetIdentifier: String?
    let playableMedia: PlayableMedia?
    let collectionIDs: Set<String>

    var isPhotoAsset: Bool { assetIdentifier != nil }

    static func imported(_ media: PlayableMedia, title: String? = nil) -> IOSLibraryVideo {
        IOSLibraryVideo(
            id: media.id,
            title: title ?? media.title,
            durationMs: media.durationMs,
            createdAtEpochMs: media.createdAtEpochMs,
            fileSizeBytes: media.details.fileSizeBytes?.int64Value,
            resolution: media.details.resolution,
            assetIdentifier: nil,
            playableMedia: media,
            collectionIDs: ["library:imports"]
        )
    }
}

struct IOSLibraryFolder: Identifiable {
    let id: String
    let title: String
    let systemImage: String
    let videoIDs: Set<String>
}

struct IOSMediaPlaylist: Identifiable, Codable, Equatable {
    let id: String
    var name: String
    var videoIDs: [String]
}

@MainActor
final class IOSMediaLibrary: NSObject, ObservableObject, PHPhotoLibraryChangeObserver {
    static let allVideosFolderID = "library:all"
    static let photosFolderID = "library:photos"
    static let importsFolderID = "library:imports"
    static let streamsFolderID = "library:streams"

    @Published private(set) var access: IOSMediaLibraryAccess = .unknown
    @Published private(set) var photoVideos: [IOSLibraryVideo] = []
    @Published private(set) var photoFolders: [IOSLibraryFolder] = []
    @Published private(set) var playlists: [IOSMediaPlaylist] = []
    @Published private(set) var customTitles: [String: String] = [:]
    @Published private(set) var isLoading = false
    @Published var layout: IOSLibraryLayout {
        didSet { defaults.set(layout.rawValue, forKey: Keys.layout) }
    }
    @Published var sort: IOSLibrarySort {
        didSet { defaults.set(sort.rawValue, forKey: Keys.sort) }
    }

    private let defaults: UserDefaults

    override init() {
        let defaults = UserDefaults.standard
        self.defaults = defaults
        self.layout = IOSLibraryLayout(rawValue: defaults.string(forKey: Keys.layout) ?? "") ?? .list
        self.sort = IOSLibrarySort(rawValue: defaults.string(forKey: Keys.sort) ?? "") ?? .newest
        super.init()
        self.playlists = Self.decode([IOSMediaPlaylist].self, from: defaults.data(forKey: Keys.playlists)) ?? []
        self.customTitles = Self.decode([String: String].self, from: defaults.data(forKey: Keys.customTitles)) ?? [:]
        access = Self.access(for: PHPhotoLibrary.authorizationStatus(for: .readWrite))
        PHPhotoLibrary.shared().register(self)
    }

    deinit {
        PHPhotoLibrary.shared().unregisterChangeObserver(self)
    }

    func requestAccessAndRefresh() async {
        let current = PHPhotoLibrary.authorizationStatus(for: .readWrite)
        let status: PHAuthorizationStatus
        if current == .notDetermined {
            status = await withCheckedContinuation { continuation in
                PHPhotoLibrary.requestAuthorization(for: .readWrite) { continuation.resume(returning: $0) }
            }
        } else {
            status = current
        }
        access = Self.access(for: status)
        refresh()
    }

    func refresh() {
        guard access == .full || access == .limited else {
            photoVideos = []
            photoFolders = []
            isLoading = false
            return
        }
        isLoading = true

        let videoOptions = PHFetchOptions()
        videoOptions.predicate = NSPredicate(format: "mediaType == %d", PHAssetMediaType.video.rawValue)
        videoOptions.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: false)]
        let assets = PHAsset.fetchAssets(with: videoOptions)
        var videosByID: [String: IOSLibraryVideo] = [:]

        assets.enumerateObjects { asset, _, _ in
            let resource = PHAssetResource.assetResources(for: asset).first {
                $0.type == .video || $0.type == .fullSizeVideo || $0.type == .pairedVideo
            }
            let originalName = resource?.originalFilename ?? "Video"
            let baseTitle = (originalName as NSString).deletingPathExtension
            let id = Self.photoID(asset.localIdentifier)
            let created = Int64((asset.creationDate ?? .distantPast).timeIntervalSince1970 * 1_000)
            videosByID[id] = IOSLibraryVideo(
                id: id,
                title: self.customTitles[id] ?? baseTitle,
                durationMs: Int64(max(asset.duration, 0) * 1_000),
                createdAtEpochMs: created,
                fileSizeBytes: nil,
                resolution: asset.pixelWidth > 0 ? "\(asset.pixelWidth)×\(asset.pixelHeight)" : nil,
                assetIdentifier: asset.localIdentifier,
                playableMedia: nil,
                collectionIDs: [Self.photosFolderID]
            )
        }

        var folders: [IOSLibraryFolder] = []
        var membership: [String: Set<String>] = [:]
        let albumTypes: [(PHAssetCollectionType, PHAssetCollectionSubtype)] = [
            (.album, .any),
            (.smartAlbum, .smartAlbumVideos),
            (.smartAlbum, .smartAlbumUserLibrary)
        ]
        for (type, subtype) in albumTypes {
            let collections = PHAssetCollection.fetchAssetCollections(with: type, subtype: subtype, options: nil)
            collections.enumerateObjects { collection, _, _ in
                let result = PHAsset.fetchAssets(in: collection, options: videoOptions)
                guard result.count > 0 else { return }
                var videoIDs = Set<String>()
                result.enumerateObjects { asset, _, _ in
                    let id = Self.photoID(asset.localIdentifier)
                    guard videosByID[id] != nil else { return }
                    videoIDs.insert(id)
                    membership[id, default: []].insert(collection.localIdentifier)
                }
                folders.append(
                    IOSLibraryFolder(
                        id: collection.localIdentifier,
                        title: collection.localizedTitle ?? "Album",
                        systemImage: "photo.on.rectangle.angled",
                        videoIDs: videoIDs
                    )
                )
            }
        }

        photoVideos = videosByID.values.map { video in
            IOSLibraryVideo(
                id: video.id,
                title: video.title,
                durationMs: video.durationMs,
                createdAtEpochMs: video.createdAtEpochMs,
                fileSizeBytes: video.fileSizeBytes,
                resolution: video.resolution,
                assetIdentifier: video.assetIdentifier,
                playableMedia: nil,
                collectionIDs: video.collectionIDs.union(membership[video.id] ?? [])
            )
        }
        photoFolders = folders
            .reduce(into: [String: IOSLibraryFolder]()) { result, folder in result[folder.id] = folder }
            .values
            .sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
        isLoading = false
    }

    nonisolated func photoLibraryDidChange(_ changeInstance: PHChange) {
        Task { @MainActor [weak self] in
            self?.access = Self.access(for: PHPhotoLibrary.authorizationStatus(for: .readWrite))
            self?.refresh()
        }
    }

    func createPlaylist(named name: String, videoIDs: [String] = []) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        playlists.append(IOSMediaPlaylist(id: UUID().uuidString, name: trimmed, videoIDs: unique(videoIDs)))
        persistPlaylists()
    }

    func renamePlaylist(_ playlistID: String, name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let index = playlists.firstIndex(where: { $0.id == playlistID }) else { return }
        playlists[index].name = trimmed
        persistPlaylists()
    }

    func deletePlaylist(_ playlistID: String) {
        playlists.removeAll { $0.id == playlistID }
        persistPlaylists()
    }

    func add(_ videoIDs: [String], to playlistID: String, removingFrom otherPlaylistID: String? = nil) {
        guard let index = playlists.firstIndex(where: { $0.id == playlistID }) else { return }
        playlists[index].videoIDs = unique(playlists[index].videoIDs + videoIDs)
        if let otherPlaylistID, otherPlaylistID != playlistID,
           let other = playlists.firstIndex(where: { $0.id == otherPlaylistID }) {
            playlists[other].videoIDs.removeAll { videoIDs.contains($0) }
        }
        persistPlaylists()
    }

    func remove(_ videoIDs: [String], from playlistID: String) {
        guard let index = playlists.firstIndex(where: { $0.id == playlistID }) else { return }
        playlists[index].videoIDs.removeAll { videoIDs.contains($0) }
        persistPlaylists()
    }

    func renameVideo(_ videoID: String, title: String) {
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        customTitles[videoID] = trimmed
        defaults.set(try? JSONEncoder().encode(customTitles), forKey: Keys.customTitles)
        refresh()
    }

    func deletePhotoAssets(_ assetIdentifiers: [String]) async throws {
        let assets = PHAsset.fetchAssets(withLocalIdentifiers: assetIdentifiers, options: nil)
        guard assets.count > 0 else { return }
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            PHPhotoLibrary.shared().performChanges({
                PHAssetChangeRequest.deleteAssets(assets)
            }) { success, error in
                if let error { continuation.resume(throwing: error) }
                else if success { continuation.resume() }
                else { continuation.resume(throwing: CocoaError(.fileWriteUnknown)) }
            }
        }
    }

    func asset(with identifier: String) -> PHAsset? {
        PHAsset.fetchAssets(withLocalIdentifiers: [identifier], options: nil).firstObject
    }

    static func photoID(_ localIdentifier: String) -> String { "photo:\(localIdentifier)" }

    private func persistPlaylists() {
        defaults.set(try? JSONEncoder().encode(playlists), forKey: Keys.playlists)
    }

    private func unique(_ values: [String]) -> [String] {
        var seen = Set<String>()
        return values.filter { seen.insert($0).inserted }
    }

    private static func decode<T: Decodable>(_ type: T.Type, from data: Data?) -> T? {
        guard let data else { return nil }
        return try? JSONDecoder().decode(type, from: data)
    }

    private static func access(for status: PHAuthorizationStatus) -> IOSMediaLibraryAccess {
        switch status {
        case .authorized: .full
        case .limited: .limited
        case .denied, .restricted: .denied
        case .notDetermined: .unknown
        @unknown default: .denied
        }
    }

    private enum Keys {
        static let playlists = "ios_media_playlists_v1"
        static let customTitles = "ios_media_custom_titles_v1"
        static let layout = "ios_media_layout_v1"
        static let sort = "ios_media_sort_v1"
    }
}

struct PhotoLibraryThumbnail: View {
    let assetIdentifier: String
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Color.secondary.opacity(0.12)
            if let image {
                Image(uiImage: image).resizable().scaledToFill()
            } else {
                Image(systemName: "film").font(.title).foregroundStyle(.tint)
            }
        }
        .clipped()
        .task(id: assetIdentifier) {
            image = await PhotoThumbnailLoader.shared.image(for: assetIdentifier)
        }
    }
}

@MainActor
private final class PhotoThumbnailLoader {
    static let shared = PhotoThumbnailLoader()
    private let manager = PHCachingImageManager()
    private let cache = NSCache<NSString, UIImage>()

    func image(for identifier: String) async -> UIImage? {
        if let cached = cache.object(forKey: identifier as NSString) { return cached }
        guard let asset = PHAsset.fetchAssets(withLocalIdentifiers: [identifier], options: nil).firstObject else {
            return nil
        }
        return await withCheckedContinuation { continuation in
            let options = PHImageRequestOptions()
            options.deliveryMode = .opportunistic
            options.resizeMode = .fast
            options.isNetworkAccessAllowed = true
            manager.requestImage(
                for: asset,
                targetSize: CGSize(width: 720, height: 405),
                contentMode: .aspectFill,
                options: options
            ) { [weak self] image, info in
                let degraded = (info?[PHImageResultIsDegradedKey] as? Bool) ?? false
                guard !degraded else { return }
                if let image { self?.cache.setObject(image, forKey: identifier as NSString) }
                continuation.resume(returning: image)
            }
        }
    }
}
