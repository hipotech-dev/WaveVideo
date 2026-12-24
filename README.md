# WaveVideo

Offline video player for Android TV (primary), phones and tablets. No internet permission, no accounts.

> **Status: in development.** GitHub Actions builds a debug APK. Behaviour on a real TV is not yet
> confirmed and there is no signed release. See [docs/AUDIT.md](docs/AUDIT.md).

## Features
- Scans MediaStore (including indexed USB/SD volumes) and folders you add with the system picker
- Home, Library (sort/filter, grid/list), Folders, Playlists, Favorites, Search, details, Settings
- Mini-player: playback continues while you browse; Back from full screen returns to the library
- Media3 player: resume, seek, speed, audio/subtitle tracks, external SRT/VTT/ASS with delay,
  picture sizes, lock, picture in picture, repeat, shuffle, background audio, media keys

## Technology
Kotlin, Jetpack Compose, Media3 ExoPlayer and MediaSessionService, Room, DataStore, Hilt, WorkManager, Coil.
See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Put it on GitHub
1. Create an **empty private repository** named `wavevideo-android`.
2. Unzip the project, then from inside the folder:
```bash
git init -b main
git add -A
git update-index --chmod=+x gradlew
git commit -m "WaveVideo initial import"
git remote add origin https://github.com/<you>/wavevideo-android.git
git push -u origin main
```
No computer with git? Use *Add file → Upload files* on GitHub and drag in everything, including the hidden
`.github` folder. Then check that `.github/workflows/android-ci.yml` and
`gradle/wrapper/gradle-wrapper.jar` are there.

## Get the APK
Open **Actions → Android CI**, pick the newest green run and download **wavevideo-debug-apk**.
If a run fails, the errors are listed on the run's summary page.

## Build locally
Requires JDK 17 and Android SDK platform 36 (set `ANDROID_HOME`).
```bash
git clone https://github.com/<you>/wavevideo-android.git && cd wavevideo-android
./gradlew :app:assembleDebug                          # app/build/outputs/apk/debug/
./gradlew :core:model:test testDebugUnitTest          # unit tests
./gradlew :app:lintDebug                              # static analysis
./gradlew :app:connectedDebugAndroidTest              # needs a device or emulator
```

## Release signing (once)
Keep the keystore and passwords somewhere safe: without them you cannot update installed copies.
```bash
keytool -genkeypair -v -keystore wavevideo-release.jks -alias wavevideo -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 wavevideo-release.jks > keystore.txt      # macOS: base64 -i wavevideo-release.jks > keystore.txt
```
Add these under **Settings → Secrets and variables → Actions**:
`ANDROID_KEYSTORE_BASE64` (contents of keystore.txt), `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` (`wavevideo`), `ANDROID_KEY_PASSWORD`. Then delete keystore.txt.

## Release
```bash
git tag v1.0.0 && git push origin v1.0.0
```
The release workflow runs all checks, verifies package, version and signature, and publishes the APK,
AAB and SHA-256 checksums under **Releases**.

## Install on Android TV
1. On the TV: Settings → System → About → press *Android TV OS build* seven times.
2. Settings → System → Developer options → turn on USB or network debugging.
3. `adb connect <tv-ip>:5555` then `adb install -r WaveVideo-v1.0.0-release.apk`

Without a computer, copy the APK to a USB drive and open it with a file manager that is allowed to install apps.

## Troubleshooting
- **No videos:** allow video access, then Home → Scan library. Very new USB drives can take a minute for Android to index.
- **No folder picker on TV:** many TVs ship without one; use the video permission instead.
- **Update fails to install:** debug builds from different CI runs use different keys. Uninstall first.
- **A file will not play:** the error names the cause. Codec support depends on the device.
