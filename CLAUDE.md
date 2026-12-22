# CLAUDE.md

Guidance for Claude Code sessions working in this repo.

## Project

FreeTube is an Android app for browsing YouTube without a Google account. It downloads video or audio at a chosen resolution or bitrate, using **ffmpeg** to mux and transcode, and **keeps playing with the screen off** or the app in the background.

**Read [docs/DESIGN.md](docs/DESIGN.md) before any non-trivial change.** It is the source of truth for architecture, the download pipeline, background-playback requirements and milestones. When a change alters the design, update DESIGN.md in the same change.

Current state: milestones M0 (setup) to M11 (captions) are done; the roadmap in DESIGN.md §12 is complete.

## Build & run

```bash
./gradlew assembleDebug            # build debug APK
./gradlew installDebug             # install on connected device/emulator
./gradlew testDebugUnitTest        # JVM unit tests
./gradlew testDebugUnitTest -Pfreetube.networkTests=true  # also run smoke tests against real YouTube
./gradlew connectedDebugAndroidTest # instrumented tests (device required)
./gradlew lint                     # Android lint
./gradlew assembleRelease          # R8 release APK; signed only if keystore.properties exists (DESIGN.md §9.1)
tools/ffmpeg/build.sh              # rebuild jniLibs/<abi>/libffmpeg.so (~1 min; needs NDK 30.0.16248370 + gcc, make, pkg-config, nasm, gpg)
```

- JDK 21 toolchain (resolved through foojay; see `gradle/gradle-daemon-jvm.properties`).
- AGP 9.5 with **built-in Kotlin**: do not add the `org.jetbrains.kotlin.android` plugin.
- `minSdk = targetSdk = 37`, compileSdk 37.1 (`minorApiLevel = 1`; Compose 1.13 and Coil 3.7 require it). You need an Android 17+ device or emulator (an AVD named `api37` exists on the dev machine). Don't add compat code for older APIs.
- To test video on the emulator, start it with `-feature -HardwareDecoder`: its `c2.goldfish.*` hardware decoders need a host GPU and fail on a headless/SwiftShader emulator (Android Studio's default AVDs included). Without the flag the first video still plays, after one decoding failure: `PlaybackService` skips a decoder that failed while decoding (`FailedDecoders`) and moves on to the software one. Don't remove that recovery: phones have broken hardware decoders too.
- The Gradle daemon needs `-XX:MaxMetaspaceSize=1g` (set in `gradle.properties`); with less, KSP runs out of Metaspace.
- `ksp.incremental=false` (in `gradle.properties`): incremental KSP kept failing with "Number of loaded files in snapshots differs". Leave it off unless a KSP update fixes that.
- Kotlin 2.5. Hilt's bundled metadata reader can't read Kotlin 2.5 classes, so `kotlin-metadata-jvm` is added to the `ksp` classpath at the Kotlin version. Bump it together with `kotlin`.
- NewPipeExtractor comes from JitPack (repository restricted to `com.github.TeamNewPipe` in `settings.gradle.kts`).
- Material 3 no longer bundles the icons library. Use vector drawables in `res/drawable/` (Material Symbols) with `painterResource`.
- All dependency versions live in `gradle/libs.versions.toml`. Add libraries there, never inline in `build.gradle.kts`.

## Stack

Kotlin, coroutines/Flow · Jetpack Compose + Material 3 · Navigation Compose · Hilt · Room + DataStore · OkHttp · Coil 3 · **NewPipeExtractor** (JitPack) for YouTube data and stream URLs · **Media3** (ExoPlayer + `MediaSessionService`) for playback · a self-built **ffmpeg** binary for downloads · JobScheduler **user-initiated data transfer jobs** for downloads.

## Architecture rules

- Package root: `io.qbase.freetube`. The layout is in DESIGN.md §3.1 (`core/`, `data/`, `player/`, `download/`, `ui/screen/<feature>/`).
- UDF: Compose screen → `ViewModel` exposing `StateFlow<UiState>` → repository → data source.
- **NewPipeExtractor types must not leak out of `data/extractor/`.** Map them to domain models in `core/model/`.
- Extractor calls are blocking, so always run them on the injected `@IoDispatcher` (never hardcode `Dispatchers.IO` in classes, so tests can replace it).
- `YoutubeExtractor` is the entry point to NewPipe; `FreeTubeApp` calls `init()` at startup. NewPipe's HTTP goes through `OkHttpNewPipeDownloader` on the app's single `OkHttpClient` with the shared `USER_AGENT`.
- **The UI never owns the player.** Only `PlaybackService` (a `MediaSessionService`) holds the `ExoPlayer`. The UI uses a `MediaController` through `PlayerConnection`. Background playback depends on this.
- Playback (DESIGN.md §7.3): the UI sends only a video id plus metadata; the service resolves it in `onAddMediaItems` into a `PlaybackPlan` (pure `planPlayback()`), and `FreeTubeMediaSourceFactory` plays adaptive video through a self-written DASH manifest (`buildDashManifest()`) holding one codec family. Keep both functions pure and tested.
- Media3's Compose helpers (`ContentFrame`, button and progress states) are `@UnstableApi`: opt in with `@OptIn(UnstableApi::class)` (androidx.annotation), or lint fails.
- Background playback depends on: a foreground service of type `mediaPlayback`, `setWakeMode(C.WAKE_MODE_NETWORK)`, audio focus handling and `setHandleAudioBecomingNoisy(true)`. Don't remove any of them.
- Stream URLs expire (about 6h). Never persist them. Re-resolve on HTTP 403, both in the player and in the downloader. YouTube also refuses unexpired URLs at times, more than once per video, so the player re-resolves on every 403 after the item played (`ForbiddenRetries`). Keep `PlanMediaSource`: without it `replaceMediaItem` reuses the old source and the refused URLs.
- Downloads: OkHttp fetches streams in ranged chunks to local temp files, then ffmpeg processes **local files only** (mux with `-c copy`, or transcode audio). Don't point ffmpeg at remote URLs.
- ffmpeg is accessed only through the `FfmpegRunner` interface. The binary ships as `jniLibs/<abi>/libffmpeg.so` (with `useLegacyPackaging = true`) and runs through `ProcessBuilder` from `nativeLibraryDir`. Its build script is `tools/ffmpeg/build.sh` (pinned versions, LGPL: no `--enable-gpl`), and the build must be 16 KB page-aligned (the script checks). To support a new format, add the needed demuxer/muxer/codec/parser to the script's configure lists and rebuild both ABIs. The binaries are committed. FFmpegKit is retired: don't add it.
- Use `ProcessFfmpegRunner` through `FfmpegRunner`; build arguments with `FfmpegCommands` (inputs and outputs as `file:` paths in the cache). On Android, killing a process closes its pipes, so pipe reads can throw after a cancel: treat that as cancellation (see the runner).
- ffmpeg command builders and stream-selection logic must be pure functions with unit tests.
- Download jobs (DESIGN.md §6.4–6.5): one UIDT job per download (`DownloadScheduler`); `DownloadJobService` caps concurrency itself, because UIDT jobs can only be scheduled while the app is visible. `DownloadEngine` holds the logic and is unit-tested with fakes; keep it free of Android framework calls. The part files are the resume record. Running jobs write status with `setStatusIfRunning` so they never overwrite a user's pause or cancel.
- Every unfinished download needs a job: schedule only through `DownloadRepository` (its `scheduling` mutex covers row and job). `rescheduleStranded` runs in `MainActivity.onStart` for downloads whose job a force-stop canceled; scheduling an id that has a job would restart it.
- Blocking OkHttp calls don't notice coroutine cancellation: wrap long transfers so cancellation calls `Call.cancel()` (see `ChunkedHttpDownloader.exchange`), or a pause/stop waits for the read timeout.
- Offline playback goes through `PlayerConnection.playFile` (`RequestMetadata.mediaUri`); `PlaybackService` only accepts Uris inside the granted download folder (`isUnderGrantedTree`). Keep that check: the service is exported. `playableItem` rebuilds every controller item from id, metadata and a checked Uri: never return a controller's item with its own `localConfiguration`, which survives IPC.
- Storage (DESIGN.md §6.7): downloads go only to `Download/FreeTube/<playlist>/`, granted through the Storage Access Framework (`OpenDocumentTree` + `takePersistableUriPermission`).
  - `DownloadFolder.grant` refuses any other folder (`isFreeTubeFolder`, pure, tested).
  - `prepare()` creates `Download/FreeTube` with the file API so the picker opens inside it.
  - Every screen runs the grant through `rememberFreeTubeFolderGrant`; don't add another folder picker.
  - Every download needs a playlist: `enqueue`, `export` and `move` take a non-null name, and nothing new is written directly into `Download/FreeTube`. Files already there show as "Unsorted" (DESIGN.md §6.8).
  - Never release an old folder's grant: downloads in it stay playable under Earlier folder. Don't write to MediaStore collections and don't request `MANAGE_EXTERNAL_STORAGE` or legacy storage permissions. ffmpeg writes to the cache first; the finished file is then copied into the folder. Always handle a revoked grant.
- The "Keep video" background mode must keep loading video with the screen off. Only "Audio only" mode disables the video track.
- Queue (DESIGN.md §7.4): `onAddMediaItems` only gives items a placeholder `freetube://video/<id>` URI and must stay synchronous (an already-completed future), or the controller's follow-up commands apply out of order. `ResolvingMediaSource` fetches streams when ExoPlayer prepares the item; this relies on ExoPlayer's lazy preparation (the default), so don't turn `useLazyPreparation` off. Build items with `MediaItems` (metadata extras carry the channel URL and duration, which history needs).
- Playlist queues (DESIGN.md §7.4): the playlist a queue plays is the player's playlist metadata (`QueueSource`), not UI state. Further pages are appended by `PlaybackService` (`pickPlaylistAppend`, pure, tested). The video page follows the queue with `BrowseActions.replaceVideo` while a playlist plays.
- Saved session (DESIGN.md §7.6): `PlaybackService` saves the queue and position to Room and restores them, paused and unprepared, when it is created. Keep restored items going through `playableItem`, and don't save before `sessionRestored`: the empty start would erase the saved queue. `planRestore` is pure and unit-tested.
- Rules that must hold with the screen off live in `PlaybackService`, not in the UI or `PlayerConnection`: history recording, skipping unresolvable queue items, continuing when items are added to an ended queue, auto-play of related videos, the sleep timer (custom session command `SleepTimer.ACTION`, state in the session extras).
- Playback errors reach controllers as a bundle that keeps only the cause's class name and message: carry typed errors in the message (`PlaybackErrors`), not in exception types.
- Release builds run R8 over the whole app. Keep rules live in `app/src/main/keepRules/rules.keep` (Rhino, NewPipe's timeago patterns, protobuf-lite message fields). R8 breakage only shows at runtime: after changing dependencies or keep rules, install a release build, play a video and open a playlist.
- Download playlists (DESIGN.md §6.8):
  - The folder tree is the source of truth. `DownloadLibrary` scans it with one `DocumentsContract` child query per folder (`documentChildren`); don't use `DocumentFile.listFiles()`.
  - `mergeScan` (pure, unit-tested) joins the scan with the `downloads` rows. It follows files moved or renamed outside the app by the `[videoId]` in their names, and removes rows only for files gone from a scanned folder.
  - Playlist names go through `DownloadFileNames.folderName`. Playlist folders are looked up and created under `DownloadFolder.folderLock`.
  - Files play through `PlayerConnection.playFiles`. A file without a video id gets a `file:` media id (`MediaItems.fileMediaId`). Anything that treats a media id as a video id (history, SponsorBlock, opening the video page) must check `MediaItems.isVideoId`.
- Bot checks (DESIGN.md §5.3): `AppError.BotCheck(captchaUrl)`. A reCAPTCHA (URL set) is solved in `BotCheckActivity` (WebView), launched from `BotCheckButton` in `ErrorState` and the player. Its exemption cookies live in memory in `BotCheckCookies`, and `OkHttpNewPipeDownloader` sends them only to `youtube.com` hosts. Keep the WebView limited to `BotCheck.challengeUrl`. The sign-in kind (URL null) can't be solved without an account: don't add Google sign-in.
- Incoming links are parsed by `YoutubeLinks.parseLink` (pure, unit-tested) and opened through `FreeTubeNavHost`'s `openLinkRequest`.
- Library (DESIGN.md §5.4): subscriptions are keyed by the canonical `/channel/UC…` URL. The feed comes from `YoutubeExtractor.channelUploads` (RSS, Videos-tab fallback) through the `ChannelUploadsSource` seam, so `SubscriptionRepository` is unit-tested with fakes. Video menus (Download, Play next, Add to queue, Save to playlist), the save dialog and the queue sheet are reached through `BrowseActions` (`openVideoMenu`, `saveToPlaylist`), hosted once in the nav host. The menu's Download loads the streams in `MenuDownloadViewModel`; both it and the video page drive the sheet through `DownloadSheetController`, so download-sheet changes go there, not into one screen. Playlist pages also batch-download selected episodes (long-press, long-press again for a range; DESIGN.md §6.2): `enqueueAll` queues them in playlist order and `DownloadJobService` hands slots to the lowest id (`nextToRun`) so they start in that order. Keep both, and keep batches within `DownloadScheduler.freeSlots()` (150 jobs per app).
- SponsorBlock (DESIGN.md §14) skips segments inside `PlaybackService` (`SegmentSkipper`, with `PlayerMessage`s at segment starts), never in the UI, so skipping also works with the screen off. Use the hashed-prefix API so the video id is never sent. Parsing and `planSegments` are pure and unit-tested; the UI only reads segments and the last skip from the session extras (`SegmentExtras`).
- Captions (DESIGN.md §16):
  - Tracks come from NewPipe as TTML; `vttCaptions` asks for WebVTT with `fmt=vtt`. Caption URLs are signed and expire like stream URLs: never persist or log them.
  - DASH plans carry them as text sets in `buildDashManifest`; progressive plans side-load them. A track's `Format.id` (`Captions.trackId`, `cc:`/`asr:`) is the only place its kind is carried.
  - `PlaybackService` applies `playback.captionsEnabled` / `captionLanguage` to each new item (`applyCaptions`, `pickCaptionTrack`); the UI only changes the live selection and saves the preference.
  - Downloads embed one track (`DownloadSpec.Video.captionLanguage`); auto-generated tracks go through `cleanAutoCaptionVtt`. ffmpeg's configure calls MP4's subtitle encoder `movtext`, the command line `mov_text`.
  - `vttCaptions`, `pickCaptionTrack`, the manifest's text sets, `selectCaption`, `cleanAutoCaptionVtt` and the mux arguments are pure and unit-tested.
- In-app logs (DESIGN.md §15):
  - `LogCollector` reads the app's own logcat through the `LogSource` seam, only while `debug.loggingEnabled` is on, from the `debug.loggingLevel` recording level up (logcat's `*:<letter>` filterspec plus a check in the collector; a new level restarts reading). Lines stay in memory (5,000) and nothing goes to disk except a user-initiated export.
  - Don't add `READ_LOGS`: the app's own lines need no permission.
  - Never log stream URLs from app code, and keep `redactStreamUrls()` on exports and copies.
  - The Logging tab is shown only while the setting is on.
  - `PlaybackService` attaches Media3's `EventLogger` only while logging is on at Debug or lower.
  - `logcatArgs`, `parseLogcatLine`, `filterLogs`, `redactStreamUrls` and `formatLogCopy` are pure and unit-tested.

## Conventions

- One screen = `XxxScreen.kt` (stateless composables + a stateful entry point) + `XxxViewModel.kt`.
- To see why a screen shows an error, run `adb logcat -s FreeTube`: `toAppError()` logs the original exception (DESIGN.md §5.3). Without adb, turn on Settings → Diagnostics → *Record app logs* and open the Logging tab (DESIGN.md §15).
- Repositories return `Outcome<T>` (`Success` / `Failure(AppError)`, in `core/model/AppError.kt`). Map exceptions with `Throwable.toAppError()` and rethrow `CancellationException`. No raw exceptions in UI state.
- Navigation uses type-safe `@Serializable` routes in `ui/navigation/FreeTubeNavHost.kt`. Each bottom tab is a nested graph with its own back stack; register browse pages (video, channel, playlist) through `browseDestinations()` so they exist in every browsing tab. When re-selecting a tab, pop to the tab's **start route**, never to its graph: popping to the graph removes the start screen and breaks saving back stacks.
- Browse screens open other pages through `BrowseActions` (`ui/components/ListItems.kt`), not through the NavController directly.
- Paged lists: the extractor returns `ItemPage<ListItem>` with an opaque `PageCursor`; repositories turn it into `Flow<PagingData<ListItem>>` with `pager {}`, and screens render it with `pagedItems()` (`ui/components/States.kt`), which also draws loading, error and empty states. Call `.cachedIn(viewModelScope)` in the ViewModel.
- `stringResource` can't be called inside a `LazyColumn {}` builder; read strings before it.
- Icons are vector drawables in `res/drawable/` (Material Icons/Symbols paths), drawn with `painterResource`.
- Room schemas are exported to `app/schemas/`; commit them, and write a migration for every version bump. `MigrationTest` (instrumented) upgrades every old version; extend it when adding one.
- Strings go in `res/values/strings.xml`. Don't hardcode user-facing text.
- Licensing: NewPipeExtractor is GPL-3.0, so the app is GPL-3.0. Don't add dependencies with GPL-incompatible licenses.
- Branches: work on `dev`; `main` is the PR target.
