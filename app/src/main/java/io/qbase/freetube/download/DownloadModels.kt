package io.qbase.freetube.download

import io.qbase.freetube.data.prefs.AudioDownloadFormat
import io.qbase.freetube.player.VideoCodecFamily
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the user asked for. Stored as JSON in the download row; streams are re-picked from it on every resolve. */
@Serializable
sealed interface DownloadSpec {
    @Serializable
    @SerialName("video")
    data class Video(
        val height: Int,
        val fps: Int,
        val codec: VideoCodecFamily,
        /** The caption track to embed (DESIGN.md §16.4): its BCP 47 language, null for none. */
        val captionLanguage: String? = null,
        /** Whether that track is YouTube's auto-generated one. */
        val captionAuto: Boolean = false,
    ) : DownloadSpec

    @Serializable
    @SerialName("audio")
    data class Audio(val format: AudioDownloadFormat) : DownloadSpec

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun fromJson(text: String): DownloadSpec = json.decodeFromString(serializer(), text)
    }
}

enum class DownloadKind { VIDEO, AUDIO }

enum class DownloadStatus {
    QUEUED,
    /** The job was stopped because the network went away; JobScheduler restarts it when it's back. */
    WAITING_FOR_NETWORK,
    RESOLVING,
    DOWNLOADING,
    PROCESSING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELED;

    val isActive: Boolean get() = this in setOf(QUEUED, WAITING_FOR_NETWORK, RESOLVING, DOWNLOADING, PROCESSING)
}

/** Why a download failed; shown in the Downloads screen. */
enum class DownloadError {
    /** No download folder, or its grant was revoked / the folder deleted (DESIGN.md §6.7). The processed file is kept. */
    FOLDER_ACCESS_LOST,
    /** The network kept failing after several attempts. */
    NETWORK,
    /** The video can't be resolved (private, removed, region-blocked, extractor broken…). */
    UNAVAILABLE,
    /** None of the video's streams matches what was asked for. */
    NO_MATCHING_STREAM,
    /** ffmpeg failed. */
    PROCESSING,
    /** The device ran out of space. */
    STORAGE_FULL,
}
