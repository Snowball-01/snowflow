import AVFoundation
import Combine
import Foundation
import Shared

@MainActor
final class AVPlayerEngine: ObservableObject, PlayerController {
    let player = AVPlayer()
    @Published private(set) var state = NativePlayerState()

    private var itemObservation: NSKeyValueObservation?
    private var timeControlObservation: NSKeyValueObservation?
    private var periodicTimeObserver: Any?
    private var endObserver: NSObjectProtocol?
    private var stalledObserver: NSObjectProtocol?
    private var failedToEndObserver: NSObjectProtocol?
    private var preferredSpeed: Float = 1
    private var repeatMode: NativeRepeatMode = .off
    private var lastLoad: (media: PlayableMedia, position: Int64, autoplay: Bool)?
    private var mediaOptionsTask: Task<Void, Never>?
    private var audioGroup: AVMediaSelectionGroup?
    private var subtitleGroup: AVMediaSelectionGroup?
    private var audioOptions: [String: AVMediaSelectionOption] = [:]
    private var subtitleOptions: [String: AVMediaSelectionOption] = [:]
    private var pendingStartPositionMs: Int64 = 0
    private var pendingAutoplay = true
    private var initialStartApplied = false
    private var requestedVideoEnabled = true

    init() {
        player.automaticallyWaitsToMinimizeStalling = true
        player.preventsDisplaySleepDuringVideoPlayback = true
        timeControlObservation = player.observe(\.timeControlStatus, options: [.new]) { [weak self] _, _ in
            Task { @MainActor in self?.synchronizeStatus() }
        }
        periodicTimeObserver = player.addPeriodicTimeObserver(
            forInterval: CMTime(seconds: 0.5, preferredTimescale: 600),
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in self?.synchronizeProgress() }
        }
        endObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: nil,
            queue: .main
        ) { [weak self] notification in
            guard notification.object as? AVPlayerItem === self?.player.currentItem else { return }
            Task { @MainActor [weak self] in
                guard let self else { return }
                if self.repeatMode == .off {
                    self.state.status = .ended
                    self.synchronizeProgress()
                } else {
                    self.seek(to: 0)
                    self.play()
                }
            }
        }
        stalledObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemPlaybackStalled,
            object: nil,
            queue: .main
        ) { [weak self] notification in
            guard notification.object as? AVPlayerItem === self?.player.currentItem else { return }
            Task { @MainActor [weak self] in
                guard let self, self.state.status != .error else { return }
                self.state.status = .buffering
            }
        }
        failedToEndObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemFailedToPlayToEndTime,
            object: nil,
            queue: .main
        ) { [weak self] notification in
            guard notification.object as? AVPlayerItem === self?.player.currentItem else { return }
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.logPlaybackFailure(self.player.currentItem)
                self.state.status = .error
                self.state.error = .playback
            }
        }
    }

    func load(media: PlayableMedia, startPositionMs: Int64, autoplay: Bool, speed: Float) {
        guard let url = resolveMediaURL(media.uri) else {
            state = NativePlayerState(media: media, status: .error, error: .inaccessible)
            return
        }

        preferredSpeed = speed
        let audioSession = AVAudioSession.sharedInstance()
        try? audioSession.setCategory(
            .playback,
            mode: .moviePlayback,
            policy: .longFormVideo,
            options: [.allowAirPlay]
        )
        try? audioSession.setActive(true)
        lastLoad = (media, startPositionMs, autoplay)
        pendingStartPositionMs = max(startPositionMs, 0)
        pendingAutoplay = autoplay
        initialStartApplied = false
        state = NativePlayerState(
            media: media,
            status: .loading,
            positionMs: startPositionMs,
            playbackSpeed: speed,
            repeatMode: repeatMode,
            videoEnabled: requestedVideoEnabled
        )

        let asset = AVURLAsset(
            url: url,
            options: [AVURLAssetPreferPreciseDurationAndTimingKey: false]
        )
        let item = AVPlayerItem(asset: asset)
        item.preferredForwardBufferDuration = url.isFileURL ? 0 : 12
        item.canUseNetworkResourcesForLiveStreamingWhilePaused = true
        item.audioTimePitchAlgorithm = .spectral
        itemObservation?.invalidate()
        itemObservation = item.observe(\.status, options: [.initial, .new]) { [weak self] item, _ in
            Task { @MainActor in self?.handleItemStatus(item) }
        }
        player.pause()
        player.replaceCurrentItem(with: item)
        loadMediaOptions(for: item)
    }

    func play() {
        if player.currentItem?.status != .readyToPlay {
            pendingAutoplay = true
            return
        }
        if state.status == .ended {
            state.status = .paused
            state.positionMs = 0
            player.seek(to: .zero, toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] finished in
                guard finished else { return }
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.player.playImmediately(atRate: self.preferredSpeed)
                    self.synchronizeStatus()
                }
            }
            return
        }
        player.playImmediately(atRate: preferredSpeed)
        synchronizeStatus()
    }

    func pause() {
        pendingAutoplay = false
        player.pause()
        synchronizeStatus()
    }

    func togglePlayPause() {
        state.isPlaying ? pause() : play()
    }

    func seek(to positionMs: Int64) {
        let bounded = min(max(positionMs, 0), state.durationMs > 0 ? state.durationMs : Int64.max)
        let time = CMTime(seconds: Double(bounded) / 1_000, preferredTimescale: 600)
        player.seek(to: time, toleranceBefore: .zero, toleranceAfter: .zero)
        state.positionMs = bounded
        if state.status == .ended && (state.durationMs <= 0 || bounded < state.durationMs) {
            state.status = .paused
        }
    }

    func setSpeed(_ speed: Float) {
        preferredSpeed = speed
        state.playbackSpeed = speed
        if state.isPlaying { player.rate = speed }
    }

    func setRepeatMode(_ mode: NativeRepeatMode) {
        repeatMode = mode
        state.repeatMode = mode
    }

    func setVideoEnabled(_ enabled: Bool) {
        requestedVideoEnabled = enabled
        state.videoEnabled = enabled
    }

    func selectAudioTrack(_ id: String) {
        guard let item = player.currentItem, let group = audioGroup, let option = audioOptions[id] else { return }
        item.select(option, in: group)
        synchronizeMediaSelections()
    }

    func selectSubtitleTrack(_ id: String?) {
        guard let item = player.currentItem, let group = subtitleGroup else { return }
        item.select(id.flatMap { subtitleOptions[$0] }, in: group)
        synchronizeMediaSelections()
    }

    func retry() {
        guard let lastLoad else { return }
        load(
            media: lastLoad.media,
            startPositionMs: state.positionMs > 0 ? state.positionMs : lastLoad.position,
            autoplay: lastLoad.autoplay,
            speed: preferredSpeed
        )
    }

    func release() {
        pause()
        mediaOptionsTask?.cancel()
        itemObservation?.invalidate()
        itemObservation = nil
        timeControlObservation?.invalidate()
        timeControlObservation = nil
        if let periodicTimeObserver {
            player.removeTimeObserver(periodicTimeObserver)
            self.periodicTimeObserver = nil
        }
        if let endObserver {
            NotificationCenter.default.removeObserver(endObserver)
            self.endObserver = nil
        }
        if let stalledObserver {
            NotificationCenter.default.removeObserver(stalledObserver)
            self.stalledObserver = nil
        }
        if let failedToEndObserver {
            NotificationCenter.default.removeObserver(failedToEndObserver)
            self.failedToEndObserver = nil
        }
        player.replaceCurrentItem(with: nil)
    }

    private func handleItemStatus(_ item: AVPlayerItem) {
        guard item === player.currentItem else { return }
        switch item.status {
        case .unknown:
            state.status = .loading
        case .readyToPlay:
            applyInitialStartIfNeeded(to: item)
        case .failed:
            logPlaybackFailure(item)
            state.status = .error
            state.error = .playback
        @unknown default:
            state.status = .error
            state.error = .playback
        }
    }

    private func applyInitialStartIfNeeded(to item: AVPlayerItem) {
        guard !initialStartApplied else {
            synchronizeProgress()
            synchronizeStatus()
            return
        }
        initialStartApplied = true

        let durationSeconds = item.duration.seconds
        let requestedSeconds = Double(pendingStartPositionMs) / 1_000
        let boundedSeconds: Double
        if durationSeconds.isFinite && durationSeconds > 0 {
            boundedSeconds = min(max(requestedSeconds, 0), durationSeconds)
        } else {
            boundedSeconds = max(requestedSeconds, 0)
        }

        let finishInitialStart = { [weak self, weak item] in
            guard let self, let item, item === self.player.currentItem else { return }
            self.synchronizeProgress()
            if self.pendingAutoplay {
                self.player.playImmediately(atRate: self.preferredSpeed)
            }
            self.synchronizeStatus()
        }

        guard boundedSeconds > 0 else {
            finishInitialStart()
            return
        }

        state.status = .buffering
        let target = CMTime(seconds: boundedSeconds, preferredTimescale: 600)
        let tolerance = CMTime(seconds: 0.25, preferredTimescale: 600)
        player.seek(to: target, toleranceBefore: tolerance, toleranceAfter: tolerance) { finished in
            guard finished else { return }
            Task { @MainActor in finishInitialStart() }
        }
    }

    private func logPlaybackFailure(_ item: AVPlayerItem?) {
        guard let item else { return }
        if let error = item.error as NSError? {
            print(
                "SnowPlayEngine AVPlayerItem failed: \(error.domain) " +
                "\(error.code) \(error.localizedDescription)"
            )
        }
        item.errorLog()?.events.forEach { event in
            print(
                "SnowPlayEngine AVPlayer error log: status=\(event.errorStatusCode) " +
                "domain=\(event.errorDomain) comment=\(event.errorComment ?? "n/a") " +
                "uri=\(event.uri ?? "n/a")"
            )
        }
    }

    private func loadMediaOptions(for item: AVPlayerItem) {
        mediaOptionsTask?.cancel()
        mediaOptionsTask = Task { [weak self, weak item] in
            guard let self, let item else { return }
            let audible = try? await item.asset.loadMediaSelectionGroup(for: .audible)
            let legible = try? await item.asset.loadMediaSelectionGroup(for: .legible)
            guard !Task.isCancelled, item === self.player.currentItem else { return }
            self.audioGroup = audible
            self.subtitleGroup = legible
            self.audioOptions = Dictionary(uniqueKeysWithValues: (audible?.options ?? []).enumerated().map {
                ("audio:\($0.offset)", $0.element)
            })
            self.subtitleOptions = Dictionary(uniqueKeysWithValues: (legible?.options ?? []).enumerated().map {
                ("subtitle:\($0.offset)", $0.element)
            })
            self.synchronizeMediaSelections()
            self.state.tracksReady = true
        }
    }

    private func synchronizeMediaSelections() {
        guard let item = player.currentItem else { return }
        let selectedAudio = audioGroup.flatMap { item.currentMediaSelection.selectedMediaOption(in: $0) }
        let selectedSubtitle = subtitleGroup.flatMap { item.currentMediaSelection.selectedMediaOption(in: $0) }
        state.audioTracks = audioOptions.sorted { $0.key < $1.key }.map { id, option in
            NativeMediaTrack(
                id: id,
                label: option.displayName,
                details: option.extendedLanguageTag ?? "Embedded audio",
                isSelected: selectedAudio?.isEqual(option) == true
            )
        }
        state.subtitleTracks = subtitleOptions.sorted { $0.key < $1.key }.map { id, option in
            NativeMediaTrack(
                id: id,
                label: option.displayName,
                details: option.extendedLanguageTag ?? "Embedded subtitle",
                isSelected: selectedSubtitle?.isEqual(option) == true
            )
        }
    }

    private func synchronizeStatus() {
        guard state.status != .error && state.status != .ended else { return }
        switch player.timeControlStatus {
        case .playing:
            state.status = .playing
        case .waitingToPlayAtSpecifiedRate:
            state.status = .buffering
        case .paused:
            state.status = player.currentItem?.status == .readyToPlay ? .paused : .loading
        @unknown default:
            state.status = .idle
        }
    }

    private func synchronizeProgress() {
        let position = player.currentTime().seconds
        let duration = player.currentItem?.duration.seconds ?? 0
        let buffered = player.currentItem?.loadedTimeRanges.last?.timeRangeValue.end.seconds ?? 0
        state.positionMs = position.isFinite ? Int64(max(position, 0) * 1_000) : 0
        state.durationMs = duration.isFinite ? Int64(max(duration, 0) * 1_000) : 0
        state.bufferedPositionMs = buffered.isFinite ? Int64(max(buffered, 0) * 1_000) : 0
        state.videoSize = player.currentItem?.presentationSize ?? .zero
        state.playbackSpeed = preferredSpeed
    }
}
