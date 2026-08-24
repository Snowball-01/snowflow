import Shared
import SwiftUI

struct SettingsView: View {
    @ObservedObject var model: AppModel

    private let speeds: [Float] = [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2]
    private let seekDurations: [Int32] = [5, 10, 15, 30]

    var body: some View {
        Form {
            Section("Playback") {
                Picker("Default playback speed", selection: Binding(
                    get: { model.settings.defaultPlaybackSpeed },
                    set: model.setSpeed
                )) {
                    ForEach(speeds, id: \.self) { Text("\($0, specifier: "%g")x").tag($0) }
                }
                Toggle("Resume playback", isOn: Binding(
                    get: { model.settings.resumePlayback },
                    set: model.setResume
                ))
                Picker("Seek duration", selection: Binding(
                    get: { model.settings.seekDurationSeconds },
                    set: model.setSeekDuration
                )) {
                    ForEach(seekDurations, id: \.self) { Text("\($0) seconds").tag($0) }
                }
                Toggle("Auto-hide player controls", isOn: Binding(
                    get: { model.settings.autoHidePlayerControls },
                    set: model.setAutoHide
                ))
                Toggle("Background playback", isOn: Binding(
                    get: { model.settings.backgroundPlayback },
                    set: model.setBackgroundPlayback
                ))
            }

            Section("Appearance") {
                Picker("Theme", selection: Binding(
                    get: { ThemeChoice(model.settings.theme) },
                    set: { model.setTheme($0.sharedValue) }
                )) {
                    ForEach(ThemeChoice.allCases) { Text($0.title).tag($0) }
                }
            }

            Section("About") {
                LabeledContent("SnowFlow", value: "Your media. Anywhere.")
                LabeledContent(
                    "Version",
                    value: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.1.0"
                )
            }
        }
        .navigationTitle("Settings")
    }
}

private enum ThemeChoice: String, CaseIterable, Identifiable {
    case system, light, dark
    var id: String { rawValue }
    var title: String { rawValue.capitalized }

    init(_ value: AppTheme) {
        if value == AppTheme.light { self = .light }
        else if value == AppTheme.dark { self = .dark }
        else { self = .system }
    }

    var sharedValue: AppTheme {
        switch self {
        case .system: return AppTheme.system
        case .light: return AppTheme.light
        case .dark: return AppTheme.dark
        }
    }
}
