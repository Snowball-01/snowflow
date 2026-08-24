import CryptoKit
import Foundation
import Photos
import Shared
import SwiftUI

struct MediaSelection: Identifiable {
    let id = UUID()
    let media: PlayableMedia
}

private let managedMediaScheme = "snowflow-media"

func resolveMediaURL(_ storedURI: String) -> URL? {
    guard let url = URL(string: storedURI) else { return nil }
    guard url.scheme == managedMediaScheme else { return url }
    guard !url.lastPathComponent.isEmpty else { return nil }
    return mediaLibraryDirectory().appendingPathComponent(url.lastPathComponent, isDirectory: false)
}

private func mediaLibraryDirectory() -> URL {
    FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("Media", isDirectory: true)
}

private func persistLocalMedia(_ sourceURL: URL) throws -> (uri: String, size: Int64?) {
    let fileManager = FileManager.default
    let directory = mediaLibraryDirectory()
    try fileManager.createDirectory(at: directory, withIntermediateDirectories: true)

    let fileExtension = sourceURL.pathExtension
    let filename = UUID().uuidString + (fileExtension.isEmpty ? "" : ".\(fileExtension)")
    let destinationURL = directory.appendingPathComponent(filename, isDirectory: false)
    let hasSecurityAccess = sourceURL.startAccessingSecurityScopedResource()
    defer {
        if hasSecurityAccess { sourceURL.stopAccessingSecurityScopedResource() }
    }

    if sourceURL.standardizedFileURL.path.hasPrefix(fileManager.temporaryDirectory.standardizedFileURL.path) {
        try fileManager.moveItem(at: sourceURL, to: destinationURL)
    } else {
        try fileManager.copyItem(at: sourceURL, to: destinationURL)
    }

    let size = try? destinationURL.resourceValues(forKeys: [.fileSizeKey]).fileSize
    return (
        uri: "\(managedMediaScheme):///\(filename)",
        size: size.map(Int64.init)
    )
}

@MainActor
final class AppModel: ObservableObject {
    let facade: SnowFlowFacade
    let mediaLibrary = IOSMediaLibrary()

    @Published private(set) var continueWatching: [PlayableMedia] = []
    @Published private(set) var recentlyPlayed: [PlayableMedia] = []
    @Published private(set) var settings: PlaybackSettings
    @Published var selection: MediaSelection?
    @Published var userMessage: String?

    private var libraryToken: ObservationToken?
    private var settingsToken: ObservationToken?

    init() {
        let facade = IosSnowFlowComponentFactory().createFacade()
        self.facade = facade
        self.settings = facade.currentSettings
        observeSharedState()
    }

    var preferredColorScheme: ColorScheme? {
        if settings.theme == AppTheme.dark { return .dark }
        if settings.theme == AppTheme.light { return .light }
        return nil
    }

    func play(_ media: PlayableMedia) {
        selection = MediaSelection(media: media)
    }

    func playLibraryVideo(_ video: IOSLibraryVideo) {
        if let media = video.playableMedia {
            play(media)
            return
        }
        guard let assetIdentifier = video.assetIdentifier else { return }
        Task {
            do {
                let media = try await materializePhotoVideo(video, assetIdentifier: assetIdentifier)
                facade.record(media: media)
                play(media)
            } catch {
                userMessage = "SnowFlow couldn't prepare this Photos video for playback."
            }
        }
    }

    func duplicateLibraryVideos(_ videos: [IOSLibraryVideo]) async {
        for video in videos {
            do {
                let sourceMedia: PlayableMedia
                if let media = video.playableMedia {
                    sourceMedia = media
                } else if let assetIdentifier = video.assetIdentifier {
                    sourceMedia = try await materializePhotoVideo(video, assetIdentifier: assetIdentifier)
                } else {
                    continue
                }
                guard let sourceURL = resolveMediaURL(sourceMedia.uri), sourceURL.isFileURL else { continue }
                let persisted = try persistLocalMedia(sourceURL)
                let now = Int64(Date().timeIntervalSince1970 * 1_000)
                let copy = PlayableMedia(
                    id: persisted.uri,
                    title: "\(video.title) copy",
                    uri: persisted.uri,
                    sourceType: SourceType.local,
                    durationMs: video.durationMs,
                    lastPlaybackPositionMs: 0,
                    thumbnailUri: nil,
                    createdAtEpochMs: now,
                    lastPlayedAtEpochMs: now,
                    completionPercentage: 0,
                    details: MediaDetails(
                        resolution: video.resolution,
                        videoCodec: nil,
                        audioCodec: nil,
                        frameRate: nil,
                        fileSizeBytes: persisted.size.map { KotlinLong(value: $0) }
                    )
                )
                facade.record(media: copy)
            } catch {
                userMessage = "One or more videos couldn't be copied into SnowFlow."
            }
        }
    }

    func shareURLs(for videos: [IOSLibraryVideo]) async -> [URL] {
        var urls: [URL] = []
        for video in videos {
            if let media = video.playableMedia, let url = resolveMediaURL(media.uri) {
                urls.append(url)
            } else if let assetIdentifier = video.assetIdentifier,
                      let media = try? await materializePhotoVideo(video, assetIdentifier: assetIdentifier),
                      let url = resolveMediaURL(media.uri) {
                urls.append(url)
            }
        }
        return urls
    }

    func renameLibraryVideo(_ video: IOSLibraryVideo, title: String) {
        mediaLibrary.renameVideo(video.id, title: title)
        guard let media = video.playableMedia ?? recentlyPlayed.first(where: { $0.id == video.id }) else { return }
        let renamed = PlayableMedia(
            id: media.id,
            title: title,
            uri: media.uri,
            sourceType: media.sourceType,
            durationMs: media.durationMs,
            lastPlaybackPositionMs: media.lastPlaybackPositionMs,
            thumbnailUri: media.thumbnailUri,
            createdAtEpochMs: media.createdAtEpochMs,
            lastPlayedAtEpochMs: media.lastPlayedAtEpochMs,
            completionPercentage: media.completionPercentage,
            details: media.details
        )
        facade.record(media: renamed)
    }

    func deleteLibraryVideos(_ videos: [IOSLibraryVideo]) async {
        let photoIdentifiers = videos.compactMap(\.assetIdentifier)
        if !photoIdentifiers.isEmpty {
            do {
                try await mediaLibrary.deletePhotoAssets(photoIdentifiers)
            } catch {
                userMessage = "SnowFlow couldn't delete the selected Photos videos."
            }
        }
        for video in videos {
            if let media = video.playableMedia, let url = resolveMediaURL(media.uri), url.isFileURL {
                try? FileManager.default.removeItem(at: url)
            }
            facade.remove(mediaId: video.id)
        }
        mediaLibrary.refresh()
    }

    func openLocalFile(_ url: URL) {
        let title = url.deletingPathExtension().lastPathComponent
        let persisted: (uri: String, size: Int64?)
        do {
            persisted = try persistLocalMedia(url)
        } catch {
            userMessage = "SnowFlow couldn't save this file to its media library."
            return
        }
        let fileSize = persisted.size.map { KotlinLong(value: $0) }
        let now = Int64(Date().timeIntervalSince1970 * 1_000)
        let media = PlayableMedia(
            id: persisted.uri,
            title: title,
            uri: persisted.uri,
            sourceType: SourceType.local,
            durationMs: 0,
            lastPlaybackPositionMs: 0,
            thumbnailUri: nil,
            createdAtEpochMs: now,
            lastPlayedAtEpochMs: now,
            completionPercentage: 0,
            details: MediaDetails(
                resolution: nil,
                videoCodec: nil,
                audioCodec: nil,
                frameRate: nil,
                fileSizeBytes: fileSize
            )
        )
        facade.record(media: media)
        play(media)
    }

    @discardableResult
    func openNetworkURL(_ input: String) -> Bool {
        guard let normalized = facade.validatedNetworkUrl(value: input),
              let url = URL(string: normalized) else {
            userMessage = "Enter a valid network media URL."
            return false
        }
        let now = Int64(Date().timeIntervalSince1970 * 1_000)
        let title = url.deletingPathExtension().lastPathComponent.isEmpty
            ? (url.host ?? "Network media")
            : url.deletingPathExtension().lastPathComponent
        let media = PlayableMedia(
            id: normalized,
            title: title,
            uri: normalized,
            sourceType: SourceType.network,
            durationMs: 0,
            lastPlaybackPositionMs: 0,
            thumbnailUri: nil,
            createdAtEpochMs: now,
            lastPlayedAtEpochMs: now,
            completionPercentage: 0,
            details: MediaDetails(
                resolution: nil,
                videoCodec: nil,
                audioCodec: nil,
                frameRate: nil,
                fileSizeBytes: nil
            )
        )
        facade.record(media: media)
        play(media)
        return true
    }

    func resumePosition(for media: PlayableMedia) -> Int64 {
        facade.resumePositionMs(media: media)
    }

    func updateProgress(media: PlayableMedia, positionMs: Int64, durationMs: Int64) {
        facade.updateProgress(
            mediaId: media.id,
            positionMs: positionMs,
            durationMs: durationMs,
            playedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1_000)
        )
    }

    func setSpeed(_ value: Float) {
        facade.setDefaultPlaybackSpeed(speed: value)
    }

    func setResume(_ value: Bool) {
        facade.setResumePlayback(enabled: value)
    }

    func setSeekDuration(_ value: Int32) {
        facade.setSeekDuration(seconds: value)
    }

    func setAutoHide(_ value: Bool) {
        facade.setAutoHidePlayerControls(enabled: value)
    }

    func setBackgroundPlayback(_ value: Bool) {
        facade.setBackgroundPlayback(enabled: value)
    }

    func setTheme(_ value: AppTheme) {
        facade.setTheme(theme: value)
    }

    private func observeSharedState() {
        libraryToken = facade.observeLibrary { [weak self] snapshot in
            DispatchQueue.main.async {
                self?.continueWatching = snapshot.continueWatching
                self?.recentlyPlayed = snapshot.recentlyPlayed
            }
        }
        settingsToken = facade.observeSettings { [weak self] settings in
            DispatchQueue.main.async { self?.settings = settings }
        }
    }

    private func materializePhotoVideo(
        _ video: IOSLibraryVideo,
        assetIdentifier: String
    ) async throws -> PlayableMedia {
        guard let asset = mediaLibrary.asset(with: assetIdentifier) else {
            throw CocoaError(.fileNoSuchFile)
        }
        let resources = PHAssetResource.assetResources(for: asset)
        guard let resource = resources.first(where: {
            $0.type == .video || $0.type == .fullSizeVideo || $0.type == .pairedVideo
        }) else {
            throw CocoaError(.fileReadUnsupportedScheme)
        }

        let directory = mediaLibraryDirectory()
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let digest = SHA256.hash(data: Data(assetIdentifier.utf8)).map { String(format: "%02x", $0) }.joined()
        let ext = (resource.originalFilename as NSString).pathExtension
        let filename = "photo-\(digest)" + (ext.isEmpty ? "" : ".\(ext)")
        let destination = directory.appendingPathComponent(filename)
        if !FileManager.default.fileExists(atPath: destination.path) {
            let options = PHAssetResourceRequestOptions()
            options.isNetworkAccessAllowed = true
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
                PHAssetResourceManager.default().writeData(
                    for: resource,
                    toFile: destination,
                    options: options
                ) { error in
                    if let error { continuation.resume(throwing: error) }
                    else { continuation.resume() }
                }
            }
        }

        let existing = recentlyPlayed.first(where: { $0.id == video.id })
        let now = Int64(Date().timeIntervalSince1970 * 1_000)
        let fileSize = try? destination.resourceValues(forKeys: [.fileSizeKey]).fileSize
        return PlayableMedia(
            id: video.id,
            title: mediaLibrary.customTitles[video.id] ?? video.title,
            uri: "\(managedMediaScheme):///\(filename)",
            sourceType: SourceType.local,
            durationMs: video.durationMs,
            lastPlaybackPositionMs: existing?.lastPlaybackPositionMs ?? 0,
            thumbnailUri: nil,
            createdAtEpochMs: video.createdAtEpochMs > 0 ? video.createdAtEpochMs : now,
            lastPlayedAtEpochMs: now,
            completionPercentage: existing?.completionPercentage ?? 0,
            details: MediaDetails(
                resolution: video.resolution,
                videoCodec: existing?.details.videoCodec,
                audioCodec: existing?.details.audioCodec,
                frameRate: existing?.details.frameRate,
                fileSizeBytes: fileSize.map { KotlinLong(value: Int64($0)) }
            )
        )
    }

    deinit {
        libraryToken?.close()
        settingsToken?.close()
        facade.close()
    }
}
