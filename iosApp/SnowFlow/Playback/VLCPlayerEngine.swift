import AVFoundation
import Combine
import Foundation
import MobileVLCKit
import Shared
import UIKit

/// Software-compatible playback path for containers and codecs AVPlayer does
/// not support (for example MKV with E-AC-3 audio). Native AVPlayer remains the
/// primary engine for Apple-supported media and Picture in Picture.
@MainActor
final class VLCPlayerEngine: NSObject, ObservableObject {
    @Published private(set) var state = NativePlayerState()

    private let mediaPlayer: VLCMediaPlayer
    private var preferredSpeed: Float = 1
    private var repeatMode: NativeRepeatMode = .off
    private var pendingStartPositionMs: Int64 = 0
    private var pendingAutoplay = true
    private var initialStartApplied = false
    private var defaultAudioSelectionApplied = false
    private var requestedVideoEnabled = true
    private var lastLoad: (media: PlayableMedia, position: Int64, autoplay: Bool)?
    private var progressTask: Task<Void, Never>?
    private var startupWatchdog: Task<Void, Never>?
    private var pendingSeekTargetMs: Int64?
    private var pendingSeekDeadline: Date?
    private var pendingSeekAttempt = 0
    private var pendingSeekNextAttempt = Date.distantPast
    private var loadedWithStartTimeOption = false
    private var requestedAudioTrackID: Int32?
    private var requestedSubtitleTrackID: Int32?
    private var seekReloadRecoveryTargetMs: Int64?

    override init() {
        mediaPlayer = VLCMediaPlayer(options: [
            "--audio-time-stretch",
            "--network-caching=2000",
            "--file-caching=500",
            "--live-caching=1500",
            "--http-reconnect"
        ])
        super.init()
        mediaPlayer.delegate = self
    }

    func attach(to view: UIView) {
        if mediaPlayer.drawable as AnyObject? !== view {
            mediaPlayer.drawable = view
        }
    }

    func detach(from view: UIView) {
        if mediaPlayer.drawable as AnyObject? === view {
            mediaPlayer.drawable = nil
        }
    }

    func load(media: PlayableMedia, startPositionMs: Int64, autoplay: Bool, speed: Float) {
        guard let url = resolveMediaURL(media.uri) else {
            state = NativePlayerState(media: media, status: .error, error: .inaccessible)
            return
        }

        if lastLoad?.media.id != media.id {
            requestedAudioTrackID = nil
            requestedSubtitleTrackID = nil
            seekReloadRecoveryTargetMs = nil
        }
        preferredSpeed = speed
        pendingStartPositionMs = max(startPositionMs, 0)
        pendingAutoplay = autoplay
        initialStartApplied = false
        defaultAudioSelectionApplied = false
        pendingSeekTargetMs = nil
        pendingSeekDeadline = nil
        pendingSeekAttempt = 0
        loadedWithStartTimeOption = pendingStartPositionMs > 0
        lastLoad = (media, pendingStartPositionMs, autoplay)
        state = NativePlayerState(
            media: media,
            status: .loading,
            positionMs: pendingStartPositionMs,
            playbackSpeed: speed,
            repeatMode: repeatMode,
            videoEnabled: requestedVideoEnabled
        )

        let audioSession = AVAudioSession.sharedInstance()
        try? audioSession.setCategory(
            .playback,
            mode: .moviePlayback,
            policy: .longFormVideo,
            options: [.allowAirPlay]
        )
        try? audioSession.setActive(true)

        progressTask?.cancel()
        startupWatchdog?.cancel()
        mediaPlayer.stop()
        let vlcMedia = VLCMedia(url: url)
        vlcMedia.addOption(":network-caching=2000")
        vlcMedia.addOption(":file-caching=500")
        vlcMedia.addOption(":live-caching=1500")
        vlcMedia.addOption(":http-reconnect")
        vlcMedia.addOption(":http-user-agent=SnowFlow/0.1 (iOS; MobileVLCKit)")
        if pendingStartPositionMs > 0 {
            vlcMedia.addOption(":start-time=\(Double(pendingStartPositionMs) / 1_000)")
        }
        mediaPlayer.media = vlcMedia

        // Starting once is required for VLC to discover elementary streams.
        // The pending autoplay flag pauses immediately after initialization
        // when the caller requested a prepared-but-paused player.
        mediaPlayer.play()
        startProgressUpdates()
        startStartupWatchdog()
    }

    func play() {
        pendingAutoplay = true
        if state.status == .ended {
            pendingStartPositionMs = 0
            initialStartApplied = false
            state.positionMs = 0
            state.status = .loading
            mediaPlayer.stop()
            mediaPlayer.play()
            startStartupWatchdog()
            return
        }
        mediaPlayer.play()
    }

    func pause() {
        pendingAutoplay = false
        mediaPlayer.pause()
        if state.status != .error && state.status != .ended { state.status = .paused }
    }

    func togglePlayPause() {
        mediaPlayer.isPlaying ? pause() : play()
    }

    func seek(to positionMs: Int64) {
        let bounded = min(max(positionMs, 0), state.durationMs > 0 ? state.durationMs : Int64.max)
        if state.durationMs > 0,
           (!mediaPlayer.isSeekable || !pendingAutoplay),
           let media = state.media {
            // Some remote containers expose a duration but don't become
            // seekable through the live player instance. Reopening with VLC's
            // start-time input option is slower, but it is deterministic and
            // keeps remote resume/jump functional instead of failing silently.
            seekReloadRecoveryTargetMs = bounded
            load(
                media: media,
                startPositionMs: bounded,
                autoplay: pendingAutoplay,
                speed: preferredSpeed
            )
            return
        }
        if seekReloadRecoveryTargetMs != bounded { seekReloadRecoveryTargetMs = nil }
        pendingSeekTargetMs = bounded
        pendingSeekDeadline = Date().addingTimeInterval(12)
        pendingSeekAttempt = 0
        pendingSeekNextAttempt = .distantPast
        issuePendingSeekIfPossible()
        state.positionMs = bounded
        if pendingAutoplay { state.status = .buffering }
        if state.status == .ended && (state.durationMs <= 0 || bounded < state.durationMs) {
            state.status = .paused
        }
    }

    func setSpeed(_ speed: Float) {
        preferredSpeed = speed
        mediaPlayer.rate = speed
        state.playbackSpeed = speed
    }

    func setRepeatMode(_ mode: NativeRepeatMode) {
        repeatMode = mode
        state.repeatMode = mode
    }

    func setVideoEnabled(_ enabled: Bool) {
        requestedVideoEnabled = enabled
        state.videoEnabled = enabled
        if enabled {
            let firstVideoID = trackPairs(
                names: mediaPlayer.videoTrackNames,
                indexes: mediaPlayer.videoTrackIndexes
            ).first(where: { $0.id >= 0 })?.id
            if mediaPlayer.currentVideoTrackIndex < 0, let firstVideoID {
                mediaPlayer.currentVideoTrackIndex = firstVideoID
            }
        } else {
            mediaPlayer.currentVideoTrackIndex = -1
        }
    }

    func selectAudioTrack(_ id: String) {
        guard let trackID = Int32(id.replacingOccurrences(of: Self.audioPrefix, with: "")) else { return }
        requestedAudioTrackID = trackID
        mediaPlayer.currentAudioTrackIndex = trackID
        synchronizeTracks()
    }

    func selectSubtitleTrack(_ id: String?) {
        guard let id else {
            requestedSubtitleTrackID = -1
            mediaPlayer.currentVideoSubTitleIndex = -1
            synchronizeTracks()
            return
        }
        guard let trackID = Int32(id.replacingOccurrences(of: Self.subtitlePrefix, with: "")) else { return }
        requestedSubtitleTrackID = trackID
        mediaPlayer.currentVideoSubTitleIndex = trackID
        synchronizeTracks()
    }

    func retry() {
        guard let lastLoad else { return }
        load(
            media: lastLoad.media,
            startPositionMs: state.positionMs > 0 ? state.positionMs : lastLoad.position,
            autoplay: pendingAutoplay,
            speed: preferredSpeed
        )
    }

    func stopForSourceChange() {
        pendingAutoplay = false
        progressTask?.cancel()
        progressTask = nil
        startupWatchdog?.cancel()
        startupWatchdog = nil
        pendingSeekTargetMs = nil
        pendingSeekDeadline = nil
        pendingSeekAttempt = 0
        mediaPlayer.stop()
        mediaPlayer.media = nil
        state = NativePlayerState()
    }

    func release() {
        progressTask?.cancel()
        progressTask = nil
        startupWatchdog?.cancel()
        startupWatchdog = nil
        mediaPlayer.delegate = nil
        mediaPlayer.stop()
        mediaPlayer.drawable = nil
        mediaPlayer.media = nil
    }

    private func handleStateChange() {
        switch mediaPlayer.state {
        case .stopped:
            if state.status != .error && state.status != .ended && state.status != .loading {
                state.status = .paused
            }
        case .opening:
            state.status = .loading
        case .buffering:
            state.status = (!pendingAutoplay && initialStartApplied) ? .paused : .buffering
        case .ended:
            startupWatchdog?.cancel()
            synchronizeProgress()
            if repeatMode == .off {
                state.status = .ended
            } else {
                seek(to: 0)
                mediaPlayer.play()
            }
        case .error:
            startupWatchdog?.cancel()
            let source = state.media?.uri ?? "unknown source"
            print("SnowPlayEngine MobileVLCKit failed: \(source)")
            state.status = .error
            state.error = .playback
        case .playing:
            startupWatchdog?.cancel()
            applyInitialStartIfNeeded()
            state.status = pendingAutoplay ? .playing : .paused
            synchronizeProgress()
            synchronizeTracks()
        case .paused:
            state.status = .paused
            synchronizeProgress()
        case .esAdded:
            synchronizeTracks()
        @unknown default:
            state.status = .buffering
        }
    }

    private func applyInitialStartIfNeeded() {
        guard !initialStartApplied else { return }
        initialStartApplied = true
        if pendingStartPositionMs > 0 && (pendingAutoplay || !loadedWithStartTimeOption) {
            pendingSeekTargetMs = pendingStartPositionMs
            pendingSeekDeadline = Date().addingTimeInterval(12)
            pendingSeekAttempt = 0
            // Give the input-level start-time option a moment before applying
            // a player-level retry once the demuxer reports itself seekable.
            pendingSeekNextAttempt = loadedWithStartTimeOption
                ? Date().addingTimeInterval(1.5)
                : .distantPast
        }
        mediaPlayer.rate = preferredSpeed
        setVideoEnabled(requestedVideoEnabled)
        if !pendingAutoplay { mediaPlayer.pause() }
    }

    private func startProgressUpdates() {
        progressTask?.cancel()
        progressTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(500))
                guard !Task.isCancelled, let self else { return }
                self.synchronizeProgress()
                self.synchronizeTracks()
            }
        }
    }

    private func startStartupWatchdog() {
        startupWatchdog?.cancel()
        startupWatchdog = Task { [weak self] in
            try? await Task.sleep(for: .seconds(35))
            guard !Task.isCancelled, let self,
                  self.state.status == .loading || self.state.status == .buffering else { return }
            let source = self.state.media?.uri ?? "unknown source"
            print("SnowPlayEngine MobileVLCKit startup timed out: \(source)")
            self.mediaPlayer.stop()
            self.state.status = .error
            self.state.error = .playback
        }
    }

    private func synchronizeProgress() {
        let previousPosition = state.positionMs
        let position = Int64(mediaPlayer.time.intValue)
        let duration = Int64(mediaPlayer.media?.length.intValue ?? 0)
        state.durationMs = max(duration, 0)
        state.bufferedPositionMs = state.positionMs
        state.playbackSpeed = preferredSpeed
        state.videoSize = mediaPlayer.videoSize
        if let target = pendingSeekTargetMs {
            let reachedTarget = abs(position - target) <= 1_500
            let expired = (pendingSeekDeadline ?? .distantPast) <= Date()
            if expired,
               !reachedTarget,
               seekReloadRecoveryTargetMs != target,
               let media = state.media,
               state.durationMs > 0 {
                // A few network demuxers claim to be seekable while ignoring
                // player-level time changes. Reopen once with the input-level
                // start-time option; this is also how VLC reliably resumes
                // those sources after a process restart.
                seekReloadRecoveryTargetMs = target
                load(
                    media: media,
                    startPositionMs: target,
                    autoplay: pendingAutoplay,
                    speed: preferredSpeed
                )
                return
            }
            if reachedTarget || expired {
                pendingSeekTargetMs = nil
                pendingSeekDeadline = nil
                pendingSeekAttempt = 0
                state.positionMs = max(position, 0)
                if reachedTarget && pendingAutoplay && mediaPlayer.isPlaying {
                    state.status = .playing
                }
            } else {
                issuePendingSeekIfPossible()
                // Keep the thumb and timestamp at the requested location while
                // a remote range seek is being resolved by the demuxer.
                state.positionMs = target
            }
        } else {
            state.positionMs = max(position, 0)
        }
        state.bufferedPositionMs = state.positionMs
        if pendingSeekTargetMs == nil,
           pendingAutoplay,
           position > previousPosition,
           state.status != .ended,
           state.status != .error {
            // Some network demuxers emit intermittent buffering notifications
            // while decoded frames are still advancing. Forward progress is
            // the reliable signal for the control UI and auto-hide behavior.
            startupWatchdog?.cancel()
            state.status = .playing
            state.error = nil
        }
    }

    private func issuePendingSeekIfPossible() {
        guard let target = pendingSeekTargetMs,
              mediaPlayer.isSeekable,
              pendingSeekNextAttempt <= Date() else { return }
        pendingSeekAttempt += 1
        pendingSeekNextAttempt = Date().addingTimeInterval(0.8)

        // Absolute time is the most accurate route for Matroska indexes. A
        // normalized-position retry helps demuxers that expose range seeking
        // but temporarily reject the first time-based request.
        mediaPlayer.time = VLCTime(int: Int32(clamping: target))
        if pendingSeekAttempt > 1, state.durationMs > 0 {
            mediaPlayer.position = Float(Double(target) / Double(state.durationMs))
        }
    }

    private func synchronizeTracks() {
        let audio = trackPairs(names: mediaPlayer.audioTrackNames, indexes: mediaPlayer.audioTrackIndexes)
            .filter { $0.id >= 0 }
        if let requestedAudioTrackID,
           audio.contains(where: { $0.id == requestedAudioTrackID }),
           mediaPlayer.currentAudioTrackIndex != requestedAudioTrackID {
            mediaPlayer.currentAudioTrackIndex = requestedAudioTrackID
        } else if !defaultAudioSelectionApplied,
                  mediaPlayer.currentAudioTrackIndex < 0,
                  let firstAudio = audio.first {
            mediaPlayer.currentAudioTrackIndex = firstAudio.id
        }
        defaultAudioSelectionApplied = !audio.isEmpty

        state.audioTracks = audio.map { track in
            NativeMediaTrack(
                id: "\(Self.audioPrefix)\(track.id)",
                label: track.name,
                details: "Embedded audio · software decoding available",
                isSelected: mediaPlayer.currentAudioTrackIndex == track.id
            )
        }

        let subtitles = trackPairs(
            names: mediaPlayer.videoSubTitlesNames,
            indexes: mediaPlayer.videoSubTitlesIndexes
        )
        .filter { $0.id >= 0 }
        if let requestedSubtitleTrackID,
           (requestedSubtitleTrackID == -1 || subtitles.contains(where: { $0.id == requestedSubtitleTrackID })),
           mediaPlayer.currentVideoSubTitleIndex != requestedSubtitleTrackID {
            mediaPlayer.currentVideoSubTitleIndex = requestedSubtitleTrackID
        }
        state.subtitleTracks = subtitles
        .map { track in
            NativeMediaTrack(
                id: "\(Self.subtitlePrefix)\(track.id)",
                label: track.name,
                details: "Embedded subtitle",
                isSelected: mediaPlayer.currentVideoSubTitleIndex == track.id
            )
        }
        if state.status == .playing || state.status == .paused || !audio.isEmpty || !state.subtitleTracks.isEmpty {
            state.tracksReady = true
        }
    }

    private func trackPairs(names: [Any], indexes: [Any]) -> [(id: Int32, name: String)] {
        zip(indexes, names).compactMap { rawID, rawName in
            guard let number = rawID as? NSNumber else { return nil }
            let id = number.int32Value
            let name = (rawName as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
            return (id, name?.isEmpty == false ? name! : "Track \(id)")
        }
    }

    private static let audioPrefix = "vlc-audio:"
    private static let subtitlePrefix = "vlc-subtitle:"
}

extension VLCPlayerEngine: VLCMediaPlayerDelegate {
    nonisolated func mediaPlayerStateChanged(_ aNotification: Notification) {
        Task { @MainActor [weak self] in self?.handleStateChange() }
    }

    nonisolated func mediaPlayerTimeChanged(_ aNotification: Notification) {
        Task { @MainActor [weak self] in
            self?.synchronizeProgress()
            self?.synchronizeTracks()
        }
    }
}
