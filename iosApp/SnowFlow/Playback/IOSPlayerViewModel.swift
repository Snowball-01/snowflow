import Combine
import Foundation
import MediaPlayer
import Shared
import UIKit

@MainActor
final class IOSPlayerViewModel: ObservableObject {
    struct ABRepeatState {
        var pointAMs: Int64?
        var pointBMs: Int64?
    }

    let engine = HybridPlayerEngine()
    let media: PlayableMedia

    @Published private(set) var state: NativePlayerState
    @Published var controlsVisible = true
    @Published var notice: String?
    @Published private(set) var sleepTimerRemainingMs: Int64?
    @Published private(set) var abRepeat = ABRepeatState()

    private weak var appModel: AppModel?
    private var cancellable: AnyCancellable?
    private var autoHideTask: Task<Void, Never>?
    private var persistenceTask: Task<Void, Never>?
    private var sleepTimerTask: Task<Void, Never>?
    private var wasPlaying = false
    private var remoteCommandTargets: [(command: MPRemoteCommand, target: Any)] = []
    private var interruptionObserver: NSObjectProtocol?
    private var shouldResumeAfterInterruption = false
    private var lastNowPlayingSecond: Int64 = -1
    private var lastNowPlayingState: NativePlaybackStatus = .idle

    init(media: PlayableMedia, appModel: AppModel) {
        self.media = media
        self.appModel = appModel
        self.state = engine.state
        cancellable = engine.$state.sink { [weak self] state in
            guard let self else { return }
            self.state = state
            self.updateNowPlayingInfo(state)
            if state.isPlaying != self.wasPlaying {
                self.wasPlaying = state.isPlaying
                state.isPlaying ? self.scheduleAutoHide() : self.showControls()
            }
            if state.status == .ended { self.saveProgress() }
            if let pointA = self.abRepeat.pointAMs,
               let pointB = self.abRepeat.pointBMs,
               state.isPlaying,
               state.positionMs >= pointB {
                self.engine.seek(to: pointA)
            }
        }
        let settings = appModel.settings
        engine.load(
            media: media,
            startPositionMs: appModel.resumePosition(for: media),
            autoplay: true,
            speed: settings.defaultPlaybackSpeed
        )
        configureRemoteCommands()
        configureAudioInterruptions()
        startPersistence()
    }

    func togglePlayPause() {
        engine.togglePlayPause()
        interacted()
    }

    func seek(to value: Int64) {
        engine.seek(to: value)
        interacted()
    }

    func seekForward() {
        let seconds = Int64(appModel?.settings.seekDurationSeconds ?? 10)
        seek(to: state.positionMs + seconds * 1_000)
    }

    func seekBackward() {
        let seconds = Int64(appModel?.settings.seekDurationSeconds ?? 10)
        seek(to: state.positionMs - seconds * 1_000)
    }

    func setSpeed(_ speed: Float) {
        engine.setSpeed(speed)
        appModel?.setSpeed(speed)
        interacted()
    }

    func setRepeatMode(_ mode: NativeRepeatMode) {
        engine.setRepeatMode(mode)
        interacted()
    }

    func setVideoEnabled(_ enabled: Bool) {
        engine.setVideoEnabled(enabled)
        interacted()
    }

    func selectAudioTrack(_ id: String) {
        engine.selectAudioTrack(id)
        interacted()
    }

    func selectSubtitleTrack(_ id: String?) {
        engine.selectSubtitleTrack(id)
        interacted()
    }

    func setSleepTimer(minutes: Int?) {
        sleepTimerTask?.cancel()
        guard let minutes else {
            sleepTimerRemainingMs = nil
            return
        }
        let end = Date().addingTimeInterval(Double(minutes * 60))
        sleepTimerTask = Task { [weak self] in
            while !Task.isCancelled {
                let remaining = max(Int64(end.timeIntervalSinceNow * 1_000), 0)
                self?.sleepTimerRemainingMs = remaining
                if remaining == 0 {
                    self?.engine.pause()
                    self?.saveProgress()
                    self?.sleepTimerRemainingMs = nil
                    return
                }
                try? await Task.sleep(for: .seconds(1))
            }
        }
        interacted()
    }

    func setABPointA() {
        abRepeat = ABRepeatState(pointAMs: state.positionMs, pointBMs: nil)
        interacted()
    }

    @discardableResult
    func setABPointB() -> Bool {
        guard let pointA = abRepeat.pointAMs, state.positionMs > pointA + 1_000 else { return false }
        abRepeat = ABRepeatState(pointAMs: pointA, pointBMs: state.positionMs)
        interacted()
        return true
    }

    func clearABRepeat() {
        abRepeat = ABRepeatState()
        interacted()
    }

    func toggleControls() {
        controlsVisible.toggle()
        controlsVisible ? scheduleAutoHide() : autoHideTask?.cancel()
    }

    func setControlsVisible(_ visible: Bool) {
        autoHideTask?.cancel()
        controlsVisible = visible
        if visible, state.isPlaying { scheduleAutoHide() }
    }

    func beginInteraction() {
        autoHideTask?.cancel()
        controlsVisible = true
    }

    func endInteraction() {
        if state.isPlaying { scheduleAutoHide() }
    }

    func showUnavailable(_ feature: String) {
        notice = "\(feature) is not available yet"
        Task {
            try? await Task.sleep(for: .seconds(2))
            if notice?.hasPrefix(feature) == true { notice = nil }
        }
    }

    func pauseAndSave() {
        engine.pause()
        saveProgress()
    }

    func saveProgress() {
        appModel?.updateProgress(media: media, positionMs: state.positionMs, durationMs: state.durationMs)
    }

    func release() {
        saveProgress()
        autoHideTask?.cancel()
        persistenceTask?.cancel()
        sleepTimerTask?.cancel()
        cancellable?.cancel()
        remoteCommandTargets.forEach { $0.command.removeTarget($0.target) }
        remoteCommandTargets.removeAll()
        if let interruptionObserver {
            NotificationCenter.default.removeObserver(interruptionObserver)
            self.interruptionObserver = nil
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        UIApplication.shared.endReceivingRemoteControlEvents()
        engine.release()
    }

    private func configureRemoteCommands() {
        UIApplication.shared.beginReceivingRemoteControlEvents()
        let commands = MPRemoteCommandCenter.shared()
        commands.playCommand.isEnabled = true
        commands.pauseCommand.isEnabled = true
        commands.togglePlayPauseCommand.isEnabled = true
        commands.skipForwardCommand.isEnabled = true
        commands.skipBackwardCommand.isEnabled = true
        commands.skipForwardCommand.preferredIntervals = [10]
        commands.skipBackwardCommand.preferredIntervals = [10]
        commands.changePlaybackPositionCommand.isEnabled = true
        commands.changePlaybackRateCommand.isEnabled = true
        commands.changePlaybackRateCommand.supportedPlaybackRates = [0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2]

        addRemoteTarget(commands.playCommand) { [weak self] in self?.engine.play() }
        addRemoteTarget(commands.pauseCommand) { [weak self] in self?.engine.pause() }
        addRemoteTarget(commands.togglePlayPauseCommand) { [weak self] in self?.togglePlayPause() }
        addRemoteTarget(commands.skipForwardCommand) { [weak self] in self?.seekForward() }
        addRemoteTarget(commands.skipBackwardCommand) { [weak self] in self?.seekBackward() }

        let seekTarget = commands.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            Task { @MainActor [weak self] in self?.seek(to: Int64(max(event.positionTime, 0) * 1_000)) }
            return .success
        }
        remoteCommandTargets.append((commands.changePlaybackPositionCommand, seekTarget))

        let rateTarget = commands.changePlaybackRateCommand.addTarget { [weak self] event in
            guard let event = event as? MPChangePlaybackRateCommandEvent else { return .commandFailed }
            Task { @MainActor [weak self] in self?.setSpeed(event.playbackRate) }
            return .success
        }
        remoteCommandTargets.append((commands.changePlaybackRateCommand, rateTarget))
    }

    private func addRemoteTarget(_ command: MPRemoteCommand, action: @escaping @MainActor () -> Void) {
        let target = command.addTarget { _ in
            Task { @MainActor in action() }
            return .success
        }
        remoteCommandTargets.append((command, target))
    }

    private func updateNowPlayingInfo(_ state: NativePlayerState) {
        let second = state.positionMs / 1_000
        guard second != lastNowPlayingSecond || state.status != lastNowPlayingState else { return }
        lastNowPlayingSecond = second
        lastNowPlayingState = state.status

        var info = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
        info[MPMediaItemPropertyTitle] = media.title
        info[MPMediaItemPropertyMediaType] = MPMediaType.anyVideo.rawValue
        info[MPNowPlayingInfoPropertyExternalContentIdentifier] = media.id
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = Double(state.positionMs) / 1_000
        info[MPNowPlayingInfoPropertyPlaybackRate] = state.isPlaying ? Double(state.playbackSpeed) : 0
        if state.durationMs > 0 {
            info[MPMediaItemPropertyPlaybackDuration] = Double(state.durationMs) / 1_000
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    private func configureAudioInterruptions() {
        interruptionObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: AVAudioSession.sharedInstance(),
            queue: .main
        ) { [weak self] notification in
            Task { @MainActor [weak self] in self?.handleAudioInterruption(notification) }
        }
    }

    private func handleAudioInterruption(_ notification: Notification) {
        guard let rawType = notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
              let type = AVAudioSession.InterruptionType(rawValue: rawType) else { return }
        switch type {
        case .began:
            shouldResumeAfterInterruption = state.isPlaying
            engine.pause()
            saveProgress()
        case .ended:
            let rawOptions = notification.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
            let options = AVAudioSession.InterruptionOptions(rawValue: rawOptions)
            if shouldResumeAfterInterruption && options.contains(.shouldResume) {
                try? AVAudioSession.sharedInstance().setActive(true)
                engine.play()
            }
            shouldResumeAfterInterruption = false
        @unknown default:
            shouldResumeAfterInterruption = false
        }
    }

    private func interacted() {
        showControls()
        if state.isPlaying { scheduleAutoHide() }
    }

    private func showControls() {
        controlsVisible = true
        autoHideTask?.cancel()
    }

    private func scheduleAutoHide() {
        autoHideTask?.cancel()
        guard appModel?.settings.autoHidePlayerControls == true else { return }
        autoHideTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(3.5))
            guard !Task.isCancelled, self?.state.isPlaying == true else { return }
            self?.controlsVisible = false
        }
    }

    private func startPersistence() {
        persistenceTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(5))
                if !Task.isCancelled { self?.saveProgress() }
            }
        }
    }
}
