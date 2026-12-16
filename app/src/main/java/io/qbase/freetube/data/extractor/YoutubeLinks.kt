package io.qbase.freetube.data.extractor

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
}
