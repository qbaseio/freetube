package io.qbase.freetube.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptionFilesTest {
    @Test
    fun `roll-up auto captions keep each line once, without tags, settings or bridging cues`() {
        val vtt = """
            WEBVTT
            Kind: captions
            Language: en

            00:00:13.280 --> 00:00:15.590 align:start position:0%
             
            a<00:00:13.360><c> few</c><00:00:13.440><c> years</c>

            00:00:15.590 --> 00:00:15.600 align:start position:0%
            a few years
             

            00:00:15.600 --> 00:00:18.000 align:start position:0%
            a few years
            I<00:00:16.000><c> broke</c><00:00:16.500><c> in</c>

            00:00:18.000 --> 00:00:18.010 align:start position:0%
            I broke in
             

            00:00:18.010 --> 00:00:20.000 align:start position:0%
            I broke in
            again
        """.trimIndent().replace("\n", "\r\n")

        assertEquals(
            """
            WEBVTT
            Kind: captions
            Language: en

            00:00:13.280 --> 00:00:15.590
            a few years

            00:00:15.600 --> 00:00:18.000
            I broke in

            00:00:18.010 --> 00:00:20.000
            again

            """.trimIndent() + "\n",
            cleanAutoCaptionVtt(vtt),
        )
    }

    @Test
    fun `cues with identifiers and repeated text are handled`() {
        val vtt = "WEBVTT\n\n1\n00:01.000 --> 00:02.000\nsame\n\n2\n00:02.000 --> 00:03.000\nsame\n\n3\n00:03.000 --> 00:04.000\nnew\n"
        assertEquals("WEBVTT\n\n00:01.000 --> 00:02.000\nsame\n\n00:03.000 --> 00:04.000\nnew\n\n", cleanAutoCaptionVtt(vtt))
    }

    @Test
    fun `vtt times`() {
        assertEquals(3_723_456L, vttTimeMs("01:02:03.456"))
        assertEquals(62_500L, vttTimeMs("01:02.500"))
        assertNull(vttTimeMs("nonsense"))
    }

    @Test
    fun `iso 639-2 codes for mp4 and matroska`() {
        assertEquals("eng", iso639Language("en-US"))
        assertEquals("por", iso639Language("pt-BR"))
        assertEquals("deu", iso639Language("de"))
        assertNull(iso639Language("zz-unknown-tag-x"))
    }
}
