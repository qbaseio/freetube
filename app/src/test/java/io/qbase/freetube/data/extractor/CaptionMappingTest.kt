package io.qbase.freetube.data.extractor

import io.qbase.freetube.core.model.CaptionTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat

class CaptionMappingTest {
    private fun timedText(lang: String, auto: Boolean, fmt: String = "ttml") =
        "https://www.youtube.com/api/timedtext?v=abc&lang=$lang${if (auto) "&kind=asr" else ""}&fmt=$fmt&signature=s"

    private fun candidate(lang: String?, auto: Boolean = false, format: MediaFormat? = MediaFormat.TTML, url: String? = lang?.let { timedText(it, auto) }, name: String? = "Name $lang") =
        CaptionCandidate(url, format, lang, name, auto)

    @Test
    fun `timedtext tracks ask for vtt, one per language and kind`() {
        val tracks = vttCaptions(
            listOf(
                candidate("en"),
                candidate("en", format = MediaFormat.TRANSCRIPT3),
                candidate("en", auto = true),
                candidate("de"),
            ),
        )
        assertEquals(
            listOf(
                CaptionTrack("https://www.youtube.com/api/timedtext?v=abc&lang=en&signature=s&fmt=vtt", "en", "Name en", false),
                CaptionTrack("https://www.youtube.com/api/timedtext?v=abc&lang=en&kind=asr&signature=s&fmt=vtt", "en", "Name en", true),
                CaptionTrack("https://www.youtube.com/api/timedtext?v=abc&lang=de&signature=s&fmt=vtt", "de", "Name de", false),
            ),
            tracks,
        )
    }

    @Test
    fun `vtt urls stay, other urls are dropped`() {
        val tracks = vttCaptions(
            listOf(
                candidate("fr", format = MediaFormat.VTT, url = "https://example.com/fr.vtt"),
                candidate("it", url = "https://example.com/it.ttml"),
            ),
        )
        assertEquals(listOf(CaptionTrack("https://example.com/fr.vtt", "fr", "Name fr", false)), tracks)
    }

    @Test
    fun `drops tracks without url or language, names fall back to the tag`() {
        val tracks = vttCaptions(listOf(candidate(null), candidate("fr", url = null), candidate("es", name = " ")))
        assertEquals(listOf("es"), tracks.map { it.name })
    }

    @Test
    fun `timedTextAsVtt adds fmt when missing`() {
        assertEquals(
            "https://www.youtube.com/api/timedtext?v=a&lang=en&fmt=vtt",
            timedTextAsVtt("https://www.youtube.com/api/timedtext?v=a&lang=en"),
        )
        assertNull(timedTextAsVtt("https://example.com/x?fmt=ttml"))
    }
}
