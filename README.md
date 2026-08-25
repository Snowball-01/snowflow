# SnowFlow

**Your media. Anywhere.**

SnowFlow is a modern cross-platform media application foundation. The MVP focuses on reliable local and network playback, a useful personal history, continue-watching and resume behavior, and a native-feeling player on Android and iOS. It is structured as the first layer of a larger personal media platform rather than as a single player screen.

## Implemented MVP

- Home with Quick Actions, Continue Watching, Recently Played, and empty states
- Library containing media opened through SnowFlow
- Native file picking without broad storage permissions
- Validated network URL opening for HTTP(S), HLS, DASH, RTSP/RTMP, RTP/UDP, FTP/SFTP, and SMB sources
- Custom dark player UI with play/pause, scrubbing, configurable seeking, speed selection, media info, and failure/retry states
- Single-tap control visibility and double-tap left/right seeking
- Configurable control auto-hide
- Persistent playback history, progress, completion, and resume behavior
- Persistent default speed, resume, seek interval, auto-hide, and System/Light/Dark theme settings
- Embedded audio-track and subtitle discovery/selection, including software-decoded E-AC-3 tracks
- Native-first playback with a libVLC compatibility route for MKV and other unsupported media
- iOS background audio, lock-screen/remote play-pause, ±10-second seeking, rate changes, and native AVPlayer Picture in Picture
- Portrait and landscape playback
- Shared URL, history, completion, resume, sorting, and settings logic
- Ktor network endpoint inspection foundation
- Focused shared tests for meaningful domain and persistence behavior

## Technology stack

| Area | Technology |
| --- | --- |
| Shared | Kotlin Multiplatform, Coroutines/Flow, kotlinx.serialization, Ktor Client, SQLDelight |
| Android | Kotlin, Jetpack Compose, Material 3, Media3/ExoPlayer, libVLC, Storage Access Framework |
| iOS | Swift, SwiftUI, AVFoundation/AVPlayer, MobileVLCKit, native document picker |
| Persistence | Shared SQLDelight history database plus platform key-value settings storage |

## Project structure

```text
snowflow/
├── shared/
│   └── src/
│       ├── commonMain/       # Models, rules, repositories, SQLDelight, networking, facade
│       ├── commonTest/       # Domain/repository/settings tests
│       ├── androidMain/      # Android database and key-value factories
│       └── iosMain/          # iOS database and key-value factories
├── androidApp/
│   └── src/main/kotlin/com/snowflow/app/
│       ├── playback/         # SnowPlay Media3 engine and state bridge
│       └── ui/               # App shell, screens, components, theme, ViewModels
├── iosApp/
│   ├── SnowFlow.xcodeproj/
│   └── SnowFlow/
│       ├── Playback/         # AVPlayer engine, player model, native surface and gestures
│       └── Views/            # Home, Library, Settings and shared SwiftUI components
└── docs/ARCHITECTURE.md
```

## SnowPlay Engine

SnowPlay Engine is SnowFlow's conceptual playback subsystem, not a user-facing product name.

The UI does not scatter calls to ExoPlayer or AVPlayer through screens. Each platform owns a small controller and observable player state:

- Android: `PlayerController` → `AndroidHybridPlayerEngine` → Media3 or libVLC
- iOS: `PlayerController` → `HybridPlayerEngine` → AVPlayer or MobileVLCKit

The platform-specific video surface is a thin renderer for the engine. Playback commands, errors, progress, buffering, speed, tracks, and lifecycle behavior flow through the controller/model boundary. Native playback remains the default for performance and platform features such as iOS PiP; known unsupported containers and native decoder failures move to the compatibility path without replacing the player UI, library, history, or settings.

libVLC and MobileVLCKit are distributed under LGPL 2.1. The iOS license text is retained at `iosApp/Frameworks/Licenses/MobileVLCKit-COPYING.txt`; the Android dependency supplies its license metadata through the Gradle artifact.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the full design.

## Run Android

Requirements:

- JDK 17
- Android SDK 35 or newer
- Android Studio, or a connected Android device/emulator

From the repository root:

```bash
./gradlew :androidApp:assembleDebug
```

Open the repository in Android Studio and run the `androidApp` configuration, or install the generated APK from:

```text
androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

SnowFlow uses the Storage Access Framework and does not request broad storage access.

## Run iOS

Requirements:

- macOS with full Xcode installed
- iOS 17 or newer target
- JDK 17 for the shared framework build phase

### MobileVLCKit framework (one-time setup)

`iosApp/Frameworks/MobileVLCKit.xcframework/` is a 1.1 GB vendored binary and is intentionally not stored in git. The iOS build fails at the link step without it. Fetch it once:

```bash
curl -O https://download.videolan.org/pub/cocoapods/prod/MobileVLCKit-3.7.3-319ed2c0-79128878.tar.xz
tar -xf MobileVLCKit-3.7.3-319ed2c0-79128878.tar.xz
cp -R MobileVLCKit-binary/MobileVLCKit.xcframework iosApp/Frameworks/
```

This is the exact build the project was developed against — MobileVLCKit 3.7.3, reporting `LibVLC 3.0.23`. Verify with:

```bash
shasum -a 256 iosApp/Frameworks/MobileVLCKit.xcframework/ios-arm64_armv7_armv7s/MobileVLCKit.framework/MobileVLCKit
# 86186f43ec1cf3d74bb84ae11e4eeda4a3a4aa1f1fcfd0c255ca0adc0fa954e3
```

If Xcode still reports `There is no XCFramework found` after the framework is in place, it cached the missing-file state: Product → Clean Build Folder, or delete DerivedData.

The LGPL 2.1 license text is tracked in the repository at `iosApp/Frameworks/Licenses/MobileVLCKit-COPYING.txt`.

Open:

```text
iosApp/SnowFlow.xcodeproj
```

Choose the `SnowFlow` scheme and an iPhone device/simulator. Xcode runs `:shared:embedAndSignAppleFrameworkForXcode` before compiling Swift.

If full Xcode is installed but Command Line Tools are selected globally, either select Xcode in Xcode Settings or scope the build:

```bash
DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer \
  xcodebuild -project iosApp/SnowFlow.xcodeproj \
  -scheme SnowFlow \
  -sdk iphoneos \
  -destination 'generic/platform=iOS' \
  CODE_SIGNING_ALLOWED=NO build
```

## Run tests

```bash
./gradlew :shared:testDebugUnitTest
```

The tests cover:

- valid and malformed URLs
- history insertion and replacement
- history progress updates and sorting
- completion calculation and clamping
- resume enabled/disabled behavior
- the 95% completion boundary
- Continue Watching filtering
- Recently Played sorting
- settings persistence across repository recreation

## Validation performed

- `:shared:testDebugUnitTest` — passed
- `:androidApp:assembleDebug` — passed
- `:shared:linkDebugFrameworkIosSimulatorArm64` — passed
- Complete SwiftUI app build and MobileVLCKit link/embed against the iOS Simulator SDK — passed
- Complete unsigned iPhone-device SDK build — passed
- Xcode project and Info.plist structural lint — passed
- H.264/AAC MP4 local playback and saved-position resume — runtime-verified on Android and iOS simulators
- Apple adaptive HLS playback and background continuation — runtime-verified on the iOS simulator
- HEVC/E-AC-3 MKV range stream, resume/jump seeking, rendered subtitles, four selectable audio tracks, and five selectable subtitle tracks — runtime-verified on Android and the iOS simulator
- A physical iOS device was not connected during this validation pass; hardware-only PiP, decoder performance, interruptions, and AirPlay still require a signed device run

## Playback notes

- Native engines are preferred for battery life, hardware decoding, and platform integrations.
- The compatibility engine supports considerably more codec/container combinations, but very high-resolution software decoding still depends on device performance.
- iOS PiP is available on the native AVPlayer path. Apple's PiP API requires an AVPlayerLayer or app-supplied sample-buffer layer, so MobileVLCKit compatibility video cannot use native PiP; it continues as background audio with remote controls instead.
- Server availability, valid byte-range responses, DRM, authentication, and network quality can still affect remote playback.

## Roadmap direction

The architecture leaves clear boundaries for:

1. richer native metadata, thumbnails, subtitles, audio tracks, PiP, and MediaSession/background playback;
2. media inspection and native-versus-libVLC engine routing;
3. indexed folders and episodic/movie library organization;
4. HTTP, RTSP, WebDAV, SMB, SFTP, DLNA/UPnP, NAS, and cloud source adapters;
5. accounts, cross-device history, favorites, playlists, and cloud synchronization;
6. opt-in media intelligence and utilities without coupling them to playback UI.
