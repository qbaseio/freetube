package io.qbase.freetube.data.prefs

/** User settings. Keys and defaults follow docs/DESIGN.md §10. */
data class Settings(
    val defaultQualityWifi: Int = 1080,
    val defaultQualityMobile: Int = 480,
    val backgroundMode: BackgroundMode = BackgroundMode.AUDIO_ONLY,
    val keepPlayingOnTaskRemoved: Boolean = true,
    val autoplayRelated: Boolean = false,
    /** Tree Uri granted through the system folder picker (DESIGN.md §6.7); null until the first download. */
    val downloadFolderUri: String? = null,
    val downloadDefaultVideoHeight: Int = 1080,
    val downloadPreferredVideoCodec: VideoCodec = VideoCodec.H264,
    val downloadDefaultAudioFormat: AudioDownloadFormat = AudioDownloadFormat.M4A_ORIGINAL,
    val downloadMaxConcurrent: Int = 2,
    val downloadWifiOnly: Boolean = false,
    val downloadEmbedThumbnail: Boolean = true,
    val downloadEmbedMetadata: Boolean = true,
    val sponsorBlockEnabled: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
)

enum class BackgroundMode {
    /** Disable the video track when the UI is not visible (saves data). */
    AUDIO_ONLY,
    /** Keep loading and decoding video with the screen off. */
    KEEP_VIDEO,
}

enum class VideoCodec { H264, VP9, AV1 }

/** Audio download choices offered in the download sheet (DESIGN.md §6.2). Stored by name. */
enum class AudioDownloadFormat {
    M4A_ORIGINAL, OPUS_ORIGINAL,
    MP3_128, MP3_192, MP3_256, MP3_320,
    AAC_96, AAC_128, AAC_192, AAC_256,
    OPUS_64, OPUS_96, OPUS_128, OPUS_160,
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }
