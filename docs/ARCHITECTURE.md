# Architecture

## Modules
| Module | Layer | Contents |
|---|---|---|
| `core:model` | Domain (pure Kotlin) | Models, filtering, sorting, search, resume/queue rules, subtitle delay |
| `core:data` | Data, storage, background | Room, repositories, DataStore, scanner, deletion, WorkManager, diagnostics |
| `core:playback` | Playback | `PlaybackEngine`, ExoPlayer, `MediaSessionService`, failure classification |
| `core:ui` | Presentation | Theme, focus handling, shared components |
| `feature:library` | Presentation | Home, library, folders, favorites, search, playlists, details |
| `feature:player` | Presentation | Player screen and view model |
| `feature:settings` | Presentation | Settings |
| `app` | Composition | Activity, navigation, permissions, branding |

Screens use MVVM with `StateFlow`; data access goes through `LibraryRepository`; Hilt wires implementations.

## Playback ownership
`PlaybackCoordinator` (application scope, `core:playback`) holds the queue, current item, tracks,
subtitles and progress saving, and publishes one `StateFlow`. The full player and the mini-player only
display it. Playback ends on Close, when the video disappears from the library, or when the process ends.
Background video pauses unless background audio is on.

## Database (version 1)
| Table | Key | Notes |
|---|---|---|
| `media` | `id`, unique `uri` | Rows are updated, never replaced; missing files become `available = 0` |
| `favorites` | `mediaId` → media | cascade |
| `history` | `mediaId` → media | position, last played, play count, completed |
| `playlists` | `id` | last played item for resume |
| `playlist_items` | (`playlistId`, `mediaId`) | cascade from both; `position` |
| `folders` | (`kind`, `value`) | added SAF trees and excluded folders |
| `scan_history`, `search_history` | | |

There is no destructive migration fallback. Any schema change needs a `Migration` and a migration test.

## Where this differs from the original specification
- 8 modules, not 16: playlists, search, favorites and scanner live inside `feature:library` and `core:data`.
- Own focus components on Material 3 instead of Compose for TV, so one UI serves remote and touch.
- Settings are in DataStore; there is no `AppSettingsEntity`. `FavoriteEntity` and history are separate tables.
- Search filters the observed library in memory rather than querying Room with `LIKE`.
- No convention plugins (shared configuration is in the root build file) and no dependency locking.
- Static analysis is Android lint only.
- Versions are pinned to a known-compatible set, not the newest releases.

## Not implemented
- FFmpeg or any extra decoder (needs a licensing decision). DTS, AC3 and others depend on the device.
- Delay for embedded subtitles. Loaded subtitle files are not remembered between sessions.
- Automatic pickup of subtitle files lying next to a video.
- Explicit refresh-rate switching: only ExoPlayer's default seamless frame-rate hint.
- Language selection (the app is English only) and light theme.
- Macrobenchmarks. Only scan time, activity start and video start time are logged.
- UI tests for player controls, search and error dialogs; MediaStore and SAF integration tests.

## Android limits
- WorkManager scans run when Android allows, not on a fixed clock.
- Without all-files access (deliberately not requested), only media Android has indexed and folders
  you add are visible. MediaStore may not list some containers such as AVI.
- Video is paused in the background unless "Keep audio playing in background" is on.

## Roadmap
1. Get CI green; install on a real TV; work through `TEST_PLAN.md`.
2. Fix what the device shows. Tag v1.0.0.
3. Sidecar subtitles, more tests, benchmarks.
4. Evaluate an FFmpeg decoder extension and its licence.

## Performance targets (unmeasured; validate on a low-memory TV)
| Measure | Target |
|---|---|
| Cold launch to Home | under 2 s |
| Library of 2,000 videos shown | under 1 s after launch |
| Search results | under 400 ms after typing stops |
| Local 1080p video start | under 1.5 s |
| Seek response | under 500 ms |
| Memory during playback | under 250 MB |
