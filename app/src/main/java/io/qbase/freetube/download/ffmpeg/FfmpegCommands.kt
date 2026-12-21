package io.qbase.freetube.download.ffmpeg

import java.io.File

/** Container of a muxed video download (DESIGN.md §6.2). */
enum class VideoContainer(val extension: String, internal val muxer: String) {
    MP4("mp4", "mp4"),
    WEBM("webm", "webm"),
    MKV("mkv", "matroska");

    companion object {
        /**
         * The most compatible container for these stream codecs (as YouTube reports them, e.g. `avc1.640028`,
         * `vp09.00.40.08`, `av01.0.08M.08`, `mp4a.40.2`, `opus`):
         * AAC audio goes in MP4; VP9 or AV1 with Opus or Vorbis in WebM; anything else in MKV, which takes every codec.
         */
        fun forCodecs(videoCodec: String?, audioCodec: String?): VideoContainer {
            val v = videoCodec?.lowercase().orEmpty()
            val a = audioCodec?.lowercase().orEmpty()
            val aac = a.startsWith("mp4a")
            val webmAudio = a.startsWith("opus") || a.startsWith("vorbis")
            val h264 = v.startsWith("avc1") || v.startsWith("avc3")
            val webmVideo = v.startsWith("vp9") || v.startsWith("vp09") || v.startsWith("vp8") || v.startsWith("av01")
            return when {
                aac && (h264 || webmVideo) -> MP4
                webmVideo && webmAudio -> WEBM
                else -> MKV
            }
        }
    }
}

/** Formats an audio download can be converted to (DESIGN.md §6.2), with the bitrates the UI offers. */
enum class AudioFormat(val extension: String, internal val muxer: String, internal val encoder: String, val bitratesKbps: List<Int>) {
    MP3("mp3", "mp3", "libmp3lame", listOf(128, 192, 256, 320)),
    AAC("m4a", "ipod", "aac", listOf(96, 128, 192, 256)),
    OPUS("opus", "opus", "libopus", listOf(64, 96, 128, 160));

    /** Ogg can't hold a cover image as a stream; MP3 (ID3) and M4A can. */
    val supportsCover: Boolean get() = this != OPUS
}

/** The file an "original" audio download (no re-encode) is saved as. */
enum class OriginalAudio(val extension: String, internal val muxer: String) {
    M4A("m4a", "ipod"),
    OPUS("opus", "opus"),
    OGG("ogg", "ogg");

    val supportsCover: Boolean get() = this == M4A

    companion object {
        /** YouTube serves AAC in MP4 and Opus (rarely Vorbis) in WebM; WebM audio is rewrapped in Ogg. */
        fun forCodec(audioCodec: String?): OriginalAudio {
            val a = audioCodec?.lowercase().orEmpty()
            return when {
                a.startsWith("mp4a") -> M4A
                a.startsWith("vorbis") -> OGG
                else -> OPUS
            }
        }
    }
}

/** A caption file to mux in: WebVTT, with its ISO 639-2 [language] (`eng`) and [title] ("English"), if known. */
data class SubtitleInput(val file: File, val language: String?, val title: String?)

/** Tags written into the output file. Blank values are left out. */
data class TagMetadata(
    val title: String? = null,
    val artist: String? = null,
    /** `YYYY` or `YYYY-MM-DD`. */
    val date: String? = null,
    /** E.g. the video's URL. */
    val comment: String? = null,
)

/**
 * ffmpeg argument lists for the download pipeline (DESIGN.md §6.4). Pure functions: inputs and outputs are
 * local files only (ffmpeg is built with just the `file` and `pipe` protocols). The runner adds the global
 * options (logging, `-progress`).
 */
object FfmpegCommands {

    /**
     * Joins a video-only and an audio-only stream without re-encoding, plus [captions] if given (DESIGN.md §16.4):
     * a WebVTT file, converted to MP4's `mov_text` and kept as WebVTT in WebM and MKV.
     */
    fun mux(
        video: File,
        audio: File,
        output: File,
        container: VideoContainer,
        tags: TagMetadata = TagMetadata(),
        captions: SubtitleInput? = null,
    ): List<String> =
        buildList {
            add("-y")
            input(video)
            input(audio)
            captions?.let { input(it.file) }
            addAll(listOf("-map", "0:v:0", "-map", "1:a:0"))
            if (captions != null) addAll(listOf("-map", "2:s:0"))
            addAll(listOf("-c", "copy"))
            tags(tags)
            if (captions != null) {
                addAll(listOf("-c:s", if (container == VideoContainer.MP4) "mov_text" else "webvtt"))
                captions.language?.let { addAll(listOf("-metadata:s:s:0", "language=$it")) }
                captions.title?.takeIf { it.isNotBlank() }?.let { addAll(listOf("-metadata:s:s:0", "title=$it")) }
            }
            if (container == VideoContainer.MP4) addAll(listOf("-movflags", "+faststart"))
            output(container.muxer, output)
        }

    /** Rewraps the audio stream without re-encoding. [cover] is used only if [format] supports it. */
    fun copyAudio(input: File, output: File, format: OriginalAudio, tags: TagMetadata = TagMetadata(), cover: File? = null): List<String> =
        buildList {
            val withCover = cover != null && format.supportsCover
            add("-y")
            input(input)
            if (withCover) input(cover)
            addAll(listOf("-map", "0:a:0"))
            if (withCover) mp4Cover()
            addAll(listOf("-c:a", "copy"))
            tags(tags)
            if (format == OriginalAudio.M4A) addAll(listOf("-movflags", "+faststart"))
            output(format.muxer, output)
        }

    /** Re-encodes the audio stream to [format] at [bitrateKbps]. [cover] is used only if [format] supports it. */
    fun transcodeAudio(
        input: File,
        output: File,
        format: AudioFormat,
        bitrateKbps: Int,
        tags: TagMetadata = TagMetadata(),
        cover: File? = null,
    ): List<String> = buildList {
        require(bitrateKbps in 8..512) { "bitrate $bitrateKbps kbps out of range" }
        val withCover = cover != null && format.supportsCover
        add("-y")
        input(input)
        if (withCover) input(cover)
        addAll(listOf("-map", "0:a:0"))
        if (withCover) {
            when (format) {
                AudioFormat.MP3 -> addAll(
                    listOf(
                        "-map", "1:v:0", "-c:v", "copy",
                        "-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)",
                    ),
                )
                else -> mp4Cover()
            }
        }
        addAll(listOf("-c:a", format.encoder, "-b:a", "${bitrateKbps}k"))
        if (format == AudioFormat.OPUS) addAll(listOf("-vbr", "on"))
        tags(tags)
        when (format) {
            AudioFormat.MP3 -> addAll(listOf("-id3v2_version", "3"))
            AudioFormat.AAC -> addAll(listOf("-movflags", "+faststart"))
            AudioFormat.OPUS -> Unit
        }
        output(format.muxer, output)
    }

    // "file:" keeps ffmpeg from reading a path with a colon as a protocol.
    private fun MutableList<String>.input(file: File) = addAll(listOf("-i", "file:${file.path}"))

    private fun MutableList<String>.output(muxer: String, file: File) = addAll(listOf("-f", muxer, "file:${file.path}"))

    private fun MutableList<String>.mp4Cover() =
        addAll(listOf("-map", "1:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic"))

    /** Drops the source's tags, then writes ours. */
    private fun MutableList<String>.tags(tags: TagMetadata) {
        addAll(listOf("-map_metadata", "-1"))
        listOf("title" to tags.title, "artist" to tags.artist, "date" to tags.date, "comment" to tags.comment)
            .forEach { (key, value) -> if (!value.isNullOrBlank()) addAll(listOf("-metadata", "$key=$value")) }
    }
}
