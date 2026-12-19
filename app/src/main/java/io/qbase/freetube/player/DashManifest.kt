package io.qbase.freetube.player

import io.qbase.freetube.core.model.AudioStream
import io.qbase.freetube.core.model.CaptionTrack
import io.qbase.freetube.core.model.Container
import io.qbase.freetube.core.model.VideoStream

/**
 * A static DASH manifest for YouTube's progressive itag streams. Each stream is one SegmentBase
 * representation; ExoPlayer reads its index and then fetches small byte ranges, which YouTube does
 * not throttle the way it throttles long single-request downloads.
 *
 * Each caption track is a text adaptation set holding one WebVTT file (DESIGN.md §16), which ExoPlayer fetches
 * only while the track is selected. Its representation id is [Captions.trackId]; its label, the language's name.
 */
fun buildDashManifest(
    video: List<VideoStream>,
    audio: AudioStream?,
    durationSec: Long,
    captions: List<CaptionTrack> = emptyList(),
): String = buildString {
    append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
    append("""<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" profiles="urn:mpeg:dash:profile:isoff-on-demand:2011" """)
    append("""type="static" minBufferTime="PT1.5S" mediaPresentationDuration="PT${durationSec}S">""").append('\n')
    append("<Period>\n")

    video.groupBy { it.container }.forEach { (container, streams) ->
        append("""<AdaptationSet contentType="video" mimeType="${videoMime(container)}" subsegmentAlignment="true">""").append('\n')
        streams.forEach { v ->
            append("""<Representation id="${v.itag}" codecs="${xml(v.codec.orEmpty())}" bandwidth="${v.bitrate.coerceAtLeast(1)}" """)
            append("""width="${v.width}" height="${v.height}"""")
            if (v.fps > 0) append(""" frameRate="${v.fps}"""")
            append(">\n")
            segmentBase(v.url, v.initRange!!, v.indexRange!!)
            append("</Representation>\n")
        }
        append("</AdaptationSet>\n")
    }

    if (audio != null) {
        append("""<AdaptationSet contentType="audio" mimeType="${audioMime(audio.container)}" subsegmentAlignment="true"""")
        audio.language?.let { append(""" lang="${xml(it)}"""") }
        append(">\n")
        append("""<Representation id="${audio.itag}" codecs="${xml(audio.codec.orEmpty())}" bandwidth="${audio.bitrate.coerceAtLeast(1)}"""")
        audio.sampleRate?.let { append(""" audioSamplingRate="$it"""") }
        append(">\n")
        segmentBase(audio.url, audio.initRange!!, audio.indexRange!!)
        append("</Representation>\n</AdaptationSet>\n")
    }

    captions.forEach { c ->
        append("""<AdaptationSet contentType="text" mimeType="text/vtt" lang="${xml(c.languageTag)}">""").append('\n')
        append("""<Role schemeIdUri="urn:mpeg:dash:role:2011" value="subtitle"/>""").append('\n')
        append("<Label>").append(xml(c.name)).append("</Label>\n")
        append("""<Representation id="${xml(Captions.trackId(c))}" bandwidth="1">""").append('\n')
        append("<BaseURL>").append(xml(c.url)).append("</BaseURL>\n")
        append("</Representation>\n</AdaptationSet>\n")
    }

    append("</Period>\n</MPD>\n")
}

private fun StringBuilder.segmentBase(url: String, init: LongRange, index: LongRange) {
    append("<BaseURL>").append(xml(url)).append("</BaseURL>\n")
    append("""<SegmentBase indexRange="${index.first}-${index.last}">""")
    append("""<Initialization range="${init.first}-${init.last}"/></SegmentBase>""").append('\n')
}

private fun videoMime(container: Container) = if (container == Container.WEBM) "video/webm" else "video/mp4"

private fun audioMime(container: Container) = if (container == Container.WEBM_AUDIO) "audio/webm" else "audio/mp4"

private fun xml(text: String) = text
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
