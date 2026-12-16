# CLAUDE.md

Guidance for Claude Code sessions working in this repo.

## Project

FreeTube is an Android app for browsing YouTube without a Google account. It downloads video or audio at a chosen resolution or bitrate, using **ffmpeg** to mux and transcode, and **keeps playing with the screen off** or the app in the background.

**Read [docs/DESIGN.md](docs/DESIGN.md) before any non-trivial change.** It is the source of truth for architecture, the download pipeline, background-playback requirements and milestones. When a change alters the design, update DESIGN.md in the same change.

Current state: the Android Studio Compose template (milestone M0 not started yet).

## Build & run

```bash
./gradlew assembleDebug            # build debug APK
./gradlew installDebug             # install on connected device/emulator
./gradlew testDebugUnitTest        # JVM unit tests
./gradlew connectedDebugAndroidTest # instrumented tests (device required)
./gradlew lint                     # Android lint
```

- JDK 21 toolchain (resolved through foojay; see `gradle/gradle-daemon-jvm.properties`).
- AGP 9.5 with **built-in Kotlin**: do not add the `org.jetbrains.kotlin.android` plugin.
- `minSdk = targetSdk = compileSdk = 37`. You need an Android 17+ device or emulator. Don't add compat code for older APIs.
- All dependency versions live in `gradle/libs.versions.toml`. Add libraries there, never inline in `build.gradle.kts`.

## Stack

Kotlin, coroutines/Flow · Jetpack Compose + Material 3 · Navigation Compose · Hilt · Room + DataStore · OkHttp · Coil 3 · **NewPipeExtractor** (JitPack) for YouTube data and stream URLs · **Media3** (ExoPlayer + `MediaSessionService`) for playback · a self-built **ffmpeg** binary for downloads · JobScheduler **user-initiated data transfer jobs** for downloads.

## Architecture rules

- Package root: `io.qbase.freetube`. The layout is in DESIGN.md §3.1 (`core/`, `data/`, `player/`, `download/`, `ui/screen/<feature>/`).
- UDF: Compose screen → `ViewModel` exposing `StateFlow<UiState>` → repository → data source.
- **NewPipeExtractor types must not leak out of `data/extractor/`.** Map them to domain models in `core/model/`.
- Extractor calls are blocking, so always run them on `Dispatchers.IO`.
- **The UI never owns the player.** Only `PlaybackService` (a `MediaSessionService`) holds the `ExoPlayer`. The UI uses a `MediaController` through `PlayerConnection`. Background playback depends on this.
- Background playback depends on: a foreground service of type `mediaPlayback`, `setWakeMode(C.WAKE_MODE_NETWORK)`, audio focus handling and `setHandleAudioBecomingNoisy(true)`. Don't remove any of them.
- Stream URLs expire (about 6h). Never persist them. Re-resolve on HTTP 403, both in the player and in the downloader.
- Downloads: OkHttp fetches streams in ranged chunks to local temp files, then ffmpeg processes **local files only** (mux with `-c copy`, or transcode audio). Don't point ffmpeg at remote URLs.
- ffmpeg is accessed only through the `FfmpegRunner` interface. The binary ships as `jniLibs/<abi>/libffmpeg.so` (with `useLegacyPackaging = true`) and runs through `ProcessBuilder` from `nativeLibraryDir`. Its build scripts go in `tools/ffmpeg/`, and the build must be 16 KB page-aligned. FFmpegKit is retired: don't add it.
- ffmpeg command builders and stream-selection logic must be pure functions with unit tests.
- Storage (DESIGN.md §6.7): downloads go into a user-picked folder granted through the Storage Access Framework (`OpenDocumentTree` + `takePersistableUriPermission`), in `Video/` and `Audio/` subfolders. Don't write to MediaStore collections and don't request `MANAGE_EXTERNAL_STORAGE` or legacy storage permissions. ffmpeg writes to the cache first; the finished file is then copied into the folder. Always handle a revoked grant.
- The "Keep video" background mode must keep loading video with the screen off. Only "Audio only" mode disables the video track.
- SponsorBlock (M7, DESIGN.md §14) skips segments inside `PlaybackService`, never in the UI, so skipping also works with the screen off. Use the hashed-prefix API so the video id is never sent.

## Conventions

- One screen = `XxxScreen.kt` (stateless composables + a stateful entry point) + `XxxViewModel.kt`.
- Use `Result`-style sealed error types (`AgeRestricted`, `GeoBlocked`, `Unavailable`, `ExtractionBroken`, `Network`) and no raw exceptions in UI state.
- Strings go in `res/values/strings.xml`. Don't hardcode user-facing text.
- Licensing: NewPipeExtractor is GPL-3.0, so the app is GPL-3.0. Don't add dependencies with GPL-incompatible licenses.
- Branches: work on `dev`; `main` is the PR target.
