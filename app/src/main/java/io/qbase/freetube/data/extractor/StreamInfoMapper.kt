package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.AudioStream
import io.qbase.freetube.core.model.Chapter
import io.qbase.freetube.core.model.Container
import io.qbase.freetube.core.model.RichText
import io.qbase.freetube.core.model.StreamSet
import io.qbase.freetube.core.model.VideoDetail
import io.qbase.freetube.core.model.VideoStream
import io.qbase.freetube.core.model.VideoSummary
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.util.concurrent.TimeUnit
import org.schabi.newpipe.extractor.stream.AudioStream as NpAudioStream
import org.schabi.newpipe.extractor.stream.VideoStream as NpVideoStream

/** Fallback lifetime of stream URLs when the URL carries no `expire` parameter. */
private val DEFAULT_STREAM_LIFETIME_MS = TimeUnit.HOURS.toMillis(5)

/** Refresh a little before YouTube's stated expiry. */
private val EXPIRY_SAFETY_MARGIN_MS = TimeUnit.MINUTES.toMillis(10)

internal fun StreamInfo.toVideoDetail(nowEpochMs: Long): VideoDetail {
    val videoOnly = videoOnlyStreams.filter { it.isDirect() }.map { it.toDomain() }
    val audioOnly = audioStreams.filter { it.isDirect() }.map { it.toDomain() }
    val muxed = videoStreams.filter { it.isDirect() }.map { it.toDomain() }
    val anyUrl = (videoOnly.map { it.url } + audioOnly.map { it.url } + muxed.map { it.url }).firstOrNull()

    return VideoDetail(
        summary = VideoSummary(
            id = id,
            title = name,
            channelName = uploaderName.orEmpty(),
            channelUrl = uploaderUrl,
            thumbnailUrl = thumbnails.bestUrl(),
            durationSec = duration.takeIf { it > 0 },
            viewCount = viewCount.takeIf { it >= 0 },
            uploadedText = textualUploadDate,
            isLive = streamType.isLive(),
        ),
        description = description.toDomain(),
        likeCount = likeCount.takeIf { it >= 0 },
        channelAvatarUrl = uploaderAvatars.bestUrl(maxWidth = 176),
        streams = StreamSet(
            videoOnly = videoOnly,
            audioOnly = audioOnly,
            muxed = muxed,
            dashManifestUrl = dashMpdUrl?.takeIf { it.isNotBlank() },
            hlsUrl = hlsUrl?.takeIf { it.isNotBlank() },
            expiresAtEpochMs = streamExpiryEpochMs(anyUrl, nowEpochMs),
        ),
        related = relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { it.toSummary() },
        chapters = streamSegments.map { Chapter(it.title, it.startTimeSeconds) },
    )
}

internal fun StreamInfoItem.toSummary(): VideoSummary? {
    val id = YoutubeLinks.parseVideoId(url) ?: return null
    return VideoSummary(
        id = id,
        title = name,
        channelName = uploaderName.orEmpty(),
        channelUrl = uploaderUrl,
        thumbnailUrl = thumbnails.bestUrl(maxWidth = 720),
        durationSec = duration.takeIf { it > 0 },
        viewCount = viewCount.takeIf { it >= 0 },
        uploadedText = textualUploadDate,
        isLive = streamType.isLive(),
    )
}

/**
 * Expiry of YouTube stream URLs, read from their `expire=<unix seconds>` query parameter.
 * Falls back to [DEFAULT_STREAM_LIFETIME_MS] when the parameter is missing.
 */
internal fun streamExpiryEpochMs(streamUrl: String?, nowEpochMs: Long): Long {
    val expireSec = streamUrl
        ?.let { Regex("[?&]expire=(\\d+)").find(it) }
        ?.groupValues?.get(1)?.toLongOrNull()
    return if (expireSec != null) {
        TimeUnit.SECONDS.toMillis(expireSec) - EXPIRY_SAFETY_MARGIN_MS
    } else {
        nowEpochMs + DEFAULT_STREAM_LIFETIME_MS
    }
}

private fun Stream.isDirect() = isUrl && deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP

private fun NpVideoStream.toDomain() = VideoStream(
    url = content,
    itag = itag,
    container = format.toContainer(),
    codec = codec,
    width = width,
    height = height,
    fps = fps,
    bitrate = bitrate,
    contentLength = itagItem?.contentLength?.takeIf { it > 0 },
    initRange = rangeOf(initStart, initEnd),
    indexRange = rangeOf(indexStart, indexEnd),
)

private fun NpAudioStream.toDomain() = AudioStream(
    url = content,
    itag = itag,
    container = format.toContainer(),
    codec = codec,
    bitrate = averageBitrate.takeIf { it > 0 } ?: bitrate,
    sampleRate = itagItem?.sampleRate?.takeIf { it > 0 },
    language = audioLocale?.toLanguageTag(),
    contentLength = itagItem?.contentLength?.takeIf { it > 0 },
    initRange = rangeOf(initStart, initEnd),
    indexRange = rangeOf(indexStart, indexEnd),
)

private fun rangeOf(start: Int, end: Int): LongRange? =
    if (start >= 0 && end > start) start.toLong()..end.toLong() else null

private fun MediaFormat?.toContainer() = when (this) {
    MediaFormat.MPEG_4 -> Container.MP4
    MediaFormat.WEBM -> Container.WEBM
    MediaFormat.M4A -> Container.M4A
    MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS -> Container.WEBM_AUDIO
    MediaFormat.OPUS -> Container.OPUS
    MediaFormat.v3GPP -> Container.THREE_GP
    else -> Container.OTHER
}

private fun Description?.toDomain(): RichText {
    if (this == null) return RichText("", RichText.Format.PLAIN_TEXT)
    val format = when (type()) {
        Description.Type.HTML -> RichText.Format.HTML
        Description.Type.MARKDOWN -> RichText.Format.MARKDOWN
        else -> RichText.Format.PLAIN_TEXT
    }
    return RichText(content().orEmpty(), format)
}

private fun StreamType.isLive() = this == StreamType.LIVE_STREAM || this == StreamType.AUDIO_LIVE_STREAM

/** Largest image no wider than [maxWidth]; images of unknown size rank last. */
private fun List<Image>.bestUrl(maxWidth: Int = Int.MAX_VALUE): String? {
    val known = filter { it.width > 0 }
    return (known.filter { it.width <= maxWidth }.maxByOrNull { it.width }
        ?: known.minByOrNull { it.width }
        ?: firstOrNull())?.url
}
