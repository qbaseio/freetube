package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.LinkTarget
import org.schabi.newpipe.extractor.ServiceList

object YoutubeLinks {
    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")

    /**
     * Returns the video id for a bare id or any YouTube video URL
     * (watch, youtu.be, shorts, embed, music), or null if the input is neither.
     */
    fun parseVideoId(input: String): String? {
        val text = input.trim()
        if (VIDEO_ID.matches(text)) return text
        val factory = ServiceList.YouTube.streamLHFactory
        return runCatching { if (factory.acceptUrl(text)) factory.getId(text) else null }.getOrNull()
    }

    fun watchUrl(videoId: String): String = "https://www.youtube.com/watch?v=$videoId"

    private val URL = Regex("""https?://\S+""")
    private val WATCH_IN_LIST = Regex("""/watch\?(?:.*&)?v=([A-Za-z0-9_-]{11})(?:&|$)""")

    /**
     * What a link opened with, or text shared to, the app points at: the first URL in [text] (or [text] itself,
     * for a bare video id). A watch URL that is also in a playlist opens the video. Null for anything else.
     */
    fun parseLink(text: String): LinkTarget? {
        val url = URL.find(text)?.value?.trimEnd('.', ',', ')', '>', '"', '\'') ?: text.trim()
        val yt = ServiceList.YouTube
        return runCatching {
            when {
                parseVideoId(url) != null -> LinkTarget.Video(parseVideoId(url)!!)
                // NewPipe treats watch?v=…&list=… as a playlist; open the video, as YouTube does.
                yt.playlistLHFactory.acceptUrl(url) && WATCH_IN_LIST.find(url) != null ->
                    LinkTarget.Video(WATCH_IN_LIST.find(url)!!.groupValues[1])
                yt.playlistLHFactory.acceptUrl(url) -> LinkTarget.Playlist(yt.playlistLHFactory.fromUrl(url).url)
                yt.channelLHFactory.acceptUrl(url) -> LinkTarget.Channel(yt.channelLHFactory.fromUrl(url).url)
                else -> null
            }
        }.getOrNull()
    }
}
