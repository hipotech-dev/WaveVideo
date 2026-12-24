# Changelog

## Unreleased (0.1.0)
- First implementation. Debug build verified by CI; not yet verified on a real device.
- One app-wide playback session, separate from the player screen.
- Mini-player (can be turned off in Settings); queue restored after the process is ended.
- Picture-in-picture uses the video's shape.
- A library change during a scan now triggers another pass.

## Known issues
- See "Not implemented" in docs/ARCHITECTURE.md.
- Minimum Android 6.0 (API 23). Android TV needs no touchscreen.
