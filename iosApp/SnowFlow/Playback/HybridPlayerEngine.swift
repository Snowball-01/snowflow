import AVFoundation
import Combine
import Foundation
import Shared

/// Native-first player. AVPlayer handles the efficient Apple-supported path;
/// MobileVLCKit is selected only for known unsupported containers/codecs or as
/// a recovery path after AVPlayer rejects a source.
@MainActor
final class HybridPlayerEngine: ObservableObject, PlayerController {
    let nativeEngine = AVPlayerEngine()
    let compatibilityEngine = VLCPlayerEngine()

    var player: AVPlayer { nativeEngine.player }
    @Published private(set) var state = NativePlayerState()
    @Published private(set) var usesCompatibilityEngine = false

    private var nativeCancellable: AnyCancellable?
    private var compatibilityCancellable: AnyCancellable?
    private var lastRequest: (media: PlayableMedia, position: Int64, autoplay: Bool, speed: Float)?
    private var requestedVideoEnabled = true
    private var requestedRepeatMode: NativeRepeatMode = .off
    private var hasAttemptedCompatibilityRecovery = false
    private var nativeStartupWatchdog: Task<Void, Never>?
    private var loadIdentifier = UUID()

    init() {
        nativeCancellable = nativeEngine.$state.sink { [weak self] newState in
            guard let self, !self.usesCompatibilityEngine else { return }
            if newState.status == .error,
               !self.hasAttemptedCompatibilityRecovery,
               let request = self.lastRequest {
                self.startCompatibilityEngine(
                    media: request.media,
                    position: max(newState.positionMs, request.position),
                    autoplay: request.autoplay,
                    speed: request.speed
                )
            } else {
                self.state = newState
                if newState.status == .playing || newState.status == .paused || newState.status == .ended {
                    self.nativeStartupWatchdog?.cancel()
                    self.nativeStartupWatchdog = nil
                }
            }
        }
        compatibilityCancellable = compatibilityEngine.$state.sink { [weak self] newState in
            guard let self, self.usesCompatibilityEngine else { return }
            self.state = newState
        }
    }

    var supportsPictureInPicture: Bool { !usesCompatibilityEngine && state.videoEnabled }

    func load(media: PlayableMedia, startPositionMs: Int64, autoplay: Bool, speed: Float) {
        nativeStartupWatchdog?.cancel()
        loadIdentifier = UUID()
        lastRequest = (media, startPositionMs, autoplay, speed)
        hasAttemptedCompatibilityRecovery = false
        if Self.requiresCompatibilityEngine(media.uri) {
            startCompatibilityEngine(
                media: media,
                position: startPositionMs,
                autoplay: autoplay,
                speed: speed
            )
        } else {
            compatibilityEngine.stopForSourceChange()
            usesCompatibilityEngine = false
            nativeEngine.setRepeatMode(requestedRepeatMode)
            nativeEngine.setVideoEnabled(requestedVideoEnabled)
            nativeEngine.load(
                media: media,
                startPositionMs: startPositionMs,
                autoplay: autoplay,
                speed: speed
            )
            startNativeStartupWatchdog(for: loadIdentifier)
        }
    }

    func play() {
        updateLastRequest { $0.autoplay = true }
        active.play()
    }

    func pause() {
        updateLastRequest { $0.autoplay = false }
        active.pause()
    }
    func togglePlayPause() { state.isPlaying ? pause() : play() }
    func seek(to positionMs: Int64) {
        updateLastRequest { $0.position = max(positionMs, 0) }
        active.seek(to: positionMs)
    }

    func setSpeed(_ speed: Float) {
        updateLastRequest { $0.speed = speed }
        active.setSpeed(speed)
    }

    func setRepeatMode(_ mode: NativeRepeatMode) {
        requestedRepeatMode = mode
        active.setRepeatMode(mode)
    }

    func setVideoEnabled(_ enabled: Bool) {
        requestedVideoEnabled = enabled
        active.setVideoEnabled(enabled)
    }

    func selectAudioTrack(_ id: String) { active.selectAudioTrack(id) }
    func selectSubtitleTrack(_ id: String?) { active.selectSubtitleTrack(id) }
    func retry() { active.retry() }

    func release() {
        nativeStartupWatchdog?.cancel()
        nativeStartupWatchdog = nil
        nativeCancellable?.cancel()
        compatibilityCancellable?.cancel()
        nativeEngine.release()
        compatibilityEngine.release()
    }

    private var active: ActivePlayerEngine {
        usesCompatibilityEngine ? .compatibility(compatibilityEngine) : .native(nativeEngine)
    }

    private func startCompatibilityEngine(
        media: PlayableMedia,
        position: Int64,
        autoplay: Bool,
        speed: Float
    ) {
        nativeStartupWatchdog?.cancel()
        nativeStartupWatchdog = nil
        hasAttemptedCompatibilityRecovery = true
        nativeEngine.pause()
        usesCompatibilityEngine = true
        compatibilityEngine.setRepeatMode(requestedRepeatMode)
        compatibilityEngine.load(
            media: media,
            startPositionMs: position,
            autoplay: autoplay,
            speed: speed
        )
        compatibilityEngine.setVideoEnabled(requestedVideoEnabled)
    }

    private static func requiresCompatibilityEngine(_ storedURI: String) -> Bool {
        guard let url = resolveMediaURL(storedURI) else { return false }
        let compatibilitySchemes: Set<String> = [
            "rtsp", "rtsps", "rtmp", "rtmps", "rtp", "udp", "smb", "ftp", "sftp"
        ]
        if let scheme = url.scheme?.lowercased(), compatibilitySchemes.contains(scheme) {
            return true
        }

        // AVPlayer remains the fast, power-efficient path for MOV/MP4/HLS and
        // other Apple media. Route formats outside that set directly to VLC so
        // an MKV/DASH/transport stream never fails visibly before recovery.
        let compatibilityExtensions: Set<String> = [
            "mkv", "webm", "avi", "divx", "flv", "wmv", "asf", "vob",
            "mpg", "mpeg", "mpegts", "mts", "m2ts", "ts", "ogv", "ogg",
            "oga", "opus", "flac", "mpd", "ism", "isml"
        ]
        return compatibilityExtensions.contains(url.pathExtension.lowercased())
    }

    private func startNativeStartupWatchdog(for identifier: UUID) {
        nativeStartupWatchdog?.cancel()
        nativeStartupWatchdog = Task { [weak self] in
            try? await Task.sleep(for: .seconds(15))
            guard !Task.isCancelled, let self,
                  self.loadIdentifier == identifier,
                  !self.usesCompatibilityEngine,
                  !self.hasAttemptedCompatibilityRecovery,
                  self.state.status == .loading || self.state.status == .buffering,
                  let request = self.lastRequest else { return }
            self.startCompatibilityEngine(
                media: request.media,
                position: max(self.state.positionMs, request.position),
                autoplay: request.autoplay,
                speed: request.speed
            )
        }
    }

    private func updateLastRequest(
        _ update: (inout (media: PlayableMedia, position: Int64, autoplay: Bool, speed: Float)) -> Void
    ) {
        guard var request = lastRequest else { return }
        update(&request)
        lastRequest = request
    }
}

@MainActor
private enum ActivePlayerEngine {
    case native(AVPlayerEngine)
    case compatibility(VLCPlayerEngine)

    func play() { switch self { case .native(let e): e.play(); case .compatibility(let e): e.play() } }
    func pause() { switch self { case .native(let e): e.pause(); case .compatibility(let e): e.pause() } }
    func togglePlayPause() { switch self { case .native(let e): e.togglePlayPause(); case .compatibility(let e): e.togglePlayPause() } }
    func seek(to value: Int64) { switch self { case .native(let e): e.seek(to: value); case .compatibility(let e): e.seek(to: value) } }
    func setSpeed(_ value: Float) { switch self { case .native(let e): e.setSpeed(value); case .compatibility(let e): e.setSpeed(value) } }
    func setRepeatMode(_ value: NativeRepeatMode) { switch self { case .native(let e): e.setRepeatMode(value); case .compatibility(let e): e.setRepeatMode(value) } }
    func setVideoEnabled(_ value: Bool) { switch self { case .native(let e): e.setVideoEnabled(value); case .compatibility(let e): e.setVideoEnabled(value) } }
    func selectAudioTrack(_ id: String) { switch self { case .native(let e): e.selectAudioTrack(id); case .compatibility(let e): e.selectAudioTrack(id) } }
    func selectSubtitleTrack(_ id: String?) { switch self { case .native(let e): e.selectSubtitleTrack(id); case .compatibility(let e): e.selectSubtitleTrack(id) } }
    func retry() { switch self { case .native(let e): e.retry(); case .compatibility(let e): e.retry() } }
}
