import AVFoundation
import AVKit
import Shared
import SwiftUI

private enum PlayerSheet: String, Identifiable {
    case options, speed, sleep, repeatMode, jump, info, tracks
    var id: String { rawValue }
}

private enum MediaTrackKind: String, CaseIterable, Identifiable {
    case audio = "Audio"
    case subtitles = "Subtitles"
    var id: String { rawValue }
}

struct PlayerScreen: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var model: IOSPlayerViewModel
    @StateObject private var previewProvider: IOSSeekPreviewProvider
    @ObservedObject private var appModel: AppModel
    @State private var activeSheet: PlayerSheet?
    @State private var sliderPosition: Double?
    @State private var fillVideo = false
    @State private var controlsLocked = false
    @State private var unlockVisible = false
    @State private var gestureFeedback: PlayerGestureNotice?
    @State private var pictureInPictureRequestID = 0
    @State private var pictureInPictureRequested = false
    @State private var pictureInPictureActive = false
    @State private var preferredTrackKind: MediaTrackKind = .audio

    init(media: PlayableMedia, appModel: AppModel) {
        self.appModel = appModel
        _model = StateObject(wrappedValue: IOSPlayerViewModel(media: media, appModel: appModel))
        _previewProvider = StateObject(wrappedValue: IOSSeekPreviewProvider(source: media.uri))
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if model.state.videoEnabled {
                if model.engine.usesCompatibilityEngine {
                    VLCPlayerLayerView(
                        engine: model.engine.compatibilityEngine,
                        fillVideo: fillVideo
                    )
                    .ignoresSafeArea()
                } else {
                    PlayerLayerView(
                        player: model.engine.player,
                        fillVideo: fillVideo,
                        pictureInPictureRequestID: pictureInPictureRequestID,
                        onPictureInPictureActiveChanged: { active in
                            pictureInPictureActive = active
                            pictureInPictureRequested = active
                            if active {
                                model.setControlsVisible(false)
                                model.saveProgress()
                            }
                        }
                    )
                    .ignoresSafeArea()
                }
            } else {
                AudioOnlyView(title: model.media.title)
            }

            PlayerGestureView(
                gesturesEnabled: !controlsLocked,
                onSingleTap: {
                    if controlsLocked {
                        unlockVisible.toggle()
                    } else {
                        model.toggleControls()
                    }
                },
                onDoubleTapLeft: { if !controlsLocked { model.seekBackward() } },
                onDoubleTapRight: { if !controlsLocked { model.seekForward() } },
                onGestureFeedback: { label, progress in
                    guard !controlsLocked else { return }
                    showGestureFeedback(label, progress: progress)
                }
            )
            .ignoresSafeArea()

            if model.state.status == .loading || model.state.status == .buffering {
                ProgressView().tint(.white).controlSize(.large)
            }

            if model.controlsVisible && !controlsLocked && model.state.status != .error {
                controls
                    .transition(.opacity.combined(with: .scale(scale: 0.99)))
            }

            if model.state.status == .error { errorOverlay }

            if controlsLocked && unlockVisible {
                HStack {
                    Button {
                        controlsLocked = false
                        unlockVisible = false
                        model.setControlsVisible(true)
                        impact()
                    } label: {
                        Label("Unlock controls", systemImage: "lock.open.fill")
                            .font(.subheadline.bold())
                            .padding(.horizontal, 16)
                            .padding(.vertical, 12)
                            .background(.black.opacity(0.82), in: Capsule())
                    }
                    .foregroundStyle(.white)
                    Spacer()
                }
                .padding(.leading, 18)
                .transition(.move(edge: .leading).combined(with: .opacity))
            }

            if let feedback = gestureFeedback {
                GestureNoticeView(notice: feedback)
                    .transition(.scale(scale: 0.86).combined(with: .opacity))
            }

            if let notice = model.notice {
                VStack {
                    Spacer()
                    Text(notice)
                        .font(.subheadline)
                        .foregroundStyle(.white)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(.black.opacity(0.8), in: RoundedRectangle(cornerRadius: 14))
                        .padding(.bottom, 28)
                }
                .transition(.opacity)
            }
        }
        .statusBarHidden(!model.controlsVisible || controlsLocked)
        .animation(.easeOut(duration: 0.2), value: model.controlsVisible)
        .animation(.easeOut(duration: 0.2), value: unlockVisible)
        .animation(.easeOut(duration: 0.16), value: gestureFeedback)
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            case .active:
                if !pictureInPictureActive { pictureInPictureRequested = false }
            case .inactive, .background:
                if !appModel.settings.backgroundPlayback, !pictureInPictureActive {
                    model.pauseAndSave()
                } else if model.state.isPlaying,
                   model.engine.supportsPictureInPicture,
                   AVPictureInPictureController.isPictureInPictureSupported() {
                    if !pictureInPictureRequested && !pictureInPictureActive {
                        pictureInPictureRequested = true
                        pictureInPictureRequestID += 1
                    }
                    model.saveProgress()
                } else if !pictureInPictureActive {
                    // Audio-only playback and MobileVLCKit compatibility
                    // streams keep playing with lock-screen controls. Native
                    // video uses system PiP whenever the device supports it.
                    model.saveProgress()
                }
            @unknown default:
                break
            }
        }
        .onDisappear { model.release() }
        .sheet(item: $activeSheet) { sheet in
            sheetContent(sheet)
                .presentationDetents(sheet == .options ? [.large] : [.medium, .large])
                .presentationDragIndicator(.visible)
        }
    }

    private var controls: some View {
        ZStack {
            Color.black.opacity(0.44).ignoresSafeArea()
            VStack(spacing: 0) {
                HStack(spacing: 12) {
                    Button {
                        model.saveProgress()
                        dismiss()
                    } label: {
                        Image(systemName: "chevron.backward")
                            .font(.title3.weight(.semibold))
                            .frame(width: 40, height: 40)
                    }
                    Text(model.media.title)
                        .font(.headline)
                        .lineLimit(1)
                    Spacer()
                    Button { activeSheet = .options } label: {
                        Image(systemName: "ellipsis")
                            .font(.title3.weight(.semibold))
                            .frame(width: 40, height: 40)
                    }
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 14)
                .padding(.top, 8)

                Spacer()

                HStack(spacing: 42) {
                    PlayerCircleButton(systemName: "gobackward.10", action: model.seekBackward)
                    Button {
                        model.togglePlayPause()
                        impact()
                    } label: {
                        Image(systemName: model.state.status == .ended
                            ? "arrow.counterclockwise"
                            : (model.state.isPlaying ? "pause.fill" : "play.fill"))
                            .font(.system(size: 36, weight: .semibold))
                            .frame(width: 74, height: 74)
                            .background(.white.opacity(0.17), in: Circle())
                    }
                    PlayerCircleButton(systemName: "goforward.10", action: model.seekForward)
                }
                .foregroundStyle(.white)

                Spacer()

                VStack(spacing: 4) {
                    if sliderPosition != nil {
                        SeekPreviewView(
                            image: previewProvider.image,
                            failed: previewProvider.failed
                        )
                        .transition(.scale(scale: 0.92).combined(with: .opacity))
                    }

                    HStack {
                        Text(formattedDuration(milliseconds: currentSliderMilliseconds))
                            .font(.caption.monospacedDigit().weight(.medium))
                        Spacer()
                        Text(formattedDuration(milliseconds: model.state.durationMs))
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(.white.opacity(0.78))
                    }

                    ModernSeekBar(
                        positionMs: currentSliderMilliseconds,
                        bufferedPositionMs: model.state.bufferedPositionMs,
                        durationMs: model.state.durationMs,
                        onChanged: { value in
                            if sliderPosition == nil { model.beginInteraction() }
                            sliderPosition = Double(value)
                            previewProvider.request(positionMs: value)
                        },
                        onFinished: {
                            if let sliderPosition { model.seek(to: Int64(sliderPosition)) }
                            sliderPosition = nil
                            previewProvider.clearVisibleImage()
                            model.endInteraction()
                        }
                    )

                    HStack {
                        Button { activeSheet = .speed } label: {
                            Text("\(model.state.playbackSpeed, specifier: "%g")x")
                                .font(.subheadline.bold())
                                .frame(minWidth: 48)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 8)
                                .background(.white.opacity(0.14), in: Capsule())
                        }
                        Spacer()
                        PlayerToolbarButton(
                            systemName: "captions.bubble",
                            selected: model.state.subtitleTracks.contains(where: \.isSelected)
                        ) {
                            preferredTrackKind = .subtitles
                            activeSheet = .tracks
                        }
                        PlayerToolbarButton(
                            systemName: "waveform",
                            selected: model.state.audioTracks.count > 1
                        ) {
                            preferredTrackKind = .audio
                            activeSheet = .tracks
                        }
                        PlayerToolbarButton(
                            systemName: fillVideo ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right"
                        ) {
                            fillVideo.toggle()
                            impact()
                        }
                    }
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 18)
                .padding(.bottom, 10)
            }
        }
    }

    @ViewBuilder
    private func sheetContent(_ sheet: PlayerSheet) -> some View {
        switch sheet {
        case .options:
            PlayerOptionsView(
                state: model.state,
                sleepRemainingMs: model.sleepTimerRemainingMs,
                abRepeat: model.abRepeat,
                pictureInPictureSupported: model.engine.supportsPictureInPicture && AVPictureInPictureController.isPictureInPictureSupported(),
                backgroundPlaybackEnabled: appModel.settings.backgroundPlayback,
                onOpen: { activeSheet = $0 },
                onLock: lockControls,
                onToggleAudioOnly: toggleAudioOnly,
                onToggleBackgroundPlayback: toggleBackgroundPlayback,
                onPictureInPicture: startPictureInPicture,
                onABRepeat: updateABRepeat
            )
        case .speed:
            PlayerChoiceList(
                title: "Playback speed",
                subtitle: "Choose a comfortable playback rate.",
                choices: [Float(0.25), 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2].map {
                    PlayerChoice(id: String($0), title: "\(String(format: "%g", $0))x")
                },
                selectedID: String(model.state.playbackSpeed)
            ) { id in
                if let speed = Float(id) { model.setSpeed(speed) }
                activeSheet = nil
            }
        case .sleep:
            PlayerChoiceList(
                title: "Sleep timer",
                subtitle: "Playback pauses automatically when the timer ends.",
                choices: [
                    PlayerChoice(id: "off", title: "Off"),
                    PlayerChoice(id: "15", title: "15 minutes"),
                    PlayerChoice(id: "30", title: "30 minutes"),
                    PlayerChoice(id: "45", title: "45 minutes"),
                    PlayerChoice(id: "60", title: "1 hour")
                ],
                selectedID: model.sleepTimerRemainingMs == nil ? "off" : nil
            ) { id in
                model.setSleepTimer(minutes: Int(id))
                activeSheet = nil
            }
        case .repeatMode:
            PlayerChoiceList(
                title: "Repeat mode",
                subtitle: "Control what happens when playback reaches the end.",
                choices: NativeRepeatMode.allCases.map { PlayerChoice(id: $0.rawValue, title: $0.title) },
                selectedID: model.state.repeatMode.rawValue
            ) { id in
                if let mode = NativeRepeatMode(rawValue: id) { model.setRepeatMode(mode) }
                activeSheet = nil
            }
        case .jump:
            JumpToTimeView(durationMs: model.state.durationMs) { target in
                model.seek(to: target)
                activeSheet = nil
            }
        case .info:
            MediaInfoView(state: model.state)
        case .tracks:
            AudioSubtitleTracksView(
                state: model.state,
                selectedKind: $preferredTrackKind,
                onSelectAudio: model.selectAudioTrack,
                onSelectSubtitle: model.selectSubtitleTrack
            )
        }
    }

    private var errorOverlay: some View {
        VStack(spacing: 12) {
            Text(model.state.error?.title ?? "Unable to play this media").font(.title2.bold())
            Text(model.state.error?.message ?? "SnowFlow couldn't open this file or stream.")
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            HStack(spacing: 12) {
                Button("Retry") { model.engine.retry() }.buttonStyle(.borderedProminent)
                Button("Go back") { dismiss() }.buttonStyle(.bordered)
            }
            .padding(.top, 8)
        }
        .foregroundStyle(.white)
        .padding(28)
    }

    private var currentSliderMilliseconds: Int64 {
        sliderPosition.map(Int64.init) ?? model.state.positionMs
    }

    private func lockControls() {
        activeSheet = nil
        controlsLocked = true
        unlockVisible = true
        model.setControlsVisible(false)
        showGestureFeedback("Controls locked", progress: nil)
        impact()
    }

    private func toggleAudioOnly() {
        let enablingVideo = !model.state.videoEnabled
        model.setVideoEnabled(enablingVideo)
        activeSheet = nil
        showGestureFeedback(enablingVideo ? "Video restored" : "Playing as audio", progress: nil)
        impact()
    }

    private func toggleBackgroundPlayback() {
        let enabled = !appModel.settings.backgroundPlayback
        appModel.setBackgroundPlayback(enabled)
        activeSheet = nil
        showGestureFeedback(enabled ? "Background playback enabled" : "Background playback disabled", progress: nil)
        impact()
    }

    private func startPictureInPicture() {
        guard model.engine.supportsPictureInPicture,
              AVPictureInPictureController.isPictureInPictureSupported() else { return }
        activeSheet = nil
        pictureInPictureRequested = true
        pictureInPictureRequestID += 1
        model.setControlsVisible(false)
    }

    private func updateABRepeat() {
        activeSheet = nil
        if model.abRepeat.pointAMs == nil {
            model.setABPointA()
            showGestureFeedback("A set at \(formattedDuration(milliseconds: model.state.positionMs))", progress: nil)
        } else if model.abRepeat.pointBMs == nil {
            showGestureFeedback(model.setABPointB() ? "A–B repeat active" : "Move at least 1 second past A", progress: nil)
        } else {
            model.clearABRepeat()
            showGestureFeedback("A–B repeat off", progress: nil)
        }
        impact()
    }

    private func showGestureFeedback(_ label: String, progress: Double?) {
        let notice = PlayerGestureNotice(label: label, progress: progress)
        gestureFeedback = notice
        Task {
            try? await Task.sleep(for: .milliseconds(900))
            if gestureFeedback?.id == notice.id { gestureFeedback = nil }
        }
    }

    private func impact() {
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
}

private struct PlayerCircleButton: View {
    let systemName: String
    let action: () -> Void
    var body: some View {
        Button {
            action()
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
        } label: {
            Image(systemName: systemName)
                .font(.system(size: 30, weight: .semibold))
                .frame(width: 64, height: 64)
                .contentShape(Circle())
        }
    }
}

private struct PlayerToolbarButton: View {
    let systemName: String
    var selected = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: systemName)
                .foregroundStyle(selected ? Color.accentColor : .white)
                .frame(width: 46, height: 38)
        }
    }
}

private struct ModernSeekBar: View {
    let positionMs: Int64
    let bufferedPositionMs: Int64
    let durationMs: Int64
    let onChanged: (Int64) -> Void
    let onFinished: () -> Void

    var body: some View {
        GeometryReader { geometry in
            let duration = max(durationMs, 1)
            let played = min(max(CGFloat(positionMs) / CGFloat(duration), 0), 1)
            let buffered = min(max(CGFloat(bufferedPositionMs) / CGFloat(duration), 0), 1)
            ZStack(alignment: .leading) {
                Capsule().fill(.white.opacity(0.22)).frame(height: 3)
                Capsule().fill(.white.opacity(0.48)).frame(width: geometry.size.width * buffered, height: 3)
                Capsule().fill(Color.accentColor).frame(width: geometry.size.width * played, height: 4)
                Circle()
                    .fill(.white)
                    .overlay(Circle().fill(Color.accentColor).padding(2))
                    .frame(width: 15, height: 15)
                    .offset(x: min(max(geometry.size.width * played - 7.5, 0), max(geometry.size.width - 15, 0)))
            }
            .frame(maxHeight: .infinity)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        let fraction = min(max(value.location.x / max(geometry.size.width, 1), 0), 1)
                        onChanged(Int64(fraction * CGFloat(duration)))
                    }
                    .onEnded { _ in onFinished() }
            )
        }
        .frame(height: 42)
    }
}

private struct SeekPreviewView: View {
    let image: UIImage?
    let failed: Bool
    var body: some View {
        ZStack {
            Color(white: 0.15)
            if let image {
                Image(uiImage: image).resizable().scaledToFill()
            } else if failed {
                Image(systemName: "film").font(.title2).foregroundStyle(.white.opacity(0.6))
            } else {
                ProgressView().tint(.white)
            }
        }
        .frame(width: 184, height: 103)
        .clipped()
        .foregroundStyle(.white)
        .background(.black.opacity(0.9), in: RoundedRectangle(cornerRadius: 16))
        .clipShape(RoundedRectangle(cornerRadius: 16))
        .shadow(color: .black.opacity(0.45), radius: 12, y: 5)
    }
}

private struct AudioOnlyView: View {
    let title: String
    var body: some View {
        VStack(spacing: 18) {
            Image(systemName: "headphones")
                .font(.system(size: 54, weight: .medium))
                .frame(width: 116, height: 116)
                .background(.white.opacity(0.1), in: RoundedRectangle(cornerRadius: 30))
            Text("Playing as audio").font(.title2.bold())
            Text(title).font(.subheadline).foregroundStyle(.white.opacity(0.7)).lineLimit(2)
        }
        .foregroundStyle(.white)
        .multilineTextAlignment(.center)
        .padding(30)
    }
}

private struct PlayerGestureNotice: Identifiable, Equatable {
    let id = UUID()
    let label: String
    let progress: Double?
}

private struct GestureNoticeView: View {
    let notice: PlayerGestureNotice
    var body: some View {
        VStack(spacing: 9) {
            Image(systemName: notice.label.contains("Brightness") ? "sun.max.fill" : notice.label.contains("Volume") ? "speaker.wave.2.fill" : notice.label.contains("seconds") ? "arrow.left.arrow.right" : "sparkles")
                .font(.title2)
            Text(notice.label).font(.subheadline.bold()).multilineTextAlignment(.center)
            if let progress = notice.progress {
                ProgressView(value: progress).tint(Color.accentColor).frame(width: 112)
            }
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 20)
        .padding(.vertical, 16)
        .frame(minWidth: 150)
        .background(.black.opacity(0.84), in: RoundedRectangle(cornerRadius: 24))
        .shadow(color: .black.opacity(0.35), radius: 12, y: 5)
    }
}

private struct PlayerOptionsView: View {
    let state: NativePlayerState
    let sleepRemainingMs: Int64?
    let abRepeat: IOSPlayerViewModel.ABRepeatState
    let pictureInPictureSupported: Bool
    let backgroundPlaybackEnabled: Bool
    let onOpen: (PlayerSheet) -> Void
    let onLock: () -> Void
    let onToggleAudioOnly: () -> Void
    let onToggleBackgroundPlayback: () -> Void
    let onPictureInPicture: () -> Void
    let onABRepeat: () -> Void
    private let columns = [GridItem(.flexible()), GridItem(.flexible())]

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVGrid(columns: columns, spacing: 11) {
                    OptionCard(icon: "gauge.with.dots.needle.67percent", title: "Playback speed", subtitle: "\(String(format: "%g", state.playbackSpeed))x") { onOpen(.speed) }
                    OptionCard(icon: "moon.zzz", title: "Sleep timer", subtitle: sleepLabel) { onOpen(.sleep) }
                    OptionCard(icon: "lock.fill", title: "Lock controls", subtitle: "Block accidental touches", action: onLock)
                    OptionCard(icon: "repeat", title: "Repeat", subtitle: state.repeatMode.title) { onOpen(.repeatMode) }
                    OptionCard(icon: "headphones", title: "Play as audio", subtitle: state.videoEnabled ? "Video on" : "Audio only", selected: !state.videoEnabled, action: onToggleAudioOnly)
                    OptionCard(icon: "waveform.badge.plus", title: "Background playback", subtitle: backgroundPlaybackEnabled ? "Enabled" : "Disabled", selected: backgroundPlaybackEnabled, action: onToggleBackgroundPlayback)
                    OptionCard(icon: "pip", title: "Picture-in-picture", subtitle: pictureInPictureSupported ? "Keep watching outside SnowFlow" : "Not supported", enabled: pictureInPictureSupported, action: onPictureInPicture)
                    OptionCard(icon: "clock.arrow.circlepath", title: "Jump to time", subtitle: "Go to an exact timestamp") { onOpen(.jump) }
                    OptionCard(icon: "repeat.1", title: "A–B repeat", subtitle: abLabel, selected: abRepeat.pointAMs != nil, action: onABRepeat)
                    OptionCard(icon: "info.circle", title: "Video information", subtitle: "Codec, resolution and file details") { onOpen(.info) }
                    OptionCard(icon: "captions.bubble", title: "Audio & subtitles", subtitle: "\(state.audioTracks.count) audio · \(state.subtitleTracks.count) subtitle") { onOpen(.tracks) }
                }
                .padding(16)
            }
            .navigationTitle("Player options")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private var sleepLabel: String {
        guard let value = sleepRemainingMs else { return "Off" }
        return "\((value + 59_999) / 60_000) min remaining"
    }

    private var abLabel: String {
        guard let a = abRepeat.pointAMs else { return "Set point A" }
        guard let b = abRepeat.pointBMs else { return "A \(formattedDuration(milliseconds: a)) · set B" }
        return "\(formattedDuration(milliseconds: a)) – \(formattedDuration(milliseconds: b))"
    }
}

private struct OptionCard: View {
    let icon: String
    let title: String
    let subtitle: String
    var selected = false
    var enabled = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 0) {
                Image(systemName: icon).font(.title2).foregroundStyle(enabled ? Color.accentColor : .secondary)
                Spacer()
                Text(title).font(.subheadline.bold()).lineLimit(1)
                Text(subtitle).font(.caption).foregroundStyle(.secondary).lineLimit(2)
            }
            .frame(maxWidth: .infinity, minHeight: 91, alignment: .leading)
            .padding(15)
            .background(selected ? Color.accentColor.opacity(0.17) : Color.secondary.opacity(0.1), in: RoundedRectangle(cornerRadius: 20))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }
}

private struct PlayerChoice: Identifiable {
    let id: String
    let title: String
}

private struct PlayerChoiceList: View {
    let title: String
    let subtitle: String
    let choices: [PlayerChoice]
    let selectedID: String?
    let onSelect: (String) -> Void
    var body: some View {
        NavigationStack {
            List {
                Section { Text(subtitle).foregroundStyle(.secondary) }
                ForEach(choices) { choice in
                    Button { onSelect(choice.id) } label: {
                        HStack {
                            Text(choice.title).foregroundStyle(.primary)
                            Spacer()
                            if selectedID == choice.id { Image(systemName: "checkmark.circle.fill").foregroundStyle(Color.accentColor) }
                        }
                    }
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

private struct JumpToTimeView: View {
    let durationMs: Int64
    let onJump: (Int64) -> Void
    @State private var input = ""
    var body: some View {
        NavigationStack {
            Form {
                Section("Target") {
                    TextField("00:00", text: $input)
                        .keyboardType(.numbersAndPunctuation)
                    Text("Enter seconds, MM:SS, or HH:MM:SS. Video length \(formattedDuration(milliseconds: durationMs)).")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Button("Jump") { if let target { onJump(target) } }
                    .disabled(target == nil || target! > durationMs)
            }
            .navigationTitle("Jump to time")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private var target: Int64? {
        let parts = input.split(separator: ":").compactMap { Int64($0) }
        guard !parts.isEmpty, parts.count <= 3, parts.count == input.split(separator: ":").count else { return nil }
        if parts.count > 1, parts.dropFirst().contains(where: { $0 > 59 }) { return nil }
        let seconds = parts.count == 1 ? parts[0] : parts.count == 2 ? parts[0] * 60 + parts[1] : parts[0] * 3_600 + parts[1] * 60 + parts[2]
        return seconds * 1_000
    }
}

private struct AudioSubtitleTracksView: View {
    let state: NativePlayerState
    @Binding var selectedKind: MediaTrackKind
    let onSelectAudio: (String) -> Void
    let onSelectSubtitle: (String?) -> Void

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Picker("Track type", selection: $selectedKind) {
                        ForEach(MediaTrackKind.allCases) { kind in
                            Text("\(kind.rawValue) \(count(for: kind))").tag(kind)
                        }
                    }
                    .pickerStyle(.segmented)
                }

                if !state.tracksReady {
                    HStack(spacing: 12) {
                        ProgressView()
                        Text("Discovering embedded tracks…").foregroundStyle(.secondary)
                    }
                } else if selectedKind == .subtitles {
                    TrackRow(
                        label: "Off",
                        details: "Hide embedded subtitles",
                        selected: !state.subtitleTracks.contains(where: \.isSelected)
                    ) { onSelectSubtitle(nil) }
                    if state.subtitleTracks.isEmpty {
                        ContentUnavailableView("No subtitles", systemImage: "captions.bubble", description: Text("This media does not expose selectable subtitle tracks."))
                    } else {
                        ForEach(state.subtitleTracks) { track in
                            TrackRow(label: track.label, details: track.details, selected: track.isSelected) {
                                onSelectSubtitle(track.id)
                            }
                        }
                    }
                } else if state.audioTracks.isEmpty {
                    ContentUnavailableView("No alternate audio", systemImage: "waveform", description: Text("The current audio track is used automatically."))
                } else {
                    ForEach(state.audioTracks) { track in
                        TrackRow(label: track.label, details: track.details, selected: track.isSelected) {
                            onSelectAudio(track.id)
                        }
                    }
                }
            }
            .animation(.easeOut(duration: 0.18), value: selectedKind)
            .navigationTitle("Audio & subtitles")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private func count(for kind: MediaTrackKind) -> Int {
        kind == .audio ? state.audioTracks.count : state.subtitleTracks.count
    }
}

private struct TrackRow: View {
    let label: String
    let details: String
    let selected: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: selected ? "checkmark.circle.fill" : "circle").foregroundStyle(selected ? Color.accentColor : .secondary)
                VStack(alignment: .leading) {
                    Text(label).foregroundStyle(.primary)
                    Text(details).font(.caption).foregroundStyle(.secondary)
                }
            }
        }
    }
}

private struct MediaInfoView: View {
    let state: NativePlayerState
    var body: some View {
        NavigationStack {
            List {
                if let media = state.media {
                    InfoRow(label: "Title", value: media.title)
                    if state.durationMs > 0 { InfoRow(label: "Duration", value: formattedDuration(milliseconds: state.durationMs)) }
                    if state.videoSize.width > 0 && state.videoSize.height > 0 {
                        InfoRow(label: "Resolution", value: "\(Int(state.videoSize.width)) × \(Int(state.videoSize.height))")
                    }
                    if let codec = media.details.videoCodec { InfoRow(label: "Video codec", value: codec) }
                    if let codec = media.details.audioCodec { InfoRow(label: "Audio codec", value: codec) }
                    if let fps = media.details.frameRate { InfoRow(label: "Frame rate", value: String(format: "%.2f fps", fps.doubleValue)) }
                    if let size = media.details.fileSizeBytes?.int64Value {
                        InfoRow(label: "File size", value: ByteCountFormatter.string(fromByteCount: size, countStyle: .file))
                    }
                    InfoRow(label: "Audio tracks", value: "\(state.audioTracks.count)")
                    InfoRow(label: "Subtitle tracks", value: "\(state.subtitleTracks.count)")
                    InfoRow(label: "Source", value: media.sourceType == SourceType.local ? "Local" : "Network")
                    InfoRow(label: "Path / URL", value: shortened(media.uri))
                }
            }
            .navigationTitle("Media information")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private func shortened(_ value: String) -> String {
        guard value.count > 96 else { return value }
        return "\(value.prefix(46))…\(value.suffix(46))"
    }
}

private struct InfoRow: View {
    let label: String
    let value: String
    var body: some View { LabeledContent(label) { Text(value).multilineTextAlignment(.trailing) } }
}

private final class IOSSeekPreviewProvider: ObservableObject {
    @Published private(set) var image: UIImage?
    @Published private(set) var failed = false
    private let asset: AVAsset?
    private let cache = NSCache<NSNumber, UIImage>()
    private let queue = DispatchQueue(label: "com.snowflow.seek-preview", qos: .userInitiated)
    private var workItem: DispatchWorkItem?

    init(source: String) {
        asset = resolveMediaURL(source).map(AVURLAsset.init(url:))
        cache.countLimit = 18
    }

    func request(positionMs: Int64) {
        let bucket = max(positionMs, 0) / 1_000
        if let cached = cache.object(forKey: NSNumber(value: bucket)) {
            image = cached
            failed = false
            return
        }
        workItem?.cancel()
        failed = false
        guard let asset else {
            failed = true
            return
        }
        let cache = self.cache
        let work = DispatchWorkItem { [weak self] in
            guard let self, !Thread.current.isCancelled else { return }
            let generator = AVAssetImageGenerator(asset: asset)
            generator.appliesPreferredTrackTransform = true
            generator.maximumSize = CGSize(width: 480, height: 270)
            generator.requestedTimeToleranceBefore = CMTime(seconds: 0.5, preferredTimescale: 600)
            generator.requestedTimeToleranceAfter = CMTime(seconds: 0.5, preferredTimescale: 600)
            let time = CMTime(seconds: Double(bucket), preferredTimescale: 600)
            let result = try? generator.copyCGImage(at: time, actualTime: nil)
            let rendered = result.map(UIImage.init(cgImage:))
            if let rendered { cache.setObject(rendered, forKey: NSNumber(value: bucket)) }
            DispatchQueue.main.async {
                self.image = rendered
                self.failed = rendered == nil
            }
        }
        workItem = work
        queue.asyncAfter(deadline: .now() + 0.09, execute: work)
    }

    func clearVisibleImage() {
        workItem?.cancel()
        image = nil
        failed = false
    }
}
