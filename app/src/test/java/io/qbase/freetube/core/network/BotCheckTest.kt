package io.qbase.freetube.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BotCheckTest {
    private val sorry = "https://www.google.com/sorry/index?continue=https://www.youtube.com/youtubei/v1/player&q=EgQ"

    @Test
    fun `recognizes Google's challenge page`() {
        assertTrue(BotCheck.isChallengePage(sorry))
        assertTrue(BotCheck.isChallengePage("https://www.google.com.vn/sorry/index"))
        assertTrue(BotCheck.isChallengePage("https://www.youtube.com/sorry/index"))
        assertFalse(BotCheck.isChallengePage("https://www.google.com/search?q=sorry"))
        assertFalse(BotCheck.isChallengePage("https://google.evil.com/sorry/index"))
        assertFalse(BotCheck.isChallengePage("https://www.youtube.com/watch?v=x"))
        assertFalse(BotCheck.isChallengePage("not a url"))
    }

    @Test
    fun `challenge URL is the challenge page or YouTube`() {
        assertEquals(sorry, BotCheck.challengeUrl(sorry))
        assertEquals(BotCheck.FALLBACK_URL, BotCheck.challengeUrl("https://www.youtube.com/youtubei/v1/player"))
        assertEquals(BotCheck.FALLBACK_URL, BotCheck.challengeUrl("http://www.google.com/sorry/index"))
        assertEquals(BotCheck.FALLBACK_URL, BotCheck.challengeUrl("javascript:alert(1)"))
        assertEquals(BotCheck.FALLBACK_URL, BotCheck.challengeUrl(null))
    }

    @Test
    fun `solved cookies come from the google_abuse parameter`() {
        val url = "https://www.youtube.com/youtubei/v1/player?google_abuse=GOOGLE_ABUSE_EXEMPTION%3DID%3Dabc:TM%3D1:C%3Dr" +
            "%3B+path%3D%2F%3B+domain%3Dyoutube.com%3B+expires%3DThu,+18-Dec-2026+20:00:00+GMT"
        assertEquals("GOOGLE_ABUSE_EXEMPTION=ID=abc:TM=1:C=r", BotCheck.solvedCookies(null, url))
        assertEquals(
            "GOOGLE_ABUSE_EXEMPTION=ID=abc:TM=1:C=r; YSC=y",
            BotCheck.solvedCookies("YSC=y", url),
        )
    }

    @Test
    fun `solved cookies come from the cookie jar`() {
        assertEquals(
            "VISITOR_INFO1_LIVE=v; GOOGLE_ABUSE_EXEMPTION=ID=1",
            BotCheck.solvedCookies("VISITOR_INFO1_LIVE=v; GOOGLE_ABUSE_EXEMPTION=ID=1", "https://www.youtube.com/"),
        )
    }

    @Test
    fun `no exemption keeps nothing`() {
        assertNull(BotCheck.solvedCookies("VISITOR_INFO1_LIVE=v; YSC=y", "https://www.youtube.com/"))
        assertNull(BotCheck.solvedCookies(null, "https://www.youtube.com/?google_abuse=other"))
    }

    @Test
    fun `cookie header adds solved cookies for YouTube only, request cookies win`() {
        val solved = "GOOGLE_ABUSE_EXEMPTION=x; SOCS=solved"
        assertEquals("SOCS=mine; GOOGLE_ABUSE_EXEMPTION=x", BotCheck.cookieHeader("www.youtube.com", "SOCS=mine", solved))
        assertEquals(solved, BotCheck.cookieHeader("youtube.com", null, solved))
        assertEquals("SOCS=mine", BotCheck.cookieHeader("www.google.com", "SOCS=mine", solved))
        assertNull(BotCheck.cookieHeader("notyoutube.com", null, solved))
        assertEquals("a=1", BotCheck.cookieHeader("www.youtube.com", "a=1", null))
    }
}
