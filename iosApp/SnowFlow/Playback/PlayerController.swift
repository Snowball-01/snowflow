import AVFoundation
import Shared

enum NativePlaybackStatus {
    case idle
    case loading
    case buffering
    case playing
    case paused
    case ended
    case error
}

enum NativeRepeatMode: String, CaseIterable, Identifiable {
    case off
    case one
    case all

    var id: String { rawValue }
    var title: String {
        switch self {
        case .off: "Off"
        case .one: "Repeat one"
        case .all: "Repeat all"
        }
    }
}

struct NativeMediaTrack: Identifiable {
    let id: String
    let label: String
    let details: String
    let isSelected: Bool
}

struct NativePlayerError {
    let title: String
    let message: String

    static let playback = NativePlayerError(
        title: "Unable to play this media",
        message: "SnowFlow couldn't open this file or stream."
    )
    static let inaccessible = NativePlayerError(
        title: "File unavailable",
        message: "SnowFlow could not access this file."
    )
}

struct NativePlayerState {
    var media: PlayableMedia?
    var status: NativePlaybackStatus = .idle
    var durationMs: Int64 = 0
    var positionMs: Int64 = 0
    var bufferedPositionMs: Int64 = 0
    var playbackSpeed: Float = 1
    var repeatMode: NativeRepeatMode = .off
    var videoEnabled = true
    var videoSize: CGSize = .zero
    var audioTracks: [NativeMediaTrack] = []
    var subtitleTracks: [NativeMediaTrack] = []
    var tracksReady = false
    var error: NativePlayerError?

    var isPlaying: Bool { status == .playing }
}

@MainActor
protocol PlayerController: AnyObject {
    var player: AVPlayer { get }
    var state: NativePlayerState { get }

    func load(media: PlayableMedia, startPositionMs: Int64, autoplay: Bool, speed: Float)
    func play()
    func pause()
    func togglePlayPause()
    func seek(to positionMs: Int64)
    func setSpeed(_ speed: Float)
    func setRepeatMode(_ mode: NativeRepeatMode)
    func setVideoEnabled(_ enabled: Bool)
    func selectAudioTrack(_ id: String)
    func selectSubtitleTrack(_ id: String?)
    func retry()
    func release()
}
