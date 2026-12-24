# Audit and gap report

Based on reading the source at commit `a53b651`. Nothing here was measured on a device.

## Verification so far
- The first CI build compiled all modules and produced a debug APK.
- That run's emulator tests: 6 of 7 passed. The failing remote-navigation test was changed in `a53b651`.
- No real-TV results are recorded. No signed release has been built.

## Architecture and playback

| Finding | Severity | State |
|---|---|---|
| The player screen's view model owned playback; leaving the screen stopped it | High | Fixed in stage 2 (`PlaybackCoordinator`) |
| No in-app mini-player | High | Added in stage 3 |
| Queue lost if Android ended the process | Medium | Queue and item now restored, paused |
| Library changes arriving during a scan were ignored until the next trigger | Medium | Fixed: one more pass runs |
| No storage mount/unmount receiver; the change observer lives in the activity and watches primary MediaStore only | Medium | Open (stage 5) |
| Picture-in-picture has no custom actions | Medium | Aspect ratio fixed; actions open |
| Lists, filters and search load the whole library into memory, no paging | Medium for large libraries | Open (stage 6); measure first |

## Missing features
- Queue view and editing, "play next" (stage 7)
- Sidecar subtitle matching, per-video subtitle/audio preferences (stage 7). Folder access rules mean
  files next to a video are only readable inside folders added with the system picker.
- Bookmarks, chapters, equalizer/audio tools (stage 7; needs database migrations)
- FFmpeg decoder (stage 4; licence decision required)
- Diagnostics screen export and recovery actions beyond the current dialogs (stage 9)

## Tests
Unit tests cover sorting, filtering, search, resume, queue and subtitle timing. Instrumented tests cover
decoding of small fixtures, two navigation paths and one database rule. There are no tests of the player
controls, mini-player, restore, scanner or migrations.

## Security and privacy
No internet permission, no analytics, no secrets in the repository. The release workflow signs only from
GitHub secrets. Deletion goes through system confirmation.

## Build and release risks
- Room schemas are exported during the build but not committed, so there is no baseline for migration tests.
  Commit `core/data/schemas` before the first schema change.
- No dependency locking or verification metadata.
- The release workflow has never run.
