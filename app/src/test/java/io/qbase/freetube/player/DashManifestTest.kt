package io.qbase.freetube.player

import io.qbase.freetube.core.model.Container
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

class DashManifestTest {
    private fun parse(xml: String) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(xml.byteInputStream()).documentElement

    private fun Element.children(tag: String) =
        (0 until getElementsByTagName(tag).length).map { getElementsByTagName(tag).item(it) as Element }

    @Test
    fun `manifest is valid xml with one adaptation set per container plus audio`() {
        val xml = buildDashManifest(
            video = listOf(video(137, 1080), video(136, 720), video(248, 1080, "vp9", Container.WEBM)),
            audio = audio(140, 128_000),
            durationSec = 212,
        )
        val mpd = parse(xml)
        assertEquals("static", mpd.getAttribute("type"))
        assertEquals("PT212S", mpd.getAttribute("mediaPresentationDuration"))

        val sets = mpd.children("AdaptationSet")
        assertEquals(listOf("video/mp4", "video/webm", "audio/mp4"), sets.map { it.getAttribute("mimeType") })
        assertEquals("en", sets[2].getAttribute("lang"))

        val reps = mpd.children("Representation")
        assertEquals(listOf("137", "136", "248", "140"), reps.map { it.getAttribute("id") })
        with(reps[0]) {
            assertEquals("1920", getAttribute("width"))
            assertEquals("1080", getAttribute("height"))
            assertEquals("30", getAttribute("frameRate"))
            assertEquals("avc1.640028", getAttribute("codecs"))
        }
        assertEquals("48000", reps[3].getAttribute("audioSamplingRate"))
    }

    @Test
    fun `segment base carries byte ranges and escaped url`() {
        val xml = buildDashManifest(listOf(video(137, 1080)), audio = null, durationSec = 10)
        assertTrue(xml.contains("?a=1&amp;b=2"))
        val mpd = parse(xml)
        assertEquals("https://example.com/v/137?a=1&b=2", mpd.children("BaseURL").single().textContent)
        val segmentBase = mpd.children("SegmentBase").single()
        assertEquals("741-1500", segmentBase.getAttribute("indexRange"))
        assertEquals("0-740", (segmentBase.getElementsByTagName("Initialization").item(0) as Element).getAttribute("range"))
    }

    @Test
    fun `audio only manifest has no video set and no frame rate for unknown fps`() {
        val audioOnly = parse(buildDashManifest(emptyList(), audio(251, 160_000, Container.WEBM_AUDIO), 5))
        assertEquals(listOf("audio/webm"), audioOnly.children("AdaptationSet").map { it.getAttribute("mimeType") })

        val noFps = parse(buildDashManifest(listOf(video(1, 360, fps = 0)), null, 5))
        assertFalse(noFps.children("Representation").single().hasAttribute("frameRate"))
    }

    @Test
    fun `caption tracks are text sets with a label, a subtitle role and the track id`() {
        val xml = buildDashManifest(
            video = listOf(video(137, 1080)),
            audio = audio(140, 128_000),
            durationSec = 60,
            captions = listOf(caption("en"), caption("en", auto = true), caption("pt-BR").copy(name = "Português & <Brasil>")),
        )
        val sets = parse(xml).children("AdaptationSet").filter { it.getAttribute("contentType") == "text" }
        assertEquals(listOf("en", "en", "pt-BR"), sets.map { it.getAttribute("lang") })
        assertTrue(sets.all { it.getAttribute("mimeType") == "text/vtt" })
        assertEquals(listOf("cc:en", "asr:en", "cc:pt-BR"), sets.map { it.children("Representation").single().getAttribute("id") })
        assertEquals("Português & <Brasil>", sets[2].children("Label").single().textContent)
        assertEquals("subtitle", sets[0].children("Role").single().getAttribute("value"))
        assertEquals(caption("en", auto = true).url, sets[1].children("BaseURL").single().textContent)
        assertTrue(sets.none { it.children("SegmentBase").isNotEmpty() })
    }
}
