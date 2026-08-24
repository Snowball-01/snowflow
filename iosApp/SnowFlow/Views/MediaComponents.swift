import AVFoundation
import Shared
import SwiftUI

struct MediaArtwork: View {
    let media: PlayableMedia
    @State private var thumbnail: UIImage?

    var body: some View {
        ZStack {
            Color.secondary.opacity(0.12)
            if let thumbnail {
                Image(uiImage: thumbnail)
                    .resizable()
                    .scaledToFill()
                Image(systemName: "play.fill")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                    .frame(width: 30, height: 30)
                    .background(.black.opacity(0.68), in: Circle())
                    .padding(7)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
            } else {
                Image(systemName: media.looksLikeAudio ? "waveform" : "film")
                    .font(.system(size: 34, weight: .medium))
                    .foregroundStyle(.tint)
            }
        }
        .aspectRatio(16 / 9, contentMode: .fit)
        .clipped()
        .task(id: media.uri) {
            guard !media.looksLikeAudio else { return }
            thumbnail = await MediaThumbnailLoader.shared.thumbnail(for: media)
        }
    }
}

@MainActor
private final class MediaThumbnailLoader {
    static let shared = MediaThumbnailLoader()

    private let cache = NSCache<NSString, UIImage>()

    private init() {
        cache.countLimit = 80
        cache.totalCostLimit = 24 * 1_024 * 1_024
    }

    func thumbnail(for media: PlayableMedia) async -> UIImage? {
        let key = media.uri as NSString
        if let cached = cache.object(forKey: key) { return cached }
        guard let url = resolveMediaURL(media.uri) else { return nil }

        let isAccessing = url.isFileURL && url.startAccessingSecurityScopedResource()
        defer {
            if isAccessing { url.stopAccessingSecurityScopedResource() }
        }

        let asset = AVURLAsset(
            url: url,
            options: [AVURLAssetPreferPreciseDurationAndTimingKey: false]
        )
        let generator = AVAssetImageGenerator(asset: asset)
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 720, height: 405)
        generator.requestedTimeToleranceBefore = .positiveInfinity
        generator.requestedTimeToleranceAfter = .positiveInfinity

        let previewMilliseconds: Int64
        if media.durationMs > 1_500 {
            previewMilliseconds = max(media.durationMs / 3, 500)
        } else if media.lastPlaybackPositionMs > 0 {
            previewMilliseconds = media.lastPlaybackPositionMs
        } else {
            previewMilliseconds = 500
        }
        let requestedTime = CMTime(
            seconds: Double(previewMilliseconds) / 1_000,
            preferredTimescale: 600
        )

        guard let cgImage = try? await generator.image(at: requestedTime).image else {
            return nil
        }
        let image = UIImage(cgImage: cgImage)
        cache.setObject(image, forKey: key, cost: image.thumbnailCacheCost)
        return image
    }
}

private extension PlayableMedia {
    var looksLikeAudio: Bool {
        let values = [title, uri]
            .map { $0.split(separator: "?", maxSplits: 1).first.map(String.init)?.lowercased() ?? "" }
        return audioExtensions.contains { suffix in values.contains(where: { $0.hasSuffix(suffix) }) }
    }
}

private extension UIImage {
    var thumbnailCacheCost: Int {
        guard let cgImage else { return 1 }
        return cgImage.bytesPerRow * cgImage.height
    }
}

private let audioExtensions = [".mp3", ".m4a", ".aac", ".wav", ".flac", ".ogg", ".opus"]

struct ContinueWatchingCard: View {
    let media: PlayableMedia
    let onTap: () -> Void

    private let cardWidth: CGFloat = 250
    private let cardPadding: CGFloat = 12

    var body: some View {
        Button(action: onTap) {
            VStack(alignment: .leading, spacing: 10) {
                MediaArtwork(media: media)
                    .frame(width: contentWidth, height: contentWidth * 9 / 16)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                Text(media.title)
                    .font(.headline)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .frame(maxWidth: .infinity, alignment: .leading)

                ProgressView(value: normalizedProgress)
                    .progressViewStyle(.linear)
                    .tint(.accentColor)
                    .frame(maxWidth: .infinity)

                Text("\(Int(normalizedProgress * 100))% watched")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .frame(width: contentWidth, alignment: .leading)
            .padding(cardPadding)
            .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        }
        .buttonStyle(.plain)
        .frame(width: cardWidth)
    }

    private var contentWidth: CGFloat {
        cardWidth - cardPadding * 2
    }

    private var normalizedProgress: Double {
        min(max(media.completionPercentage, 0), 1)
    }
}

struct RecentMediaRow: View {
    let media: PlayableMedia
    let onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 14) {
                MediaArtwork(media: media)
                    .frame(width: 116)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                VStack(alignment: .leading, spacing: 5) {
                    Text(media.title)
                        .font(.headline)
                        .lineLimit(2)
                    Label(
                        media.sourceType == SourceType.local ? "Local" : "Network",
                        systemImage: media.sourceType == SourceType.local ? "internaldrive" : "cloud"
                    )
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    if normalizedProgress > 0 {
                        ProgressView(value: normalizedProgress)
                            .progressViewStyle(.linear)
                            .tint(.accentColor)
                            .frame(maxWidth: .infinity)
                        Text(progressLabel)
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(.tint)
                    }
                }
                Spacer()
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var normalizedProgress: Double {
        min(max(media.completionPercentage, 0), 1)
    }

    private var progressLabel: String {
        if normalizedProgress >= 0.95 { return "Watched" }
        return "\(formattedDuration(milliseconds: media.lastPlaybackPositionMs)) watched · \(Int(normalizedProgress * 100))%"
    }
}

struct EmptyMediaState: View {
    var body: some View {
        ContentUnavailableView(
            "Nothing here yet",
            systemImage: "film.stack",
            description: Text("Open a video to start your SnowFlow library.")
        )
    }
}

func formattedDuration(milliseconds: Int64) -> String {
    let seconds = max(milliseconds / 1_000, 0)
    let hours = seconds / 3_600
    let minutes = (seconds % 3_600) / 60
    let remainder = seconds % 60
    return hours > 0
        ? String(format: "%lld:%02lld:%02lld", hours, minutes, remainder)
        : String(format: "%lld:%02lld", minutes, remainder)
}
