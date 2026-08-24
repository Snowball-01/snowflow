# SnowFlow architecture

## Architectural principles

SnowFlow treats playback as one subsystem inside a broader media platform. The current foundation follows these priorities:

1. reliable native playback;
2. correct player and observer lifecycle handling;
3. shared business rules with native platform capabilities kept native;
4. unidirectional observable state at the UI boundary;
5. small extension seams for future sources and playback engines;
6. persistence that can evolve without coupling storage details to screens.

The project intentionally avoids mirroring every ExoPlayer and AVPlayer API in Kotlin Multiplatform. Only durable product concepts—media, source type, history, settings, resume, completion, sorting, validation, and repository contracts—are shared.

## Layers and dependency direction

```text
Compose / SwiftUI screens
        │
        ├── platform ViewModels / observable models
        │       │
        │       ├── platform PlayerController
        │       │       └── native engine or libVLC compatibility engine
        │       │
        │       └── shared repositories / policies
        │               ├── SQLDelight history
        │               ├── key-value settings
        │               └── Ktor networking foundation
        │
        └── platform pickers and native rendering surfaces
```

Dependencies point inward toward shared product concepts. Shared code never imports Compose, Media3, SwiftUI, AVFoundation, or platform screen types.

## Shared domain layer

The shared module owns:

- `PlayableMedia`, deliberately named to avoid Media3's `MediaItem`
- `SourceType` (`LOCAL`, `NETWORK` for the MVP)
- `MediaDetails`
- `PlaybackSettings` and `AppTheme`
- typed user-safe domain errors
- `HistoryPolicy`
- URL validation
- playback history and settings repository contracts
- library observation use cases

`HistoryPolicy` is the single source of truth for completion percentage, the 95% completion boundary, resume position, Continue Watching membership, and Recently Played ordering. Native player models call this logic rather than duplicating it.

## Persistence architecture

Playback history uses a shared SQLDelight schema. `SqlDelightPlaybackHistoryRepository` maps generated rows to domain models and exposes a `StateFlow<List<PlayableMedia>>`. Writes refresh the immutable history snapshot after the database transaction.

The platform supplies the SQL driver:

- Android: `AndroidSqliteDriver`
- iOS: `NativeSqliteDriver`

Settings use `PersistentSettingsRepository`, JSON serialization, and a minimal `KeyValueStore` interface:

- Android: private `SharedPreferences`
- iOS: `NSUserDefaults`

This split is intentional. The relational history has query and migration needs, while the small atomic settings object is a natural key-value payload. Repository interfaces keep either implementation replaceable.

`SnowFlowComponent` is lightweight manual dependency injection. It constructs the database-backed repositories once per application, without adding a DI framework or service locator to screen code.

## Shared-to-Swift state bridge

`SnowFlowFacade` exposes small callback observations and imperative persistence/settings methods to Swift. Observation jobs are represented by `ObservationToken` and are explicitly closed when `AppModel` is released.

The facade keeps Kotlin coroutine and Flow details out of SwiftUI while preserving a shared source of truth. Callbacks are moved to the main queue before changing Swift observable state.

## SnowPlay Engine abstraction

SnowPlay Engine is a native-first subsystem with compatibility implementations:

```text
Player screen
    │
    ▼
PlayerController + observable PlayerState
    │
    ├── AndroidHybridPlayerEngine
    │       ├── AndroidExoPlayerEngine ── Media3 / ExoPlayer
    │       └── AndroidVlcPlayerEngine ─── libVLC
    └── HybridPlayerEngine
            ├── AVPlayerEngine ────────── AVFoundation / AVPlayer
            └── VLCPlayerEngine ───────── MobileVLCKit
```

The screen sends product-level commands—load, play, pause, seek, speed, retry, release—and renders observable state. It does not prepare media sources, interpret native playback errors, or own the player instance.

Native rendering remains native:

- Android's `SnowPlayVideoSurface` hosts a controller-free Media3 `PlayerView` or `VLCVideoLayout`.
- iOS hosts an `AVPlayerLayer` or a MobileVLCKit drawable view.

These are renderer adapters inside the playback package, not general access points for screens to manipulate native players.

## Android playback architecture

`PlayerViewModel` owns one `AndroidHybridPlayerEngine`. ViewModel retention preserves both narrowly scoped engines across Compose recomposition and supported configuration changes. Media3 is selected for normal MP4/HLS/DASH/RTSP playback; known non-native containers and native decoder failures route to libVLC.

Media3 listeners map native state into:

- idle
- loading
- buffering
- playing
- paused
- ended
- error

The engine samples native progress every 500 ms for responsive UI. History is persisted every five seconds and on screen/lifecycle boundaries. `onCleared` releases ExoPlayer and cancels the progress scope.

Media3 playback errors are logged with technical details and mapped to stable user-facing domain errors. Raw exception messages are never displayed.

The compatibility engine filters synthetic disabled tracks, exposes every real embedded audio/subtitle track, and auto-selects the first real audio track when the source has no default. A MediaSession/service can later sit above the hybrid engine without changing Home, Library, history, or shared policy code.

## iOS playback architecture

`IOSPlayerViewModel` owns a `HybridPlayerEngine`. AVPlayer is the primary engine and encapsulates:

- `AVPlayerItem` construction and replacement
- KVO for item status and player time-control status
- one periodic time observer
- end-of-item notification observation
- seeking and preferred rate
- retry and user-safe errors
- observer removal and player teardown

Known unsupported containers and AVPlayer failures route to MobileVLCKit while retaining the same controls, state, progress persistence, seeking, and embedded-track UI. SwiftUI renders through the matching surface. A small UIKit gesture adapter gives deterministic single-tap and double-tap location handling without placing playback logic in the view. PiP remains available on the native AVPlayer path.

Progress is persisted every five seconds and when playback leaves the active lifecycle. Dismissal saves progress and releases all observations.

## Player state flow

```text
File/URL/history selection
        │
        ▼
PlayableMedia + shared resume policy
        │
        ▼
Platform PlayerViewModel
        │ load(startPosition, speed)
        ▼
Hybrid engine ── native/compatibility callbacks and time observer
        │
        ▼
Immutable/observable PlayerState
        │
        ├── custom controls and buffering/error overlays
        └── periodic + boundary history persistence
                │
                ▼
        SQLDelight history StateFlow
                │
                ├── Home / Continue Watching
                └── Library / Recently Played
```

## Navigation

Android uses a Compose `NavHost` with Home, Library, Settings, and a dedicated Player route. The bottom navigation is hidden for Player.

iOS uses a SwiftUI `TabView` for Home, Library, and Settings, plus a full-screen Player cover. Platform pickers are launched by the app shell and return `PlayableMedia` to the same selection path used by history cards.

This keeps file picker, navigation, and playback responsibilities separate.

## Lifecycle strategy

- One hybrid engine per active player model; only the selected child engine plays.
- No player construction inside recomposing SwiftUI/Compose views.
- One native progress observer/loop per engine.
- Periodic history saves plus lifecycle and dismissal saves.
- Explicit ExoPlayer release in `ViewModel.onCleared`.
- Explicit AVPlayer KVO, time observer, and notification removal.
- Rotation handled without unnecessary player replacement.
- App-scoped repositories and database drivers are not recreated per screen.

## Engine routing

Routing is deliberately native-first:

```text
PlayableMedia
    │
    ▼
Container/capability result
    │
    ├── native supported ── native controller
    └── native unsupported ── libVLC controller
```

The alternative controller emits the same product-level player state. Known MKV/AVI/FLV/WMV/VOB/M2TS inputs route directly to compatibility playback; an unexpected native playback failure retries with compatibility playback at the saved position. Codec-specific controls are exposed through explicit capabilities rather than expanding the base interface with every engine API.

## Future media-source architecture

New sources should be adapters that resolve source-specific credentials/paths into inspected playable candidates:

```text
Source browser (SMB/WebDAV/cloud/etc.)
        │
        ▼
MediaSourceRepository
        │
        ▼
PlayableMedia + access descriptor
        │
        ▼
MediaInspector / engine router
```

`SourceType` can expand without changing history screens. Credentials and expiring URLs must remain outside `PlayableMedia` history rows; repositories should resolve them immediately before playback.

## Future backend and cloud boundaries

The local repositories remain the offline source of truth. Account and sync work should add synchronization coordinators around them, not replace them with direct UI calls to a backend.

Recommended boundaries:

- local history/settings repositories remain platform-resilient;
- remote DTOs stay in a data/network layer;
- conflict resolution and account identity live in shared sync use cases;
- cloud-drive access is modeled as media sources, separate from SnowFlow account sync;
- AI and media utilities consume explicit media capabilities and never reach into player screens or native engine internals.
