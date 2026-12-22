# FreeTube for Android — Design Document

Status: Draft v0.5 · Last updated: 2026-12-17

## 1. Overview

FreeTube is an Android app for browsing and watching YouTube content without a Google account. It has three core capabilities:

1. **Browse**: search, trending, channels, playlists, related videos, local subscriptions and watch history.
2. **Download**: save a video or audio-only track at a chosen resolution or bitrate. **ffmpeg** muxes the separate video and audio streams, and transcodes audio when the user picks a format or bitrate that YouTube does not serve directly.
3. **Background playback**: video and audio keep playing when the screen turns off, the app goes to the background, or the user switches apps. Lock-screen and notification controls are included.

### 1.1 Goals

- Fast native UI (Jetpack Compose, Material 3).
- No Google account, no tracking. All user data (subscriptions, history, downloads) stays on the device.
- Reliable playback that keeps going when the screen is off, the app is backgrounded or the device enters Doze.
- Resumable downloads that survive process death, with a user-selectable quality and format.
- Clear module boundaries, so that the extraction backend (YouTube changes often) can be swapped or updated in isolation.

### 1.2 Non-goals (for v1)

- Logging in to a Google account, uploading, commenting or liking.
- Live-stream DVR and downloading live streams (live playback is a stretch goal).
- Chromecast and Android TV/Auto UIs (Media3 makes these possible later).
- Distribution through Google Play. YouTube's Terms of Service forbid downloading content, so Play would reject the app. Distribute it as an APK or through F-Droid instead.

### 1.3 Legal and licensing notes

- **NewPipeExtractor is GPL-3.0**, so the app as a whole must be GPL-3.0 compatible. Add a `LICENSE` (GPL-3.0) before the first release.
- **ffmpeg** is LGPL-2.1+, or GPL if built with GPL components such as libx264. Both are fine under GPL-3.0. The app's build (§6.3) is LGPL: ffmpeg plus LAME (LGPL-2.0+) and Opus (BSD-3-Clause). Ship the ffmpeg build configuration (`tools/ffmpeg/build.sh`, also printed by `ffmpeg -buildconf`), the three license texts and a source offer with the app (Settings → Open-source licenses, M6).
- Add a disclaimer in the app: users are responsible for complying with YouTube's ToS and copyright law in their jurisdiction.

---

## 2. Platform & tech stack

| Concern | Choice | Notes |
|---|---|---|
| Language | Kotlin 2.5 (JVM toolchain 21) | Coroutines + Flow everywhere; no RxJava in app code. |
| Build | AGP 9.5 (built-in Kotlin), Gradle version catalog | `gradle/libs.versions.toml` is the single source of versions. |
| SDK | `minSdk = 37`, `targetSdk = 37`, `compileSdk = 37.1` | Very high minSdk: no compat shims needed, but the app only runs on Android 17+. Revisit if wider reach is wanted. |
| UI | Jetpack Compose + Material 3, Navigation Compose | Single-activity. |
| DI | Hilt | `@HiltAndroidApp`, `@AndroidEntryPoint`, `@HiltWorker`. |
| Extraction | [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) (JitPack) | Resolves search, channels, playlists, comments, and stream URLs (DASH/progressive/HLS). |
| HTTP | OkHttp 5 | Shared client for the extractor `Downloader`, the image loader and the download engine. |
| Playback | AndroidX Media3 (ExoPlayer + `MediaSessionService` + `media3-ui-compose`) | Background playback, notification and lock-screen controls. |
| Media processing | ffmpeg, a self-built native binary (see §6.3) | Mux, remux and audio transcode. |
| Persistence | Room (structured data) + DataStore (preferences) | |
| Images | Coil 3 (OkHttp network fetcher) | |
| Background work | JobScheduler **user-initiated data transfer (UIDT)** jobs for downloads | See §6.5. |
| Tests | JUnit 4, Turbine, MockK, Robolectric, Compose UI tests | |

---

## 3. High-level architecture

Layered, unidirectional data flow (UDF): **UI → ViewModel → Repository → Data sources**.

```
┌─────────────────────────────────────────────────────────────────┐
│ UI (Compose screens)                                            │
│  Home · Search · Channel · Playlist · VideoDetail/Player ·      │
│  Downloads · Library(Subscriptions/History) · Settings · Logs   │
└──────────────┬──────────────────────────────────┬───────────────┘
               │ StateFlow<UiState> / events      │ MediaController
┌──────────────▼───────────────┐   ┌──────────────▼───────────────┐
│ ViewModels (Hilt)            │   │ PlaybackService              │
└──────────────┬───────────────┘   │ (MediaSessionService +       │
               │                   │  ExoPlayer, foreground,      │
┌──────────────▼───────────────┐   │  mediaPlayback type)         │
│ Repositories                 │   └──────────────┬───────────────┘
│  VideoRepository             │                  │
│  ChannelRepository           │◄─────────────────┘ resolve streams
│  SearchRepository            │
│  DownloadRepository          │──────► DownloadJobService (UIDT)
│  LibraryRepository           │            │  ├─ ChunkedHttpDownloader
└──────┬───────────────┬───────┘            │  └─ FfmpegRunner
       │               │                    │
┌──────▼──────┐ ┌──────▼──────┐      ┌──────▼──────┐
│ Extractor   │ │ Room / Data │      │ ffmpeg      │
│ (NewPipe +  │ │ Store       │      │ (native)    │
│  OkHttp)    │ └─────────────┘      └─────────────┘
└─────────────┘
```

### 3.1 Package layout (single `:app` module to start)

```
io.qbase.freetube
├── FreeTubeApp.kt                 // @HiltAndroidApp, NewPipe init
├── MainActivity.kt                // single activity, NavHost
├── di/                            // Hilt modules (network, db, player, ffmpeg)
├── core/
│   ├── network/                   // OkHttp client, NewPipe Downloader impl
│   ├── model/                     // domain models (VideoSummary, StreamOption, …)
│   ├── logging/                   // in-app log capture: LogCollector, logcat parser (M8, §15)
│   └── util/                      // Result wrappers, formatting, dispatchers
├── data/
│   ├── extractor/                 // NewPipe wrappers → domain models (only place NewPipe types appear)
│   ├── db/                        // Room: entities, DAOs, AppDatabase
│   ├── prefs/                     // DataStore settings
│   ├── sponsorblock/              // SponsorBlock API client (M7)
│   └── repository/                // *Repository implementations
├── player/
│   ├── PlaybackService.kt         // MediaSessionService
│   ├── PlayerFactory.kt           // ExoPlayer configuration
│   ├── MediaSourceResolver.kt     // StreamOption → MediaSource (DASH/merging/progressive)
│   └── PlayerConnection.kt        // MediaController wrapper for UI
├── download/
│   ├── DownloadJobService.kt      // JobService for UIDT jobs
│   ├── DownloadScheduler.kt       // enqueue/cancel/pause
│   ├── ChunkedHttpDownloader.kt   // ranged, resumable HTTP
│   ├── ffmpeg/                    // FfmpegRunner, command builders, progress parser
│   └── storage/                   // Download/FreeTube grant (SAF), export, playlist folders (§6.7–6.8)
└── ui/
    ├── theme/
    ├── navigation/
    ├── components/                // VideoCard, Thumbnail, QualityPicker, MiniPlayer…
    └── screen/<feature>/          // <Feature>Screen.kt + <Feature>ViewModel.kt
```

If build times grow or the extractor needs isolating, split into Gradle modules along these boundaries: `:core`, `:data`, `:player`, `:download`, `:feature-*`.

**Rule:** NewPipeExtractor types never leave `data/extractor`. Everything above that layer uses the domain models in `core/model`. YouTube breaks extraction regularly, and this rule means a fix (a library bump or patch) touches only that one package.

---

## 4. Domain model (core)

```kotlin
data class VideoSummary(
    val id: String, val title: String, val channelName: String, val channelId: String?,
    val thumbnailUrl: String?, val durationSec: Long?, val viewCount: Long?,
    val uploadedText: String?, val isLive: Boolean,
)

data class VideoDetail(
    val summary: VideoSummary, val description: String, val likeCount: Long?,
    val streams: StreamSet, val related: List<VideoSummary>, val chapters: List<Chapter>,
)

data class StreamSet(
    val videoOnly: List<VideoStream>,   // DASH adaptive (high quality, no audio)
    val audioOnly: List<AudioStream>,   // DASH adaptive audio
    val muxed: List<VideoStream>,       // progressive (≤360p typically, has audio)
    val dashManifestUrl: String?, val hlsUrl: String?,
    val expiresAtEpochMs: Long,         // URLs expire (~6h); re-resolve after
)

data class VideoStream(val url: String, val itag: Int, val container: Container,
    val codec: String, val width: Int, val height: Int, val fps: Int, val bitrate: Int,
    val contentLength: Long?, val initRange: LongRange?, val indexRange: LongRange?)

data class AudioStream(val url: String, val itag: Int, val container: Container,
    val codec: String, val bitrate: Int, val sampleRate: Int?, val language: String?,
    val contentLength: Long?, val initRange: LongRange?, val indexRange: LongRange?)
```

---

## 5. Browsing

### 5.1 Screens

| Screen | Data source | Notes |
|---|---|---|
| Home | Browse chips Live, Gaming, Music, Trailers, Podcasts (no Shorts), led by an **Explore** (compass) chip that lists them with icons in a sheet | Laid out like YouTube's Home (§8): a header with FreeTube's mark and Settings that hides on scroll, pinned chips, a "Search FreeTube" pill at the top of the list (Home's way into Search; its header has no search icon), full-width video cards. Opens on Live. With no subscriptions, a "Try searching to get started" card follows the pill. Each browse chip has a source in `YoutubeExtractor` (`Kiosk.source`): Live and Gaming are NewPipe kiosks; **Music** is the public playlist *Top 100 Music Videos Global* (YouTube Music Global Charts), **Trailers** the Videos tab of *Rotten Tomatoes Trailers* and **Podcasts** the video results of a search for "podcast". NewPipe's own Music and Trailers kiosks read YouTube Charts, which refuses them with HTTP 403 (since 2026-12), and NewPipe reports that as an empty list, not an error. Its Podcasts kiosk reads youtube.com/podcasts, which YouTube removed. YouTube removed its classic Trending page in 2025, so the old `Trending` kiosk no longer works and is not offered. Some chips can be empty depending on region; the UI shows an empty state. Pull to refresh on every chip. |
| Subscriptions | Room `feed_videos` (§5.4) | Its own tab. A row of subscribed channels (avatar and name) with **All** (the subscriptions page), then the feed as full-width cards. Refreshes when the tab becomes visible; pull to refresh forces all. |
| Search | NewPipe `SearchExtractor` + suggestions | Opened from Home's search pill and the search icon of Subscriptions (a browse page with a back arrow, not a tab). Filters: videos/channels/playlists, sort, duration. Paging 3. |
| Channel | `ChannelInfo` + tabs (videos, shorts, playlists) | Subscribe button (local). |
| Playlist | `PlaylistInfo` | Laid out like YouTube's: a dark header (always dark, over the blurred thumbnail) with the thumbnail, name, uploader, count, description and a row of **Play** (white pill), **Save to library** and **Share** (the URL through the share sheet). The top bar is see-through over the header and turns solid with the name once the header scrolls away. **Play**, or a tap on a video, plays the playlist from there and opens the video page with the playlist panel open (§7.4). **Save to library** pages through the whole playlist (`BrowseRepository.allPlaylistVideos`, built on `collectPlaylistVideos`, pure and unit-tested, at most 5,000 videos) and creates a local playlist of the same name holding them (`LocalPlaylistRepository.createWith`, one transaction); it is a copy and does not follow later changes. "Download all" (v1.1). |
| Video detail | `StreamInfo` | Covers the screen like YouTube's watch page: no bottom nav or mini player (§8). Player, title/meta, description, chapters, related, **Download** button. While the queue plays a playlist, a playlist card ("Next: …", name · `4/123`) sits under the actions; it opens the playlist panel under the player (§7.4). |
| Downloads | Room `downloads` table | Progress, pause/resume/cancel, play offline. |
| Library | Room | Recent history, subscriptions, local playlists; "See all" pages for history and subscriptions, a page per local playlist (§5.4). |
| Settings | DataStore | Default quality (Wi-Fi/mobile), download location/format, background-play behavior, theme. |

### 5.2 Paging & caching

- Use Paging 3. One generic `CursorPagingSource` wraps NewPipe's `Page` continuation tokens, which reach the UI only as an opaque `PageCursor`. It drops items that YouTube repeats on later pages, because duplicate keys crash lazy lists.
- Every browse list is a `PagingData<ListItem>`; `ListItem` is a video, channel or playlist.
- Navigation: each bottom tab is a nested graph with its own back stack, and the video, channel and playlist pages are registered in every browsing tab's graph.
- Cache `VideoDetail` in memory (LRU, keyed by id) until `expiresAtEpochMs`. Never persist stream URLs long-term.
- Extractor calls are blocking: always run them on `Dispatchers.IO`.

### 5.3 Error handling

Map extractor exceptions to typed errors: `AgeRestricted`, `GeoBlocked`, `Unavailable`, `BotCheck` (captcha or "confirm you're not a bot"), `ExtractionBroken`, `Network`, `InvalidInput`. `ExtractionBroken` shows a message suggesting the user update the app.

`toAppError()` logs the original exception, since the UI only shows the error kind: `ExtractionBroken` with its stack trace, other kinds as one line, network errors not at all. It logs through `java.util.logging` (logger `FreeTube`), which Android forwards to logcat and which also works in JVM unit tests. Read it with `adb logcat -s FreeTube`, or on the device in the **Logging** tab when Settings → Diagnostics → *Record app logs* is on (§15).

NewPipe throws `AgeRestrictedContentException` for only some of YouTube's age gates; others (for example `LOGIN_REQUIRED: "Sign in to confirm your age"`) arrive as a plain `ContentNotAvailableException`. `isAgeGate()` maps those to `AgeRestricted` by YouTube's English wording (the status alone also covers private videos). YouTube words the reason in the app's language, so in other languages these still show as unavailable.

#### Bot checks

YouTube's bot checks come in two kinds, and `BotCheck(captchaUrl)` tells them apart:

- **reCAPTCHA** (`ReCaptchaException`, `captchaUrl` set). YouTube redirects a flagged request to Google's challenge page (`google.com/sorry/…`), which answers HTTP 429. `OkHttpNewPipeDownloader` throws with that page's URL, or with `https://www.youtube.com/` when the 429 didn't come from it (a flagged network gets redirected there too). Error states and the player show an **I'm not a bot** button. It opens `BotCheckActivity`, which shows the page in a WebView that uses the extractor's User-Agent. When the WebView leaves the challenge page, the activity keeps the `GOOGLE_ABUSE_EXEMPTION` cookie and the jar cookies that come with it, from the `google_abuse` query parameter or the cookie jar (`BotCheck.solvedCookies`). It then returns OK, and the caller retries. `BotCheckCookies` holds those cookies in memory only, and `OkHttpNewPipeDownloader` adds them to every request to a `youtube.com` host. A Cookie value that the extractor sets itself wins over them. The WebView's own cookies and storage are cleared when the activity finishes. The activity isn't exported, and it loads only an https challenge page or YouTube (`BotCheck.challengeUrl`).
- **"Sign in to confirm you're not a bot"** (`SignInConfirmNotBotException`, `captchaUrl` null). Only a Google account gets past it, and the app has none (§1.2). The message suggests trying later or on another network. There is no button.

The helpers in `BotCheck` are pure and unit-tested.

The player shows the same messages (M6). A video that fails to resolve in the service throws `ResolveException`, whose message carries the error kind as a code (`PlaybackErrors`; a solvable bot check also carries its challenge URL): a `PlaybackException` reaches controllers as a bundle that keeps only its cause's class name and message, so the typed error can't travel otherwise.

---

### 5.4 Library (M5)

Everything is local: there is no account and nothing leaves the device apart from the requests to YouTube. Tables (Room v3, AutoMigration 2→3) store the video fields lists need (`VideoColumns`: id, title, channel, thumbnail, duration, views, upload time), so lists show without a network call.

- **Subscriptions** (`subscriptions`, keyed by the canonical `https://www.youtube.com/channel/UC…` URL; channel pages, video pages and search results all give that form). Subscribing stores the name and avatar and fetches the channel's uploads at once.
- **Feed** (`feed_videos`): the latest uploads of each subscribed channel, newest first, at most 500. `YoutubeExtractor.channelUploads` reads the channel's **RSS feed** (one ~0.4 s request, 15 newest videos, no durations; Shorts are recognised by their `/shorts/` URL) and falls back to the first page of the channel's Videos tab if the feed fails. A refresh replaces each channel's rows with its latest fetch; a channel that fails keeps its cached rows and is counted ("Couldn't update 2 channels"). Channels are refreshed 4 at a time, only when older than 30 minutes (the Subscriptions tab asks when it becomes visible); pull to refresh forces all. Only one refresh runs at a time. The feed query joins `subscriptions`, so a refresh that finishes after an unsubscribe can't bring a channel back. Background refresh while the app is closed is not done (v1.1 idea: a periodic job).
- **Watch history** (`watch_history`, one row per video with the last position). `PlaybackService` records it: every 5 s while playing, on pause, and as finished when playback moves on to the next item by itself. Capped at 1000 entries. Opening a video resumes from the saved position unless the user watched less than 5 s or reached the last 10 s / 95 % (`resumePositionMs`, pure and tested). Live videos don't resume. History rows show a progress bar; entries can be removed one by one or all at once.
- **Local playlists** (`local_playlists`, `local_playlist_items` with a unique `(playlist, video)` index and a `position` column). Create from the save dialog or the Library; rename, delete, remove videos; **Play all** or tap a video to play the list from there. Reordering is a later idea.
- YouTube playlists get **Play all** too; it queues the videos loaded so far.

### 5.5 Video actions in lists

Every video row and card has a ⋮ menu: **Download** (§6.2), **Play next**, **Add to queue** (§7.4) and **Save to playlist** (§5.4). The menu only knows the row's `VideoSummary`, so **Download** opens the download sheet at once with a spinner while `MenuDownloadViewModel` loads the video's streams (an error shows in the sheet with Retry, and a bot-check button when one applies), then shows the same options as the video page. The video page has **Download · Save** (and **Queue · n** while several videos are queued) plus **Subscribe** in its channel row; the channel page has **Subscribe** in its header. The menu, the save dialog and the queue sheet are hosted once by the nav host (`LibraryActionsViewModel`) and reached through `BrowseActions`.

## 6. Downloads with ffmpeg

### 6.1 Why ffmpeg is needed

YouTube serves high resolutions (above roughly 360p) as **separate DASH streams**: a video-only stream and an audio-only stream. To produce a single playable file the app must:

1. download both streams, then
2. **mux** them into one container (`-c copy`, with no re-encode, so it is fast and lossless).

For audio downloads the user can pick a format and bitrate YouTube does not serve directly (for example MP3 192 kbps). That requires **transcoding** with ffmpeg.

### 6.2 User-facing options

When the user taps **Download** (on the video page, or in a video's ⋮ menu, §5.4), a bottom sheet offers:

- **Video**: each available resolution/fps (e.g. 2160p60, 1440p, 1080p60, 1080p, 720p, 480p, 360p, 240p, 144p), showing the codec (AV1 / VP9 / H.264) and the estimated size. The best audio stream is muxed in automatically.
  - Output container: MP4 (H.264/AV1 + AAC/Opus) or MKV/WebM (VP9/AV1 + Opus). The app picks a compatible container automatically, and the user can override it in Settings.
- **Audio only**:
  - *Original* (no re-encode): M4A/AAC ~128 kbps or WebM/Opus ~50/70/160 kbps, whatever the source offers. Fast, lossless.
  - *Converted*: MP3 (128/192/256/320 kbps), AAC/M4A (96/128/192/256 kbps), Opus (64/96/128/160 kbps). Transcoded by ffmpeg. The UI notes that upsampling above the source bitrate does not add quality.
- **Save to** (M9): the download playlist the file goes into, an existing one or a new one. Since M10 a playlist is required (§6.8).
- **Captions** (M11, video only): one of the video's caption tracks to embed, or None (§16.4). Preselected: the track the player would show while captions are on, else None.
- Options: embed thumbnail as cover art (audio), embed metadata (title, artist=channel, date).
- **Playlist batch** (several episodes of a YouTube playlist at once):
  - On a playlist page, a long-press on an episode starts selecting it (haptic tick). The top bar becomes ✕ · "N selected" · Clear, and a bottom bar shows **Download (N)**. The header's Play / Save / Share are disabled meanwhile.
  - A tap toggles an episode; removing the last one ends the selection. A long-press on another episode selects every loaded episode between it and the last long-pressed one (`PlaylistSelection`, pure, tested). Back or ✕ ends the selection. There is no Select all: ranges cover the loaded pages.
  - **Download (N)** opens the same sheet, titled "Download N episodes", with one choice for all of them (`batchDownloadChoices`, pure, tested). The episodes' streams aren't loaded, so it lists "Up to 2160p … 144p" in the Settings codec and every audio format, without sizes. Each episode's job then picks its best stream at or below the height, falling back across codecs (`selectVideo`). Captions offer the remembered and the device language; an episode without that language gets none.
  - Save to preselects the last-used playlist. Episodes that playlist already holds, or that an unfinished download will put there, are skipped, and the row says how many (`alreadyInOrQueued`, pure, tested).
  - The episodes are queued **in playlist order**, whatever order they were picked in (`DownloadRepository.enqueueAll`), and start in that order (§6.5). File names are not changed: in the download playlist the files sort by name (§6.8), which matches YouTube's order only when the titles carry episode numbers.
  - The system allows 150 pending jobs per app (§6.5): if the batch doesn't fit in what is free, the options are disabled and the sheet says how many can be queued now.
- Both entry points share the sheet's logic: `DownloadSheetController` (Save to, caption preselection, the first-download folder grant, enqueue) inside each ViewModel, `DownloadSheetHost` / `DownloadSheetEvents` in the UI, and `downloadChoices` (pure, tested) for the options and defaults.
- **Defaults** (M6): the sheet lists first, labelled *Default*, the video option the Settings defaults pick (`defaultVideoOption`: the highest height up to `download.defaultVideoHeight`, in `download.preferredVideoCodec` if that height has it, else the most compatible codec; the smallest option if all are taller) and the audio option in `download.defaultAudioFormat` (else the original M4A).

### 6.3 Shipping ffmpeg

FFmpegKit, the common Android wrapper, was **retired in 2025** and its prebuilt binaries were removed. Plan:

1. **Build ffmpeg ourselves** with the NDK for `arm64-v8a` and `x86_64` (emulator): `tools/ffmpeg/build.sh` (`ABIS=x86_64 tools/ffmpeg/build.sh` for one ABI).
   - Pinned versions with SHA-256 checks: **ffmpeg 9.1**, **LAME 3.100**, **Opus 1.6.1**, built with **NDK r30** (`30.0.16248370`) for API 37. ffmpeg's tarball must also carry a valid signature from the FFmpeg release signing key (fingerprint `FCF986EA15E6E293A5644F10B4322F04D67658D8`), checked with `gpg` in a throwaway keyring. Sources and intermediates go to `tools/ffmpeg/build/` (git-ignored).
   - Minimal configure: `--disable-everything` plus only what the pipeline uses:
     - demuxers mov, matroska, mp3, aac, ogg, flac, wav, image (jpeg, png, webp) and webvtt (captions, M11);
     - muxers mp4, ipod (m4a), mov, matroska, webm, mp3, ogg, opus, adts, flac;
     - audio decoders (aac, mp3, opus, vorbis, flac), the image decoders needed to probe cover art, and `webvtt`;
     - encoders `libmp3lame`, native `aac` and `libopus`, plus the subtitle encoders `movtext` (MP4's `mov_text`; configure spells it without the underscore) and `webvtt`;
     - the matching parsers, the bitstream filters `aac_adtstoasc`, `vp9_superframe`, `extract_extradata` and `av1_frame_split`, the filters `aresample`/`aformat`, and the protocols `file` and `pipe` only.
     No network, no swscale, no avdevice, no ffprobe.
   - Result: a 4.2 MB (arm64) or 4.9 MB (x86_64) static, stripped, position-independent executable that depends only on the system `libc` and `libm`.
   - The build must use **16 KB page alignment** (`-Wl,-z,max-page-size=16384`), which recent Android versions require. The script checks every `LOAD` segment, and that there are no text relocations, and fails otherwise.
   - LGPL build: no `--enable-gpl` and no libx264 (no video encoding is needed).
   - Both ABIs keep ffmpeg's hand-written assembly: NEON on arm64 (assembled by clang), SSE/AVX on x86_64 (assembled by `nasm`).
   - Host tools: the NDK, plus a host C compiler (ffmpeg's configure checks one and builds a small helper with it), `make`, `pkg-config` (finds Opus in the per-ABI prefix only), `nasm`, `gpg`, `curl`, `tar` and `xz`. The script checks for them first. On Debian/Ubuntu: `apt install build-essential pkg-config nasm gnupg curl xz-utils`.
   - The built binaries are committed under `app/src/main/jniLibs/`, so a clone builds without the NDK. Rerun the script when bumping a version.
2. **Packaging**: build ffmpeg as an executable named `libffmpeg.so`, put it under `app/src/main/jniLibs/<abi>/`, and set `packaging.jniLibs.useLegacyPackaging = true` so it is extracted to `nativeLibraryDir`. That is the one app location that is allowed to hold executables on modern Android. Run it with `ProcessBuilder`.
   - The alternative is to link libav* through JNI and call `ffmpeg_main`. That is more work and harder to cancel safely. The process approach isolates crashes and makes cancellation a simple `Process.destroy()`.
3. Wrap it behind an interface so the implementation can be swapped (for example for a maintained FFmpegKit fork, or Media3 `Transformer` for the pure-mux case):

```kotlin
interface FfmpegRunner {
    /** Emits progress 0..1 and completes, or throws FfmpegException with stderr tail. */
    fun run(args: List<String>, expectedDurationMs: Long?): Flow<FfmpegProgress>
}
```

`ProcessFfmpegRunner` is the implementation:
- It runs `nativeLibraryDir/libffmpeg.so` with `-hide_banner -nostdin -nostats -loglevel warning -progress pipe:1` before the command's own arguments.
- `FfmpegProgressParser` (pure) turns the `out_time_us=` / `progress=` blocks on stdout into `FfmpegProgress`. The fraction is the output time divided by the known duration.
- stderr is drained in parallel; its last 40 lines go into `FfmpegException` when ffmpeg exits with a non-zero status.
- Cancelling the flow sends SIGTERM, then SIGKILL after 2 s. The output file is then incomplete, and the caller deletes it.

`FfmpegCommands` (pure) builds the argument lists, and `VideoContainer.forCodecs` picks the mux container:
- H.264, VP9 or AV1 with AAC → MP4;
- VP9 or AV1 with Opus → WebM;
- anything else → MKV.

Paths are passed as `file:<path>`, so a colon in a path is never read as a protocol. Cover art is embedded in MP3 (ID3 `APIC`) and M4A (`covr`). Ogg/Opus can't carry a cover as a stream, so Opus downloads have no cover.

Tests:
- JVM unit tests cover the parser and the commands, and drive the runner with a fake ffmpeg script.
- `FfmpegDeviceTest` (instrumented) makes its fixtures on the device with `MediaCodec` + `MediaMuxer` (H.264, VP9, AAC, Opus), then muxes and transcodes them with the real binary.

### 6.4 Download pipeline

```
Enqueue (UI) ─► DownloadRepository.enqueue: insert(QUEUED) ─► DownloadScheduler.schedule(UIDT job)
      │
DownloadJobService.onStartJob ─► waits for a free slot ─► DownloadEngine.run(id)
  1. Resolve   : fetch fresh stream info (URLs expire); planDownload(streams, spec) picks the streams
  2. Fetch     : ChunkedHttpDownloader → cache/dl/<id>/video-<itag>.part, audio-<itag>.part
                 (+ captions.vtt when the spec names a caption track, best effort, §16.4)
                 • HTTP Range requests in 10 MB chunks (avoids throttling of large single requests)
                 • video and audio in parallel; resumable: the part file's length is the offset
                 • 403/410 → re-resolve the URLs once, then continue from the offset
                 • 5xx/429 and dropped connections: a few retries with fresh connections
  3. Process   : FfmpegRunner → cache/dl/<id>/output.<ext>, then an `output.done` marker
                 • mux:  -c copy, container from the codecs (MP4 / WebM / MKV, §6.3); captions as mov_text (MP4) or WebVTT
                 • audio original: -c copy into M4A or Opus
                 • audio convert:  libmp3lame / aac / libopus at the chosen bitrate, cover art if the format can carry it
  4. Export    : copy the output into the user's folder (§6.7) through DocumentFile.createFile +
                 ContentResolver.openOutputStream, into the download's playlist folder (§6.8; the
                 folder is created if missing); store the document Uri in Room
  5. Cleanup   : mark COMPLETED, delete cache/dl/<id>, post the completion notification
```

ffmpeg always writes its output to the app's cache directory first, because it cannot write to a `content://` Uri. Step 4 then copies the finished file into the user's folder, so a crash never leaves half-written files there. The `output.done` marker lets a later run skip straight to the export, for example after the folder was lost and picked again.

Between steps the engine checks that the download is still wanted, so a pause or cancel during processing doesn't end in COMPLETED. Failures are mapped to a `DownloadError` kind: `FOLDER_ACCESS_LOST`, `NETWORK` (after 8 failed attempts in a row; progress resets the count), `UNAVAILABLE`, `NO_MATCHING_STREAM`, `PROCESSING` (ffmpeg failed), `STORAGE_FULL`.

The stream is chosen again at each run from the saved spec, because the URLs from an earlier run may have expired. If the exact height/fps/codec is gone, the engine falls back to the same height in another codec, then to the best stream below.

Why the app downloads first and does not point ffmpeg at the URLs: ffmpeg's HTTP client is easily throttled by YouTube, cannot resume across process death, and is hard to report progress for. Our own OkHttp downloader handles ranges, retries, URL refresh and per-byte progress. ffmpeg only ever reads local files, which also lets us build it with only the `file` protocol, so no TLS is needed in the ffmpeg build.

**Cancellation and network changes.** A blocking socket read doesn't notice coroutine cancellation, so each HTTP call has a watcher that cancels the call (closing the socket) when the coroutine is cancelled. Without it, a pause, cancel or job stop on a stalled connection (network lost) would wait for the 30 s read timeout. Idle pooled connections are dropped when a job run starts and in `JobService.onNetworkChanged`, because connections from before a network change can be dead.

**YouTube 403s.** YouTube sometimes refuses freshly resolved stream URLs with 403 for a few seconds. The re-resolve and the retries cover this; it shows up as a short pause in progress, not a failure.

### 6.5 Running downloads in the background

- Run downloads as a **JobScheduler user-initiated data transfer (UIDT) job** (`JobInfo.Builder#setUserInitiated(true)`, `RUN_USER_INITIATED_JOBS` permission, network constraint, `setEstimatedNetworkBytes`). This is the platform-recommended mechanism for user-started transfers. It shows a required notification (`setNotification` in `onStartJob`) and is not subject to the time limit that applies to `dataSync` foreground services. Jobs are persisted (`RECEIVE_BOOT_COMPLETED`), so they survive a reboot.
- One job per download, scheduled right away. A UIDT job can only be scheduled while the app is visible, so the concurrency cap (`download.maxConcurrent`, default 2) is applied inside `DownloadJobService`: a job waits for a free slot and shows "Queued" meanwhile.
- Slots go to the **lowest waiting download id** (`nextToRun`, pure, tested). Ids grow with enqueue order, so downloads start in the order they were queued, a playlist batch in its YouTube order, whatever order JobScheduler starts the jobs in. A job waits 0.5 s before competing so jobs scheduled together have all registered. The Downloads tab lists unfinished downloads in that order too.
- JobScheduler refuses more than **150 pending jobs per app**. `DownloadScheduler.freeSlots()` reports what is left (keeping 10 spare), `schedule` returns false instead of throwing past the limit, and a batch row whose job is refused is left paused, to resume later.
- **Network loss**: the system stops the job (connectivity constraint) and `onStopJob` returns `true`, so it is rescheduled for when the network is back, without a backoff penalty. Progress is kept in the part files and the status shows "Waiting for network". If a run instead ends with a network error while still running, the job waits up to a minute for a validated network and tries again in the same job, so it doesn't pay a backoff either. Real failures use a linear 30 s backoff.
- **Pause** sets PAUSED and cancels the job; the part files stay. **Resume** schedules it again. **Cancel** cancels the job and deletes the row and its work folder. A stop from the system's task manager (`STOP_REASON_USER`) counts as a pause.
- The ffmpeg step also runs inside the job. If the job is stopped mid-process, it re-runs from scratch, because muxing is fast and idempotent.
- **Leaving the app** doesn't affect a job. If the process is killed, JobScheduler runs the job again and it goes on from the part files. When it does so is up to Android: on the emulator between at once and 40 s, but once a ready job waited over 9 minutes on an idle device, until the app was opened. A force-stop cancels the app's jobs: `DownloadRepository.rescheduleStranded`, called from `MainActivity.onStart`, schedules unfinished downloads that have no job (`strandedDownloads`, pure, unit-tested). Paused and failed ones wait for the user. A download whose job is refused is left paused.
- The progress notification is updated at most once a second. Completion and failure each post a separate notification that opens the Downloads screen.

### 6.6 Room schema (downloads)

```
downloads(
  id PK, video_id, title, channel, thumbnail_url, duration_ms,
  kind (VIDEO|AUDIO), spec_json            -- DownloadSpec as JSON: video height/fps/codec or audio format
  status (QUEUED|WAITING_FOR_NETWORK|RESOLVING|DOWNLOADING|PROCESSING|PAUSED|COMPLETED|FAILED|CANCELED),
  video_bytes_done, video_bytes_total, audio_bytes_done, audio_bytes_total,
  process_progress REAL, output_uri, output_name, output_size,
  error_kind (DownloadError), error_message, retry_count, created_at, updated_at,
  playlist TEXT NULL                       -- M9: target playlist folder name (§6.8); NULL only in rows from before M10
)
```

Added in database version 2 with an `AutoMigration(1 → 2)`. M9 adds the `playlist` column in version 4 (`AutoMigration(3 → 4)`, existing rows get NULL; `MigrationTest` covers it). Status writes from a running job use `setStatusIfRunning`, which never overwrites PAUSED or CANCELED set by the user meanwhile.

### 6.7 Download folder and storage permission

Downloads go into **one fixed folder, `Download/FreeTube`**, on the device's main storage, never into the shared Movies and Music collections. Each download playlist is a folder inside it (§6.8), so every download ends up at `Download/FreeTube/<playlist>/<file>`. Since M10 the folder is fixed. Before, the user could pick any folder. The app gets access to it through the Storage Access Framework:

1. **First download**: before enqueuing, if the app has no access to `Download/FreeTube` yet, show a short explanation: "FreeTube saves downloads in Download/FreeTube, one folder per playlist. Tap *Use this folder*, then *Allow*." Then:
   - **Create the folder**: the app creates `Download/FreeTube` itself with the plain file API (`File(getExternalStoragePublicDirectory(DIRECTORY_DOWNLOADS), "FreeTube").mkdirs()`). Apps may create folders in `Download/` without a permission, and this touches no MediaStore collection.
   - **Open the picker inside it**: launch the system folder picker (`ActivityResultContracts.OpenDocumentTree`) at `primary:Download/FreeTube`, so the user only confirms.
   - **If creating it failed** (an OEM build that refuses), the picker opens at `Download/` and the explanation instead asks the user to tap *New folder* and name it "FreeTube".
   - The picker cannot grant the root of `Download/` itself (Android 11+ refuses it). That is why there is one granted folder with the playlists inside it, rather than playlists directly under `Download/`.
2. **Only Download/FreeTube is accepted**: `DownloadFolder.grant` checks the picked tree first.
   - `isFreeTubeFolder(authority, treeDocumentId)` (pure, tested) accepts only the external storage provider's `primary:Download/FreeTube`, ignoring case and a trailing slash.
   - Any other folder, including one on an SD card, is refused. Its permission is not kept, and the user sees "FreeTube saves downloads only in Download/FreeTube" with *Choose folder* to try again.
   - One composable, `rememberFreeTubeFolderGrant`, runs this whole flow (explain, create, pick, refuse and retry) for the video page, the Downloads tab and Settings.
3. **Persist the grant**: call `contentResolver.takePersistableUriPermission(uri, READ | WRITE)` and store the tree Uri in DataStore (`download.folderUri`). The grant survives reboots and app updates.
4. **Layout inside the folder**: one subfolder per download playlist, with video and audio files flat inside it (§6.8). New downloads always go into a playlist. Files directly in `Download/FreeTube` (added by hand, or from before M10) are listed as **Unsorted**. Before M9 the layout was `Video/` and `Audio/` subfolders; those read as two playlists. File names are `<title> [<videoId>].<ext>`, with characters that are illegal in file names replaced.
5. **Lost access**: before each export, check `contentResolver.persistedUriPermissions` and that the folder still exists. If the grant is gone (the user revoked it or deleted the folder), mark the download `FAILED` with `FOLDER_ACCESS_LOST`.
   - The Downloads screen then shows a banner, its header says the folder can't be accessed, and Retry runs the grant flow (point 1).
   - After access is granted again, every download that failed this way is retried. The processed file is not lost: it stays in the cache until it has been exported or the download is canceled.
   - `isUsable()` also requires the stored folder to be `Download/FreeTube`, so an install still set to another folder from before M10 shows the same banner and must grant `Download/FreeTube` before it can download again.
6. **No folder choice**: the Downloads screen and Settings no longer offer "Change download folder".
   - They show the fixed path, plus **Grant access** while access is missing.
   - Downloads made before M10 in another folder stay where they are. The app keeps that folder's grant (it never releases one) and lists them in an **Earlier folder** section while the grant lasts (§6.8). Nothing is moved.
7. **Name clashes**: if a file with the same name exists (the same video in another quality), the documents provider adds ` (1)`, ` (2)`, … to the new name.

Why SAF and not "All files access" (`MANAGE_EXTERNAL_STORAGE`): the folder picker is the system's permission prompt for this exact case. It grants access to one folder only, needs no special manifest permission, and works the same on every device. "All files access" would grant much more than the app needs.

Why a fixed folder: every download is in one predictable place that the user, a file manager and other media players can find, organised by playlist. The cost is that downloads can't go to an SD card.

Offline playback: the Downloads screen passes the stored document Uri to `PlaybackService` through `MediaItem.RequestMetadata.mediaUri`. The service plays it with a local data source, and only accepts a Uri that lies inside a granted download folder, because the service is exported and must not open arbitrary content Uris for other apps. "Inside" means the granted tree Uri itself or a document under it (`isUnderGrantedTree`, pure, tested), not a bare string prefix. The check also covers a Uri a controller puts in the item's `localConfiguration`, which survives IPC: `playableItem` rebuilds every incoming item from its id, metadata and a Uri it checked, so a controller can't set a Uri, MIME type or DRM license URL of its own. Only the queue's own `freetube://video/<id>` placeholder passes, and its id is validated. It plays in the background like any other item.

### 6.8 Download playlists (M9)

Downloads are organised into playlists, and **each playlist is a folder** inside `Download/FreeTube` (§6.7). Since M10 every new download goes into a playlist. The folder tree is the source of truth, so what the app shows matches what a file manager or another media player sees.

```
Download/FreeTube/                        ← the granted folder (§6.7)
├── Kiem-chuc-dai-hoang/                  ← playlist "Kiem-chuc-dai-hoang"
│   ├── [Dịch chuẩn] #1 Kiếm chúc … [abc123].m4a
│   └── [Dịch chuẩn] #2 Kiếm chúc … [def456].m4a
├── Lofi mix/
│   └── … [ghi789].mp4
└── a loose file [jkl012].mp3             ← "Unsorted": files directly in the folder (none are added since M10)
```

**Rules**

- A playlist is a direct subfolder of the granted folder. Its video and audio files sit flat inside it: there is no `Video/`/`Audio/` split, so a music or audiobook player sees one ordered folder. There is only one level; folders inside a playlist folder are ignored.
- Folders from before M9 (`Video/`, `Audio/`) show up as playlists named "Video" and "Audio". Nothing is moved or migrated.
- Files directly in the granted folder form **Unsorted**, shown only when it has files. It can't be renamed or deleted, and since M10 nothing is saved or moved into it. Its files can be moved into a playlist or deleted.
- The playlist name is the folder name. `DownloadFileNames.folderName` (pure, tested) cleans a typed name:
  - characters illegal in file names are replaced, as for file names, and whitespace is collapsed;
  - leading and trailing dots and spaces are trimmed;
  - the result is at most 255 UTF-8 bytes, and is never empty, `.` or `..`.
  Names compare case-insensitively (FAT/exFAT SD cards are), so typing an existing name reuses that folder.
- Download playlists are separate from Library's local playlists (§5.4): those list online videos stored in Room; these are files on disk.
- The same video can be in several playlists, as separate files. If the chosen playlist already holds a file of the same video id, the sheet says "This video is already in this playlist." but still allows the download (`alreadyInPlaylist`, pure, tested); a name clash gets the provider's ` (1)` (§6.7).

**Choosing the playlist (download sheet, §6.2)**

- Below the quality options, a **Save to** row opens a dropdown:
  - the existing playlists, from the last scan;
  - **New playlist…**, a text field.
  Since M10 there is no "No playlist" entry.
- The list is `saveToChoices` (pure, tested): the scanned folders plus the playlists that unfinished downloads will create, so a second download into a just-created playlist finds it.
- It defaults to the playlist used last (`download.lastPlaylist`, `defaultSaveTo`) if it is still offered. Renaming or deleting that playlist in the app updates the setting.
- With no playlist chosen, the quality options are disabled and the row says "Choose a playlist first". If there are no playlists at all, tapping the row opens **New playlist…** directly.
- Opening the sheet rescans the folder.
- At enqueue, the choice is stored in `downloads.playlist`, never NULL since M10 (`DownloadRepository.enqueue` takes a non-null name). A new playlist's folder is created at export, so cancelling the download doesn't leave an empty folder.
- If the app has no access to `Download/FreeTube` yet, the grant step (§6.7) runs first. The dropdown then offers only New playlist.

**Export**

- `DownloadExporter.export(source, playlist, displayName)` takes a non-null playlist. It finds the playlist folder (case-insensitively) or creates it, then writes the file as before.
- A download queued before M10 with no playlist (NULL) is exported into "Video" or "Audio" by its kind (`exportPlaylist(row)`, pure, tested), the playlists M9 made of the old layout. Nothing is ever written directly into `Download/FreeTube`.
- If the folder was deleted or renamed outside the app meanwhile, the export creates it again under the stored name.
- A rename through the app also updates `downloads.playlist` of unfinished rows, so they export into the renamed folder.
- `DownloadEngine` stays free of Android calls: it only passes the playlist name through.

**Scanning (`DownloadLibrary`, in `download/storage/`)**

- It lists the granted folder with `DocumentsContract.buildChildDocumentsUriUsingTree`: one query for the folder itself, then one per playlist folder. Each query reads only the document id, display name, MIME type, size and last-modified columns. Don't use `DocumentFile.listFiles()`: it runs another query for every property of every file.
- Files with a `video/*` or `audio/*` MIME type count; other files are ignored.
- It runs on `@IoDispatcher`. The result is kept in memory and refreshed:
  - when the Downloads tab or a playlist page resumes;
  - when a download completes;
  - after every change the app makes;
  - on pull to refresh.
- A missing or revoked grant gives the same folder-problem state as today (§6.7 point 4).

**Matching files with Room**

- `mergeScan(scan, rows, sort)` (pure, tested) joins the scanned files with completed `downloads` rows.
  - It matches first by document id, then by the video id in the file name. `DownloadFileNames.videoId(name)` parses the trailing ` [id]` before the extension, ignoring a provider's ` (1)` suffix.
  - The same video can be in several files (other qualities, other playlists), so every file/row pair with the same video id is scored, and the best pairs are taken first: the same file name (a folder renamed or moved), then the same extension, then the same folder.
  - This survives renames and moves made outside the app. When a row's file has moved, its `output_uri` is updated.
- How a file is shown:
  - a matched file shows the row's thumbnail, channel and duration;
  - an unmatched file with a video id shows that video's YouTube thumbnail;
  - a file without an id shows its name and a generic audio or video icon.
- Rows with no file:
  - a completed row whose file was in a scanned folder (the granted folder or one playlist folder below it) and is gone was deleted outside the app. Its row is removed. Document ids are compared as paths, as the external storage provider makes them; a provider with opaque ids never has its rows removed this way.
  - rows under an earlier folder (§6.7 point 6) are listed in an **Earlier folder** section while that grant lasts.
- A scan that fails part way (for example because the grant was revoked) changes nothing in the table.
- **Order**: playlists are sorted by name, with Unsorted last. Items within a playlist are in natural order of their file names by default (`NaturalOrder`, pure, tested). It compares digit runs as numbers and ignores case, so "#2" comes before "#10". `download.playlistSort` switches to newest first, by last-modified time.

**Downloads tab**

- **Top bar**:
  - the title and "Saving to Download/FreeTube";
  - **Grant access**, only while access to the folder is missing (§6.7 point 6);
  - **+**, which creates an empty playlist (its folder is created at once).
- **In progress**: every unfinished download (queued, running, paused or failed) with today's controls. The subtitle names its target playlist. A finished download leaves this section and appears in its playlist.
- **Playlists**:
  - one row per playlist: cover (the thumbnail of its first item), name, item count, total size, and a ▶ **Play all** button;
  - ⋮ on a row: **Rename**, **Delete**.
- Pull to refresh rescans. A bar shows while a playlist change runs, and the menus are disabled meanwhile.
- Tapping a playlist opens its page: `DownloadPlaylistScreen` with `DownloadPlaylistViewModel`, a `DownloadPlaylistRoute(name)` in the Downloads graph (`name` null for Unsorted). The sort menu (name / newest first) is in its top bar.
  - The header has **Play all** and **Shuffle**, then the items in order.
  - Tapping an item plays the playlist from that item.
  - ⋮ on an item: **Move to playlist…**, **Delete file**.

**Playback**

- Play all queues the playlist's files through `PlayerConnection.playFiles(items, startIndex)`. It generalises `playFile`: the same `RequestMetadata.mediaUri` path and the same granted-folder check in `PlaybackService` (§6.7).
- The media id is the video id when the file name has one, so history records it as for `playFile`. Otherwise it is `file:<document id>`, and `PlaybackService` skips history, SponsorBlock and auto-play of related videos for that item.
- Shuffle turns on the player's shuffle mode and starts at a random file. Play all (and a YouTube playlist's Play all) turns it off again.
- The mini player and the queue sheet open no page for an item without a video id.
- Like any offline item, it keeps playing with the screen off (§7.2).

**Changes made in the app**

- **Rename playlist**: `DocumentsContract.renameDocument` on the folder. The documents inside get new Uris, so a rescan follows and re-matches the rows (above).
- **Delete playlist**: a dialog confirms and shows the item count. Deleting the folder deletes its files (`deleteDocument` is recursive for a directory) and removes their completed rows. Since M10 a playlist that unfinished downloads still target can't be deleted: the app says "Cancel or finish its downloads first" (`ChangeResult.HAS_DOWNLOADS`).
- **Move file**: to another playlist or a new one, never to Unsorted (since M10). `DocumentsContract.moveDocument(file, fromFolder, toFolder)`. If the provider doesn't support moving (no `FLAG_SUPPORTS_MOVE`, as on some SD-card providers), the file is copied and then deleted. A name clash gets the provider's ` (1)` suffix.
- **Delete file**: as today (§6.7), and the row is removed.
- `DownloadLibrary` runs one scan or change at a time (a mutex), and looks up and creates playlist folders under the same lock as exports, so two downloads finishing into a new playlist don't create "Name" and "Name (1)".
- While a change runs, the page shows progress and blocks other changes.

---

## 7. Playback & background play

### 7.1 Components

- **`PlaybackService : MediaSessionService`** owns one `ExoPlayer` and one `MediaSession`. It is declared with `android:foregroundServiceType="mediaPlayback"` and needs these permissions: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`. The media notification is exempt from `POST_NOTIFICATIONS`, so playback never asks for it (downloads do, §9). The service builds the player with decoder fallback on (`DefaultRenderersFactory.setEnableDecoderFallback(true)`), so a hardware decoder that fails to start falls back to the next one. That fallback only covers decoders that fail to *start*. A decoder that starts and then fails while decoding (`ERROR_CODE_DECODING_FAILED`, for example the emulator's `c2.goldfish.*` decoders without a host GPU, or a broken hardware decoder on a phone) is added to `FailedDecoders` for the rest of the process. The service then prepares the item again at the same position; the renderers' `MediaCodecSelector` leaves failed decoders out, so the next decoder for the format (usually Android's software one) takes over. A decoder fails this way only once: if it is the only one for the format, it is kept and its error shows. While in-app logging is on (§15), the service also attaches Media3's `EventLogger` to the player.
- The UI talks to the player **only through a `MediaController`** (`PlayerConnection`, connected in `MainActivity.onStart` and released in `onStop`). The Activity never owns the player. That is what lets playback survive the Activity being destroyed, the screen turning off and the app being swiped from recents (configurable).
- Media3 automatically posts the media notification and starts and stops the foreground state while the player is playing. Lock-screen, Bluetooth and headset controls come from the `MediaSession`.
- The session loads its artwork (notification, lock screen, Bluetooth) through the app's Coil `ImageLoader` (`CoilBitmapLoader`, wrapped in Media3's `CacheBitmapLoader`), so a thumbnail the app has shown comes from Coil's disk cache: a downloaded file playing offline keeps its artwork. Artwork embedded in the file, and non-http(s) Uris, go to Media3's `DataSourceBitmapLoader`.

### 7.2 Keep playing with the screen off: checklist

| Requirement | How |
|---|---|
| Process stays alive | Foreground `mediaPlayback` service (Media3 handles `startForeground`). |
| CPU and Wi-Fi stay awake | `player.setWakeMode(C.WAKE_MODE_NETWORK)` (holds partial wake lock + Wi-Fi lock while playing). |
| Audio focus | `setAudioAttributes(AudioAttributes(USAGE_MEDIA, AUDIO_CONTENT_TYPE_MOVIE), handleAudioFocus = true)`. |
| Screen stays on while watching | `VideoPlayer` applies `Modifier.keepScreenOn()` while the player `isPlaying`, so the display timeout doesn't turn the screen off mid-video. Paused, ended or left: the normal timeout applies. The mini player and background audio don't keep the screen on. |
| Headphones unplugged | `setHandleAudioBecomingNoisy(true)`. |
| Background mode | User setting with two values, applied when the UI goes to the background or the screen turns off (`ProcessLifecycleOwner` `ON_STOP`) and reversed on `ON_START`:<br>• **Audio only** (default, saves data): disable the video track with `trackSelectionParameters.setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)`. ExoPlayer stops fetching video segments and plays audio only.<br>• **Keep video**: change nothing. ExoPlayer **keeps downloading and decoding video segments with the screen off**, so the picture is there immediately, without rebuffering, when the user returns. The wake and Wi-Fi locks from `WAKE_MODE_NETWORK` keep the loading going. The video surface is detached while not visible, which ExoPlayer handles. |
| Paused in the background, then stopped by Android | The queue and position are saved and restored (§7.6). |
| Swipe from recents | `onTaskRemoved`: keep playing if the setting allows, otherwise `stopSelf()` when paused. |
| Expired or refused stream URLs during a session | On `PlaybackException` with HTTP 403/410, re-resolve `StreamInfo`, rebuild the `MediaSource` and restore the position. YouTube also refuses unexpired URLs at times, possibly again later in the same video, so every 403 after the item has played re-resolves (`ForbiddenRetries`); after 2 refreshes that never start playback the error shows, and Retry starts over. The fresh item goes in with `replaceMediaItem`, which keeps the current source if `canUpdateMediaItem` allows it; Media3 compares only the URI (the same placeholder every time), so `FreeTubeMediaSourceFactory` wraps plan sources in `PlanMediaSource`, which allows an update only for the same plan. |
| Picture-in-picture | `android:supportsPictureInPicture="true"` + `setPictureInPictureParams(autoEnterEnabled=true)` while playing video. |
| Sleep timer (v1.1) | Coroutine in the service that pauses after N minutes or at end of track. |

### 7.3 Media sources

- **Plan first**: `planPlayback()` (pure, unit-tested) turns a `VideoDetail` into a `PlaybackPlan`, which travels as the `MediaItem`'s local-configuration tag. `FreeTubeMediaSourceFactory` turns the plan into a `MediaSource`.
- **Adaptive (default)**: the app writes its own static DASH manifest (`buildDashManifest()`, pure and unit-tested) from the video-only and audio-only streams' init and index byte ranges, and plays it through `DashMediaSource`. Every quality is one `SegmentBase` representation, so ExoPlayer's adaptive selection switches qualities mid-stream and fetches short byte ranges, which YouTube doesn't throttle.
  - The manifest holds **one video codec family**, so a quality switch never changes decoders: the first of H.264, VP9, AV1 that the device can play and that reaches the wanted height. VP9 and AV1 count only when a hardware decoder exists (`HardwareCodecs`).
  - Audio: the highest-bitrate original-language track (dubbed and descriptive tracks are skipped when an original exists); M4A wins ties.
  - Default quality: on each new item the service clears any fixed quality and caps the video height at the Wi-Fi or mobile setting (§10) with `setMaxVideoSize`. The player's quality picker sets a `TrackSelectionOverride` for one height, or clears it for Auto.
- **Fallback**: progressive muxed stream (≤360p).
- **Live**: HLS URL → `HlsMediaSource`.
- **Offline**: a completed download plays from its `output_uri` through the same service, so downloaded files also get background play.
- Use one `OkHttpDataSource.Factory` with the same User-Agent the extractor uses. Wrap it in Media3's `SimpleCache` (~250 MB) for seek-back.

### 7.4 Queue

The `MediaSession` playlist is the queue. `MediaItem.mediaId = videoId`, and `MediaMetadata` holds the title, artist (channel), artwork URI (the thumbnail) and, in its extras, the channel URL and duration (`MediaItems`). Controllers (UI, Bluetooth, Auto) send only the id and metadata and never see stream URLs.

**Late resolution (M5).** `onAddMediaItems` only gives each item a placeholder URI (`freetube://video/<id>`); it does no network work and answers with an already-completed future, so the controller's next commands apply in order. `FreeTubeMediaSourceFactory` turns a placeholder into a `ResolvingMediaSource`, which fetches the streams (`PlaybackResolver`) when the player **prepares** the item and then plays the planned source (§7.3). ExoPlayer prepares playlist items lazily (`useLazyPreparation`, the default): an item is prepared when it is about to play or when the player buffers ahead into it near the end of the previous one. So queuing a 50-video playlist costs no requests, URLs are fresh when an item plays, and the next item is usually resolved before the current one ends, also with the screen off. A video that can't be resolved (removed, private) fails with its `AppError`; in a queue the service skips to the next item.

**Queue actions** (`PlayerConnection`):
- *Play* (opening a video page): continues the current item, jumps to the video if it is queued, otherwise inserts it after the current item when several videos are queued (the rest of the queue stays) or replaces a single-item queue.
- *Play next* / *Add to queue*: insert after the current item / append (no duplicates; *Play next* moves a queued video). With an empty queue they just play the video. If the queue had already played to its end, the service continues with the added video (`onTimelineChanged`): the session doesn't apply a controller's follow-up seek in order with the add, so this can't be done from the controller.
- *Play all* (local or YouTube playlist), or a tap on one of its videos: replaces the queue with the playlist and plays from that video.
- The queue sheet (from the mini player, or the video page's **Queue** button) lists the queue: tap to play an entry, × to remove it, **Clear queue**.

**Playlists.** A queue started from a playlist carries it as the player's **playlist metadata** (`QueueSource`, `PlaylistContext`: title = name, artist = uploader, extras with the YouTube URL and video count; no URL for a local playlist). The service and every controller see the same context, so no custom command is needed.
- *Play* of a video that isn't in a playlist queue leaves the playlist, as in YouTube: it replaces the queue and clears the metadata. *Play next* and *Add to queue* still add to it. *Play files* clears it, and so does the service when the queue becomes empty.
- **Continuation**: the UI queues only the pages it loaded. When the current item is within `PLAYLIST_PREFETCH_ITEMS` (3) of the end of a YouTube playlist queue, `PlaybackService` pages the playlist (`BrowseRepository.playlist` / `playlistPage`, cursor kept in memory, reset when the playlist metadata changes) and appends the videos not queued yet (`pickPlaylistAppend`, pure, unit-tested; live streams and Shorts in the playlist stay). It runs in the service, so a long playlist goes on with the screen off.
- **Video page**: while this page's video plays in a playlist queue, the Queue button gives way to a playlist card (`PlaylistCard`: next video, name · position from `playlistPosition`). Tapping it shows `PlaylistPanel` under the player in place of the details. The panel is a sheet with rounded top corners and a drag handle, holding the name, position, uploader, × (or Back, or dragging the header down) to collapse, repeat (off → playlist → this video) and shuffle (the player's own modes), and the queue with the current video highlighted and marked with a now-playing badge on its thumbnail; tapping a video plays it, ⋮ opens the video menu.
- **Starting from a playlist page** (YouTube or local: Play, Play all or a tapped video) opens the video page with the panel open, as YouTube does (`BrowseActions.openPlaylistVideo`, `VideoRoute.showPlaylist`). The panel slides up once the item is current (`VideoRoute.slidePlaylistIn`, also when it is opened from the card); a page that follows the playlist shows it in place, without sliding again.
- **The page follows the playlist**: when the current item moves on from the video this page shows (auto-advance, previous/next, a tap in the panel), the page is replaced by the new video's page (`BrowseActions.replaceVideo`, which pops the current video page; `VideoRoute.showPlaylist` keeps an open panel open), so Back returns to where the playlist was opened. Without a playlist, only previous/next open the new page, as before. Full screen follows the route's video id, so a following page stays full screen while it loads.

**Auto-play** (M6, setting `playback.autoplayRelated`, off by default): when the queue plays to its end, the service appends the first related video of the last item that is neither live nor a Short nor already queued (`pickAutoplayNext`), and the `onTimelineChanged` rule above plays it. It runs in the service, so it also works with the screen off. Downloaded files don't trigger it (they play offline). The queue is kept across process death (§7.6).

### 7.5 Sleep timer (M6)

The sleep timer lives in `PlaybackService`, so it fires with the screen off. Choices: 15, 30, 45, 60, 90 minutes or **End of video**.
- Controllers set it with the custom session command `SleepTimer.ACTION` (offered only to the app's own controller, in `onConnect`). The service publishes the state in the session extras; `PlayerConnection.sleepTimer` reads them. It is set from the player's settings sheet (gear), and while it runs a bedtime chip in the player's top bar shows the time left.
- A timed timer pauses the player from a coroutine. *End of video* uses ExoPlayer's `pauseAtEndOfMediaItems` and clears itself when that pause happens, or when the queue ends; it then suppresses auto-play.
- Set while the queue has already ended, *End of video* waits for the next video to end.

### 7.6 Keeping the session across app switches

While something plays, the foreground service protects the process. Once paused in the background it loses that protection: Android stops the idle service within minutes, or kills the whole process for memory. Neither gives the app a chance to save, and `onSaveInstanceState` doesn't help, because the service can go while the activity stays. So `PlaybackService` keeps the queue on disk as it changes (`PlaybackSessionRepository`, tables `playback_queue` and `playback_state`, database version 5):
- **Saved**: each item's id, metadata and, for a downloaded file, its document Uri; the current index and position; repeat, shuffle and the playlist (`PlaylistContext`). Never stream URLs. The queue is written when it changes; the position on item changes, play/pause, seeks and every 5 s while playing. An emptied queue (×, *Clear queue*) deletes the saved one.
- **Restored** when the service is created, unless something else was started first: same item, same position, **paused and not prepared**, so opening the app resolves no streams and posts no notification. Every item goes through `playableItem`, which drops files outside the granted folders; `planRestore` (pure, unit-tested) adjusts the index and starts a nearly finished video over (the history's resume rule). Nothing is saved until the restore has run.
- **UI**: Play prepares the restored item. A video page showing it prepares it at once, still paused. The page remembers in its `SavedStateHandle` that it already started its video, so a page recreated after process death doesn't start playing.
- Not kept: the sleep timer and the exact shuffle order. A headset or media-card play command while the app isn't running doesn't resume the queue.

---

## 8. UI/UX notes

- Bottom nav, laid out like YouTube's: **Home**, **Subscriptions**, **Downloads**, **You** (the Library), plus **Logging** while in-app logging is on (M8, §15). A hairline on top, no selection pill; the selected tab's icon is filled. There is no Shorts tab. Search opens from Home's search pill and the top bar of Subscriptions (`SearchRoute`, registered with the browse pages); Settings is reached from the top bar.
- A persistent **mini-player** above the bottom nav, bound to `PlayerConnection` state; tapping it opens the playing video's page in the current tab.
- Video pages cover the screen like YouTube's watch page: the bottom nav and the mini player are hidden on every `VideoRoute`. Back returns to the page that opened it.
- A video page whose details can't load (offline, say) while its video plays, typically a downloaded file opened from the mini player, still shows the player (`PlayerWithoutDetails`): the title and channel from the queue item's metadata, then the error with Retry. A retry keeps the player; the full page replaces it once the details load.
- Player controls (`VideoPlayer`, laid out like YouTube's). A tap shows or hides them; they hide 3 s after the last interaction while playing.
  - **Top**: a chevron (back on the video page, out of full screen in full screen), the sleep-timer chip while a timer runs, the **autoplay** switch (the `playback.autoplayRelated` setting, §7.4) and a **gear**. The gear opens `PlayerSettingsSheet` with Quality, Playback speed (0.25×–2×, `Player.setPlaybackSpeed`) and Sleep timer (§7.5).
  - **Middle**: previous, play/pause and next. Previous and next go through the queue and dim when unavailable. When they change the item, the page opens the new video's page.
  - **Bottom**: the time, then the current chapter (`chapterAt`), and the full-screen button. A thin seek bar runs along the player's bottom edge, with buffered progress and SponsorBlock stripes. While the controls are hidden, a 2 dp progress line stays inline.
  - **Double-tap** the left or right half to seek 10 s (`seekTarget`). Single taps on the same side within 0.7 s keep seeking.
  - `seekTarget`, `chapterAt` and `formatSpeed` are pure and unit-tested (`PlayerGestures.kt`).
- Video detail: player on top (16:9), with no app bar above it once the video has loaded. Full screen when the page's video is playing and the phone is in landscape, either rotated by hand or through the full-screen button (which locks landscape; Back or the button returns to portrait). `MainActivity` handles orientation changes itself (`configChanges`), so rotating doesn't recreate it.
- Video detail action row below the player: **Download · Add to queue · Share · Subscribe · Audio-only toggle**.
- Quality picker in the player (Auto / list of heights) and a separate download-quality sheet (§6.2).
- A neutral color scheme in the style of YouTube's app (`ui/theme`): white or near-black (#0F0F0F) surfaces, grey fills, black-or-white selection; no dynamic color. Light/dark themes, edge-to-edge. The header uses FreeTube's own mark (the launcher artwork, `ic_logo`), never YouTube's logo. Video cards (`VideoCard`) show the thumbnail edge to edge with the title, channel and stats below. The theme setting (System / Light / Dark) is applied in `MainActivity`, which also sets the system bar icon colors for it.
- **Settings** (M6): a gear in the top bars of Home, Subscriptions and You opens Settings (every key of §10; SponsorBlock's since M7, and a **Diagnostics** section with *Record app logs* since M8), which links to **Open-source licenses** (the app's GPL-3.0 notice and each bundled component with its license).
- **Picture-in-picture** (M6): while the video page's video plays (with video, not audio only), leaving the app shrinks it to a PiP window (`setAutoEnterEnabled`, with the player's bounds as the source rect hint and the video's aspect ratio clamped to PiP's limits). In PiP only the video shows; the window has a play/pause action (a `RemoteAction` to a receiver registered while the page is shown). Playback stays in the service, so closing the window only leaves background playback.
- **Links** (M6): "Open with" for YouTube links and "Share → FreeTube" for text containing one. `YoutubeLinks.parseLink` takes the first URL and returns a video (also for `watch?v=…&list=…`, as YouTube does), channel or playlist; the page opens in the current tab (Home if on Downloads or Logging, which have no browse pages). Other links show "FreeTube can't open this link".

---

## 9. Permissions & manifest

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.WAKE_LOCK" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
<uses-permission android:name="android.permission.RUN_USER_INITIATED_JOBS" />
<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" /> <!-- persisted download jobs -->

<!-- Exported (tools:ignore="ExportedService"): system UI, Bluetooth and Auto controllers bind to it. -->
<service android:name=".player.PlaybackService"
    android:exported="true"
    android:foregroundServiceType="mediaPlayback">
  <intent-filter><action android:name="androidx.media3.session.MediaSessionService" /></intent-filter>
</service>

<!-- YouTube's reCAPTCHA bot check in a WebView (§5.3). -->
<activity android:name=".ui.botcheck.BotCheckActivity" android:exported="false" />

<service android:name=".download.DownloadJobService"
    android:permission="android.permission.BIND_JOB_SERVICE"
    android:exported="false" />

<!-- Shares exported log files from cache/logs/ (M8, §15.4). -->
<provider android:name="androidx.core.content.FileProvider"
    android:authorities="${applicationId}.fileprovider"
    android:exported="false"
    android:grantUriPermissions="true">
  <meta-data android:name="android.support.FILE_PROVIDER_PATHS" android:resource="@xml/file_paths" />
</provider>
```

Reading the app's own log lines (§15) needs no permission: logd returns an app's own UID's lines without `READ_LOGS`. Don't add `READ_LOGS`.

No storage permission goes in the manifest: access to the download folder is granted at runtime through the system folder picker (§6.7). `POST_NOTIFICATIONS` is requested at runtime when the user picks a download option and it isn't granted yet; downloads work without it, only their notifications are hidden. Playback doesn't need it: media-session notifications are exempt.

`MainActivity` declares `supportsPictureInPicture`, a `VIEW` filter for `http(s)` on `youtube.com`, `www.`, `m.`, `music.youtube.com` and `youtu.be`, and a `SEND` filter for `text/plain`. The `VIEW` filter has `autoVerify="false"`: we don't own these domains, so it isn't an App Link. Since Android 12, tapping such a link opens the browser or the YouTube app unless the user turns on "Open supported links" for FreeTube in its system settings; links shared or opened with a chooser always reach it.

### 9.1 Release build (M6)

- R8 shrinks and optimizes the whole app (`optimization { enable = true }`, AGP 9 DSL). Keep rules are in `app/src/main/keepRules/rules.keep`: Rhino (NewPipe runs YouTube's player JavaScript with it, and it loads parts of itself by reflection) NewPipe's relative-date patterns (loaded by class name), and the fields of protobuf-lite messages (protobuf-javalite, which NewPipe uses for playlist continuations, reads them by name and ships no rules; without them every YouTube playlist fails with `NoSuchFieldException: browseId_`). Everything else ships its own consumer rules.
- Signing: if a gitignored `keystore.properties` exists at the root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`), the release is signed with it; otherwise `assembleRelease` produces an unsigned APK (`app-release-unsigned.apk`) to sign with `apksigner`.
- R8 problems surface only at runtime: after changing keep rules or dependencies, install a release build and play a video (that exercises the extractor and Rhino).

---

## 10. Settings (DataStore)

| Key | Default |
|---|---|
| `playback.defaultQualityWifi` / `Mobile` | 1080p / 480p |
| `playback.backgroundMode` | AUDIO_ONLY (disable video track when not visible); KEEP_VIDEO keeps loading video with the screen off |
| `playback.keepPlayingOnTaskRemoved` | true |
| `playback.autoplayRelated` | false |
| `playback.captionsEnabled` | false (M11: captions on for every video, toggled by the CC button, §16.3) |
| `playback.captionLanguage` | unset = the device language (M11: the language last picked in the Captions menu) |
| `download.folderUri` | unset (the grant flow runs on first download). Since M10 always the tree Uri of `Download/FreeTube` (§6.7) |
| `download.defaultVideoHeight` | 1080 |
| `download.preferredVideoCodec` | H264 (max compatibility) |
| `download.defaultAudioFormat` | M4A_ORIGINAL |
| `download.lastPlaylist` | unset (M9: the sheet's default **Save to** playlist; since M10 unset means none is preselected, §6.8) |
| `download.playlistSort` | NAME (natural order of file names); NEWEST by last-modified (M9, §6.8) |
| `download.maxConcurrent` | 2 |
| `download.wifiOnly` | false |
| `download.embedThumbnail` / `embedMetadata` | true / true |
| `sponsorblock.enabled` | false (opt-in, M7) |
| `sponsorblock.categoryActions` | sponsor=AUTO_SKIP, selfpromo/interaction/intro/outro=SHOW_BUTTON, others=OFF (stored as `sponsor=AUTO_SKIP,…`; missing entries take the default) |
| `sponsorblock.server` | `https://sponsor.ajay.app` |
| `ui.theme` | SYSTEM |
| `debug.loggingEnabled` | false (M8: records the app's logs and shows the Logging tab, §15) |
| `debug.loggingLevel` | INFO (lowest level recorded: lines below it aren't kept; §15.1) |

---

## 11. Testing strategy

- **Unit**: ffmpeg command builders (pure functions: spec → args), ffmpeg progress parser, stream-selection logic (spec + `StreamSet` → chosen streams), domain mappers (use NewPipe fixtures), and the download state machine. Since M8 also the logcat line parser, the log filter, log redaction, the copy text and `LogCollector` (ring buffer, batching, stop) with a fake `LogSource`. Since M9 also `DownloadFileNames.folderName` and `videoId`, `NaturalOrder`, and `mergePlaylist` (matching by Uri and by video id, moved files, deleted files, unmatched files).
- **Integration (Robolectric/instrumented)**: Room DAOs, `ChunkedHttpDownloader` against `MockWebServer` (ranges, 403 → refresh, resume), and `FfmpegRunner` on device with small fixture files in `androidTest/assets`.
- **Manual playback checklist**: screen off for 10+ min, Doze (`adb shell dumpsys deviceidle force-idle`), swipe from recents, Bluetooth controls, headphone unplug, incoming call (audio focus), switching between offline and online items in the queue, and restoring the paused queue after `adb shell am stopservice` and `adb shell am kill` (§7.6). Since M6 also: PiP entry and its play/pause action, a sleep timer firing with the screen off, auto-play at the end of the queue, and opening shared links, all on a release build. Since M8: turning logging on and off (tab shown and hidden, logcat process started and stopped), and sharing a log file.
- **Extractor smoke test** (CI nightly, network): resolve a few known video ids. A failure here means YouTube changed something and a NewPipeExtractor update is needed.

---

## 12. Milestones

| # | Scope | Exit criteria |
|---|---|---|
| M0 ✅ | Project setup: Hilt, Room, DataStore, OkHttp, Coil, Navigation, NewPipe init + `Downloader` | App launches; NewPipe resolves a video id in a debug screen. Done 2026-12-16. |
| M1 ✅ | Browse: kiosks, search (paging), video detail, channel, playlist | Navigation between all browse screens works. Done 2026-12-16. |
| M2 ✅ | Playback: `PlaybackService`, `MediaController`, merged DASH sources, mini/full player, quality picker | Plays 1080p; **continues with screen off for 30 min**; lock-screen controls work. Done 2026-12-16. |
| M3 ✅ | ffmpeg: NDK build scripts, `libffmpeg.so` packaging, `FfmpegRunner` + progress | Muxes fixture files on device for arm64 and x86_64. Done 2026-12-16: `FfmpegDeviceTest` passes on the Android 17 emulator for x86_64, and for arm64 under the emulator's ARM translation. Still to check on real arm64 hardware. |
| M4 ✅ | Downloads: UIDT job, chunked downloader, mux/transcode, folder picker + export to the user's folder, Downloads screen | Downloads 1080p MP4 and MP3 192k into the chosen folder; resumes after airplane mode; revoked folder access is reported; plays offline in background. Done 2026-12-16 on the Android 17 emulator: 1080p H.264 MP4 and MP3 192k (with cover art) checked with ffprobe; resumed from its offset within a second of airplane mode ending; a deleted folder is reported and Retry re-grants and exports the kept file; downloaded MP4 and M4A play in airplane mode with the screen off. |
| M5 ✅ | Library: subscriptions feed, history, local playlists, queue | Subscribed channel uploads appear in Home. Done 2026-12-16 on the Android 17 emulator: subscribing to two channels filled Home's Subscriptions feed with both channels' uploads, newest first; history recorded positions and reopening a video resumed from them; local playlists created, renamed, played; queued videos were resolved only when reached, including a queue advancing with the screen off. |
| M6 ✅ | Polish: PiP, sleep timer, share intents, settings, error states, licenses screen | Release APK built with R8; manual checklist passes. Done 2026-12-16 on the Android 17 emulator with an R8 release build (11.9 MB, from 18.8 MB): links opened and shared to the app open the video, channel or playlist; playback, search and the download sheet's defaults work; PiP entered from a playing video, with working pause/play actions; a 15-minute sleep timer paused playback on time with the screen off; auto-play continued with a related video. |
| M7 ✅ | SponsorBlock (§14) | Sponsor segments auto-skip during playback, also with the screen off; segments shown on the seek bar. Done 2026-12-16 on the Android 17 emulator: a sponsor read auto-skipped with "Skipped: Sponsor · Undo", and Undo replayed it; a segment at 0:00 was skipped as the video started; with the screen off, playback jumped from a segment's start to its end; an intro showed a "Skip Intro" button; segments were drawn on the seek bar; skipping also worked in the R8 release build. |
| M8 ✅ | In-app logs (§15): *Record app logs* setting, `LogCollector`, `EventLogger` in the player, Logging tab, share as a file | With logging on, the Logging tab shows a playing video's `EventLogger` lines and the `FreeTube` line behind a failed video; filtering by level and text works; a shared file opens in another app, with stream URLs redacted; turning logging off hides the tab and stops the logcat process. Checked on an R8 release build too. Done 2026-12-17 on the Android 17 emulator, debug and R8 release builds: turning logging on added the Logging tab and started a `logcat` child process; playing a video showed its `FreeTube` resolve line and `EventLogger` lines through to `ENDED`; level and text filters narrowed the list; Share opened the share sheet with the exported file (header plus lines); a link opened from the Logging tab opened in Home; turning logging off hid the tab and ended the `logcat` process. Redaction is covered by unit tests (no stream URL was logged in these runs). |
| M9 ✅ | Download playlists (§6.8): **Save to** in the download sheet, one folder per playlist, a folder scan merged with Room, playlist pages with Play all / Shuffle, rename, move and delete | A download into a new playlist creates `<folder>/<name>/` holding the file. The tab lists the playlists, including pre-M9 `Video/`/`Audio/` folders and a file copied in with a file manager. Play all plays a playlist in natural order with the screen off. Rename, move and delete work and survive a rescan and an app restart. The Room v4 migration passes `MigrationTest`. Done 2026-12-17 on the Android 17 emulator, debug build: granting the M4-era `Download/FreeTube` listed its `Audio/` and `Video/` folders as playlists; a folder made with `adb` (a file manager's stand-in) showed its 3 media files in natural order (#1, #2, #10) and ignored a `.txt`; Play all queued them in that order and kept playing with the screen asleep; an MP3 into the new playlist "Zoo clips" created that folder, with `downloads.playlist` set (database version 4); the sheet warned "already in this playlist" and preselected the last playlist; rename (the row followed its file into the renamed folder), move to another playlist, delete file and delete playlist all changed the folder tree; a loose file showed as Unsorted, last; all of it held after a force-stop and restart; files without a video id were not recorded in history. `MigrationTest` (1→4, 2→4, 3→4) passes on the emulator. |
| M10 ✅ | Fixed download folder (§6.7): downloads only to `Download/FreeTube/<playlist>`. The app creates the folder and opens the picker in it, refuses any other folder, and requires a playlist for every download | A fresh install grants `Download/FreeTube` with *Use this folder* + *Allow*. Picking another folder is refused. An install set to another folder is asked to grant `Download/FreeTube`, and its old files stay playable under Earlier folder. Every new download lands in `Download/FreeTube/<playlist>/`. A playlist with unfinished downloads can't be deleted. Done 2026-12-17 on the Android 17 emulator, debug build, upgrading an M9 install set to `Download/Old`: the Downloads tab said "No access to Download/FreeTube" and listed the old file under Earlier folder, which still played; Grant access created the missing `Download/FreeTube` with the file API (the fallback wasn't needed) and opened the picker inside it; picking `Download/Old` was refused with the explanation; *Use this folder* + *Allow* then granted it. The sheet's options stayed disabled until a playlist was chosen, and with no playlists the row opened New playlist directly; the download landed in `Download/FreeTube/Zoo/`. Deleting Zoo while a download into it waited for the network was refused, and went through after that download was canceled. Settings shows the fixed path. |
| M11 ✅ | Captions (§16): CC button and Captions menu in the player, remembered across videos; one track embedded in video downloads | CC turns captions on and off; the gear's Captions menu lists people-made and auto-generated tracks; the choice holds on the next video and after a restart, with the screen off and in full screen; a video download embeds the chosen track, which plays offline. Done 2026-12-19 on the Android 17 emulator, debug and R8 release builds: a TED talk resolved 41 tracks; CC showed "Captions on: English" and the text moved above the controls while they showed; the menu listed the languages by name in the app's language, auto-generated ones marked; English (auto-generated) rendered as roll-up lines; full screen kept clear of the system bars; after reinstalling the debug build, after a force-stop of the release build and on another video, captions came back on by themselves; a 720p H.264 download with English (auto-generated) carried a `mov_text` track tagged `eng` without the roll-up repeats (ffprobe), and played offline with captions on; playback continued with the screen off. WebM and MKV muxing with WebVTT checked on the device's ffmpeg. |

---

## 13. Risks & open questions

| Risk | Mitigation |
|---|---|
| YouTube changes break extraction (signature/n-param, PO tokens) | Isolate it in `data/extractor`, follow NewPipeExtractor releases, and allow a quick dependency bump. Consider an in-app "update available" check against GitHub releases. |
| Stream throttling / 403 mid-download | Chunked range requests, a consistent User-Agent, and re-resolving URLs on 403. |
| ffmpeg build maintenance | Pin the version, script the build in `tools/ffmpeg/`, and keep the binary small. |
| APK size | Per-ABI splits (`arm64-v8a`, `x86_64`) and a minimal ffmpeg configure. |
| minSdk 37 limits the install base | Intentional for now. Lowering it later mostly affects UIDT (API 34+) and foreground-service-type APIs (API 29+/34+). |
| Battery use in background | Audio-only background mode by default, and wake locks held only while actually playing (Media3 handles this). "Keep video" mode uses more battery and data; say so in the setting's description. |
| User revokes folder access | Check the grant before each export; keep the file in cache and ask the user to grant `Download/FreeTube` again (§6.7). |
| A phone maker's build refuses to let apps create `Download/FreeTube` | The grant flow falls back to the picker at `Download/` and asks the user to create the folder with *New folder* (§6.7 point 1). |
| Scanning large playlist folders is slow on some documents providers (SD cards, cloud) | One `DocumentsContract` child query per folder with only the needed columns, results cached in memory, and rescans only on resume, completion and app changes (§6.8). |
| YouTube starts requiring a PO token for caption (timedtext) URLs | `YoutubeExtractorSmokeTest` downloads a people-made and an auto-generated track; a caption track that fails to load ends the text track (side-loaded) or is left out of a download, never failing playback or the download. |
| Logs reveal what the user watched, or stream URLs that carry their IP address | Logging is off by default and logs stay in memory; nothing leaves the device unless the user shares it. The app's own log lines never include stream URLs, and an export redacts the stream URLs that library messages contain (§15.4). |

Decisions (resolved 2026-12-16):
1. "Keep video" background mode keeps downloading video segments with the screen off (§7.2).
2. Downloads go to a separate folder the user grants access to through the system folder picker, not to MediaStore collections (§6.7).
3. SponsorBlock is on the roadmap as M7 (§14). Return YouTube Dislike is not planned.
4. In-app logs are M8 (§15): captured from the app's own logcat, kept in memory only, and shown in a Logging tab that appears only while the setting is on.
5. Download playlists are M9 (§6.8, decided 2026-12-17): each playlist is a folder directly inside the one granted download folder (the picker can't grant `Download/` itself), files sit flat in it, and the tab lists what a folder scan finds, merged with Room's metadata. Pre-M9 `Video/` and `Audio/` folders read as playlists; nothing is migrated.
6. Downloads go only to `Download/FreeTube/<playlist>` since M10 (§6.7, decided 2026-12-17): the app creates the folder and opens the picker in it, refuses other folders, and requires a playlist for every new download. Downloads in folders chosen before stay where they are, under Earlier folder.

---

## 14. SponsorBlock (M7)

[SponsorBlock](https://sponsor.ajay.app) is a crowd-sourced database of segments in YouTube videos (sponsor reads, self-promotion, intros, outros, …). FreeTube uses it to skip those segments.

### 14.1 Fetching segments

- Use the privacy-preserving endpoint: `GET https://sponsor.ajay.app/api/skipSegments/<first 4 hex chars of sha256(videoId)>?categories=[…]`. The server returns segments for every video whose hash starts with that prefix, and the app keeps only the one matching the video id. The server never learns which video is being watched.
- `data/sponsorblock/`: `SponsorBlockApi` (pure: `hashPrefix`, `url`, `parse`) and `SponsorBlockRepository` (OkHttp). Results map to `SkipSegment(startMs, endMs, category)` in `core/model/SponsorBlock.kt`. Only `actionType == "skip"` entries are used: `mute`, `full` (the whole video is sponsored), `poi` and `chapter` are ignored, as are categories the app doesn't know. A prefix with no segments answers 404; any error status means no segments.
- `SegmentSkipper` fetches when an item becomes current (`onMediaItemTransition`), not as part of resolving, so playback never waits for it. A failure or a 2 s timeout just means no segments.
- Results are cached in memory per server, video id and category set for the session.
- The server URL is configurable in settings (https only), for self-hosted mirrors.

### 14.2 Skipping in the player

- Skipping happens **inside `PlaybackService`** (`SegmentSkipper`), not in the UI, so it works with the screen off and in the background. `planSegments` (pure, tested) keeps the segments whose category isn't off, drops those under 1 s and those ending within 1 s of the video's end (a skip would jump straight past the end), and merges overlapping segments with the same action. For each `AUTO_SKIP` segment the skipper sends a `PlayerMessage` at `startMs` for that item (kept after delivery, so replaying skips again), handled on the main thread: it seeks to `endMs` if the item is still current and playback is inside the segment. Messages fire when playback reaches a position, so seeking into the middle of a segment means the user wants it and doesn't skip; a segment starting at 0:00 is skipped as the video starts.
- The service publishes the planned segments (with their item's media id) and the last skip in the session extras (`SegmentExtras`), next to the sleep timer. While the app is visible, a skip shows "Skipped: Sponsor" with **Undo** (long duration; skips older than 3 s, from while the app was in the background, show nothing). Undo is the custom command `UNDO_SKIP`: the service seeks back and doesn't skip that segment again for this item.
- `SHOW_BUTTON` categories show a "Skip Intro"-style button in the player while the position is inside the segment, also when the controls are hidden.
- Segments are drawn over the seek bar's track, colored by category.
- Defaults: sponsor auto-skips; self-promotion, interaction reminders, intros and outros show a button; previews, non-music parts and filler are off.

### 14.3 Settings and attribution

- Off by default; enabled in Settings → SponsorBlock, with an action per category (auto-skip / show button / off) and the server. See §10.
- SponsorBlock data is licensed CC BY-NC-SA 4.0: credited in the licenses screen.
- Later (not M7): optionally cut sponsor segments out of downloads with ffmpeg (`-ss`/`-to` + concat demuxer), and let users submit segments.

---

## 15. In-app logs (M8)

In-app logs let a user, or a developer with the phone but no adb, see why playback, extraction or a download failed. Logging is off by default. Settings → **Diagnostics** → *Record app logs* (`debug.loggingEnabled`, §10) turns it on. The switch's summary says that logs stay on the device unless the user shares them. While it is on, a **Recording level** choice below it (`debug.loggingLevel`, default Info) sets the lowest level recorded: at Warning, only Warning, Error and Fatal lines are kept.

### 15.1 Capture

- **Source: the app's own logcat.** logd gives an app its own UID's lines without `READ_LOGS`. `LogcatSource` runs `logcat -v threadtime -T 5000` (streaming, not `-d`) through `ProcessBuilder` on the injected `@IoDispatcher`. Behind the `LogSource` interface, tests use a fake. `-T` makes logcat first print the most recent lines the device buffer still holds for the app. So lines from before logging was turned on show up too, as does a crash from the previous run if the buffer hasn't dropped it yet.
- **Recording level:** `logcatArgs(minLevel, backlog)` (pure, unit-tested) adds the filterspec `*:<letter>`, so logcat drops lower lines itself, backlog included. `LogCollector` also drops parsed lines below the level, so the rule holds for any `LogSource`. `start(level)` at a new level restarts reading: the buffer is emptied and logcat's backlog is read again at that level, so lowering it brings back lower lines the device buffer still holds.
- **Parsing:** `parseLogcatLine()` (pure, unit-tested) turns a `threadtime` line (`MM-DD HH:MM:SS.mmm PID TID L TAG: message`) into `LogEntry(time, pid, tid, level, tag, message)`. Logcat prints each line of a multi-line message (such as a stack trace) with its own header, so there are no continuation lines. Lines that don't parse, such as logcat's `--------- beginning of …` banners, are dropped.
- **Buffer:** `LogCollector` (`@Singleton`, `core/logging/`) keeps the last **5,000** entries in memory. It publishes them as a `StateFlow<List<LogEntry>>` in batches, at most every 250 ms, so a burst of lines doesn't recompose the screen once per line. Nothing is written to disk, except an export the user shares (§15.4).
- **Lifecycle:** `FreeTubeApp` watches both settings from an app-wide coroutine and calls `start(level)` and `stop()`.
  - Collection runs for as long as the process lives with the setting on, also with the screen off. The reader blocks on a pipe, so it holds no wake lock and costs nothing while nothing is logged.
  - `stop()` destroys the logcat process and empties the buffer. As with ffmpeg (§6.3), killing the process closes its pipe, so a read that throws after a stop counts as cancellation, not as an error.
  - **Clear** on the Logging tab only empties the buffer. New lines keep coming.

### 15.2 What is logged

- Everything the app's process logs:
  - `FreeTube` (`toAppError()`, §5.3, and the lines below)
  - Media3 (`ExoPlayerImpl`, `MediaCodecRenderer`, `EventLogger`)
  - NewPipe
  - crashes (`AndroidRuntime`)
  - system messages about the app's UID
- **Player events:** while the setting is on and the recording level is Debug or lower, `PlaybackService` adds Media3's `EventLogger` to the player as an analytics listener, and removes it otherwise. It logs at debug level, so at higher levels it would only produce lines that are dropped. It logs state changes, track selections, load errors with their HTTP status, and decoder initialization. It is verbose, so it runs only while logging is on.
- **`FreeTube` lines at key points**, through the same `java.util.logging` logger as §5.3. This keeps `DownloadEngine` free of Android calls and works in JVM tests. These lines are written whether or not the setting is on, so `adb logcat -s FreeTube` shows them too:
  - the `PlaybackPlan` chosen for a video: kind, codec family, heights and audio track
  - each playback error with its error code and HTTP status, each re-resolve after a 403 (`ForbiddenRetries`), and each queue item skipped because it can't be resolved
  - download status changes
  - ffmpeg's exit code and the last lines of its error output on failure
- **Rule:** the app's own log lines never include stream URLs. Video ids and titles are fine.

### 15.3 Logging tab

- A fifth bottom-nav tab, **Logging** (bug icon, after You), is shown only while `debug.loggingEnabled` is on. Its graph, `LogsGraph` with start route `LogsRoute`, is always registered; only the bar item is hidden. Turning the setting off while on the tab switches to Home. Shared links open in Home when on Logging, as they do from Downloads (§8).
- The screen is `ui/screen/logs/LogsScreen.kt` with `LogsViewModel.kt`:
  - A monospace list with the newest line at the bottom. Each line shows the time, level, tag and message, colored by level (errors and warnings stand out).
  - The list follows new lines while scrolled to the bottom. Scrolling up stops following, and a **Jump to latest** button resumes.
- **Selecting lines to copy or share them.** Long-pressing a line, or the top bar's **Select lines** button, starts selection mode; tapping lines then adds or removes them (selected lines are highlighted). The top bar becomes "N selected" with **Select all** (every line the filter shows), **Copy** and **Share**, and ✕ or Back ends the mode.
  - The list stops following new lines while selecting, so lines don't move under the user's finger.
  - **Copy** puts the selected lines on the clipboard in logcat's format, one per line, with stream URLs redacted like an export (`formatLogCopy`, pure and unit-tested), then ends selection mode. Android shows its own confirmation. Selections over `MAX_COPY_CHARS` (200,000 characters, well under Binder's ~1 MB limit for clip data) aren't copied: a snackbar suggests Share instead.
  - **Share** shares only the selected lines (§15.4).
  - The selection lives in the ViewModel, keyed by line id. Lines that leave the buffer or the filter drop out of it.
- The top bar has:
  - **Select lines** (see above)
  - a **minimum level** (Verbose, Debug, Info, Warn, Error; default Debug). It only filters what is shown; lines below the recording level (§15.1) were never kept
  - a **search** box, matching tag or message, case-insensitive
  - **Clear**
  - **Share**
- Filtering is done by `filterLogs(entries, minLevel, query)`, which is pure and unit-tested. The filter lives in the ViewModel and isn't persisted.

### 15.4 Sharing

- **Share** writes the selected lines (in selection mode) or else the lines the current filter shows to `cache/logs/freetube-logs-<yyyyMMdd-HHmmss>.txt`, deleting older exports first. It sends the file with `ACTION_SEND` (`text/plain`) through `FileProvider` (`${applicationId}.fileprovider`, path `logs/` in the cache, §9), with a read grant.
  - The file starts with a header: app version, Android version and device model.
  - The logs go as a file, not `EXTRA_TEXT`, because 5,000 lines exceed the binder transaction limit.
- **Redaction:** library messages (Media3, OkHttp) can contain stream URLs. These carry the device's IP address and must not be persisted (CLAUDE.md). `redactStreamUrls()` (pure, unit-tested) replaces the path and query of every `*.googlevideo.com` URL, and the query of caption URLs (`youtube.com/api/timedtext`, signed, §16), in an export or a copy with `…`. App log lines that carry a foreign exception's message go through it too. The screen shows lines unredacted, since they stay in memory.

---

## 16. Captions (M11)

YouTube-style captions in the player: a **CC** button in the top bar, a **Captions** page in the gear sheet, and the choice remembered for the next videos. Video downloads can embed one track.

### 16.1 Tracks

- NewPipe lists each video's caption tracks (`StreamInfo.subtitles`), people-made and auto-generated ("asr"). Since v0.27 it lists them only as TTML, but YouTube's timedtext URL serves WebVTT with `fmt=vtt`; `fmt` isn't one of the signed parameters. `vttCaptions` (pure, unit-tested, in `StreamInfoMapper`) rewrites the URL and keeps one track per language and kind as `CaptionTrack` (`StreamSet.captions`).
- Caption URLs expire with the stream URLs and are signed: never persist or log them (`redactStreamUrls` covers them, §15.4). They need no PO token today; `YoutubeExtractorSmokeTest` checks that (§13).

### 16.2 Playback

- `planPlayback` puts the tracks in the `Dash`, `AudioOnly` and `Progressive` plans (live plans have none).
- DASH plans carry them in the self-written manifest (`buildDashManifest`): one text adaptation set per track, `mimeType="text/vtt"`, `lang`, a `Label` with the language's name, a subtitle `Role`, and a single `BaseURL` (no segment index). ExoPlayer fetches the file only while the track is selected.
- Progressive plans side-load them: `FreeTubeMediaSourceFactory` merges a `SingleSampleMediaSource` per track (`MergingMediaSource`), with load errors treated as the end of the text track.
- A track's `Format.id` is `Captions.trackId`: `cc:<lang>` for people-made, `asr:<lang>` for auto-generated tracks. It is the only place the kind is carried. Downloaded files' own text tracks have other ids and count as people-made.

### 16.3 Selection and the player UI

- **Which track** (`pickCaptionTrack`, pure, unit-tested): the remembered language (`playback.captionLanguage`), then the device language; within a language a people-made track before an auto-generated one, an exact tag before a primary-subtag match (`en` matches `en-GB`). Otherwise the first people-made track. Auto-generated tracks in another language aren't picked: they are usually the video's spoken language.
- **`PlaybackService`** applies it once each item's tracks are known (`applyCaptions` on `onTracksChanged`): with `playback.captionsEnabled` on it sets a text `TrackSelectionOverride`, otherwise it disables the text track type. So every item, also one that starts with the screen off, follows the same rule. When an item's tracks are rebuilt (re-resolved after a 403), the override points to tracks that are gone, and the service selects the track with the same id in the new ones.
- **CC button** (`PlayerControls`, filled while on, hidden when the item has no tracks): turns captions off, or on with the track `pickCaptionTrack` gives (any track if none fits: the user asked for captions). It saves `captionsEnabled` and shows "Captions on: English" / "Captions off" over the player for 2 s.
- **Gear → Captions**: Off and every track, by language name in the app's language ("Arabic", not NewPipe's native "العربية"), auto-generated ones marked "(auto-generated)". A choice also saves its language.
- The UI changes the live selection on its `MediaController` (`withCaption`); the service reads the settings only for the next item.
- **Rendering** (`CaptionOverlay`): the cues from `Player.currentCues` (through `PlayerObservation`), centred near the bottom, above the controls' bottom row while those show. Cue positions are ignored, as YouTube's auto-generated tracks place every cue at the left edge. Text is 5.33 % of the player's height. The style follows Android's caption preferences (colours, edge, typeface, size) when the user turned them on, else white on 75 % black.

### 16.4 Downloads

- `DownloadSpec.Video` stores `captionLanguage` and `captionAuto` (JSON defaults, so older rows still parse). `planDownload` puts the track in `DownloadPlan.Mux.caption`: the same language and kind, else the same language in the other kind; none if the language is gone (logged, not a failure).
- `DownloadEngine` fetches it to `captions.vtt`, best effort like the cover. Auto-generated tracks go through `cleanAutoCaptionVtt` (pure, unit-tested): YouTube draws them as roll-up captions, so each cue repeats the previous line, words carry inline timing tags and 10 ms cues bridge the lines; other players would show every line twice.
- `FfmpegCommands.mux` maps it as the third input: `mov_text` in MP4, WebVTT in WebM and MKV, with the ISO 639-2 language (`iso639Language`) and the language's name as title.
- A downloaded file's caption track plays offline like any other: the CC button and the remembered setting apply to it.
