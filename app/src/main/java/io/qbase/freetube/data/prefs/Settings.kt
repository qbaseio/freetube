package io.qbase.freetube.data.prefs

import io.qbase.freetube.core.logging.LogLevel
import io.qbase.freetube.core.model.SegmentAction
import io.qbase.freetube.core.model.SegmentCategory
import io.qbase.freetube.core.model.SponsorBlockDefaults

/** User settings. Keys and defaults follow docs/DESIGN.md §10. */
data class Settings(
    val defaultQualityWifi: Int = 1080,
    val defaultQualityMobile: Int = 480,
    val backgroundMode: BackgroundMode = BackgroundMode.AUDIO_ONLY,
    val keepPlayingOnTaskRemoved: Boolean = true,
    val autoplayRelated: Boolean = false,
    /** Captions on for every video, as YouTube remembers them (DESIGN.md §16). */
    val captionsEnabled: Boolean = false,
    /** The caption language the user last chose (BCP 47); null means the device language. */
    val captionLanguage: String? = null,
    /** Tree Uri granted through the system folder picker (DESIGN.md §6.7); null until the first download. */
    val downloadFolderUri: String? = null,
    val downloadDefaultVideoHeight: Int = 1080,
    val downloadPreferredVideoCodec: VideoCodec = VideoCodec.H264,
    val downloadDefaultAudioFormat: AudioDownloadFormat = AudioDownloadFormat.M4A_ORIGINAL,
    val downloadMaxConcurrent: Int = 2,
    val downloadWifiOnly: Boolean = false,
    val downloadEmbedThumbnail: Boolean = true,
    val downloadEmbedMetadata: Boolean = true,
    /** The download sheet's default **Save to** playlist; null for Unsorted (DESIGN.md §6.8). */
    val downloadLastPlaylist: String? = null,
    /** Order of the files in a download playlist. */
    val downloadPlaylistSort: PlaylistSort = PlaylistSort.NAME,
    val sponsorBlockEnabled: Boolean = false,
    /** What to do with each SponsorBlock category (DESIGN.md §14.3). */
    val sponsorBlockActions: Map<SegmentCategory, SegmentAction> = SponsorBlockDefaults.ACTIONS,
    /** SponsorBlock server, replaceable by a self-hosted mirror. */
    val sponsorBlockServer: String = SponsorBlockDefaults.SERVER,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Records the app's logs and shows the Logging tab (DESIGN.md §15). */
    val loggingEnabled: Boolean = false,
    /** Lines below this level aren't recorded (DESIGN.md §15.1). */
    val loggingLevel: LogLevel = LogLevel.INFO,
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

/** [NAME]: natural order of file names ("#2" before "#10"); [NEWEST]: last modified first (DESIGN.md §6.8). */
enum class PlaylistSort { NAME, NEWEST }

/** Stored as `sponsor=AUTO_SKIP,intro=SHOW_BUTTON,…`; missing or unknown entries take the default. */
fun encodeSegmentActions(actions: Map<SegmentCategory, SegmentAction>): String =
    actions.entries.sortedBy { it.key.ordinal }.joinToString(",") { "${it.key.apiName}=${it.value.name}" }

fun decodeSegmentActions(stored: String?): Map<SegmentCategory, SegmentAction> {
    val parsed = stored.orEmpty().split(',').mapNotNull { entry ->
        val (name, action) = entry.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
        val category = SegmentCategory.fromApi(name) ?: return@mapNotNull null
        val value = SegmentAction.entries.firstOrNull { it.name == action } ?: return@mapNotNull null
        category to value
    }.toMap()
    return SponsorBlockDefaults.ACTIONS + parsed
}
